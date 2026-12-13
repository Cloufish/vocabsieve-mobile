package app.vsmobile.pron

import app.vsmobile.dict.SOURCE_TIMEOUT_MS
import app.vsmobile.dict.reasonOf
import app.vsmobile.freq.HttpStream
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.lang.lookupForms
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** What the Pronunciation row shows: every recording found, in source order, plus one status line per failed source. */
data class PronOutcome(val items: List<Pronunciation>, val statuses: List<String>)

class PronunciationLookup(private val sources: List<PronunciationSource>) {
    /**
     * Asks each enabled source (in the order of [enabled]) for the forms [lookupForms] gives for [word], stopping at
     * the first form a source finds something for. A source that fails (even by throwing) contributes a status line
     * and is not asked for further forms.
     */
    suspend fun lookup(enabled: List<String>, word: String, lemmas: List<String>, policy: LemmaPolicy, lang: String): PronOutcome {
        val forms = lookupForms(word, lemmas, policy)
        val items = mutableListOf<Pronunciation>()
        val statuses = mutableListOf<String>()
        for (name in enabled) {
            val source = sources.firstOrNull { it.name == name } ?: continue
            for (form in forms) {
                val result = try {
                    source.lookup(form, lang)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PronResult.Unavailable(reasonOf(e))
                }
                when (result) {
                    is PronResult.Found -> { items += result.list; break }
                    PronResult.NotFound -> continue
                    is PronResult.Unavailable -> { statuses += "$name: ${result.reason}"; break }
                }
            }
        }
        return PronOutcome(items, statuses)
    }
}

fun sha1Hex(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

private const val MAX_AUDIO_BYTES = 8L * 1024 * 1024

/**
 * Downloads [p] to `<cacheDir>/pron/<sha1(url)>.<ext>` (reusing a file already there) and returns it. Throws
 * [IOException] with a short reason on an HTTP error, an empty or oversized body, or a connection failure; a failed
 * download leaves no file behind.
 */
suspend fun downloadPronunciation(http: HttpStream, cacheDir: File, p: Pronunciation): File {
    val dir = File(cacheDir, "pron")
    val target = File(dir, "${sha1Hex(p.url)}.${p.ext}")
    return withContext(Dispatchers.IO) {
        if (target.isFile && target.length() > 0) return@withContext target
        dir.mkdirs()
        val part = File(dir, "${target.name}.part")
        try {
            http.open(p.url, SOURCE_TIMEOUT_MS).use { r ->
                if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                part.outputStream().use { out ->
                    var total = 0L
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = r.body.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_AUDIO_BYTES) throw IOException("Audio file too large")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (part.length() == 0L) throw IOException("Empty audio file")
            if (!part.renameTo(target)) throw IOException("Couldn't save audio file")
            target
        } finally {
            part.delete()
        }
    }
}
