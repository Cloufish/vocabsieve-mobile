package app.vsmobile.library

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Duration of one mp3 in ms; null when it can't be read. */
fun interface DurationReader {
    fun durationMs(mp3Uri: Uri): Long?
}

private class RetrieverDurationReader(private val context: Context) : DurationReader {
    override fun durationMs(mp3Uri: Uri): Long? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, mp3Uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }
}

private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * Duration of each chapter of [book], in chapter order; null when any chapter can't be read.
 * Cached per book in `cacheDir/durations/<sha1(book.id)>.txt` as `mp3Uri<TAB>ms` lines, so only new chapters are probed.
 */
suspend fun chapterDurations(
    context: Context,
    book: Book,
    cacheDir: File,
    reader: DurationReader = RetrieverDurationReader(context.applicationContext),
): List<Long>? = withContext(Dispatchers.IO) {
    if (book.chapters.isEmpty()) return@withContext null
    val file = File(File(cacheDir, "durations"), sha1(book.id) + ".txt")
    val cached: Map<String, Long> = try {
        if (file.isFile) file.readLines().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) null else line.substring(0, tab) to (line.substring(tab + 1).toLongOrNull() ?: return@mapNotNull null)
        }.toMap() else emptyMap()
    } catch (e: java.io.IOException) {
        emptyMap()
    }
    var changed = false
    val out = book.chapters.map { ch ->
        cached[ch.mp3Uri] ?: (reader.durationMs(Uri.parse(ch.mp3Uri))?.takeIf { it > 0 } ?: return@withContext null).also { changed = true }
    }
    if (changed) try {
        file.parentFile?.mkdirs()
        file.writeText(book.chapters.zip(out).joinToString("\n") { (c, d) -> "${c.mp3Uri}\t$d" })
    } catch (e: java.io.IOException) { /* cache is best-effort */ }
    out
}

/** How far into a book the listener is. [listenedMs]/[totalMs] are null when chapter lengths aren't known yet. */
data class BookProgress(val fraction: Float, val listenedMs: Long?, val totalMs: Long?)

/**
 * Progress from the saved chapter/position. The chapter is found by name first (indices shift when files are added).
 * Without [durations], chapters count as equal parts and the times are unknown.
 */
fun bookProgress(
    chapterIndex: Int,
    chapterName: String,
    positionMs: Long,
    finished: Boolean,
    chapters: List<Chapter>,
    durations: List<Long>?,
): BookProgress? {
    if (chapters.isEmpty()) return null
    val known = durations != null && durations.size == chapters.size && durations.sum() > 0
    val total = if (known) durations!!.sum() else null
    if (finished) return BookProgress(1f, total, total)
    val idx = chapters.indexOfFirst { it.name == chapterName }.takeIf { it >= 0 } ?: chapterIndex.coerceIn(0, chapters.lastIndex)
    if (!known) return BookProgress((idx.toFloat() / chapters.size).coerceIn(0f, 1f), null, null)
    val done = durations!!.take(idx).sum() + positionMs.coerceIn(0, durations[idx])
    return BookProgress((done.toFloat() / total!!).coerceIn(0f, 1f), done, total)
}

/** "12h 35m", "2h 05m", "56m", "0m". */
fun durationLabel(ms: Long): String {
    val min = (ms / 60_000).coerceAtLeast(0)
    return if (min < 60) "${min}m" else "${min / 60}h %02dm".format(min % 60)
}

/**
 * An e-book's progress. It has no speed, so the reader keeps the share of the book read (0..1) in [BookState.speed];
 * a book only marked finished from the library has 1 there.
 */
fun ebookProgress(state: app.vsmobile.data.BookState): BookProgress =
    BookProgress(if (state.finished) 1f else state.speed.coerceIn(0f, 1f), null, null)
