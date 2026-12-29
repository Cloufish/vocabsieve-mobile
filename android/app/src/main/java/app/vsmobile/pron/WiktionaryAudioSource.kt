package app.vsmobile.pron

import app.vsmobile.dict.HttpGet
import app.vsmobile.dict.download.DictionaryCatalog
import app.vsmobile.dict.SOURCE_TIMEOUT_MS
import app.vsmobile.dict.reasonOf
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Locale

private val AUDIO_EXTENSIONS = setOf("ogg", "oga", "mp3", "wav", "flac")

/** The code Lingua Libre's file names carry: "LL-Q188 (deu)-…". Its Chinese recordings are filed under Mandarin. */
private fun linguaLibreCode(lang: String): String = if (lang == "zh") "cmn" else DictionaryCatalog.iso3(lang)

/** Audio files on a word's English Wiktionary page, found through the public MediaWiki API. */
class WiktionaryAudioSource(private val http: HttpGet) : PronunciationSource {
    override val name = WIKTIONARY_AUDIO_SOURCE

    override suspend fun lookup(term: String, lang: String): PronResult {
        val url = "https://en.wiktionary.org/w/api.php?action=query&format=json&titles=${encodeComponent(term)}" +
            "&generator=images&gimlimit=50&prop=imageinfo&iiprop=url"
        return try {
            val r = http.get(url, SOURCE_TIMEOUT_MS)
            if (r.code !in 200..299) return PronResult.Unavailable("HTTP ${r.code}")
            val pages = Json.parseToJsonElement(r.body).jsonObject["query"]?.jsonObject?.get("pages")?.jsonObject
                ?: return PronResult.NotFound
            val code = lang.lowercase(Locale.ROOT)
            val prefix = Regex("^(${Regex.escape(code)}-|LL-Q\\d+ \\(${Regex.escape(linguaLibreCode(code))}\\)-)", RegexOption.IGNORE_CASE)
            val list = pages.values.mapNotNull { page ->
                val o = page.jsonObject
                val file = o["title"]?.jsonPrimitive?.contentOrNull?.removePrefix("File:") ?: return@mapNotNull null
                val ext = file.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext !in AUDIO_EXTENSIONS || !prefix.containsMatchIn(file)) return@mapNotNull null
                val fileUrl = o["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                    ?.substringBefore('?')?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                file to Pronunciation(name, "Wiktionary · ${file.substringBeforeLast('.')}", fileUrl, ext)
            }.sortedBy { it.first }.map { it.second }
            if (list.isEmpty()) PronResult.NotFound else PronResult.Found(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            PronResult.Unavailable(reasonOf(e), network = true)
        } catch (e: Exception) {
            PronResult.Unavailable(reasonOf(e))
        }
    }
}
