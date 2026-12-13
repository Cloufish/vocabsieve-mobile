package app.vsmobile.dict.local

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

private fun parseDsl(bytes: ByteArray, fileName: String = "my dict.dsl"): Pair<List<DictEntry>, ParsedInfo> = runBlocking {
    val out = mutableListOf<DictEntry>()
    val info = DslParser().parse(mapOf(fileName to { ByteArrayInputStream(bytes) })) { out += it }
    out to info
}

private fun utf16le(s: String) = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)

private const val SAMPLE = "#NAME \"Test Dict\"\n#INDEX_LANGUAGE \"German\"\n\nHaus\nhouse{s}\n\t[m1][b]house[/b] [i]noun[/i][/m]\n\t[m2][c]green[/c] [c red]red[/c][/m]\nBaum\n\t[trn]tree[/trn] [ex]an oak[/ex]\n"

class DslParserTest {
    @Test fun utf16leWithBomTwoHeadwordsShareCard() {
        val (e, info) = parseDsl(utf16le(SAMPLE.replace("house{s}", "Heim")))
        assertEquals("Test Dict", info.suggestedName)
        assertEquals(3, e.size)
        val body = "<div style=\"margin-left:1em\"><b>house</b> <i>noun</i></div><br>" +
            "<div style=\"margin-left:2em\"><font color=\"green\">green</font> <font color=\"red\">red</font></div>"
        assertEquals(DictEntry("Haus", body), e[0])
        assertEquals(DictEntry("Heim", body), e[1])
        assertEquals(DictEntry("Baum", "tree <i>an oak</i>"), e[2])
    }

    @Test fun utf16beWithBom() {
        val (e, _) = parseDsl(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "a\n\tb\n".toByteArray(Charsets.UTF_16BE))
        assertEquals(listOf(DictEntry("a", "b")), e)
    }

    @Test fun utf16leWithoutBomDetectedByZeroBytes() {
        val (e, _) = parseDsl("a\n\tb\n".toByteArray(Charsets.UTF_16LE))
        assertEquals(listOf(DictEntry("a", "b")), e)
    }

    @Test fun utf8WithoutBom() {
        val (e, info) = parseDsl("#NAME \"U\"\nStra\u00dfe\n\tstreet \u00e9\n".toByteArray(Charsets.UTF_8))
        assertEquals(listOf(DictEntry("Stra\u00dfe", "street \u00e9")), e)
        assertEquals("U", info.suggestedName)
    }

    @Test fun utf8Bom() {
        val (e, _) = parseDsl(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "#NAME \"B\"\na\n\tb\n".toByteArray())
        assertEquals(listOf(DictEntry("a", "b")), e)
    }

    @Test fun dslDz() {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write("#NAME \"Z\"\na\n\tb\n".toByteArray()) }
        val (e, info) = parseDsl(bos.toByteArray(), "x.DSL.DZ")
        assertEquals(listOf(DictEntry("a", "b")), e)
        assertEquals("Z", info.suggestedName)
    }

    @Test fun fallbackNameStripsDslDz() {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write("a\n\tb\n".toByteArray()) }
        assertEquals("book", parseDsl(bos.toByteArray(), "book.dsl.dz").second.suggestedName)
        assertEquals("book", parseDsl("a\n\tb\n".toByteArray(), "book.dsl").second.suggestedName)
    }

    @Test fun commentsAndMediaRemoved() {
        val (e, _) = parseDsl("a\n\tx{{note}}y [s]a.wav[/s]z\n".toByteArray())
        assertEquals("xy z", e.single().html)
    }

    @Test fun refsUrlsLangAndMisc() {
        val (e, _) = parseDsl("a\n\t[ref]b[/ref] <<c>> [url]http://x[/url] [lang id=1]d[/lang] [*]e[/*] [p]n.[/p] [sup]2[/sup][sub]3[/sub] [u]u[/u] [com]k[/com] [!trs]t[/!trs]\n".toByteArray())
        assertEquals("<u>b</u> <u>c</u> http://x d e <i>n.</i> <sup>2</sup><sub>3</sub> <u>u</u> <i>k</i> t", e.single().html)
    }

    @Test fun escapesTextAndEscapedBrackets() {
        val (e, _) = parseDsl("a\n\t<script>x</script> & \\[not tag\\] [b]ok[/b]\n".toByteArray())
        assertEquals("&lt;script&gt;x&lt;/script&gt; &amp; [not tag] <b>ok</b>", e.single().html)
    }

    @Test fun unclosedTagsAreClosed() {
        val (e, _) = parseDsl("a\n\t[b]bold\n\t[m1]x\n".toByteArray())
        assertEquals("<b>bold<br><div style=\"margin-left:1em\">x</div></b>", e.single().html)
    }

    @Test fun headwordBracesAndEscapes() {
        val (e, _) = parseDsl("{un}sorted\nca\\{n\\}t\n\tb\n".toByteArray())
        assertEquals(listOf("unsorted", "ca{n}t"), e.map { it.headword })
    }

    @Test fun subentries() {
        val (e, _) = parseDsl("main\n\tbody1\n\t@ sub\n\tsubbody\n\t@\n\tbody2\nnext\n\tn\n".toByteArray())
        assertEquals(listOf("sub" to "subbody", "main" to "body1<br>body2", "next" to "n"), e.map { it.headword to it.html })
    }

    @Test fun nonDslFileRejected() {
        try { runBlocking { DslParser().parse(mapOf("a.txt" to { ByteArrayInputStream(ByteArray(0)) })) { } }; throw AssertionError() }
        catch (e: ImportException) { assertEquals("Expected a .dsl file", e.message) }
    }
}

class DslParserFixRound1Test {
    @Test fun unmatchedAngleOpenIsClosedAndStrayCloseEscaped() {
        val (e, _) = parseDsl("a\n\t<<x y\nb\n\tp >> q\n".toByteArray())
        assertEquals("<u>x y</u>", e[0].html)
        assertEquals("p &gt;&gt; q", e[1].html)
    }

    @Test fun colourAttributeInjectionIsImpossible() {
        val (e, _) = parseDsl("a\n\t[c red\" x=1]text[/c]\n".toByteArray())
        assertEquals("<font color=\"green\">text</font>", e.single().html)
    }
}
