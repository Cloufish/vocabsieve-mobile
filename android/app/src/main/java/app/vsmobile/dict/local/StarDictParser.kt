package app.vsmobile.dict.local

import app.vsmobile.dict.sanitizeDefinitionHtml
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * StarDict (.ifo + .idx[.gz] + .dict[.dz], optional .syn). The index is read into memory as (word, offset, size);
 * the data file is then streamed once in offset order and never seeked backwards.
 */
class StarDictParser : DictionaryParser {
    override val format = "stardict"

    private class Rec(val word: String, val offset: Long, val size: Long, val order: Int)

    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        fun find(vararg suffixes: String): Pair<String, () -> InputStream>? =
            suffixes.firstNotNullOfOrNull { s -> files.entries.firstOrNull { it.key.endsWith(s, ignoreCase = true) }?.let { it.key to it.value } }

        val ifo = find(".ifo")
        val idx = find(".idx", ".idx.gz")
        val dict = find(".dict", ".dict.dz")
        if (ifo == null || idx == null || dict == null) throw ImportException("StarDict needs .ifo, .idx and .dict(.dz) files")
        val syn = find(".syn", ".syn.dz", ".syn.gz")

        val props = readIfo(ifo.second)
        val offsetBits = if (props["idxoffsetbits"] == "64") 64 else 32
        val sametype = props["sametypesequence"]?.trim()?.takeIf { it.isNotEmpty() }

        val recs = readIdx(idx.second, idx.first.endsWith(".gz", ignoreCase = true), offsetBits)
        val synonyms = syn?.let { readSyn(it.second, it.first.endsWith(".dz", ignoreCase = true) || it.first.endsWith(".gz", ignoreCase = true), recs.size) } ?: emptyMap()

