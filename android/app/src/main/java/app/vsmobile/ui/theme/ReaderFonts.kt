package app.vsmobile.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Transcript fonts. The named ones are commercial, so the app can't ship them: the user adds their own font file
 * once. Until then the closest system family ([fallback]) stands in.
 */
enum class ReaderFont(val label: String, val style: String, val fallback: FontFamily) {
    DEFAULT("App default", "Literata", ReadingFamily),
    AUDELA("Audela", "Serif", FontFamily.Serif),
    ALKES("Alkes", "Humanist Serif", FontFamily.Serif),
    GLOBER("Glober", "Sans-Serif", FontFamily.SansSerif),
    SQUAD("Squad", "Humanist Sans-Serif", FontFamily.SansSerif),
    NEXA("Nexa Pro Text", "Geometric Sans-Serif", FontFamily.SansSerif),
    ;

    companion object {
        fun of(name: String?): ReaderFont = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

const val NOT_A_FONT_MESSAGE = "Not a font file (.ttf or .otf)"
private const val MAX_FONT_BYTES = 20L * 1024 * 1024

/** The user's own font files, one per [ReaderFont], in [dir]. */
class FontStore(private val dir: File) {
    private val _version = MutableStateFlow(0)
    /** Bumped on every import or delete, so screens re-read which fonts are present. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun file(font: ReaderFont): File = File(dir, "${font.name.lowercase()}.font")

    fun has(font: ReaderFont): Boolean = font != ReaderFont.DEFAULT && file(font).length() > 0

    /** The family to draw with: the user's file when present and readable, else the stand-in. */
    fun family(font: ReaderFont): FontFamily =
        if (has(font)) try { FontFamily(Font(file(font))) } catch (e: Exception) { font.fallback } else font.fallback

    suspend fun import(font: ReaderFont, open: () -> InputStream): Result<Unit> = withContext(Dispatchers.IO) {
        if (font == ReaderFont.DEFAULT) return@withContext Result.failure(IllegalArgumentException("Nothing to add"))
        val tmp = File(dir, "import.tmp")
        try {
            dir.mkdirs()
            open().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_FONT_BYTES) throw IOException("The file is too large for a font")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (!isFont(tmp.inputStream().use { it.readNBytesUpTo(4) })) throw IOException(NOT_A_FONT_MESSAGE)
            if (!tmp.renameTo(file(font))) { file(font).delete(); if (!tmp.renameTo(file(font))) throw IOException("Couldn't save the font") }
            _version.value++
            Result.success(Unit)
        } catch (e: Exception) {
            tmp.delete()
            Result.failure(e)
        }
    }

    fun delete(font: ReaderFont) {
        file(font).delete()
        _version.value++
    }

    companion object {
        /** TrueType, OpenType (CFF), Apple "true" and collections. */
        internal fun isFont(head: ByteArray): Boolean {
            if (head.size < 4) return false
            val tag = String(head, 0, 4, Charsets.ISO_8859_1)
            return tag == "OTTO" || tag == "true" || tag == "ttcf" ||
                (head[0] == 0.toByte() && head[1] == 1.toByte() && head[2] == 0.toByte() && head[3] == 0.toByte())
        }

        private fun InputStream.readNBytesUpTo(n: Int): ByteArray {
            val b = ByteArray(n)
            var got = 0
            while (got < n) { val r = read(b, got, n - got); if (r < 0) break; got += r }
            return b.copyOf(got)
        }
    }
}
