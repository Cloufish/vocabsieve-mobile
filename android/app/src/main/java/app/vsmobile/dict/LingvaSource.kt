package app.vsmobile.dict

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

class LingvaSource(
    private val http: HttpGet,
    private val baseUrl: () -> String,
    private val from: String = "de",
    private val to: String = "en",
) : DictionarySource {
    override val name = NAME
    override val usesSeparableCandidates = false

    override suspend fun lookup(term: String): LookupResult {
        return try {
            val q = URLEncoder.encode(term, "UTF-8").replace("+", "%20")
            val r = http.get("${baseUrl().trimEnd('/')}/api/v1/$from/$to/$q", SOURCE_TIMEOUT_MS)
            val o = try { Json.parseToJsonElement(r.body).jsonObject } catch (e: Exception) { null }
            val translation = o?.get("translation")?.jsonPrimitive?.contentOrNull
            when {
                !translation.isNullOrBlank() ->
                    LookupResult.Found(name, listOf(Definition(term, escapeHtml(translation))))
                o?.get("error") != null ->
                    LookupResult.Unavailable(name, o["error"]?.jsonPrimitive?.contentOrNull?.take(120) ?: "error")
                else -> LookupResult.Unavailable(name, "HTTP ${r.code}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LookupResult.Unavailable(name, reasonOf(e), network = e is java.io.IOException)
        }
    }

    companion object {
        const val NAME = "Google Translate"
    }
}
