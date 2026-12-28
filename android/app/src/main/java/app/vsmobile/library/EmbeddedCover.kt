package app.vsmobile.library

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Reads the picture embedded in an mp3 (ID3 APIC); null when there is none. */
fun interface CoverReader {
    fun read(mp3Uri: Uri): ByteArray?
}

private class RetrieverCoverReader(private val context: Context) : CoverReader {
    override fun read(mp3Uri: Uri): ByteArray? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, mp3Uri)
            r.embeddedPicture
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }
}

/** Keys with no embedded picture, so a book without one is probed once per process. */
private val misses = ConcurrentHashMap.newKeySet<String>()

private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * The cover embedded in [mp3Uri], cached as `cacheDir/covers/<sha1(key)>.img`; null if there is none.
 * [key] identifies the book (not the file), so changing the first chapter does not refetch.
 */
suspend fun embeddedCover(
    context: Context,
    mp3Uri: Uri,
    cacheDir: File,
    key: String,
    reader: CoverReader = RetrieverCoverReader(context.applicationContext),
): File? = withContext(Dispatchers.IO) {
    val file = File(File(cacheDir, "covers"), sha1(key) + ".img")
    if (file.isFile && file.length() > 0) return@withContext file
    if (key in misses) return@withContext null
    val bytes = reader.read(mp3Uri)
    if (bytes == null || bytes.isEmpty()) {
        misses += key
        return@withContext null
    }
    try {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        file
    } catch (e: java.io.IOException) {
        null
    }
}

/** [this] with [cover] as its cover, unless it already has one. */
fun Book.withCover(cover: File?): Book =
    if (coverUri != null || cover == null) this else copy(coverUri = Uri.fromFile(cover).toString())

/** The cover image the EPUB at [epubUri] names, cached like [embeddedCover]; null if it names none or can't be read. */
suspend fun epubCover(context: Context, epubUri: Uri, cacheDir: File, key: String): File? =
    embeddedCover(context, epubUri, cacheDir, key, reader = { uri ->
        try {
            app.vsmobile.epub.readEpubCover { context.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(uri.toString()) }
        } catch (e: Exception) {
            null
        }
    })

/** The EPUB's own title and author, for searching a cover online; null when the file can't be read. */
suspend fun epubInfo(context: Context, epubUri: Uri): app.vsmobile.epub.EpubInfo? = withContext(Dispatchers.IO) {
    try {
        app.vsmobile.epub.readEpubInfo { context.contentResolver.openInputStream(epubUri) ?: throw java.io.FileNotFoundException(epubUri.toString()) }
    } catch (e: Exception) {
        null
    }
}
