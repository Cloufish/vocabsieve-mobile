package app.vsmobile.epub

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Small EPUBs built in memory. */
internal fun zipOf(vararg files: Pair<String, Any>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, content) in files) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(if (content is ByteArray) content else content.toString().toByteArray())
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

internal const val CONTAINER = """<?xml version="1.0"?><container><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""

internal fun sampleEpub(cover: ByteArray = byteArrayOf(1, 2, 3)): ByteArray = zipOf(
    "mimetype" to "application/epub+zip",
    "META-INF/container.xml" to CONTAINER,
    "OEBPS/content.opf" to """<?xml version="1.0" encoding="UTF-8"?>
        <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
          <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
            <dc:title>Der kleine Prinz</dc:title><dc:creator>Antoine de Saint-Exupéry</dc:creator>
          </metadata>
          <manifest>
            <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
            <item id="cov" href="images/cover%20art.jpg" media-type="image/jpeg" properties="cover-image"/>
            <item id="title" href="text/title.xhtml" media-type="application/xhtml+xml"/>
            <item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
            <item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
          </manifest>
          <spine><itemref idref="title"/><itemref idref="c1"/><itemref idref="c2"/></spine>
        </package>""",
    "OEBPS/nav.xhtml" to """<html><body><nav epub:type="toc"><ol>
        <li><a href="text/ch1.xhtml">Erstes Kapitel</a></li><li><a href="text/ch2.xhtml#start">Zweites <b>Kapitel</b></a></li>
        </ol></nav></body></html>""",
    "OEBPS/images/cover art.jpg" to cover,
    "OEBPS/text/title.xhtml" to """<html><head><title>x</title></head><body><img src="../images/cover art.jpg"/></body></html>""",
    "OEBPS/text/ch1.xhtml" to """<?xml version="1.0" encoding="utf-8"?><html><head><style>p { color: red }</style></head><body>
        <h1>I</h1>
        <p>Als ich <i>sechs</i> Jahre alt war,&nbsp;sah ich einmal
        ein prächtiges Bild.</p>
        <p>Es stellte eine Riesenschlange dar.<br/>Hier ist die Kopie.</p>
        <p>   </p>
        </body></html>""",
    "OEBPS/text/ch2.xhtml" to """<html><body><div><span>Ich habe also</span> die Zeichnung gezeigt &amp; gefragt.</div></body></html>""",
)

class EpubTest {
    private fun parse(bytes: ByteArray) = parseEpub { bytes.inputStream() }

    @Test fun readsTitleAuthorAndTheSpineAsChaptersOfParagraphs() {
        val doc = parse(sampleEpub())
        assertEquals("Der kleine Prinz", doc.title)
        assertEquals("Antoine de Saint-Exupéry", doc.author)
        // The image-only title page has no text: no chapter.
        assertEquals(listOf("Erstes Kapitel", "Zweites Kapitel"), doc.chapters.map { it.title })
        assertEquals(
            listOf("I", "Als ich sechs Jahre alt war, sah ich einmal ein prächtiges Bild.", "Es stellte eine Riesenschlange dar.", "Hier ist die Kopie."),
            doc.chapters[0].paragraphs,
        )
        assertEquals(listOf("Ich habe also die Zeichnung gezeigt & gefragt."), doc.chapters[1].paragraphs)
    }

    @Test fun theReadingsPrintedAboveJapaneseWordsAreLeftOut() {
        val doc = parse(zipOf(
            "META-INF/container.xml" to CONTAINER,
            "OEBPS/content.opf" to """<package><manifest><item id="a" href="a.html"/></manifest><spine><itemref idref="a"/></spine></package>""",
            "OEBPS/a.html" to "<p><ruby>学校<rp>(</rp><rt>がっこう</rt><rp>)</rp></ruby>で\n<ruby>食<rt>た</rt></ruby>べました。</p>",
        ))
        assertEquals(listOf("学校で食べました。"), doc.chapters.single().paragraphs)
    }

    @Test fun findsTheCoverImage() {
        val bytes = sampleEpub(cover = byteArrayOf(9, 8, 7))
        val doc = parse(bytes)
        assertEquals("OEBPS/images/cover art.jpg", doc.coverPath)
        assertArrayEquals(byteArrayOf(9, 8, 7), readEpubCover({ bytes.inputStream() }, doc))
    }

    @Test fun anEpub2BookUsesItsNcxForTitles() {
        val bytes = zipOf(
            "META-INF/container.xml" to CONTAINER,
            "OEBPS/content.opf" to """<package><metadata/><manifest>
                <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                <item id="a" href="a.html" media-type="application/xhtml+xml"/></manifest>
                <spine toc="ncx"><itemref idref="a"/></spine></package>""",
            "OEBPS/toc.ncx" to """<ncx><navMap><navPoint id="p"><navLabel><text>Prolog</text></navLabel><content src="a.html"/></navPoint></navMap></ncx>""",
            "OEBPS/a.html" to "<html><body><p>Hallo Welt.</p></body></html>",
        )
        val doc = parse(bytes)
        assertEquals(listOf("Prolog"), doc.chapters.map { it.title })
        assertNull(doc.title)
        assertNull(doc.coverPath)
    }

    @Test fun aChapterWithoutTocEntryIsNamedByItsHeadingOrFirstWords() {
        val bytes = zipOf(
            "META-INF/container.xml" to CONTAINER,
            "OEBPS/content.opf" to """<package><manifest><item id="a" href="a.html"/><item id="b" href="b.html"/></manifest><spine><itemref idref="a"/><itemref idref="b"/></spine></package>""",
            "OEBPS/a.html" to "<html><body><h2>Kapitel <em>eins</em></h2><p>Text.</p></body></html>",
            "OEBPS/b.html" to "<html><body><p>Nur ein Absatz ohne Überschrift.</p></body></html>",
        )
        assertEquals(listOf("Kapitel eins", "Nur ein Absatz ohne Überschrift."), parse(bytes).chapters.map { it.title })
    }

    @Test fun drmProtectedBooksSaySo() {
        val bytes = zipOf(
            "META-INF/container.xml" to CONTAINER,
            "META-INF/encryption.xml" to """<encryption><EncryptedData><CipherData><CipherReference URI="OEBPS/a.html"/></CipherData></EncryptedData></encryption>""",
            "OEBPS/content.opf" to """<package><manifest><item id="a" href="a.html"/></manifest><spine><itemref idref="a"/></spine></package>""",
            "OEBPS/a.html" to "garbage",
        )
        val e = assertThrows(EpubException::class.java) { parse(bytes) }
        assertTrue(e.message!!.contains("DRM"))
    }

    @Test fun obfuscatedFontsAreNotDrm() {
        val bytes = zipOf(
            "META-INF/container.xml" to CONTAINER,
            "META-INF/encryption.xml" to """<encryption><EncryptedData><CipherData><CipherReference URI="OEBPS/font.otf"/></CipherData></EncryptedData></encryption>""",
            "OEBPS/content.opf" to """<package><manifest><item id="a" href="a.html"/></manifest><spine><itemref idref="a"/></spine></package>""",
            "OEBPS/a.html" to "<p>Lesbar.</p>",
        )
        assertEquals(listOf("Lesbar."), parse(bytes).chapters.single().paragraphs)
    }

    @Test fun notAZipOrNoContainerIsAMessageNotACrash() {
        assertThrows(EpubException::class.java) { parse("plain text".toByteArray()) }
        assertThrows(EpubException::class.java) { parse(zipOf("a.txt" to "x")) }
    }

    @Test fun pathsResolveRelativeToTheirFolder() {
        assertEquals("OEBPS/images/a b.jpg", resolvePath("OEBPS/text/", "../images/a%20b.jpg#x"))
        assertEquals("c.html", resolvePath("", "./c.html"))
    }

    @Test fun theDeclaredEncodingIsUsed() {
        val latin1 = """<?xml version="1.0" encoding="ISO-8859-1"?><p>Grüße</p>""".toByteArray(Charsets.ISO_8859_1)
        assertEquals(listOf("Grüße"), paragraphsOf(decodeText(latin1)))
    }

    @Test fun theCoverIsFoundFromThePackageFileAlone() {
        assertArrayEquals(byteArrayOf(9, 8), readEpubCover { sampleEpub(byteArrayOf(9, 8)).inputStream() })
        assertNull(readEpubCover { "plain text".byteInputStream() })
    }

    @Test fun backslashFolderSeparatorsAreRead() {
        val bytes = zipOf(
            "META-INF\\container.xml" to CONTAINER,
            "OEBPS\\content.opf" to """<package><manifest><item id="a" href="a.html"/></manifest><spine><itemref idref="a"/></spine></package>""",
            "OEBPS\\a.html" to "<p>Geht auch.</p>",
        )
        assertEquals(listOf("Geht auch."), parse(bytes).chapters.single().paragraphs)
    }

    @Test fun anEpubsIsbnsAreReadFromItsIdentifiers() {
        val opf = """<package xmlns="http://www.idpf.org/2007/opf" version="2.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">
            <dc:title>1984</dc:title><dc:identifier id="uid">urn:uuid:0b1c2d3e-0000-4000-8000-000000000001</dc:identifier>
            <dc:identifier opf:scheme="ISBN">978-0-451-52493-5</dc:identifier><dc:identifier>urn:isbn:0306406152</dc:identifier>
            <dc:identifier opf:scheme="ISBN">9780451524935</dc:identifier></metadata><manifest/><spine/></package>"""
        val epub = zipOf("META-INF/container.xml" to CONTAINER, "OEBPS/content.opf" to opf)
        assertEquals(listOf("9780451524935", "9780306406157"), readEpubInfo { epub.inputStream() }?.isbns)
    }

    @Test fun theTitleAndAuthorAreReadFromThePackageFileAlone() {
        assertEquals(EpubInfo("Der kleine Prinz", "Antoine de Saint-Exupéry"), readEpubInfo { sampleEpub().inputStream() })
        assertNull(readEpubInfo { "plain text".byteInputStream() })
    }
}
