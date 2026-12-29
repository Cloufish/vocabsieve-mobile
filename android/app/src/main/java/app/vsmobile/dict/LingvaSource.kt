package app.vsmobile.dict

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/**
 * The "Google Translate" source, which the user adds in Settings → Sources. With a Lingva URL it asks that Lingva server
 * (a proxy, so Google never sees the phone); with none it asks [googleUrl], Google's free but unofficial address. The
 * Google Play build has no [googleUrl] (Play forbids using a service against its terms), so there it needs a server.
 */
class LingvaSource(
    private val http: HttpGet,
    private val baseUrl: () -> String,
    private val googleUrl: String = "",
) : DictionarySource {
    override val name = NAME
    override val usesSeparableCandidates = false

    override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
        return try {
            val q = URLEncoder.encode(term, "UTF-8").replace("+", "%20")
            val base = baseUrl().trim().trimEnd('/')
            if (base.isEmpty()) return if (googleUrl.isEmpty()) LookupResult.Unavailable(name, NO_SERVER) else google(term, q, lang)
            val r = http.get("$base/api/v1/${lang.lang}/${lang.translateTo}/$q", SOURCE_TIMEOUT_MS)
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

    private suspend fun google(term: String, q: String, lang: LookupLang): LookupResult {
        val r = http.get("$googleUrl?client=gtx&dt=t&sl=${lang.lang}&tl=${lang.translateTo}&q=$q", SOURCE_TIMEOUT_MS)
        if (r.code != 200) return LookupResult.Unavailable(name, "HTTP ${r.code}")
        val translation = parseGoogle(r.body) ?: return LookupResult.Unavailable(name, "unexpected answer")
        return if (translation.isBlank()) LookupResult.NotFound(name)
        else LookupResult.Found(name, listOf(Definition(term, escapeHtml(translation))))
    }

    companion object {
        const val NAME = "Google Translate"
        const val NO_SERVER = "add a Lingva server in Settings → Network"

        /** The translated text of a gtx answer: `[[["Crew members","Crewmitglieder",…],…],…]`; null when it isn't one. */
        internal fun parseGoogle(body: String): String? = try {
            (Json.parseToJsonElement(body).jsonArray[0] as? JsonArray)
                ?.joinToString("") { seg -> (seg as? JsonArray)?.getOrNull(0)?.jsonPrimitive?.contentOrNull.orEmpty() }
                ?.trim()
        } catch (e: Exception) {
            null
        }
    }
}
