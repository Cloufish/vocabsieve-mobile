package app.vsmobile.dict.local

import app.vsmobile.data.DictDao
import app.vsmobile.data.DictEntryEntity
import app.vsmobile.dict.sanitizeDefinitionHtml
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.Adler32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * MDict `.mdx` (engine versions 1.x and 2.x), following the public readmdict layout:
 *
 * header: u32 BE length, UTF-16LE XML, adler32 (u32 LE) of the XML bytes.
 * key section: numbers (u64 BE in v2, u32 BE in v1); v2 adds the key-block-info decompressed size and an adler32
 * (u32 BE) of the number block. The key block info is a compressed block in v2 (optionally `Encrypted & 2`) and raw in
 * v1; then the key blocks, each holding (record offset, NUL-terminated key) pairs.
 * record section: four numbers, (compressed, decompressed) size pairs, then the record blocks.
 * Every block: type u32 LE (0 stored, 1 LZO1X, 2 zlib), adler32 u32 BE of the decompressed data, payload.
 *
 * The file is read in one forward pass. Only the key list (key + offset) is held in memory; record blocks are
 * decompressed one at a time. `@@@LINK=` records are kept as (headword, target) pairs and resolved in [afterInsert].
 * A matching `.mdd` (media) is accepted but not imported.
 */
class MdxParser : DictionaryParser {
    override val format = "mdx"

