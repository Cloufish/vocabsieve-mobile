package app.vsmobile.dict.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.DictDao
import app.vsmobile.dict.LookupLang
import app.vsmobile.dict.LookupResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream

private val THREE = listOf(
    "Haus" to "<b>Haus</b> house",
    "Straße" to "street",
    "Baum" to "tree",
)

private fun parseMdx(bytes: ByteArray, name: String = "test.mdx", extra: ImportFiles = emptyMap(), opens: IntArray = IntArray(1)):
    Pair<List<DictEntry>, ParsedInfo> = runBlocking {
    val out = mutableListOf<DictEntry>()
    val info = MdxParser().parse(mapOf(name to { opens[0]++; ByteArrayInputStream(bytes) }) + extra) { out += it }
    out to info
}

private fun expectImportError(contains: String, block: () -> Unit) {
    try {
        block(); fail("expected ImportException")
    } catch (e: ImportException) {
        assertTrue("message was: ${e.message}", e.message!!.contains(contains))
    }
}

class MdxParserTest {
    private fun assertThree(r: Pair<List<DictEntry>, ParsedInfo>) {
        assertEquals("Deutsch Test", r.second.suggestedName)
        assertEquals(listOf("Haus", "Straße", "Baum"), r.first.map { it.headword })
        assertEquals(listOf("<b>Haus</b> house", "street", "tree"), r.first.map { it.html })
    }

    @Test fun v2ZlibUnencrypted() {
        val opens = IntArray(1)
        assertThree(parseMdx(MdxWriter().build(THREE), opens = opens))
        assertEquals("the file is read in one forward pass", 1, opens[0])
    }

    @Test fun v2KeyInfoEncrypted2() = assertThree(parseMdx(MdxWriter(encrypted = "2").build(THREE)))

    @Test fun v12() = assertThree(parseMdx(MdxWriter(version = "1.2").build(THREE)))

    @Test fun everyVersionCompressionAndEncryptionCombination() {
        for (v in listOf("2.0", "1.2")) for (c in listOf(0, 1, 2)) for (enc in listOf("No", "0", "2")) for (per in listOf(1, 2, 3)) {
            val r = parseMdx(MdxWriter(version = v, compression = c, encrypted = enc, keysPerBlock = per, recordsPerBlock = 4 - per).build(THREE))
            try { assertThree(r) } catch (e: AssertionError) { throw AssertionError("v=$v c=$c enc=$enc per=$per", e) }
        }
    }

    @Test fun utf16Encoding() {
        for (v in listOf("2.0", "1.2")) assertThree(parseMdx(MdxWriter(version = v, encoding = "UTF-16", encrypted = "2").build(THREE)))
    }

    @Test fun emptyEncodingMeansUtf8() = assertThree(parseMdx(MdxWriter(encoding = "").build(THREE)))

    @Test fun gbkEncoding() {
        val e = parseMdx(MdxWriter(encoding = "GBK").build(listOf("猫" to "貓 cat"))).first
        assertEquals(listOf(DictEntry("猫", "貓 cat")), e)
    }

    @Test fun registrationKeyEncryptionIsRejected() {
        for (enc in listOf("1", "3", "Yes")) {
            try {
                parseMdx(MdxWriter(encrypted = enc).build(THREE)); fail("Encrypted=$enc")
            } catch (e: ImportException) {
                assertEquals("Unsupported MDX: encrypted with a registration key", e.message)
            }
        }
    }

    @Test fun linksAreNotEmittedAsEntries() {
        val e = parseMdx(MdxWriter().build(THREE + ("Häuser" to "@@@LINK=Haus\r\n"))).first
        assertEquals(listOf("Haus", "Straße", "Baum"), e.map { it.headword })
    }

    @Test fun htmlIsSanitisedAndImagesStylesheetsDropped() {
        val html = """<link rel="stylesheet" type="text/css" href="d.css"><div style="x">a <img src="p.png"/><a href="entry://b">b</a></div><script>x()</script>"""
        val e = parseMdx(MdxWriter().build(listOf("w" to html))).first
        assertEquals("<div>a <a>b</a></div>", e.single().html)
    }

    @Test fun blankRecordIsSkipped() {
        val e = parseMdx(MdxWriter().build(listOf("a" to "  ", "b" to "x"))).first
        assertEquals(listOf(DictEntry("b", "x")), e)
    }

    @Test fun manyEntriesAcrossBlocks() {
        val many = List(1000) { "w%04d".format(it) to "def $it ".repeat(it % 7 + 1) }
        val e = parseMdx(MdxWriter(compression = 1, keysPerBlock = 37, recordsPerBlock = 53, encrypted = "2").build(many)).first
        assertEquals(many.map { DictEntry(it.first, it.second.trim()) }, e.map { DictEntry(it.headword, it.html.trim()) })
    }

    @Test fun blankTitleFallsBackToFileName() {
        assertEquals("Mein Wörterbuch", parseMdx(MdxWriter(title = " ").build(THREE), name = "dir/Mein Wörterbuch.MDX").second.suggestedName)
        assertEquals("x", parseMdx(MdxWriter(title = "Title (No HTML code allowed)").build(THREE), name = "x.mdx").second.suggestedName)
    }

    @Test fun titleEntitiesAreUnescaped() {
        assertEquals("A & B", parseMdx(MdxWriter(title = "A &amp; B").build(THREE)).second.suggestedName)
    }

