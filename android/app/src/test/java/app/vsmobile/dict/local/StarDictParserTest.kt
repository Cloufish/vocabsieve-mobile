package app.vsmobile.dict.local

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.GZIPOutputStream

private fun gz(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

private fun ifo(bookname: String = "Test Dict", count: Int, bits: Int = 32, sts: String? = "m"): ByteArray =
    buildString {
        append("StarDict's dict ifo file\nversion=2.4.2\nbookname=$bookname\nwordcount=$count\nidxfilesize=0\n")
        if (bits == 64) append("idxoffsetbits=64\n")
        if (sts != null) append("sametypesequence=$sts\n")
    }.toByteArray()

private class Built(val idx: ByteArray, val dict: ByteArray)

/** [data] are laid out in the .dict in list order; the .idx lists them in [idxOrder] (indices into [data]). */
private fun build(data: List<Pair<String, ByteArray>>, bits: Int = 32, idxOrder: List<Int> = data.indices.toList()): Built {
    val dict = ByteArrayOutputStream()
    val offs = data.map { (_, b) -> dict.size().toLong().also { dict.write(b) } }
    val idx = ByteArrayOutputStream()
    val out = DataOutputStream(idx)
    for (i in idxOrder) {
        out.write(data[i].first.toByteArray()); out.writeByte(0)
        if (bits == 64) out.writeLong(offs[i]) else out.writeInt(offs[i].toInt())
        out.writeInt(data[i].second.size)
    }
    return Built(idx.toByteArray(), dict.toByteArray())
}

private fun files(vararg f: Pair<String, ByteArray>): ImportFiles = f.associate { (n, b) -> n to { ByteArrayInputStream(b) } }

private fun parse(f: ImportFiles): Pair<List<DictEntry>, ParsedInfo> = runBlocking {
    val out = mutableListOf<DictEntry>()
    val info = StarDictParser().parse(f) { out += it }
    out to info
}

class StarDictParserTest {
    private val words = listOf(
        "Haus" to "Das <Haus> & Heim".toByteArray(),
        "Baum" to "tree".toByteArray(),
        "Hund" to "dog".toByteArray(),
    )

    @Test fun threeWords32Bit() {
        val b = build(words)
        val (e, info) = parse(files("t.ifo" to ifo(count = 3), "t.idx" to b.idx, "t.dict" to b.dict))
        assertEquals("Test Dict", info.suggestedName)
        assertEquals(listOf("Haus", "Baum", "Hund"), e.map { it.headword })
        assertEquals("Das &lt;Haus&gt; &amp; Heim", e[0].html)
        assertEquals("dog", e[2].html)
    }

    @Test fun dictDzGivesSameEntries() {
        val b = build(words)
        val plain = parse(files("t.ifo" to ifo(count = 3), "t.idx" to b.idx, "t.dict" to b.dict)).first
        val dz = parse(files("t.ifo" to ifo(count = 3), "t.idx" to b.idx, "t.dict.dz" to gz(b.dict))).first
        assertEquals(plain, dz)
        assertEquals(3, dz.size)
    }

    @Test fun idxGzIsAccepted() {
        val b = build(words)
        val e = parse(files("t.ifo" to ifo(count = 3), "t.idx.gz" to gz(b.idx), "t.dict" to b.dict)).first
        assertEquals(3, e.size)
    }

    @Test fun sixtyFourBitOffsets() {
        val b = build(words, bits = 64)
        val e = parse(files("t.ifo" to ifo(count = 3, bits = 64), "t.idx" to b.idx, "t.dict" to b.dict)).first
        assertEquals(listOf("Das &lt;Haus&gt; &amp; Heim", "tree", "dog"), e.map { it.html })
    }

    @Test fun noSametypesequenceRendersHtmlAndTextFields() {
        val rec = ByteArrayOutputStream().also {
            it.write('h'.code); it.write("<b>Haus</b>".toByteArray()); it.write(0)
            it.write('m'.code); it.write("a < b".toByteArray()); it.write(0)
        }.toByteArray()
        val b = build(listOf("Haus" to rec))
        val e = parse(files("t.ifo" to ifo(count = 1, sts = null), "t.idx" to b.idx, "t.dict" to b.dict)).first
        assertEquals("<b>Haus</b><br>a &lt; b", e.single().html)
    }

    @Test fun sametypesequenceWithTwoFieldsAndUppercaseSkipped() {
        val rec = ByteArrayOutputStream().also {
            it.write("one".toByteArray()); it.write(0)
            it.write("two".toByteArray())
        }.toByteArray()
        val b = build(listOf("w" to rec))
        val e = parse(files("t.ifo" to ifo(count = 1, sts = "mh"), "t.idx" to b.idx, "t.dict" to b.dict)).first
        assertEquals("one<br>two", e.single().html)
    }

    @Test fun binaryTypesAreSkippedAndXdxfMapped() {
        val rec = ByteArrayOutputStream().also {
            it.write('W'.code); DataOutputStream(it).writeInt(3); it.write(byteArrayOf(1, 2, 3))
            it.write('x'.code); it.write("<k>Haus</k><ex>ex</ex> <abr>n.</abr><def>d</def>".toByteArray()); it.write(0)
        }.toByteArray()
        val b = build(listOf("Haus" to rec))
        val e = parse(files("t.ifo" to ifo(count = 1, sts = null), "t.idx" to b.idx, "t.dict" to b.dict)).first
        assertEquals("<b>Haus</b><i>ex</i> <i>n.</i>d", e.single().html)
    }

    @Test fun htmlIsSanitised() {
        val b = build(listOf("w" to "<a href=\"x\">l</a><script>bad()</script>".toByteArray()))
        val e = parse(files("t.ifo" to ifo(count = 1, sts = "h"), "t.idx" to b.idx, "t.dict" to b.dict)).first
        assertEquals("<a>l</a>", e.single().html)
    }

    @Test fun synonymEmitsExtraEntry() {
        val b = build(words)
        val syn = ByteArrayOutputStream().also {
            it.write("Häuser".toByteArray()); it.write(0); DataOutputStream(it).writeInt(0)
        }.toByteArray()
        val e = parse(files("t.ifo" to ifo(count = 3), "t.idx" to b.idx, "t.dict" to b.dict, "t.syn" to syn)).first
        assertEquals(4, e.size)
        val s = e.single { it.headword == "Häuser" }
        assertEquals(e.first { it.headword == "Haus" }.html, s.html)
    }

    @Test fun missingIdxThrows() {
        val b = build(words)
        try {
            parse(files("t.ifo" to ifo(count = 3), "t.dict" to b.dict))
            fail()
        } catch (e: ImportException) {
            assertEquals("StarDict needs .ifo, .idx and .dict(.dz) files", e.message)
        }
    }

    @Test fun idxOutOfOffsetOrderStillCorrect() {
        val b = build(words, idxOrder = listOf(2, 0, 1))
        val e = parse(files("t.ifo" to ifo(count = 3), "t.idx" to b.idx, "t.dict" to b.dict)).first
        assertEquals(3, e.size)
        assertEquals("dog", e.single { it.headword == "Hund" }.html)
        assertEquals("tree", e.single { it.headword == "Baum" }.html)
        assertEquals("Das &lt;Haus&gt; &amp; Heim", e.single { it.headword == "Haus" }.html)
    }

    @Test fun synonymIndexFollowsIdxOrderNotOffsetOrder() {
        val b = build(words, idxOrder = listOf(2, 0, 1)) // idx order: Hund, Haus, Baum
        val syn = ByteArrayOutputStream().also {
            it.write("Hunde".toByteArray()); it.write(0); DataOutputStream(it).writeInt(0)
        }.toByteArray()
        val e = parse(files("t.ifo" to ifo(count = 3), "t.idx" to b.idx, "t.dict" to b.dict, "t.syn" to syn)).first
        assertEquals("dog", e.single { it.headword == "Hunde" }.html)
    }

    @Test fun badIfoThrows() {
        val b = build(words)
        try {
            parse(files("t.ifo" to "nonsense".toByteArray(), "t.idx" to b.idx, "t.dict" to b.dict))
            fail()
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("ifo"))
        }
    }

    @Test fun uppercaseExtensionsAndPaddedIfoValues() {
        val b = build(words, bits = 64)
        val i = String(ifo(count = 3, bits = 64)).replace("idxoffsetbits=64", "idxoffsetbits= 64 ").toByteArray()
        val e = parse(files("T.IFO" to i, "T.IDX" to b.idx, "T.DICT.DZ" to gz(b.dict))).first
        assertEquals(3, e.size)
        assertEquals("dog", e[2].html)
    }

    @Test fun truncatedSizedFieldStopsRendering() {
        val rec = ByteArrayOutputStream().also {
            it.write("ok".toByteArray()); it.write(0)
            it.write(byteArrayOf(0, 0, 0, 99)) // claims 99 bytes, none follow
            it.write("garbage".toByteArray())
        }.toByteArray()
        val b = build(listOf("w" to rec))
        val e = parse(files("t.ifo" to ifo(count = 1, sts = "mWm"), "t.idx" to b.idx, "t.dict" to b.dict)).first
        assertEquals("ok", e.single().html)
    }

    @Test fun gzippedSynonymFiles() {
        val b = build(words)
        val syn = ByteArrayOutputStream().also {
            it.write("Häuser".toByteArray()); it.write(0); DataOutputStream(it).writeInt(0)
        }.toByteArray()
        for (ext in listOf("t.syn.dz", "t.syn.gz")) {
            val e = parse(files("t.ifo" to ifo(count = 3), "t.idx" to b.idx, "t.dict" to b.dict, ext to gz(syn))).first
            assertEquals(ext, 4, e.size)
            assertTrue(ext, e.any { it.headword == "Häuser" })
        }
    }
}