    // Link records from the last parse: headword[i] -> target[i]. Consumed by afterInsert.
    private val linkHeads = ArrayList<String>()
    private val linkTargets = ArrayList<String>()

    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        linkHeads.clear(); linkTargets.clear()
        val mdx = files.entries.firstOrNull { it.key.endsWith(".mdx", ignoreCase = true) }
            ?: throw ImportException("MDict import needs a .mdx file")
        val notes = if (files.keys.any { it.endsWith(".mdd", ignoreCase = true) }) listOf(MDD_NOTE) else emptyList()
        val title = mdx.value().use { raw ->
            try {
                read(DataInputStream(BufferedInputStream(raw, 1 shl 16)), emit)
            } catch (_: EOFException) {
                throw ImportException("MDX file is truncated")
            }
        }
        return ParsedInfo(title ?: fileBaseName(mdx.key), notes)
    }


    /** Header Title of an `.mdx` without reading past the header (at most 64 KB of it); null when absent, blank or the placeholder. */
    internal fun peekTitle(raw: InputStream): String? {
        val din = DataInputStream(raw)
        val len = din.readInt()
        if (len <= 0) return null
        val bytes = ByteArray(minOf(len, 64 * 1024) and 1.inv()).also(din::readFully)
        for (m in ATTR.findAll(String(bytes, Charsets.UTF_16LE))) {
            if (m.groupValues[1] == "Title") return unescapeXml(m.groupValues[2]).trim().takeIf { it.isNotEmpty() && it != PLACEHOLDER_TITLE }
        }
        return null
    }

    /** Returns the header Title, or null when it is blank or MdxBuilder's placeholder. */
    private suspend fun read(input: DataInputStream, emit: suspend (DictEntry) -> Unit): String? {
        // ---- header
        val headerLen = input.readInt()
        if (headerLen <= 0 || headerLen > MAX_HEADER) throw ImportException("Not an MDX file")
        val headerBytes = ByteArray(headerLen).also(input::readFully)
        if (Integer.reverseBytes(input.readInt()).toLong() and 0xFFFFFFFFL != adler32(headerBytes, 0, headerBytes.size)) {
            throw ImportException("Not an MDX file")
        }
        val attrs = HashMap<String, String>()
        for (m in ATTR.findAll(String(headerBytes, Charsets.UTF_16LE))) attrs[m.groupValues[1]] = unescapeXml(m.groupValues[2])

        val version = attrs["GeneratedByEngineVersion"]?.trim()?.toDoubleOrNull() ?: throw ImportException("Not an MDX file")
        if (version >= 3.0) throw ImportException("Unsupported MDX version ${attrs["GeneratedByEngineVersion"]!!.trim()}")
        val encrypted = when (val e = attrs["Encrypted"]?.trim().orEmpty()) {
            "", "No" -> 0
            "Yes" -> 1
            else -> e.toIntOrNull() ?: throw ImportException("Unsupported MDX encryption: $e")
        }
        if (encrypted and 1 != 0) throw ImportException("Unsupported MDX: encrypted with a registration key")
        val encName = attrs["Encoding"]?.trim().orEmpty()
        val utf16 = encName.equals("UTF-16", ignoreCase = true) || encName.equals("UTF-16LE", ignoreCase = true)
        val charset = charsetFor(encName, utf16)
        val v2 = version >= 2.0
        val nums = Numbers(if (v2) 8 else 4)

        // ---- key section
        val keyHeader = ByteArray(if (v2) 5 * 8 else 4 * 4).also(input::readFully)
        if (v2 && input.readInt().toLong() and 0xFFFFFFFFL != adler32(keyHeader, 0, keyHeader.size)) corrupt("key header checksum mismatch")
        var p = 0
        val numKeyBlocks = nums.at(keyHeader, p).also { p += nums.width }
        p += nums.width // number of entries: the key blocks are authoritative
        val infoDecompSize = if (v2) nums.at(keyHeader, p).also { p += nums.width } else -1L
        val infoSize = nums.at(keyHeader, p).also { p += nums.width }
        val keyBlocksSize = nums.at(keyHeader, p)
        val infoRaw = ByteArray(blockSize(infoSize)).also(input::readFully)
        val info = if (v2) decodeBlock(if (encrypted and 2 != 0) decryptKeyInfo(infoRaw) else infoRaw, infoDecompSize) else infoRaw

        val keyBlocks = parseKeyBlockInfo(info, nums, v2, utf16)
        if (keyBlocks.size / 2L != numKeyBlocks) corrupt("key block count mismatch")
        var keyBytes = 0L
        for (i in 0 until keyBlocks.size step 2) keyBytes += keyBlocks[i]
        if (keyBytes != keyBlocksSize) corrupt("key block sizes mismatch")

        val keys = ArrayList<String>()
        val offsets = LongList()
        for (i in 0 until keyBlocks.size step 2) {
            val raw = ByteArray(blockSize(keyBlocks[i])).also(input::readFully)
            splitKeyBlock(decodeBlock(raw, keyBlocks[i + 1]), nums, utf16, charset, keys, offsets)
        }

        // ---- record section
        val recHeader = ByteArray(4 * nums.width).also(input::readFully)
        val numRecBlocks = nums.at(recHeader, 0)
        val recInfoSize = nums.at(recHeader, 2 * nums.width)
        if (numRecBlocks > MAX_RECORD_BLOCKS || recInfoSize != numRecBlocks * 2 * nums.width) corrupt("record block info size mismatch")
        val recInfo = ByteArray(recInfoSize.toInt()).also(input::readFully)
        val recSizes = LongArray(recInfo.size / nums.width) { nums.at(recInfo, it * nums.width) }

        val order = offsetOrder(offsets)
        var nextBlock = 0
        var base = 0L
        var block = ByteArray(0)
        var cachedOffset = -1L
        var cachedText: String? = null
        val n = order.size
        for (k in 0 until n) {
            val i = order[k]
            val start = offsets[i]
            if (start != cachedOffset) {
                var j = k + 1
                while (j < n && offsets[order[j]] == start) j++
                val end = if (j < n) offsets[order[j]] else Long.MAX_VALUE
                while (start >= base + block.size) {
                    if (nextBlock * 2 >= recSizes.size) corrupt("record data is shorter than the key index")
                    base += block.size
                    val raw = ByteArray(blockSize(recSizes[nextBlock * 2])).also(input::readFully)
                    block = decodeBlock(raw, recSizes[nextBlock * 2 + 1])
                    nextBlock++
                }
                val s = (start - base).toInt()
                val e = minOf(end - base, block.size.toLong()).toInt() // a record never spans blocks; clamp as readmdict does
                cachedOffset = start
                cachedText = String(block, s, e - s, charset).trim('\u0000')
            }
            val text = cachedText!!
            val headword = keys[i]
            if (text.startsWith(LINK)) {
                val target = text.substring(LINK.length).lineSequence().first().trim()
                if (target.isNotEmpty() && headword.isNotBlank()) { linkHeads += headword; linkTargets += target }
            } else {
                val html = sanitizeDefinitionHtml(IMG.replace(text, ""))
                if (html.isNotBlank()) emit(DictEntry(headword, html))
            }
        }
        return attrs["Title"]?.trim()?.takeIf { it.isNotEmpty() && it != PLACEHOLDER_TITLE }
    }

    /**
     * Resolves the link records of the last [parse] against the entries inserted by it: each link gets a copy of every
     * entry of its target under its own headword. A link to a link is followed, up to [MAX_HOPS] links in total;
     * unresolved links, and links whose resolved key is their own key (case variants), are dropped.
     */
    override suspend fun afterInsert(dictId: Long, dao: DictDao): Int {
        if (linkHeads.isEmpty()) return 0
        val maxId = dao.maxEntryId(dictId)
        if (maxId == null) { linkHeads.clear(); linkTargets.clear(); return 0 }
        val targetOf = HashMap<String, String>()
        for (i in linkHeads.indices) targetOf.putIfAbsent(key(linkHeads[i]), key(linkTargets[i]))
        val done = HashSet<String>()
        val batch = ArrayList<DictEntryEntity>()
        var added = 0
        suspend fun flush() {
            if (batch.isEmpty()) return
            dao.insertEntries(batch.toList())
            added += batch.size
            batch.clear()
        }
        for (i in linkHeads.indices) {
            val headKey = key(linkHeads[i])
            var target = key(linkTargets[i])
            var rows = emptyList<DictEntryEntity>()
            var hops = 0
            while (hops++ < MAX_HOPS) {
                // Only rows from the main pass (id <= maxId), so resolved links never shortcut the hop count.
                rows = dao.entriesUpTo(dictId, target, maxId)
                if (rows.isNotEmpty()) break
                target = targetOf[target] ?: break
            }
            if (rows.isEmpty() || target == headKey || !done.add(headKey + '\u0000' + target)) continue
            for (r in rows) batch += DictEntryEntity(dictId = dictId, key = headKey, headword = linkHeads[i].trim(), html = r.html)
            if (batch.size >= IMPORT_BATCH) flush()
        }
        flush()
        linkHeads.clear(); linkTargets.clear()
        return added
    }

    private class Numbers(val width: Int) {
        /** u64 BE (v2) or u32 BE (v1) at [p]; values that do not fit a non-negative Long are corrupt. */
        fun at(b: ByteArray, p: Int): Long {
            if (p + width > b.size) corrupt("truncated number")
            var v = 0L
            for (k in 0 until width) v = (v shl 8) or (b[p + k].toLong() and 0xFF)
            if (v < 0) corrupt("number out of range")
            return v
        }
    }

    /** Flattened (compressed size, decompressed size) per key block. */
    private fun parseKeyBlockInfo(info: ByteArray, nums: Numbers, v2: Boolean, utf16: Boolean): LongArray {
        val out = LongList()
        val unit = if (utf16) 2 else 1
        val term = if (v2) 1 else 0 // v2 head/tail texts carry a NUL of the encoding's width
        var p = 0
        fun skipText() {
            val size = if (v2) {
                if (p + 2 > info.size) corrupt("key block info is truncated")
                ((info[p].toInt() and 0xFF) shl 8) or (info[p + 1].toInt() and 0xFF)
            } else {
                if (p + 1 > info.size) corrupt("key block info is truncated")
                info[p].toInt() and 0xFF
            }
            p += if (v2) 2 else 1
            p += (size + term) * unit
        }
        while (p < info.size) {
            p += nums.width // entries in this block
            skipText() // first key
            skipText() // last key
            out.add(nums.at(info, p)); p += nums.width
            out.add(nums.at(info, p)); p += nums.width
        }
        return out.toArray()
    }

    private fun splitKeyBlock(b: ByteArray, nums: Numbers, utf16: Boolean, cs: Charset, keys: MutableList<String>, offsets: LongList) {
        val unit = if (utf16) 2 else 1
        var p = 0
        while (p < b.size) {
            val offset = nums.at(b, p)
            p += nums.width
            var e = p
            while (e + unit <= b.size && !(b[e].toInt() == 0 && (unit == 1 || b[e + 1].toInt() == 0))) e += unit
            val end = minOf(e, b.size)
            keys += String(b, p, end - p, cs).trim()
            offsets.add(offset)
            p = end + unit
        }
    }

    /** Key indices in record-offset order; the identity when offsets already ascend (the normal layout). */
    private fun offsetOrder(offsets: LongList): IntArray {
        val n = offsets.size
        var sorted = true
        for (i in 1 until n) if (offsets[i] < offsets[i - 1]) { sorted = false; break }
        if (sorted) return IntArray(n) { it }
        return (0 until n).sortedBy { offsets[it] }.toIntArray() // stable
    }

    private fun decodeBlock(b: ByteArray, decompressedSize: Long): ByteArray {
        if (b.size < 8) corrupt("block is truncated")
        val n = blockSize(decompressedSize)
        val type = (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or ((b[2].toInt() and 0xFF) shl 16) or ((b[3].toInt() and 0xFF) shl 24)
        val checksum = ((b[4].toLong() and 0xFF) shl 24) or ((b[5].toLong() and 0xFF) shl 16) or ((b[6].toLong() and 0xFF) shl 8) or (b[7].toLong() and 0xFF)
        val data = when (type) {
            0 -> b.copyOfRange(8, b.size)
            1 -> Lzo1x.decompress(b, 8, b.size - 8, n)
            2 -> inflate(b, 8, n)
            else -> throw ImportException("Unsupported MDX block compression type $type")
        }
        if (data.size != n) corrupt("block size mismatch")
        if (adler32(data, 0, data.size) != checksum) throw ImportException("MDX block checksum mismatch")
        return data
    }

    private fun inflate(b: ByteArray, off: Int, n: Int): ByteArray {
        val inf = Inflater()
        try {
            inf.setInput(b, off, b.size - off)
            val out = ByteArray(n)
            val probe = ByteArray(1)
            var p = 0
            while (!inf.finished()) {
                val k = if (p < n) inf.inflate(out, p, n - p) else inf.inflate(probe, 0, 1).also { if (it > 0) corrupt("block is larger than declared") }
                p += k
                if (k == 0 && !inf.finished() && (inf.needsInput() || inf.needsDictionary())) corrupt("zlib data is truncated")
            }
            if (p != n) corrupt("block size mismatch")
            return out
        } catch (_: DataFormatException) {
            corrupt("bad zlib data")
        } finally {
            inf.end()
        }
    }

    /** readmdict `_mdx_decrypt`: key = RIPEMD-128(block[4..8] + 95 36 00 00); nibble swap, then XOR chain. */
    private fun decryptKeyInfo(b: ByteArray): ByteArray {
        if (b.size < 8) corrupt("key block info is truncated")
        val key = Ripemd128.digest(b.copyOfRange(4, 8) + byteArrayOf(0x95.toByte(), 0x36, 0, 0))
        val out = b.copyOf()
        var previous = 0x36
        for (i in 8 until b.size) {
            val c = b[i].toInt() and 0xFF
            val swapped = ((c ushr 4) or (c shl 4)) and 0xFF
            val j = i - 8
            out[i] = (swapped xor previous xor (j and 0xFF) xor (key[j % key.size].toInt() and 0xFF)).toByte()
            previous = c
        }
        return out
    }

    private fun charsetFor(name: String, utf16: Boolean): Charset = when {
        name.isEmpty() -> Charsets.UTF_8
        utf16 -> Charsets.UTF_16LE
        name.equals("GBK", ignoreCase = true) || name.equals("GB2312", ignoreCase = true) -> forName("GB18030", name)
        else -> forName(name, name)
    }

    private fun forName(cs: String, declared: String): Charset =
        try { Charset.forName(cs) } catch (_: IllegalArgumentException) { throw ImportException("Unsupported MDX encoding: $declared") }

    private fun blockSize(size: Long): Int {
        if (size < 0 || size > MAX_BLOCK) corrupt("block of $size bytes exceeds the limit")
        return size.toInt()
    }

    private class LongList {
        private var a = LongArray(1024)
        var size = 0; private set
        fun add(v: Long) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
        operator fun get(i: Int): Long = a[i]
        fun toArray(): LongArray = a.copyOf(size)
    }

    private companion object {
        const val MAX_HEADER = 4 * 1024 * 1024
        const val MAX_BLOCK = 32L * 1024 * 1024
        const val MAX_RECORD_BLOCKS = 4_000_000L
        const val MAX_HOPS = 5
        const val LINK = "@@@LINK="
        const val PLACEHOLDER_TITLE = "Title (No HTML code allowed)"
        const val MDD_NOTE = "The .mdd media file (images, audio) was not imported; only text definitions are supported."
        val ATTR = Regex("(\\w+)=\"(.*?)\"", RegexOption.DOT_MATCHES_ALL)
        val IMG = Regex("<\\s*img\\b[^>]*>", RegexOption.IGNORE_CASE)

        fun corrupt(what: String): Nothing = throw ImportException("MDX file is corrupt: $what")
        fun key(s: String) = s.trim().lowercase(Locale.ROOT)
        fun adler32(b: ByteArray, off: Int, len: Int): Long = Adler32().also { it.update(b, off, len) }.value
        fun unescapeXml(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }
}
