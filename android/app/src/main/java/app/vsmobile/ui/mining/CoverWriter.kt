package app.vsmobile.ui.mining

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import java.io.File

private const val MAX_COVER_EDGE = 1600

/**
 * Decodes the image at [uri] (downsampled to [MAX_COVER_EDGE]) and writes it to `cover.<ext>` in [dir] as [format]
 * (`jpg`, `png` or `webp`; anything else is jpg). [quality] is ignored for png. Null when it can't be decoded or written.
 */
fun writeCover(resolver: ContentResolver, uri: String, format: String, quality: Int, dir: File): File? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // Decoding only the bounds always returns null: the answer is in [bounds].
    (resolver.openInputStream(Uri.parse(uri)) ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > MAX_COVER_EDGE || bounds.outHeight / sample > MAX_COVER_EDGE) sample *= 2
    val bitmap = resolver.openInputStream(Uri.parse(uri))?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val (ext, compress) = when (format) {
        "png" -> "png" to Bitmap.CompressFormat.PNG
        "webp" -> "webp" to webpFormat()
        else -> "jpg" to Bitmap.CompressFormat.JPEG
    }
    dir.mkdirs()
    for (other in listOf("jpg", "png", "webp")) if (other != ext) File(dir, "cover.$other").delete()
    val dst = File(dir, "cover.$ext")
    val ok = dst.outputStream().use { bitmap.compress(compress, quality.coerceIn(1, 100), it) }
    bitmap.recycle()
    return dst.takeIf { ok }
}

@Suppress("DEPRECATION")
private fun webpFormat() =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
