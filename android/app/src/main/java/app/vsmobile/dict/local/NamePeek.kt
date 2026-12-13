package app.vsmobile.dict.local

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Cheap look at a dictionary's own name (the same one the parser would report) before the import dialog is
 * shown. Reads at most [LIMIT] bytes/chars of the header; any failure falls back to the base name.
 */
object NamePeek {
    private const val LIMIT = 64 * 1024
    private const val MAX_ZIP_BYTES = 8L * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 16

    /** Blocking: call off the main thread. [open] returns a fresh stream for a picked file name. */
    fun peek(plan: ImportPlan, open: (String) -> InputStream): String {
        fun file(vararg suffixes: String) = plan.files.firstOrNull { f -> suffixes.any { f.endsWith(it, ignoreCase = true) } }
        val found = try {
            when (plan.format) {
                "stardict" -> file(".ifo")?.let { f -> open(f).use(::ifoBookname) }
                "dsl" -> file(".dsl", ".dsl.dz")?.let { f -> open(f).use { dslName(it, f.endsWith(".dz", ignoreCase = true)) } }
                "yomitan" -> file(".zip")?.let { f -> open(f).use(::yomitanTitle) }
                "mdx" -> file(".mdx")?.let { f -> open(f).use { MdxParser().peekTitle(it) } }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
        return found?.trim()?.takeIf { it.isNotEmpty() } ?: plan.suggestedName
    }

    private fun readChars(reader: InputStreamReader): String {
        val buf = CharArray(LIMIT)
        var n = 0
        while (n < LIMIT) { val r = reader.read(buf, n, LIMIT - n); if (r < 0) break; n += r }
        return String(buf, 0, n)
    }

    private fun ifoBookname(s: InputStream): String? =
        readChars(InputStreamReader(s, Charsets.UTF_8)).lineSequence()
            .firstOrNull { it.trimStart('\uFEFF').startsWith("bookname=", ignoreCase = true) }
            ?.substringAfter('=')

    private fun dslName(raw: InputStream, gz: Boolean): String? {
        val bytes = BufferedInputStream(if (gz) GZIPInputStream(raw, 1 shl 16) else raw, 1 shl 16)
        val text = readChars(InputStreamReader(bytes, DslParser().detectCharset(bytes)))
        for (l in text.lineSequence()) {
            val line = l.removePrefix("\uFEFF")
            if (line.isBlank()) continue
            if (!line.startsWith("#")) break
            if (line.startsWith("#NAME", ignoreCase = true)) return line.substring(5).trim().removeSurrounding("\"").trim()
        }
        return null
    }

    /** Gives up (null, so the base name is used) after [MAX_ZIP_ENTRIES] entries or [MAX_ZIP_BYTES] of compressed input. */
    private fun yomitanTitle(raw: InputStream): String? {
        var read = 0L
        val limited = object : java.io.FilterInputStream(raw) {
            override fun read(): Int = super.read().also { if (it >= 0) count(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it) }
            fun count(n: Int) { read += n; if (read > MAX_ZIP_BYTES) throw java.io.IOException("too far") }
        }
        val z = ZipInputStream(limited)
        var entries = 0
        while (entries++ < MAX_ZIP_ENTRIES) {
            val e = z.nextEntry ?: return null
            if (!e.isDirectory && e.name.substringAfterLast('/').equals("index.json", ignoreCase = true)) {
                val obj = Json.parseToJsonElement(readChars(InputStreamReader(z, Charsets.UTF_8)).removePrefix("\uFEFF")) as? JsonObject
                return (obj?.get("title") as? JsonPrimitive)?.contentOrNull
            }
        }
        return null
    }
}
