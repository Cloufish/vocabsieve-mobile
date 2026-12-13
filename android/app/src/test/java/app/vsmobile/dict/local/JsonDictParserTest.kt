package app.vsmobile.dict.local

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

private fun parseJson(bytes: ByteArray, parser: JsonDictParser = JsonDictParser()): Pair<List<DictEntry>, ParsedInfo> = runBlocking {
    val out = mutableListOf<DictEntry>()
    val info = parser.parse(mapOf("my dict.json" to { ByteArrayInputStream(bytes) })) { out += it }
    out to info
}

private fun parseJson(s: String) = parseJson(s.toByteArray())

class JsonDictParserTest {
    @Test fun objectForm() {
        val (e, info) = parseJson("""{"Haus": "house", "Baum": ["tree", "plant"]}""")
        assertEquals(listOf(DictEntry("Haus", "house"), DictEntry("Baum", "tree<br>plant")), e)
        assertEquals("my dict", info.suggestedName)
    }

    @Test fun arrayForm() {
        val (e, _) = parseJson("""[{"word":"Haus","definition":"house"},{"term":"Baum","meaning":"tree"},{"headword":"Hund","definitions":["a","b"]},{"nope":1}]""")
        assertEquals(listOf(DictEntry("Haus", "house"), DictEntry("Baum", "tree"), DictEntry("Hund", "a<br>b")), e)
    }

    @Test fun htmlKeptPlainEscaped() {
        val (e, _) = parseJson("""{"a": "<b>bold</b>", "b": "x & y\nz", "c": "<script>x</script>ok"}""")
        assertEquals("<b>bold</b>", e[0].html)
        assertEquals("x &amp; y<br>z", e[1].html)
        assertEquals("ok", e[2].html)
    }

    @Test fun bomSkippedAndEscapesDecoded() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "{\"H\\u00e4user\": \"a\\\"b {x} [y]\"}".toByteArray()
        val (e, _) = parseJson(bytes)
        assertEquals(DictEntry("Häuser", "a\"b {x} [y]"), e.single())
    }

    @Test fun largeFileStreamsOneElementPerEntry() {
        val n = 50_000
        val sb = StringBuilder("{")
        for (i in 0 until n) { if (i > 0) sb.append(','); sb.append("\"w").append(i).append("\":\"definition number ").append(i).append(" with some padding text\"") }
        sb.append('}')
        var roots = 0
        val (e, _) = parseJson(sb.toString().toByteArray(), JsonDictParser(onElementParsed = { roots++ }))
        assertEquals(n, e.size)
        assertEquals(n, roots)
        assertEquals("w49999", e.last().headword)
    }

    @Test fun largeArrayFormCountsOneElementPerEntry() {
        val n = 2000
        val s = (0 until n).joinToString(",", "[", "]") { """{"word":"w$it","definition":"d$it"}""" }
        var roots = 0
        val (e, _) = parseJson(s.toByteArray(), JsonDictParser(onElementParsed = { roots++ }))
        assertEquals(n, e.size)
        assertEquals(n, roots)
    }

    @Test fun nonStringDefinitionFallsThroughToNextKey() {
        val (e, _) = parseJson("""[{"word":"a","definition":{"x":1},"meaning":"m"},{"word":"b","definition":null,"definitions":["d"]}]""")
        assertEquals(listOf(DictEntry("a", "m"), DictEntry("b", "d")), e)
    }

    @Test fun uppercaseExtensionAccepted() = runBlocking {
        val out = mutableListOf<DictEntry>()
        JsonDictParser().parse(mapOf("X.JSON" to { ByteArrayInputStream("""{"a":"b"}""".toByteArray()) })) { out += it }
        assertEquals(1, out.size)
    }

    @Test fun hugeValueIsRejectedWithEntryNumber() {
        val big = "x".repeat((1 shl 20) + 10)
        try { parseJson("""{"a":"b","c":"$big"}"""); org.junit.Assert.fail() }
        catch (e: ImportException) { assertEquals("JSON: value too large near entry 2", e.message) }
    }
}
