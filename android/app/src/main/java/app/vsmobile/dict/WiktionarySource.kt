package app.vsmobile.dict

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

class WiktionarySource(
    private val http: HttpGet,
) : DictionarySource {
    override val name = NAME

    override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
        val enc = URLEncoder.encode(term.trim().replace(' ', '_'), "UTF-8").replace("+", "%20")
        return try {
            val r = http.get("https://en.wiktionary.org/api/rest_v1/page/definition/$enc", SOURCE_TIMEOUT_MS)
            when {
                r.code == 404 -> LookupResult.NotFound(name)
                r.code !in 200..299 -> LookupResult.Unavailable(name, "HTTP ${r.code}")
                else -> parse(term, r.body, lang.lang)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LookupResult.Unavailable(name, reasonOf(e), network = e is java.io.IOException)
        }
    }

    private fun parse(term: String, body: String, section: String): LookupResult {
        val entries = Json.parseToJsonElement(body).jsonObject[section] as? JsonArray
            ?: return LookupResult.NotFound(name)
        val sb = StringBuilder()
        for (entry in entries) {
            val o = entry as? JsonObject ?: continue
            val defs = (o["definitions"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.get("definition")?.jsonPrimitive?.contentOrNull?.let(::sanitizeDefinitionHtml) }
                .filter { htmlToPlain(it).isNotBlank() } // some senses are nothing but markup
            if (defs.isEmpty()) continue
            val pos = o["partOfSpeech"]?.jsonPrimitive?.contentOrNull.orEmpty()
            sb.append("<i>").append(escapeHtml(pos)).append("</i><ol>")
            defs.forEach { sb.append("<li>").append(it).append("</li>") }
            sb.append("</ol>")
        }
        return if (sb.isEmpty()) LookupResult.NotFound(name)
        else LookupResult.Found(name, listOf(Definition(term, sb.toString())))
    }

    companion object {
        const val NAME = "Wiktionary (English)"
    }
}

private val BLOCKS = Regex("<\\s*(script|style)\\b[^>]*>.*?<\\s*/\\s*\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val LOOSE = Regex("<\\s*/?\\s*(script|style|link)\\b[^>]*>", RegexOption.IGNORE_CASE)
private val DROPPED_ATTRS = Regex("\\s+(href|style|on[a-z]+)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", RegexOption.IGNORE_CASE)

/** Removes script/style/link elements and href/style/on* attributes; link text is kept. */
internal fun sanitizeDefinitionHtml(html: String): String =
    DROPPED_ATTRS.replace(LOOSE.replace(BLOCKS.replace(html, ""), ""), "")
