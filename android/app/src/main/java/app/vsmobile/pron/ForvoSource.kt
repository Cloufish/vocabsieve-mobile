package app.vsmobile.pron

import app.vsmobile.dict.HttpGet
import app.vsmobile.dict.SOURCE_TIMEOUT_MS
import app.vsmobile.dict.reasonOf
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

/**
 * Forvo's official API with the user's own key (forvo.com itself blocks scripted page requests). Only the key, the
 * word and the language code are sent. [format] is `ogg` or `mp3`; an item lacking that file offers the other one.
 */
class ForvoSource(
    private val key: () -> String,
    private val format: () -> String,
    private val http: HttpGet,
) : PronunciationSource {
    override val name = FORVO_SOURCE

    override suspend fun lookup(term: String, lang: String): PronResult {
        val k = key().trim()
        if (k.isEmpty()) return PronResult.Unavailable("Needs an API key")
        val url = "https://apifree.forvo.com/key/${encodeComponent(k)}/format/json/action/word-pronunciations/word/${encodeComponent(term)}/language/${encodeComponent(lang)}"
        return try {
            val r = http.get(url, SOURCE_TIMEOUT_MS)
            val root = try { Json.parseToJsonElement(r.body) } catch (e: Exception) { null }
            val items = (root as? JsonObject)?.get("items") as? JsonArray
            when {
                r.code in 200..299 && items != null -> {
                    val wantMp3 = format() == "mp3"
                    val list = items.mapNotNull { it as? JsonObject }.mapNotNull { item ->
                        fun s(n: String) = item[n]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        val ogg = s("pathogg")
                        val mp3 = s("pathmp3")
                        val (path, ext) = (if (wantMp3) mp3?.let { it to "mp3" } ?: ogg?.let { it to "ogg" }
                        else ogg?.let { it to "ogg" } ?: mp3?.let { it to "mp3" }) ?: return@mapNotNull null
                        val who = s("username") ?: "?"
                        val country = s("country")
                        Pronunciation(name, "Forvo · $who" + (country?.let { " ($it)" } ?: ""), path, ext)
                    }
                    if (list.isEmpty()) PronResult.NotFound else PronResult.Found(list)
                }
                else -> PronResult.Unavailable(errorMessage(r.code, r.body, root).replace(k, "…").take(120))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            PronResult.Unavailable(reasonOf(e).replace(k, "…"), network = true)
        } catch (e: Exception) {
            PronResult.Unavailable(reasonOf(e).replace(k, "…"))
        }
    }

    private fun errorMessage(code: Int, body: String, root: kotlinx.serialization.json.JsonElement?): String {
        val text = when (root) {
            is JsonArray -> root.mapNotNull { it.jsonPrimitive.contentOrNull }.joinToString(" ")
            is JsonObject -> (root["error"] ?: root["message"])?.jsonPrimitive?.contentOrNull.orEmpty()
            else -> ""
        }.ifBlank { body.trim() }
        return text.ifBlank { "HTTP $code" }
    }
}
