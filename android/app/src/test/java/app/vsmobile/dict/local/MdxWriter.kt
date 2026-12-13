package app.vsmobile.dict.local

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.Charset
import java.util.zip.Adler32
import java.util.zip.Deflater

/**
 * Test-only MDict .mdx writer following the readmdict layout. Writes v2.0 (u64 numbers, compressed and optionally
 * `Encrypted="2"` key block info) or v1.2 (u32 numbers, raw key block info). [compression]: 0 stored, 1 LZO1X
 * (literal-only runs, which are valid LZO1X), 2 zlib.
 */
internal class MdxWriter(
    private val version: String = "2.0",
    private val compression: Int = 2,
    private val encrypted: String = "No",
    private val encoding: String = "UTF-8",
    private val title: String = "Deutsch Test",
    private val keysPerBlock: Int = 2,
    private val recordsPerBlock: Int = 2,
    private val badRecordChecksum: Boolean = false,
) {
    fun build(entries: List<Pair<String, String>>): ByteArray {
        val v2 = version.toDouble() >= 2.0
        val utf16 = encoding.equals("UTF-16", ignoreCase = true)
        val cs: Charset = if (utf16) Charsets.UTF_16LE else Charset.forName(encoding.ifEmpty { "UTF-8" })
        val nul = ByteArray(if (utf16) 2 else 1)
        fun DataOutputStream.num(n: Long) = if (v2) writeLong(n) else writeInt(n.toInt())
        fun bytes(f: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { DataOutputStream(it).f() }.toByteArray()

        val records = entries.map { it.second.toByteArray(cs) + nul }
        val offsets = records.runningFold(0L) { acc, r -> acc + r.size }

        val keyBlocksRaw = entries.indices.chunked(keysPerBlock).map { idx ->
            bytes { idx.forEach { i -> num(offsets[i]); write(entries[i].first.toByteArray(cs)); write(nul) } }
        }
        val keyBlocks = keyBlocksRaw.map { block(it, compression) }
        val info = bytes {
            entries.indices.chunked(keysPerBlock).forEachIndexed { b, idx ->
                num(idx.size.toLong())
                for (text in listOf(entries[idx.first()].first, entries[idx.last()].first)) {
                    val t = text.toByteArray(cs)
                    val units = if (utf16) t.size / 2 else t.size
                    if (v2) { writeShort(units); write(t); write(nul) } else { writeByte(units); write(t) }
                }
                num(keyBlocks[b].size.toLong())
                num(keyBlocksRaw[b].size.toLong())
            }
        }
        val infoStored = if (!v2) info else block(info, 2).let { if (encrypted == "2") encryptInfo(it) else it }

        val recBlocksRaw = records.chunked(recordsPerBlock).map { rs -> rs.fold(ByteArray(0)) { a, r -> a + r } }
        val recBlocks = recBlocksRaw.mapIndexed { i, raw ->
            block(raw, compression).also { if (badRecordChecksum && i == 0) it[7] = (it[7] + 1).toByte() }
        }

        return bytes {
            val header = """<Dictionary GeneratedByEngineVersion="$version" RequiredEngineVersion="$version" Format="Html" """ +
                """KeyCaseSensitive="No" Encrypted="$encrypted" Encoding="$encoding" Title="$title" Description="test"/>""" + "\r\n\u0000"
            val hb = header.toByteArray(Charsets.UTF_16LE)
            writeInt(hb.size); write(hb); write(le32(adler(hb)))

            val keyHeader = bytes {
                num(keyBlocks.size.toLong()); num(entries.size.toLong())
                if (v2) num(info.size.toLong())
                num(infoStored.size.toLong()); num(keyBlocks.sumOf { it.size }.toLong())
            }
            write(keyHeader)
            if (v2) writeInt(adler(keyHeader).toInt())
            write(infoStored)
            keyBlocks.forEach { write(it) }

            num(recBlocks.size.toLong()); num(entries.size.toLong())
            num(recBlocks.size * 2L * (if (v2) 8 else 4)); num(recBlocks.sumOf { it.size }.toLong())
            recBlocks.forEachIndexed { i, b -> num(b.size.toLong()); num(recBlocksRaw[i].size.toLong()) }
            recBlocks.forEach { write(it) }
        }
    }

    private fun adler(b: ByteArray): Long = Adler32().also { it.update(b) }.value

    private fun le32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun be32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    /** type (u32 LE) + adler32 of the raw data (u32 BE) + payload. */
    private fun block(raw: ByteArray, type: Int): ByteArray {
        val payload = when (type) {
            0 -> raw
            1 -> lzoLiterals(raw)
            2 -> deflate(raw)
            else -> error("type")
        }
        return le32(type.toLong()) + be32(adler(raw)) + payload
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val d = Deflater()
        d.setInput(raw); d.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    /** Inverse of readmdict's `_mdx_decrypt`: key = RIPEMD-128(block[4..8] + 95 36 00 00), XOR chain then nibble swap. */
    private fun encryptInfo(b: ByteArray): ByteArray {
        val key = Ripemd128.digest(b.copyOfRange(4, 8) + byteArrayOf(0x95.toByte(), 0x36, 0, 0))
        val out = b.copyOf()
        var prev = 0x36
        for (i in 8 until b.size) {
            val j = i - 8
            val x = (b[i].toInt() and 0xFF) xor prev xor (j and 0xFF) xor (key[j % key.size].toInt() and 0xFF)
            val c = ((x ushr 4) or (x shl 4)) and 0xFF
            out[i] = c.toByte()
            prev = c
        }
        return out
    }
}

/**
 * A valid LZO1X stream holding [raw] as a single literal run plus the end-of-stream marker. (A literal run cannot
 * directly follow another one: after a run the next instruction is a match.)
 */
internal fun lzoLiterals(raw: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    val n = raw.size
    when {
        n == 0 -> {}
        n <= 238 -> out.write(17 + n)
        else -> {
            out.write(0)
            val zeros = (n - 19) / 255
            repeat(zeros) { out.write(0) }
            out.write(n - 18 - 255 * zeros)
        }
    }
    out.write(raw)
    out.write(0x11); out.write(0); out.write(0)
    return out.toByteArray()
}
