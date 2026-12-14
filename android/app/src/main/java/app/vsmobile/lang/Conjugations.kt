package app.vsmobile.lang

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale

const val NOT_CONJUGATIONS_MESSAGE = "Not a conjugations file"

private const val MAX_BYTES = 10_000_000
private const val MIN_LENGTH = 3

/** An inflected ending and the endings of the dictionary form; with a [prefix] the word must start with it, and loses it. */
data class ConjugationRule(val inflected: String, val dict: List<String>, val prefix: String)

/**
 * The rules of a Migaku `conjugations.json`. They only guess, and often wrongly ("ab" gives "eben", "Post" "posten"): use a
 * candidate only where the word itself found nothing, and never to decide what a word is counted or coloured as.
 */
class ConjugationRules(val rules: List<ConjugationRule>) {
    private val byEnding = rules.groupBy { it.inflected }
    private val longest = rules.maxOfOrNull { it.inflected.length } ?: 0

    /** Possible dictionary forms of [word] in lower case, those of the longest ending first; never the word itself. */
    fun candidates(word: String): List<String> {
        val w = word.lowercase(Locale.ROOT)
        val out = LinkedHashSet<String>()
        for (n in minOf(longest, w.length) downTo 0) {
            for (r in byEnding[w.substring(w.length - n)].orEmpty()) {
                val from = r.prefix.length
                if (!w.startsWith(r.prefix) || from > w.length - n) continue
                val stem = w.substring(from, w.length - n)
                for (d in r.dict) (stem + d).let { if (it.length >= MIN_LENGTH && it != w) out += it }
            }
        }
        return out.toList()
    }

    companion object {
        /** Throws [IOException] with [NOT_CONJUGATIONS_MESSAGE] when [text] isn't a list of rules; single odd entries are skipped. */
        fun parse(text: String): ConjugationRules {
            val list = try { Json.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonArray } catch (e: IllegalArgumentException) { null }
            val rules = list.orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                fun str(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase(Locale.ROOT)
                val dict = when (val d = o["dict"]) {
                    is JsonArray -> d.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase(Locale.ROOT) }
                    is JsonPrimitive -> listOfNotNull(str("dict"))
                    else -> emptyList()
                }
                val inflected = str("inflected")
                if (inflected == null || dict.isEmpty()) null else ConjugationRule(inflected, dict, str("prefix").orEmpty())
            }
            if (rules.isEmpty()) throw IOException(NOT_CONJUGATIONS_MESSAGE)
            return ConjugationRules(rules)
        }
    }
}

/** Not `readNBytes`: Android has it only since 13. */
private fun readLimited(input: InputStream): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        if (out.size() > MAX_BYTES) throw IOException(NOT_CONJUGATIONS_MESSAGE)
    }
}

/** The imported conjugation rules, one file per language in [dir]. */
class Conjugations(private val dir: File) {
    private val lock = Mutex()
    private val cache = HashMap<String, ConjugationRules?>()
    private val _version = MutableStateFlow(0)

    /** Changes when rules are imported or deleted. */
    val version: StateFlow<Int> = _version

    private fun file(lang: String) = File(dir, "$lang.json")

    /** The rules of [lang], null when none were imported (or the file can't be read). */
    suspend fun rules(lang: String): ConjugationRules? = lock.withLock {
        if (lang in cache) return cache[lang]
        val read = withContext(Dispatchers.IO) {
            try {
                file(lang).takeIf { it.isFile }?.let { ConjugationRules.parse(it.readText()) }
            } catch (e: IOException) {
                Log.w("Conjugations", "Couldn't read the rules of $lang", e)
                null
            }
        }
        cache[lang] = read
        read
    }

    /** Reads the rules of [lang] from [open], replacing earlier ones; returns their number. A failure changes nothing. */
    suspend fun import(lang: String, open: () -> InputStream): Result<Int> = try {
        val rules = withContext(Dispatchers.IO) {
            val bytes = open().use(::readLimited)
            val text = String(bytes, Charsets.UTF_8)
            val rules = ConjugationRules.parse(text)
            dir.mkdirs()
            val tmp = File(dir, "$lang.tmp")
            tmp.writeText(text)
            lock.withLock {
                if (!tmp.renameTo(file(lang)) && !(file(lang).delete() && tmp.renameTo(file(lang)))) throw IOException("Couldn't store the file")
                cache[lang] = rules
            }
            rules
        }
        _version.value++
        Result.success(rules.rules.size)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun delete(lang: String) {
        lock.withLock {
            withContext(Dispatchers.IO) { file(lang).delete() }
            cache[lang] = null
        }
        _version.value++
    }
}
