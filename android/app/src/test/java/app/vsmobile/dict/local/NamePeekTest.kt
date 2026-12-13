package app.vsmobile.dict.local

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NamePeekTest {
    private fun peek(format: String, vararg files: Pair<String, ByteArray>, base: String = "base"): String {
        val m = files.toMap()
        return NamePeek.peek(ImportPlan(format, { error("unused") }, files.map { it.first }, base)) { ByteArrayInputStream(m.getValue(it)) }
    }

    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Test fun starDictBookname() {
        val ifo = "StarDict's dict ifo file\nversion=2.4.2\nbookname=Duden Test\nwordcount=1\n"
        assertEquals("Duden Test", peek("stardict", "x.ifo" to ifo.toByteArray(), "x.idx" to ByteArray(0)))
        assertEquals("base", peek("stardict", "x.ifo" to "StarDict's dict ifo file\nversion=2.4.2\n".toByteArray()))
    }

    @Test fun dslNameUtf8AndUtf16AndDz() {
        val text = "#NAME \"My DSL\"\n#INDEX_LANGUAGE \"German\"\nword\n [m1]x[/m]\n"
        assertEquals("My DSL", peek("dsl", "a.dsl" to text.toByteArray()))
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        assertEquals("My DSL", peek("dsl", "a.dsl" to utf16))
        assertEquals("My DSL", peek("dsl", "a.dsl.dz" to gz(text.toByteArray())))
        assertEquals("base", peek("dsl", "a.dsl" to "word\n x\n".toByteArray()))
    }

    @Test fun yomitanTitleFromIndexJson() {
        val zip = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z ->
                z.putNextEntry(ZipEntry("index.json")); z.write("""{"title":"JMdict Test","format":3}""".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("term_bank_1.json")); z.write("[]".toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertEquals("JMdict Test", peek("yomitan", "b.zip" to zip))
    }

    @Test fun mdxTitleFromHeader() {
        val mdx = MdxWriter(title = "Deutsch &amp; Test").build(listOf("a" to "b"))
        assertEquals("Deutsch & Test", peek("mdx", "y.mdx" to mdx, "y.mdd" to ByteArray(0)))
        assertEquals("base", peek("mdx", "y.mdx" to MdxWriter(title = "Title (No HTML code allowed)").build(listOf("a" to "b"))))
    }

    @Test fun jsonAndCsvUseTheBaseName() {
        assertEquals("base", peek("json", "a.json" to "{}".toByteArray()))
        assertEquals("base", peek("csv", "a.csv" to "a,b".toByteArray()))
    }

    @Test fun failuresFallBackToTheBaseName() {
        assertEquals("base", peek("mdx", "y.mdx" to ByteArray(3)))
        assertEquals("base", peek("yomitan", "b.zip" to "not a zip".toByteArray()))
        assertEquals("base", peek("dsl", "a.dsl.dz" to "not gzip".toByteArray()))
        val boom = NamePeek.peek(ImportPlan("stardict", { error("x") }, listOf("x.ifo"), "base")) { throw IOException("gone") }
        assertEquals("base", boom)
    }

    @Test fun yomitanGivesUpAfterSixteenEntriesBeforeIndex() {
        val zip = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z ->
                for (i in 0 until 20) { z.putNextEntry(ZipEntry("term_bank_$i.json")); z.write("[]".toByteArray()); z.closeEntry() }
                z.putNextEntry(ZipEntry("index.json")); z.write("""{"title":"Late"}""".toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertEquals("base", peek("yomitan", "b.zip" to zip))
    }
}