    @Test fun mddIsIgnoredWithANote() {
        val r = parseMdx(MdxWriter().build(THREE), extra = mapOf("test.mdd" to { throw AssertionError("the .mdd must not be opened") }))
        assertThree(r)
        assertEquals(1, r.second.notes.size)
        assertTrue(r.second.notes.single().contains(".mdd"))
        assertTrue(parseMdx(MdxWriter().build(THREE)).second.notes.isEmpty())
    }

    @Test fun mddAloneIsRejected() {
        expectImportError(".mdx") { runBlocking { MdxParser().parse(mapOf("a.mdd" to { ByteArrayInputStream(ByteArray(0)) })) {} } }
    }

    @Test fun recordChecksumMismatchIsRejected() {
        expectImportError("checksum") { parseMdx(MdxWriter(badRecordChecksum = true).build(THREE)) }
    }

    @Test fun unsupportedEncodingIsRejected() {
        expectImportError("encoding") { parseMdx(MdxWriter(encoding = "UTF-8").build(THREE).let { swapEncoding(it) }) }
    }

    @Test fun version3IsRejected() {
        expectImportError("version") { parseMdx(MdxWriter(version = "3.0").build(THREE)) }
    }

    @Test fun notAnMdxIsRejected() {
        expectImportError("MDX") { parseMdx("hello world, not a dictionary".toByteArray()) }
        expectImportError("MDX") { parseMdx(ByteArray(0)) }
    }

    @Test fun truncatedFileIsRejected() {
        val b = MdxWriter().build(THREE)
        expectImportError("MDX") { parseMdx(b.copyOf(b.size - 5)) }
    }

    /** Rewrites the header's Encoding="UTF-8" to an unknown charset of the same length and fixes the header checksum. */
    private fun swapEncoding(b: ByteArray): ByteArray {
        val len = java.nio.ByteBuffer.wrap(b, 0, 4).int
        val header = String(b, 4, len, Charsets.UTF_16LE).replace("Encoding=\"UTF-8\"", "Encoding=\"XX-99\"").toByteArray(Charsets.UTF_16LE)
        val out = b.copyOf()
        System.arraycopy(header, 0, out, 4, len)
        val a = java.util.zip.Adler32().also { it.update(header) }.value
        for (i in 0 until 4) out[4 + len + i] = (a shr (8 * i)).toByte()
        return out
    }
}

@RunWith(RobolectricTestRunner::class)
class MdxLinkTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: DictDao

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        dao = db.dictDao()
    }

    @After fun tearDown() { db.close() }

    private fun import(entries: List<Pair<String, String>>): Pair<ImportResult, LocalDictionarySource> = runBlocking {
        val bytes = MdxWriter(encrypted = "2").build(entries)
        val r = DictionaryImporter(db, dao).import("M", MdxParser(), mapOf("m.mdx" to { ByteArrayInputStream(bytes) }), false) {}
        r to LocalDictionarySource("M", dao.getByName("M")!!.id, dao)
    }

    private fun html(src: LocalDictionarySource, term: String): String? = runBlocking {
        (src.lookup(term, LookupLang("de", "en")) as? LookupResult.Found)?.definitions?.single()?.let { "${it.headword}|${it.html}" }
    }

    @Test fun linkGivesTargetHtmlUnderLinkHeadword() {
        val (r, src) = import(THREE + ("Häuser" to "@@@LINK=Haus"))
        assertEquals(ImportResult.Success("M", 4), r)
        assertEquals("Häuser|<b>Haus</b> house", html(src, "häuser"))
        assertEquals("Haus|<b>Haus</b> house", html(src, "Haus"))
    }

    @Test fun chainedLinksResolveAndUnresolvedAreDropped() {
        val (r, src) = import(
            listOf(
                "Hauses" to "@@@LINK=Häuser", // link to a link, listed before its target link
                "Haus" to "house",
                "Häuser" to "@@@LINK= Haus \r\n",
                "Waise" to "@@@LINK=Nirgendwo",
                "Loop" to "@@@LINK=Loop",
            ),
        )
        assertEquals(ImportResult.Success("M", 3), r)
        assertEquals("Hauses|house", html(src, "hauses"))
        assertEquals("Häuser|house", html(src, "häuser"))
        assertEquals(null, html(src, "waise"))
        assertEquals(null, html(src, "loop"))
    }

    @Test fun atMostFiveHops() {
        val chain = (1..6).map { "L$it" to "@@@LINK=" + (if (it == 6) "Haus" else "L${it + 1}") }
        val (_, src) = import(chain + ("Haus" to "house"))
        assertEquals("L1 needs six hops", null, html(src, "l1"))
        assertEquals("L2|house", html(src, "l2"))
        assertEquals("L6|house", html(src, "l6"))
    }

    @Test fun caseVariantLinkToItselfIsNotDuplicated() {
        val (r, src) = import(listOf("Haus" to "house", "haus" to "@@@LINK=Haus"))
        assertEquals(ImportResult.Success("M", 1), r)
        assertEquals("Haus|house", html(src, "haus"))
    }

    @Test fun linkToMultipleEntriesCopiesEach() {
        val (_, src) = import(listOf("Bank" to "bench", "Bank" to "bank", "Bänke" to "@@@LINK=Bank"))
        assertEquals("Bänke|<div>bench</div><hr><div>bank</div>", html(src, "bänke"))
    }
}
