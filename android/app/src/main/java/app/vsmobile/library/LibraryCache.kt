package app.vsmobile.library

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * The last scan's books, kept on disk so the library shows at once on the next start; a fresh scan still runs and
 * replaces it. The cache is tied to the roots it was made from, so another profile's folders never show.
 */
class LibraryCache(private val file: File) {
    fun read(roots: List<String>): List<Book>? = try {
        if (!file.exists()) null else decode(file.readText(), roots)
    } catch (e: Exception) {
        null
    }

    fun write(roots: List<String>, books: List<Book>) {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(encode(roots, books))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (e: Exception) {
            // Best effort: without a cache the next start just scans.
        }
    }

    companion object {
        private const val VERSION = 2

        internal fun encode(roots: List<String>, books: List<Book>): String = buildJsonObject {
            put("v", VERSION)
            put("roots", buildJsonArray { roots.forEach { add(JsonPrimitive(it)) } })
            put("books", buildJsonArray {
                books.forEach { b ->
                    add(buildJsonObject {
                        put("id", b.id)
                        put("title", b.title)
                        put("cover", b.coverUri)
                        b.epubUri?.let { put("epub", it) }
                        b.collection?.let { c -> put("collection", buildJsonObject { put("id", c.id); put("name", c.name); put("cover", c.coverUri) }) }
                        put("chapters", buildJsonArray {
                            b.chapters.forEach { ch ->
                                add(buildJsonObject { put("name", ch.name); put("mp3", ch.mp3Uri); put("srt", ch.srtUri); put("status", ch.status.name) })
                            }
                        })
                    })
                }
            })
        }.toString()

        internal fun decode(text: String, roots: List<String>): List<Book>? {
            val o = Json.parseToJsonElement(text).jsonObject
            if (o["v"]?.jsonPrimitive?.contentOrNull != VERSION.toString()) return null
            if (o["roots"]?.jsonArray?.map { it.jsonPrimitive.content } != roots) return null
            return o["books"]!!.jsonArray.map { e ->
                val b = e.jsonObject
                Book(
                    id = b.s("id")!!,
                    title = b.s("title")!!,
                    coverUri = b.s("cover"),
                    epubUri = b.s("epub"),
                    collection = (b["collection"] as? JsonObject)?.let { c -> CollectionRef(c.s("id")!!, c.s("name")!!, c.s("cover")) },
                    chapters = (b["chapters"] as JsonArray).map { c ->
                        val ch = c.jsonObject
                        Chapter(ch.s("name")!!, ch.s("mp3")!!, ch.s("srt"), TranscriptStatus.valueOf(ch.s("status")!!))
                    },
                )
            }
        }

        private fun JsonObject.s(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}
