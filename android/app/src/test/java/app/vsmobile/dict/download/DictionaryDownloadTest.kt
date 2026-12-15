package app.vsmobile.dict.download

import app.vsmobile.freq.HttpStream
import app.vsmobile.freq.StreamResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class DictionaryDownloadTest {
    @get:Rule val tmp = TemporaryFolder()

    private val wtyListing = """[
        {"type":"directory","size":0,"path":"latest/dict/de/en/mdict"},
        {"type":"file","size":1554643,"path":"latest/dict/de/en/wty-de-en-ipa.zip"},
        {"type":"file","size":4346058,"path":"latest/dict/de/en/wty-de-en-gloss.zip"},
        {"type":"file","size":17383099,"path":"latest/dict/de/en/wty-de-en.zip"},
        {"type":"file","size":10,"path":"latest/dict/de/en/mdict/wty-de-en.zip"}
    ]"""

    private val freeDictDb = """[
        {"name":"deu-eng","edition":"1.9-fd1","headwords":"517534","releases":[
            {"platform":"src","URL":"https://download.freedict.org/x.src.tar.xz","size":"1","version":"1.9-fd1"},
            {"platform":"stardict","URL":"https://download.freedict.org/dictionaries/deu-eng/1.9-fd1/freedict-deu-eng-1.9-fd1.stardict.tar.xz","size":"36436044","version":"1.9-fd1"}]},
        {"name":"eng-deu","releases":[{"platform":"stardict","URL":"https://download.freedict.org/e.tar.xz","size":"5"}]}
    ]"""

    private class FakeHttp(val pages: Map<String, ByteArray>, val fail: Set<String> = emptySet()) : HttpStream {
        val asked = mutableListOf<String>()
        override suspend fun open(url: String, timeoutMs: Int): StreamResponse {
            synchronized(asked) { asked += url } // find() asks in parallel
            if (fail.any { url.startsWith(it) }) throw IOException("offline")
            val body = pages[url] ?: return StreamResponse(404, ByteArrayInputStream(ByteArray(0)))
            return StreamResponse(200, ByteArrayInputStream(body))
        }
    }

    @Test fun wtyListsTheYomitanFilesFullFirstAndSkipsMdict() {
        val got = DictionaryCatalog.parseWty(wtyListing, "de", "en")
        assertEquals(listOf("wty-de-en.zip", "wty-de-en-gloss.zip", "wty-de-en-ipa.zip"), got.map { it.fileName })
        assertEquals("https://huggingface.co/datasets/daxida/wty-release/resolve/main/latest/dict/de/en/wty-de-en.zip", got.first().url)
        assertEquals(17383099L, got.first().sizeBytes)
        assertEquals("Wiktionary de→en, full entries", got.first().title)
    }

    @Test fun freeDictOffersOnlyTheStarDictReleaseOfThePair() {
        val got = DictionaryCatalog.parseFreeDict(freeDictDb, "deu", "eng").single()
        assertTrue(got.url.endsWith("freedict-deu-eng-1.9-fd1.stardict.tar.xz"))
        assertEquals(36436044L, got.sizeBytes)
        assertEquals(FREEDICT_SOURCE, got.source)
    }

    @Test fun iso3NamesMatchFreeDict() {
        assertEquals("deu", DictionaryCatalog.iso3("de"))
        assertEquals("eng", DictionaryCatalog.iso3("en"))
    }

    @Test fun oneUnreachableSourceDoesNotHideTheOther() = runBlocking {
        val http = FakeHttp(
            mapOf("https://huggingface.co/api/datasets/daxida/wty-release/tree/main/latest/dict/de/en" to wtyListing.toByteArray()),
            fail = setOf("https://freedict.org"),
        )
        val r = DictionaryCatalog(http).find("de", "en")
        assertEquals(3, r.dicts.size) // de/de is missing (404): no error for it
        assertEquals(listOf("FreeDict unreachable: offline"), r.errors)
    }

    @Test fun aTarXzIsUnpackedFlatWithoutTheLicence() = runBlocking {
        val archive = xz(tar("deu-eng/deu-eng.ifo" to "ifo".toByteArray(), "deu-eng/COPYING" to "gpl".toByteArray(), "deu-eng/deu-eng.idx.gz" to ByteArray(700) { 1 }))
        val d = DownloadableDict("FreeDict", FREEDICT_SOURCE, "https://x/f.stardict.tar.xz", "f.stardict.tar.xz", archive.size.toLong())
        val files = DictionaryDownloader(FakeHttp(mapOf(d.url to archive)), tmp.root).fetch(d).getOrThrow()
        assertEquals(listOf("deu-eng.ifo", "deu-eng.idx.gz"), files.map { it.name })
        assertEquals("ifo", files[0].readText())
        assertEquals(700L, files[1].length())
    }

    @Test fun aShortDownloadFailsAndLeavesNothing() = runBlocking {
        val d = DownloadableDict("W", WTY_SOURCE, "https://x/w.zip", "w.zip", 100)
        val r = DictionaryDownloader(FakeHttp(mapOf(d.url to ByteArray(10))), tmp.root).fetch(d)
        assertTrue(r.isFailure)
        assertTrue(tmp.root.listFiles().isNullOrEmpty())
    }

    @Test fun namesFromTheServerCannotLeaveTheFolder() {
        assertEquals("evil.zip", DictionaryDownloader.safeName("../../evil.zip"))
        assertEquals("download", DictionaryDownloader.safeName(".."))
    }

    private fun xz(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> XZOutputStream(o, LZMA2Options()).use { it.write(bytes) } }.toByteArray()

    private fun tar(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, data) in entries) {
            val h = ByteArray(512)
            name.toByteArray().copyInto(h, 0)
            String.format("%011o", data.size).toByteArray().copyInto(h, 124)
            h[156] = '0'.code.toByte()
            "ustar".toByteArray().copyInto(h, 257)
            out.write(h)
            out.write(data)
            out.write(ByteArray(((data.size + 511) / 512 * 512) - data.size))
        }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }
}
