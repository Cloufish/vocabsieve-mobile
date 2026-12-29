package app.vsmobile.dict.local

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun zip(vararg files: Pair<String, String>): ByteArray {
    val bos = ByteArrayOutputStream()
    ZipOutputStream(bos).use { z -> files.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
    return bos.toByteArray()
}

private fun parseYomi(bytes: ByteArray, opens: IntArray = IntArray(1)): Pair<List<DictEntry>, ParsedInfo> = runBlocking {
    val out = mutableListOf<DictEntry>()
    val info = YomitanParser().parse(mapOf("dict.ZIP" to { opens[0]++; ByteArrayInputStream(bytes) })) { out += it }
    out to info
}

private const val INDEX = """{"title":"My Yomi","format":3,"revision":"1"}"""

class YomitanParserTest {
    @Test fun stringAndStructuredGlossary() {
        val bank = """[
          ["食べる","たべる","v1","",0,["to eat","line1\nline2"],1,""],
          ["猫","猫",""," ",0,[{"type":"text","text":"cat <b>"},{"type":"structured-content","content":["plain",{"tag":"ul","content":[{"tag":"li","content":"one & two"},{"tag":"li","content":[{"tag":"span","content":"x"},{"tag":"img","path":"a.png"},{"tag":"a","href":"http://e","content":"link"}]}]},{"tag":"br"}]},{"type":"image","path":"p.png"}],2,""],
          ["bad"], [1,2], ["empty","",0,0,0,[],0,""]
        ]"""
        val (e, info) = parseYomi(zip("index.json" to INDEX, "term_bank_1.json" to bank, "kanji_bank_1.json" to "[[\"x\"]]", "term_meta_bank_1.json" to "[[\"x\"]]"))
        assertEquals("My Yomi", info.suggestedName)
        assertEquals(2, e.size)
        assertEquals(DictEntry("食べる", "<i>たべる</i><br><ol><li>to eat</li><li>line1<br>line2</li></ol>", reading = "たべる"), e[0])
        assertEquals(
            DictEntry("猫", "<ol><li>cat &lt;b&gt;</li><li>plain<ul><li>one &amp; two</li><li><span>x</span>link</li></ul><br></li></ol>"),
            e[1],
        )
    }

    @Test fun onlyAKanaReadingIsAnotherSpelling() {
        val bank = """[["学习","xuéxí","","",0,["to study"],1,""],["كتاب","kitāb","","",0,["book"],1,""],["ラーメン","","","",0,["ramen"],1,""]]"""
        assertEquals(listOf(null, null, null), parseYomi(zip("index.json" to INDEX, "term_bank_1.json" to bank)).first.map { it.reading })
    }

    @Test fun missingIndexJson() {
        try { parseYomi(zip("term_bank_1.json" to "[]")); fail() }
        catch (e: ImportException) { assertEquals("Not a Yomitan dictionary (index.json missing)", e.message) }
    }

    @Test fun unsupportedVersionRejected() {
        try { parseYomi(zip("index.json" to """{"title":"t","format":2}""", "term_bank_1.json" to "[]")); fail() }
        catch (e: ImportException) { assertEquals("Unsupported Yomitan format: 2", e.message) }
    }

    @Test fun twoBanksBothReadInOrderEvenWhenIndexComesLast() {
        val (e, info) = parseYomi(zip(
            "term_bank_1.json" to """[["a","","","",0,["A"],0,""]]""",
            "term_bank_2.json" to """[["b","","","",0,["B"],0,""]]""",
            "index.json" to INDEX,
        ))
        assertEquals(listOf("a", "b"), e.map { it.headword })
        assertEquals("My Yomi", info.suggestedName)
    }

    @Test fun archiveInOrderIsReadWithTwoPasses() {
        val opens = IntArray(1)
        val b = { w: String -> """[["$w","","","",0,["x"],0,""]]""" }
        parseYomi(zip("index.json" to INDEX, "term_bank_1.json" to b("a"), "term_bank_2.json" to b("b"), "term_bank_3.json" to b("c")), opens)
        assertEquals(true, opens[0] <= 2)
    }
    @Test fun banksInArchiveOrderWithAtMostTwoOpens() {
        val opens = IntArray(1)
        val b = { w: String -> """[["$w","","","",0,["x"],0,""]]""" }
        val (e, _) = parseYomi(zip("term_bank_1.json" to b("one"), "term_bank_10.json" to b("ten"), "term_bank_2.json" to b("two"), "index.json" to INDEX), opens)
        assertEquals(listOf("one", "ten", "two"), e.map { it.headword })
        assertEquals(true, opens[0] <= 2)
    }

    @Test fun oversizedIndexJsonMessage() {
        try { parseYomi(zip("index.json" to "{\"title\":\"" + "x".repeat(1024 * 1024 + 10) + "\"}")); fail() }
        catch (e: ImportException) { assertEquals("Yomitan index.json too large", e.message) }
    }

    @Test fun deeplyNestedStructuredContentIsDropped() {
        var node = "\"deep\""
        repeat(150) { node = """{"tag":"span","content":$node}""" }
        val (e, _) = parseYomi(zip("index.json" to INDEX, "term_bank_1.json" to """[["a","","","",0,[{"type":"structured-content","content":$node},"ok"],0,""]]"""))
        val html = e.single().html
        assertEquals(false, "deep" in html)
        assertEquals(true, html.endsWith("<li>ok</li></ol>"))
        assertEquals(101, Regex("<span>").findAll(html).count())
    }

    @Test fun bankAboveTheMemoryCapIsRejectedWithTheUsualMessage() {
        val bytes = zip("index.json" to INDEX, "term_bank_1.json" to """[["a","","","",0,["${"x".repeat(200)}"],0,""]]""")
        try {
            runBlocking { YomitanParser(maxBankChars = 100).parse(mapOf("d.zip" to { ByteArrayInputStream(bytes) })) {} }
            fail()
        } catch (e: ImportException) { assertEquals("Yomitan term bank too large: term_bank_1.json", e.message) }
    }
}
