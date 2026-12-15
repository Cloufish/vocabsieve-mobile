package app.vsmobile.dict.download

import app.vsmobile.freq.HttpStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.tukaani.xz.XZInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext

private const val MAX_DOWNLOAD_BYTES = 400L * 1024 * 1024
private const val MAX_EXTRACTED_BYTES = 1024L * 1024 * 1024
private const val TIMEOUT_MS = 30_000

/**
 * Downloads a [DownloadableDict] into its own folder under [root] and returns the files to import: the file itself, or what a `.tar.xz` holds (folders flattened, licence files kept out).
 */
class DictionaryDownloader(private val http: HttpStream, private val root: File, private val now: () -> Long = System::currentTimeMillis) {
    suspend fun fetch(d: DownloadableDict, progress: (done: Long, total: Long?) -> Unit = { _, _ -> }): Result<List<File>> =
        withContext(Dispatchers.IO) {
            var dir: File? = null
            try {
                prune()
                dir = File(root, now().toString()).apply { mkdirs() }
                val name = safeName(d.fileName)
                val target = File(dir, name)
                val r = http.open(d.url, TIMEOUT_MS)
                r.use {
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    target.outputStream().use { out -> copy(r.body, out, MAX_DOWNLOAD_BYTES) { progress(it, d.sizeBytes) } }
                }
                if (d.sizeBytes != null && target.length() != d.sizeBytes) throw IOException("Download incomplete")
                val files = if (name.endsWith(".tar.xz")) {
                    val out = File(dir, "extracted").apply { mkdirs() }
                    val got = XZInputStream(target.inputStream().buffered()).use { untar(it, out) }
                    target.delete()
                    got
                } else listOf(target)
                if (files.isEmpty()) throw IOException("The download holds no dictionary files")
                Result.success(files)
            } catch (e: Exception) {
                dir?.deleteRecursively()
                if (e is kotlinx.coroutines.CancellationException) throw e
                Result.failure(e)
            }
        }

    // An import reads its files after the dialog closes, so older downloads are kept for a day before they go.
    private fun prune() {
        root.listFiles()?.filter { now() - it.lastModified() > 24 * 3600_000L }?.forEach { it.deleteRecursively() }
    }

    private suspend fun copy(input: InputStream, out: java.io.OutputStream, limit: Long, onBytes: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            coroutineContext.ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw IOException("The download is larger than ${limit / (1024 * 1024)} MB")
            out.write(buf, 0, n)
            onBytes(total)
        }
    }

    companion object {
        internal fun safeName(name: String): String =
            name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.').ifEmpty { "download" }

        /** A minimal ustar reader: regular files only, written flat into [out]. */
        internal fun untar(input: InputStream, out: File): List<File> {
            val header = ByteArray(512)
            val files = mutableListOf<File>()
            var extracted = 0L
            while (true) {
                if (!readFully(input, header)) break
                if (header.all { it == 0.toByte() }) break
                val name = field(header, 0, 100)
                val prefix = if (String(header, 257, 5, Charsets.US_ASCII) == "ustar") field(header, 345, 155) else ""
                val size = field(header, 124, 12).trim().ifEmpty { "0" }.toLong(8)
                val type = header[156].toInt().toChar()
                val padded = (size + 511) / 512 * 512
                val base = safeName((if (prefix.isEmpty()) name else "$prefix/$name").substringAfterLast('/'))
                val wanted = (type == '0' || type == '\u0000') && size > 0 && !base.equals("COPYING", true) &&
                    !base.startsWith("LICENSE", true) && !base.startsWith("README", true)
                if (wanted) {
                    extracted += size
                    if (extracted > MAX_EXTRACTED_BYTES) throw IOException("The archive is too large")
                    val f = File(out, base)
                    f.outputStream().use { o -> copyExactly(input, o, size) }
                    skip(input, padded - size)
                    files += f
                } else skip(input, padded)
            }
            return files
        }

        private fun field(h: ByteArray, off: Int, len: Int): String {
            var end = off
            while (end < off + len && h[end] != 0.toByte()) end++
            return String(h, off, end - off, Charsets.UTF_8)
        }

        private fun readFully(input: InputStream, buf: ByteArray): Boolean {
            var got = 0
            while (got < buf.size) {
                val n = input.read(buf, got, buf.size - got)
                if (n < 0) { if (got == 0) return false else throw IOException("Truncated archive") }
                got += n
            }
            return true
        }

        private fun copyExactly(input: InputStream, out: java.io.OutputStream, size: Long) {
            val buf = ByteArray(64 * 1024)
            var left = size
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw IOException("Truncated archive")
                out.write(buf, 0, n)
                left -= n
            }
        }

        private fun skip(input: InputStream, count: Long) {
            val buf = ByteArray(8192)
            var left = count
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw IOException("Truncated archive")
                left -= n
            }
        }
    }
}