        val byOffset = recs.sortedBy { it.offset } // stable, so equal offsets keep idx order
        var pos = 0L
        var cacheOffset = -1L
        var cacheSize = -1L
        var cacheHtml: String? = null
        val raw = dict.second()
        raw.use {
            val s: InputStream = BufferedInputStream(if (dict.first.endsWith(".dz", ignoreCase = true)) GZIPInputStream(raw, 1 shl 16) else raw, 1 shl 16)
            for (rec in byOffset) {
                val html: String?
                if (rec.offset == cacheOffset && rec.size == cacheSize) {
                    html = cacheHtml
                } else if (rec.offset < pos || rec.size > MAX_ENTRY_BYTES) {
                    continue // overlapping data that was not the previous record, or implausibly large
                } else {
                    skipFully(s, rec.offset - pos)
                    val buf = ByteArray(rec.size.toInt())
                    readFully(s, buf)
                    pos = rec.offset + rec.size
                    html = render(buf, sametype)?.let(::sanitizeDefinitionHtml)
                    cacheOffset = rec.offset; cacheSize = rec.size; cacheHtml = html
                }
                if (html == null) continue
                emit(DictEntry(rec.word, html))
                synonyms[rec.order]?.forEach { emit(DictEntry(it, html)) }
            }
        }
        return ParsedInfo(props["bookname"]?.trim()?.takeIf { it.isNotEmpty() } ?: fileBaseName(ifo.first))
    }

    private fun readIfo(open: () -> InputStream): Map<String, String> {
        val lines = open().use { it.bufferedReader(Charsets.UTF_8).readLines() }
        if (lines.firstOrNull()?.trimStart('\uFEFF')?.startsWith("StarDict's dict ifo file") != true) {
            throw ImportException("Not a StarDict .ifo file")
        }
        return lines.drop(1).mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
    }

    private fun readIdx(open: () -> InputStream, gz: Boolean, bits: Int): List<Rec> {
        val out = ArrayList<Rec>()
        open().use { raw ->
            val din = DataInputStream(BufferedInputStream(if (gz) GZIPInputStream(raw, 1 shl 16) else raw, 1 shl 16))
            while (true) {
                val word = readCString(din) ?: break
                try {
                    val off = if (bits == 64) din.readLong() else din.readInt().toLong() and 0xFFFFFFFFL
                    val size = din.readInt().toLong() and 0xFFFFFFFFL
                    out += Rec(word, off, size, out.size)
                } catch (_: EOFException) {
                    throw ImportException("StarDict .idx is truncated")
                }
            }
        }
        return out
    }

    private fun readSyn(open: () -> InputStream, gz: Boolean, count: Int): Map<Int, List<String>> {
        val map = HashMap<Int, MutableList<String>>()
        open().use { raw ->
            val din = DataInputStream(BufferedInputStream(if (gz) GZIPInputStream(raw, 1 shl 16) else raw, 1 shl 16))
            while (true) {
                val word = readCString(din) ?: break
                val target = try { din.readInt() } catch (_: EOFException) { break }
                if (target in 0 until count) map.getOrPut(target) { mutableListOf() }.add(word)
            }
        }
        return map
    }

    /** Null at a clean end of stream. */
    private fun readCString(din: DataInputStream): String? {
        val bo = ByteArrayOutputStream(32)
        while (true) {
            val b = din.read()
            if (b < 0) { if (bo.size() == 0) return null; throw ImportException("StarDict file is truncated") }
            if (b == 0) return String(bo.toByteArray(), Charsets.UTF_8)
            bo.write(b)
        }
    }

    private fun skipFully(s: InputStream, n: Long) {
        var left = n
        val scratch = ByteArray(8192)
        while (left > 0) {
            val k = s.skip(left)
            if (k > 0) { left -= k; continue }
            val r = s.read(scratch, 0, minOf(left, scratch.size.toLong()).toInt())
            if (r < 0) throw ImportException("StarDict .dict is shorter than the index claims")
            left -= r
        }
    }

    private fun readFully(s: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val r = s.read(buf, off, buf.size - off)
            if (r < 0) throw ImportException("StarDict .dict is shorter than the index claims")
            off += r
        }
    }

    /** Renders the fields of one record; null if nothing displayable. */
    private fun render(data: ByteArray, sametype: String?): String? {
        val parts = ArrayList<String>()
        var p = 0
        fun cstr(): String {
            var e = p
            while (e < data.size && data[e].toInt() != 0) e++
            return String(data, p, e - p, Charsets.UTF_8).also { p = minOf(e + 1, data.size) }
        }
        fun add(type: Char, text: String) { renderField(type, text)?.let(parts::add) }
        if (sametype != null) {
            for ((i, t) in sametype.withIndex()) {
                if (p > data.size) break
                val last = i == sametype.lastIndex
                val text: String? = when {
                    last -> String(data, p, data.size - p, Charsets.UTF_8).also { p = data.size }
                    t.isLowerCase() -> cstr()
                    else -> { val b = sized(data, p) ?: break; p += 4 + b.size; null }
                }
                if (text != null) add(t, text)
            }
        } else {
            while (p < data.size) {
                val t = data[p++].toInt().toChar()
                if (t.isLowerCase()) add(t, cstr())
                else {
                    val b = sized(data, p) ?: break
                    p += 4 + b.size
                }
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("<br>")
    }

    private fun sized(data: ByteArray, p: Int): ByteArray? {
        if (p + 4 > data.size) return null
        val n = ((data[p].toInt() and 0xFF) shl 24) or ((data[p + 1].toInt() and 0xFF) shl 16) or
            ((data[p + 2].toInt() and 0xFF) shl 8) or (data[p + 3].toInt() and 0xFF)
        if (n < 0 || p + 4 + n > data.size) return null
        return data.copyOfRange(p + 4, p + 4 + n)
    }

    private fun renderField(type: Char, text: String): String? = when (type) {
        'm', 'l', 't', 'y' -> textToHtml(text)
        'h', 'g' -> text
        'x' -> xdxf(text)
        else -> null
    }?.takeIf { it.isNotBlank() }

    private fun xdxf(s: String): String = XDXF_TAG.replace(s) { m ->
        val closing = m.groupValues[1].isNotEmpty()
        when (m.groupValues[2].lowercase()) {
            "k" -> if (closing) "</b>" else "<b>"
            "ex", "abr" -> if (closing) "</i>" else "<i>"
            else -> ""
        }
    }

    private companion object {
        const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
        val XDXF_TAG = Regex("<\\s*(/?)\\s*([A-Za-z0-9]+)[^>]*>")
    }
}
