package app.vsmobile.tracking

import app.vsmobile.dict.HttpStream
import app.vsmobile.dict.SOURCE_TIMEOUT_MS
import app.vsmobile.lang.Lemmatizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Words that have a cognate in a language the user knows, from CogNet ([dir]/cognates-<lang>.bin, built by
 * tools/BuildCognates.java in the lemma-table format: form TAB code|code). CogNet is for non-commercial use only, which
 * the app's GPL doesn't allow for, so the lists aren't part of the app: the user downloads a language's list in
 * Settings → Manage local resources. Only some languages have one.
 */
class Cognates(private val dir: File, private val http: HttpStream? = null) {
    private val tables = HashMap<String, Lemmatizer>()

    private val _version = MutableStateFlow(0)
    /** Grows when a list is downloaded or deleted. */
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun file(lang: String) = File(dir, "cognates-$lang.bin")

    fun installed(lang: String): Boolean = lang in LANGUAGES && file(lang).isFile

    @Synchronized
    private fun table(lang: String): Lemmatizer? {
        if (!installed(lang)) return null
        return tables.getOrPut(lang) { Lemmatizer { file(lang).inputStream() } }
    }

    @Synchronized
    private fun changed(lang: String) {
        tables.remove(lang)
        _version.update { it + 1 }
    }

    /** True when [key] (a lowercased lemma of [lang]) has a cognate in one of [knownLangs]; false for a language without a list. */
    suspend fun isCognate(lang: String, key: String, knownLangs: List<String>): Boolean {
        val codes = table(lang)?.lemmas(key) ?: return false
        return codes.any { it in knownLangs }
    }

    /** Downloads the list of [lang], replacing the one there, and returns its number of words. A bad download changes nothing. */
    suspend fun download(lang: String): Result<Int> = try {
        require(lang in LANGUAGES) { "No cognate list for $lang" }
        val words = (http ?: throw IOException("No connection")).open("$COGNATES_URL/cognates-$lang.bin", SOURCE_TIMEOUT_MS).use { r ->
            if (r.code !in 200..299) throw IOException("Download failed (HTTP ${r.code})")
            withContext(Dispatchers.IO) { save(lang, r.body) }
        }
        changed(lang)
        Result.success(words)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun save(lang: String, body: InputStream): Int {
        dir.mkdirs()
        val part = File(dir, "cognates-$lang.part")
        try {
            part.outputStream().use { body.copyTo(it) }
            val words = countWords(part)
            if (!part.renameTo(file(lang))) throw IOException("Couldn't save the list")
            return words
        } finally {
            part.delete()
        }
    }

    /** Reads the whole file, so a cut-off or foreign one is found out before it replaces anything. */
    private fun countWords(f: File): Int {
        val words = try {
            GZIPInputStream(f.inputStream()).bufferedReader().useLines { lines -> lines.onEach { if ('\t' !in it) throw IOException(NOT_COGNATES_MESSAGE) }.count() }
        } catch (e: IOException) {
            throw IOException(NOT_COGNATES_MESSAGE, e)
        }
        if (words == 0) throw IOException(NOT_COGNATES_MESSAGE)
        return words
    }

    suspend fun delete(lang: String) {
        withContext(Dispatchers.IO) { file(lang).delete() }
        changed(lang)
    }

    companion object {
        val LANGUAGES = setOf("de", "fr", "es", "it", "ru")
        const val COGNATES_URL = "https://raw.githubusercontent.com/Cloufish/vocabsieve-mobile/main/data/cognates"
        const val NOT_COGNATES_MESSAGE = "The download isn't a cognate list"
    }
}
