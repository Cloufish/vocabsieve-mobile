package app.vsmobile.lang

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.zip.GZIPOutputStream

/** A response body; [length] is the Content-Length when known (used to pre-size the build buffer), else -1. */
class PackBody(val stream: InputStream, val length: Long = -1)

/** Opens [url] for reading; throws [IOException] on anything but a 2xx answer. */
fun interface PackHttp {
    fun open(url: String): PackBody
}

class UrlPackHttp : PackHttp {
    override fun open(url: String): PackBody {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "VocabSieveMobile/0.5")
        val status = c.responseCode
        if (status !in 200..299) {
            c.disconnect()
            throw IOException("HTTP $status")
        }
        return PackBody(c.inputStream, c.contentLengthLong)
    }
}

sealed class PackState {
    object NotInstalled : PackState()
    data class Downloading(val bytes: Long) : PackState()
    object Installed : PackState()
    data class Failed(val message: String) : PackState()
}

/**
 * Downloadable lemma packs. A pack is built on the device from michmech's `lemma TAB form` list into the same
 * gz format as assets/lemmas-de.bin (see tools/BuildLemmas.java) at filesDir/lang/lemmas-<code>.bin.
 *
 * Build strategy (memory): lines are read one at a time, normalised exactly like BuildLemmas (Java trim semantics:
 * chars <= ' '), and appended as records (two int lengths + form bytes + lemma bytes) to one byte buffer, with an
 * IntArray of record offsets. The buffer is pre-sized from Content-Length (x1.3) when that is known and the result is at most 64 MB (and then not trimmed:
 * no extra copy), else grown 1.5x and trimmed when much is unused. The offsets are sorted with a stable merge sort comparing
 * form bytes unsigned, so
 * equal forms keep source order. Then each run of equal forms is written with its de-duplicated lemmas.
 * Peak for a 30 MB list (~1.5M lines): pre-sized records ~39 MB + offsets ~6-9 MB + sort scratch ~6-9 MB, about 55 MB.
 * A grown buffer peaks higher while old and new coexist (up to 2.5x the records), plus a trim copy: ~75 MB at 30 MB.
 *
 * Operations on one code are serialised by a per-code mutex: a second download while one runs fails at once;
 * delete waits for a running download. Each attempt writes its own tmp file and installs it with an atomic move,
 * so a failed attempt never damages an installed pack. A failed re-download of an installed pack keeps it Installed.
 * An empty result (e.g. an HTML error page served with 200) is a failure.
 */
