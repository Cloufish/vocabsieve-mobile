package app.vsmobile.lang

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Lemma lookup over assets/lemmas-<code>.bin (format documented in tools/BuildLemmas.java and BuildWords.java:
 * gzip of sorted "form TAB lemma|lemma" lines). To stay small on the heap (~8 MB for German instead of tens
 * of MB for a HashMap of Strings) the decompressed bytes are kept as one array with an IntArray of
 * line offsets, and looked up by binary search.
 */
class Lemmatizer(
    /** Reorders the lemmas of a form, likeliest first; gets the form as written. */
    private val order: (word: String, lemmas: List<String>) -> List<String> = { _, l -> l },
    /** The table puts the likeliest lemma first, the form itself included ([LemmaSource.Bundled.ranked]). */
    val ranked: Boolean = false,
    /** For a form the table doesn't list: other spellings to ask it for, the first it knows counts ([guessesFor]). */
    private val guesses: ((String) -> Sequence<String>)? = null,
    private val load: () -> InputStream,
) {
    private class Table(val data: ByteArray, val starts: IntArray) {
        /** Sorted 64-bit hashes of every distinct lemma; built on first use by [isLemma]. */
        @Volatile var lemmaHashes: LongArray? = null
    }

    private val mutex = Mutex()
    @Volatile private var table: Table? = null

    fun isLoaded(): Boolean = table != null

    private suspend fun loaded(): Table = table ?: mutex.withLock {
        table ?: withContext(Dispatchers.IO) { read() }.also { table = it }
    }

    /**
     * True when [word] (case-sensitive) is a lemma of some form in the table. The lemma set is built on first use;
     * the match is on a 64-bit hash, so it is practically exact.
     */
    suspend fun isLemma(word: String): Boolean {
        if (word.isEmpty()) return false
        val t = loaded()
        val hashes = t.lemmaHashes ?: withContext(Dispatchers.Default) { buildLemmaHashes(t) }.also { t.lemmaHashes = it }
        return java.util.Arrays.binarySearch(hashes, hash(word.toByteArray(Charsets.UTF_8), 0, -1)) >= 0
    }

    private fun buildLemmaHashes(t: Table): LongArray {
        var out = LongArray(1 shl 16)
        var n = 0
        for (s in t.starts) {
            var p = s
            while (t.data[p] != TAB) p++
            p++
            if (t.data[p] == NL) p = s // a word that has only itself
            while (true) {
                var e = p
                while (t.data[e] != NL && t.data[e] != BAR && t.data[e] != TAB) e++
                if (n == out.size) out = out.copyOf(n * 2)
                out[n++] = hash(t.data, p, e)
                if (t.data[e] != BAR) break
                p = e + 1
            }
        }
        out = out.copyOf(n)
        out.sort()
        var u = 0
        for (i in 0 until n) if (i == 0 || out[i] != out[i - 1]) out[u++] = out[i]
        return out.copyOf(u)
    }

    /** FNV-1a over bytes [from, to) of [b]; [to] -1 means the end. */
    private fun hash(b: ByteArray, from: Int, to: Int): Long {
        var h = -3750763034362895579L
        for (i in from until (if (to < 0) b.size else to)) h = (h xor (b[i].toLong() and 0xFF)) * 1099511628211L
        return h
    }

    /** The lemmas of [word], case ignored, in the order the language prefers. Empty when the table doesn't know it. */
    suspend fun lemmas(word: String): List<String> {
        val listed = tableLemmas(word)
        if (listed.isNotEmpty() || guesses == null) return order(word, listed)
        for (g in guesses.invoke(word)) tableLemmas(g).let { if (it.isNotEmpty()) return it }
        return emptyList()
    }

    private suspend fun tableLemmas(word: String): List<String> {
        val t = loaded()
        val q = word.lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8)
        if (q.isEmpty()) return emptyList()
        var lo = 0
        var hi = t.starts.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compare(t, t.starts[mid], q)
            when {
                c < 0 -> lo = mid + 1
                c > 0 -> hi = mid - 1
                else -> {
                    val from = t.starts[mid] + q.size + 1
                    var end = from
                    while (t.data[end] != NL) end++
                    if (end == from) return listOf(String(q, Charsets.UTF_8)) // a word that has only itself
                    return String(t.data, from, end - from, Charsets.UTF_8).split('|')
                }
            }
        }
        return emptyList()
    }

    /** Compares the form on the line at [off] with [q] as unsigned bytes; the form ends at TAB. */
    private fun compare(t: Table, off: Int, q: ByteArray): Int {
        var i = 0
        while (true) {
            val a = if (t.data[off + i] == TAB) -1 else t.data[off + i].toInt() and 0xFF
            if (i == q.size) return if (a == -1) 0 else 1
            if (a == -1) return -1
            val b = q[i].toInt() and 0xFF
            if (a != b) return a - b
            i++
        }
    }

    private fun read(): Table {
        val data = GZIPInputStream(load()).use { it.readBytes() }
        var n = 0
        for (b in data) if (b == NL) n++
        val starts = IntArray(n)
        var k = 0
        var lineStart = 0
        for (i in data.indices) if (data[i] == NL) { starts[k++] = lineStart; lineStart = i + 1 }
        return Table(data, starts)
    }

    private companion object {
        const val NL = '\n'.code.toByte()
        const val TAB = '\t'.code.toByte()
        const val BAR = '|'.code.toByte()
    }
}

/**
 * [word] itself when it is capitalised and the table lists it as a lemma ("Haus", "Tag"), so that it is offered
 * before the verb it also looks like ("hausen"). Null otherwise; lowercase words are not touched.
 */
suspend fun Lemmatizer.capitalisedLemma(word: String): String? =
    if (ranked) null else word.takeIf { it.isNotEmpty() && it[0].isUpperCase() && isLemma(it) }

/** The lemma the mining sheet offers for [word]: a capitalised lemma stays as it is, else the first lemma. */
suspend fun Lemmatizer.plainLemma(word: String): String? = capitalisedLemma(word) ?: lemmas(word).firstOrNull()
