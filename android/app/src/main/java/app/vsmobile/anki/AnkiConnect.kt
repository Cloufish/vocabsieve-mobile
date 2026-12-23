package app.vsmobile.anki

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Why AnkiDroid can't be used, when it is something the user can fix. */
enum class AnkiProblem { NOT_INSTALLED, NO_ACCESS, NOT_SET_UP }

sealed class AnkiError(message: String) : Exception(message) {
    /** Anki can't be used right now; trying again later may work. [problem] is what the user can fix, when known. */
    class Unreachable(cause: Throwable, val problem: AnkiProblem? = null) : AnkiError(cause.message ?: cause.javaClass.simpleName) {
        init {
            initCause(cause)
        }
    }

    class Protocol(val bodyPreview: String) : AnkiError("Unexpected response: $bodyPreview")

    class Api(val apiMessage: String) : AnkiError(apiMessage)
}

data class NoteInfo(val noteId: Long, val fields: Map<String, String>, val modelName: String = "")

data class MediaAttachment(val filename: String, val base64: String, val fields: List<String>)

data class NewNote(
    val deck: String,
    val model: String,
    val fields: Map<String, String>,
    val tags: List<String>,
    val audio: List<MediaAttachment> = emptyList(),
    val picture: List<MediaAttachment> = emptyList(),
    val allowDuplicate: Boolean = false,
)

/** Anki through the HTTP interface of AnkiConnect (the desktop add-on) or AnkiConnect Android. */
class AnkiConnect(private val transport: Transport, private val url: () -> String) : AnkiClient {

    override suspend fun version(): Result<Int> =
        call("version", timeoutMs = VERSION_TIMEOUT_MS) { it.jsonPrimitive.int() }

    override suspend fun deckNames(): Result<List<String>> =
        call("deckNames") { el -> el.jsonArray.map { it.jsonPrimitive.content } }

    override suspend fun modelNames(): Result<List<String>> =
        call("modelNames") { el -> el.jsonArray.map { it.jsonPrimitive.content } }

    override suspend fun modelFieldNames(model: String): Result<List<String>> =
        call("modelFieldNames", { put("modelName", model) }) { el ->
            el.jsonArray.map { it.jsonPrimitive.content }
        }

    override suspend fun findNotes(query: String): Result<List<Long>> =
        call("findNotes", { put("query", query) }) { el ->
            el.jsonArray.map { it.jsonPrimitive.long() }
        }

    override suspend fun notesInfo(ids: List<Long>): Result<List<NoteInfo>> =
        call("notesInfo", { putJsonArray("notes") { ids.forEach { add(JsonPrimitive(it)) } } }) { el ->
            // Deleted notes come back as {} (desktop AnkiConnect) or are left out (AnkiConnect Android): skip both.
            el.jsonArray.mapNotNull { n ->
                val obj = (n as? JsonObject)?.takeIf { "noteId" in it } ?: return@mapNotNull null
                NoteInfo(
                    noteId = obj.getValue("noteId").jsonPrimitive.long(),
                    fields = obj.getValue("fields").jsonObject.mapValues { (_, v) ->
                        v.jsonObject.getValue("value").jsonPrimitive.content
                    },
                    modelName = (obj["modelName"] as? JsonPrimitive)?.contentOrNull ?: "",
                )
            }
        }

    override suspend fun canAddNotes(notes: List<NewNote>): Result<List<Boolean>> =
        call("canAddNotes", {
            putJsonArray("notes") { notes.forEach { add(noteJson(it)) } }
        }) { el ->
            el.jsonArray.map {
                it.jsonPrimitive.booleanOrNull ?: throw IllegalArgumentException("not a boolean")
            }
        }

    override suspend fun addNote(note: NewNote): Result<Long> =
        call("addNote", { put("note", noteJson(note)) }, timeoutMs = WRITE_TIMEOUT_MS) {
            it.jsonPrimitive.long()
        }

    suspend fun storeMediaFile(filename: String, base64: String): Result<String> =
        call("storeMediaFile", {
            put("filename", filename)
            put("data", base64)
        }, timeoutMs = WRITE_TIMEOUT_MS) { it.jsonPrimitive.content }

    override suspend fun deleteNotes(ids: List<Long>): Result<Unit> =
        call("deleteNotes", { putJsonArray("notes") { ids.forEach { add(JsonPrimitive(it)) } } }, timeoutMs = WRITE_TIMEOUT_MS) { }

    override suspend fun guiBrowse(query: String): Result<Unit> =
        call("guiBrowse", { put("query", query) }) { }

    private fun noteJson(n: NewNote): JsonObject = buildJsonObject {
        put("deckName", n.deck)
        put("modelName", n.model)
        putJsonObject("fields") { n.fields.forEach { (k, v) -> put(k, v) } }
        putJsonArray("tags") { n.tags.forEach { add(JsonPrimitive(it)) } }
        putJsonObject("options") { put("allowDuplicate", n.allowDuplicate) }
        if (n.audio.isNotEmpty()) put("audio", attachments(n.audio))
        if (n.picture.isNotEmpty()) put("picture", attachments(n.picture))
    }

    private fun attachments(list: List<MediaAttachment>): JsonArray = buildJsonArray {
        list.forEach { m ->
            add(buildJsonObject {
                put("filename", m.filename)
                put("data", m.base64)
                putJsonArray("fields") { m.fields.forEach { add(JsonPrimitive(it)) } }
            })
        }
    }

    private suspend fun <T> call(
        action: String,
        params: (kotlinx.serialization.json.JsonObjectBuilder.() -> Unit)? = null,
        timeoutMs: Int = QUERY_TIMEOUT_MS,
        parse: (JsonElement) -> T,
    ): Result<T> {
        val request = buildJsonObject {
            put("action", action)
            put("version", 6)
            if (params != null) putJsonObject("params", params)
        }.toString()
        val raw = try {
            transport.post(url(), request, timeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // IOException, but also e.g. IllegalArgumentException from a malformed URL (port out of range).
            return Result.failure(AnkiError.Unreachable(e))
        }
        val preview = raw.take(PREVIEW_CHARS)
        return try {
            val el = Json.parseToJsonElement(raw)
            val result = if (el is JsonObject && ("result" in el || "error" in el)) {
                val err = el["error"]
                if (err != null && err !is JsonNull) {
                    return Result.failure(AnkiError.Api(err.jsonPrimitive.content))
                }
                el["result"] ?: JsonNull
            } else {
                el
            }
            Result.success(parse(result))
        } catch (e: SerializationException) {
            Result.failure(AnkiError.Protocol(preview))
        } catch (e: IllegalArgumentException) {
            Result.failure(AnkiError.Protocol(preview))
        } catch (e: NoSuchElementException) {
            Result.failure(AnkiError.Protocol(preview))
        }
    }

    private fun JsonPrimitive.int(): Int = intOrNull ?: throw IllegalArgumentException("not an int")
    private fun JsonPrimitive.long(): Long = longOrNull ?: throw IllegalArgumentException("not a long")

    private companion object {
        const val VERSION_TIMEOUT_MS = 5000
        const val QUERY_TIMEOUT_MS = 15000
        const val WRITE_TIMEOUT_MS = 60000
        const val PREVIEW_CHARS = 80
    }
}