class LanguagePacks(
    private val filesDir: File,
    private val http: PackHttp = UrlPackHttp(),
    /** Called after a pack was installed or deleted, e.g. to invalidate the lemmatizer cache. */
    private val onChanged: (String) -> Unit = {},
) {
    private val dir get() = File(filesDir, "lang")
    private val locks = PACK_CODES.associateWith { Mutex() }
    private val _state = MutableStateFlow(
        PACK_CODES.associateWith { if (installed(it)) PackState.Installed else PackState.NotInstalled },
    )
    val state: StateFlow<Map<String, PackState>> = _state.asStateFlow()

    fun file(code: String): File = File(dir, "lemmas-$code.bin")

    fun installed(code: String): Boolean = file(code).isFile

    private fun tmpFiles(code: String): List<File> =
        dir.listFiles { _, n -> n.startsWith("lemmas-$code.bin.") && n.endsWith(".tmp") }?.toList() ?: emptyList()

    private fun settle(code: String) =
        _state.update { it + (code to if (installed(code)) PackState.Installed else PackState.NotInstalled) }

    suspend fun download(code: String, progress: (Long) -> Unit): Result<Unit> {
        val lock = locks[code]
        if (languageInfo(code).lemmaSource !is LemmaSource.Downloadable || lock == null) {
            return Result.failure(IllegalArgumentException("No language pack for $code"))
        }
        if (!lock.tryLock()) return Result.failure(IllegalStateException("Already downloading $code"))
        try {
            _state.update { it + (code to PackState.Downloading(0)) }
            val out = file(code)
            val tmp = File(dir, "lemmas-$code.bin.${System.nanoTime()}.tmp")
            try {
                withContext(Dispatchers.IO) {
                    dir.mkdirs()
                    tmpFiles(code).forEach { it.delete() } // leftovers of a killed process
                    val url = "https://raw.githubusercontent.com/michmech/lemmatization-lists/master/lemmatization-$code.txt"
                    var total = 0L
                    var lastReported = 0L
                    val body = http.open(url)
                    val counting = object : FilterInputStream(body.stream) {
                        private fun add(n: Int) {
                            if (n <= 0) return
                            total += n
                            if (total - lastReported >= 64 * 1024) {
                                lastReported = total
                                _state.update { it + (code to PackState.Downloading(total)) }
                                progress(total)
                            }
                        }
                        override fun read(): Int = super.read().also { if (it >= 0) add(1) }
                        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { add(it) }
                    }
                    val forms = counting.use { build(it, tmp, body.length) }
                    progress(total)
                    if (forms == 0) throw IOException("The language list is empty")
                    try {
                        Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    } catch (e: AtomicMoveNotSupportedException) {
                        Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                }
            } catch (e: Throwable) {
                tmp.delete()
                if (e is CancellationException) { settle(code); throw e }
                _state.update {
                    it + (code to if (installed(code)) PackState.Installed else PackState.Failed(e.message ?: e.javaClass.simpleName))
                }
                return Result.failure(e)
            }
            onChanged(code)
            _state.update { it + (code to PackState.Installed) }
            return Result.success(Unit)
        } finally {
            lock.unlock()
        }
    }

    /** Waits for a running download of [code] to finish, then removes the pack. */
    suspend fun delete(code: String) {
        val lock = locks[code] ?: return
        lock.withLock {
            withContext(Dispatchers.IO) {
                file(code).delete()
                tmpFiles(code).forEach { it.delete() }
            }
            onChanged(code)
            _state.update { it + (code to PackState.NotInstalled) }
        }
    }

    /** Parses [input], writes the gz pack to [dest], returns the number of forms written. */
    private suspend fun build(input: InputStream, dest: File, contentLength: Long): Int {
        val presize = if (contentLength > 0) contentLength + contentLength / 3 else 0L
        val presized = presize in 1..PRESIZE_CAP
        val buf = Records(if (presized) presize.toInt() else 1 shl 20, trim = !presized)
        input.bufferedReader(Charsets.UTF_8).let { r ->
            var first = true
            while (true) {
                currentCoroutineContext().ensureActive()
                var line = r.readLine() ?: break
                if (first) { first = false; if (line.startsWith("\uFEFF")) line = line.substring(1) }
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val lemma = line.substring(0, tab).trim { it <= ' ' }
                val form = line.substring(tab + 1).trim { it <= ' ' }.lowercase(Locale.ROOT)
                if (lemma.isEmpty() || form.isEmpty() || form == lemma) continue
                buf.add(form.toByteArray(Charsets.UTF_8), lemma.toByteArray(Charsets.UTF_8))
            }
        }
        val order = buf.sortedOffsets()
        var forms = 0
        val gz = object : GZIPOutputStream(BufferedOutputStream(FileOutputStream(dest), 1 shl 16)) { init { def.setLevel(9) } }
        gz.use { w ->
            var i = 0
            while (i < order.size) {
                if (i and 0xFFF == 0) currentCoroutineContext().ensureActive()
                var j = i + 1
                while (j < order.size && buf.sameForm(order[i], order[j])) j++
                w.write(buf.data, buf.formStart(order[i]), buf.formLen(order[i]))
                w.write('\t'.code)
                var written = 0
                for (k in i until j) {
                    var dup = false
                    for (p in i until k) if (buf.sameLemma(order[p], order[k])) { dup = true; break }
                    if (dup) continue
                    if (written++ > 0) w.write('|'.code)
                    w.write(buf.data, buf.lemmaStart(order[k]), buf.lemmaLen(order[k]))
                }
                w.write('\n'.code)
                forms++
                i = j
            }
        }
        return forms
    }

    /** Records [formLen:int][lemmaLen:int][form][lemma] in one byte array; offsets index the records. */
    private class Records(capacity: Int, private val trim: Boolean) {
        var data = ByteArray(capacity)
        private var size = 0
        private var offsets = IntArray(1 shl 14)
        private var count = 0

        fun add(form: ByteArray, lemma: ByteArray) {
            val need = 8 + form.size + lemma.size
            if (size + need < 0) throw IOException("The language list is too large")
            if (size + need > data.size) data = data.copyOf(maxOf(size + need, minOf(data.size.toLong() * 3 / 2, Int.MAX_VALUE - 16L).toInt()))
            if (count == offsets.size) offsets = offsets.copyOf(count + count / 2 + 16)
            offsets[count++] = size
            putInt(size, form.size); putInt(size + 4, lemma.size)
            System.arraycopy(form, 0, data, size + 8, form.size)
            System.arraycopy(lemma, 0, data, size + 8 + form.size, lemma.size)
            size += need
        }

        private fun putInt(at: Int, v: Int) {
            data[at] = (v ushr 24).toByte(); data[at + 1] = (v ushr 16).toByte()
            data[at + 2] = (v ushr 8).toByte(); data[at + 3] = v.toByte()
        }
        private fun getInt(at: Int) =
            (data[at].toInt() and 0xFF shl 24) or (data[at + 1].toInt() and 0xFF shl 16) or
                (data[at + 2].toInt() and 0xFF shl 8) or (data[at + 3].toInt() and 0xFF)

        fun formLen(r: Int) = getInt(r)
        fun lemmaLen(r: Int) = getInt(r + 4)
        fun formStart(r: Int) = r + 8
        fun lemmaStart(r: Int) = r + 8 + getInt(r)

        private fun compareForms(a: Int, b: Int): Int {
            val la = formLen(a); val lb = formLen(b)
            val sa = formStart(a); val sb = formStart(b)
            val n = minOf(la, lb)
            for (i in 0 until n) {
                val d = (data[sa + i].toInt() and 0xFF) - (data[sb + i].toInt() and 0xFF)
                if (d != 0) return d
            }
            return la - lb
        }
        fun sameForm(a: Int, b: Int) = compareForms(a, b) == 0
        fun sameLemma(a: Int, b: Int): Boolean {
            val l = lemmaLen(a)
            if (l != lemmaLen(b)) return false
            val sa = lemmaStart(a); val sb = lemmaStart(b)
            for (i in 0 until l) if (data[sa + i] != data[sb + i]) return false
            return true
        }

        /** Record offsets in unsigned-byte form order; stable, so equal forms stay in source order. */
        fun sortedOffsets(): IntArray {
            if (trim && data.size - size > size / 8) data = data.copyOf(size)
            var src = offsets.copyOf(count)
            offsets = IntArray(0)
            var dst = IntArray(count)
            var width = 1
            while (width < count) {
                var lo = 0
                while (lo < count) {
                    val mid = minOf(lo + width, count); val hi = minOf(lo + 2 * width, count)
                    var i = lo; var j = mid; var k = lo
                    while (i < mid && j < hi) dst[k++] = if (compareForms(src[j], src[i]) < 0) src[j++] else src[i++]
                    while (i < mid) dst[k++] = src[i++]
                    while (j < hi) dst[k++] = src[j++]
                    lo = hi
                }
                val t = src; src = dst; dst = t
                width *= 2
            }
            return src
        }
    }

    private companion object {
        val PACK_CODES = listOf("fr", "es", "it", "ru")
        /** Above this a Content-Length is not trusted for pre-sizing (64 MB); the buffer then grows normally. */
        const val PRESIZE_CAP = 64L * 1024 * 1024
    }
}
