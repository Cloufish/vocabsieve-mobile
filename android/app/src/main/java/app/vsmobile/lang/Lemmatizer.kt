package app.vsmobile.lang

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * German lemma lookup over assets/lemmas-de.bin (format documented in tools/BuildLemmas.java:
 * gzip of sorted "form TAB lemma|lemma" lines). To stay small on the heap (~8 MB instead of tens
 * of MB for a HashMap of Strings) the decompressed bytes are kept as one array with an IntArray of
 * line offsets, and looked up by binary search.
 */
class Lemmatizer(private val load: () -> InputStream) {
    private class Table(val data: ByteArray, val starts: IntArray)

    private val mutex = Mutex()
    @Volatile private var table: Table? = null

    fun isLoaded(): Boolean = table != null

    suspend fun lemmas(word: String): List<String> {
        val t = table ?: mutex.withLock {
            table ?: withContext(Dispatchers.IO) { read() }.also { table = it }
        }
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
    }
}
