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

    /** Wiktionary's files are 25 to 75 MB each, more than a phone gives an app: only one entry is held at a time. */
    @Test fun aBankIsReadEntryByEntry() {
        val bank = (1..100).joinToString(",\n", "\uFEFF [", "] ") { """["w$it","","","",0,["a, ] \"quoted\" [ definition"],0,""]""" }
        val out = mutableListOf<DictEntry>()
        runBlocking { YomitanParser(100).parse(mapOf("d.zip" to { ByteArrayInputStream(zip("index.json" to INDEX, "term_bank_1.json" to bank)) })) { out += it } }
        assertEquals((1..100).map { "w$it" }, out.map { it.headword })
        assertEquals("<ol><li>a, ] \"quoted\" [ definition</li></ol>", out.last().html)
    }

    @Test fun anEntryAboveTheMemoryCapIsRejected() {
        val bytes = zip("index.json" to INDEX, "term_bank_1.json" to """[["a","","","",0,["${"x".repeat(200)}"],0,""]]""")
        try {
            runBlocking { YomitanParser(100).parse(mapOf("d.zip" to { ByteArrayInputStream(bytes) })) {} }
            fail()
        } catch (e: ImportException) { assertEquals("Yomitan entry too large: term_bank_1.json", e.message) }
    }

    @Test fun aBrokenBankIsRejected() {
        for (bank in listOf("{}", "[[\"a\"", "[[\"a\"] [\"b\"]]", "[[\"a\",]]", "", "[")) {
            try { parseYomi(zip("index.json" to INDEX, "term_bank_1.json" to bank)); fail(bank) }
            catch (e: ImportException) { assertEquals(bank, true, e.message!!.startsWith("Invalid ")) }
        }
        assertEquals(0, parseYomi(zip("index.json" to INDEX, "term_bank_1.json" to "[ ]")).first.size)
    }

    /** Yomitan folds the origin and the labels away, and the links at the end lead out of the dictionary. */
    @Test fun wiktionaryEntriesKeepGrammarSensesAndExamples() {
        fun part(tag: String, name: String, content: String) = """{"tag":"$tag","data":{"content":"$name"},"content":$content}"""
        val label = { s: String -> part("summary", "summary-entry", "\"$s\"") }
        val content = "[" + listOf(
            """{"tag":"div","content":[""" + part("div", "preamble", "[" +
                part("details", "details-entry-Grammar", "[" + label("Grammar") + "," + part("div", "Grammar-content", "\"laufen (class 7 strong)\"") + "]") + "," +
                part("details", "details-entry-Etymology", "[" + label("Etymology") + "," + part("div", "Etymology-content", "\"From Old High German loufan.\"") + "]") + "]") + "]}",
            part("ol", "glosses", """[{"tag":"li","content":[{"tag":"div","content":[""" +
                part("div", "tags", "[" + part("span", "tag", "\"vt\"") + "," + part("span", "tag", "\"dated\"") + "]") + ",\"to run\"," +
                part("details", "details-entry-examples", "[" + label("1 example") + "," + part("div", "example-sentence-a", "\"Er läuft.\"") + "]") + "]}]}]"),
            part("div", "backlink", """[{"tag":"a","href":"https://en.wiktionary.org/wiki/laufen#German","content":"Wiktionary"}," | "]"""),
        ).joinToString(",") + "]"
        val bank = """[["laufen","","v","v",0,[{"type":"structured-content","content":$content}],0,""]]"""
        assertEquals(
            "<ol><li><div><div><div>laufen (class 7 strong)</div></div></div>" +
                "<ol><li><div><div><span>vt</span> <span>dated</span> </div>to run<div>Er läuft.</div></div></li></ol></li></ol>",
            parseYomi(zip("index.json" to INDEX, "term_bank_1.json" to bank)).first.single().html,
        )
    }
}
