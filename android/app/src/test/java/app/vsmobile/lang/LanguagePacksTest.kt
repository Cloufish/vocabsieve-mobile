package app.vsmobile.lang

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.LinkedHashSet
import java.util.Locale
import java.util.zip.GZIPOutputStream

class LanguagePacksTest {
    @get:Rule val tmp = TemporaryFolder()

    private val sample = "\uFEFFaller\tvais\r\naller\tva\r\n\r\nno tab here\r\nAller\tALLONS\r\n" +
        "être\tsuis\r\nêtre\test\r\nêtre\tÊtes\r\nzèbre\tzèbre\r\nvoir\tvois\r\nvoir\tvois\r\n" +
        "avoir\tai\r\n\u00A0voir\u00A0\t\u00A0vu\u00A0\r\nœuvre\tœuvres\r\nstraße\tstraßen\r\n\tleer\r\nx\t\r\n"

    private class FakeHttp(val body: () -> InputStream) : PackHttp {
        var length = -1L
        val urls = mutableListOf<String>()
        override fun open(url: String): PackBody { urls += url; return PackBody(body(), length) }
    }

    private fun packs(http: PackHttp, onChanged: (String) -> Unit = {}) =
        LanguagePacks(tmp.root, http, onChanged)

    /** The BuildLemmas.java algorithm, verbatim, over Strings. */
    private fun reference(text: String): ByteArray {
        val map = HashMap<String, LinkedHashSet<String>>()
        var first = true
        for (l in Regex("\r\n|\r|\n").split(text).let { if (it.lastOrNull() == "") it.dropLast(1) else it }) {
            var line = l
            if (first) { first = false; if (line.startsWith("\uFEFF")) line = line.substring(1) }
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val lemma = line.substring(0, tab).trim { it <= ' ' }
            val form = line.substring(tab + 1).trim { it <= ' ' }.lowercase(Locale.ROOT)
            if (lemma.isEmpty() || form.isEmpty() || form == lemma) continue
            map.getOrPut(form) { LinkedHashSet() }.add(lemma)
        }
        val forms = map.keys.sortedWith { a, b ->
            java.util.Arrays.compareUnsigned(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
        }
        val out = java.io.ByteArrayOutputStream()
        val gz = object : GZIPOutputStream(out) { init { def.setLevel(9) } }
        gz.writer(Charsets.UTF_8).use { w ->
            for (f in forms) { w.write(f); w.write("\t"); w.write(map[f]!!.joinToString("|")); w.write("\n") }
        }
        return out.toByteArray()
    }

    @Test fun downloadInstallsPackAndLemmatizes() = runBlocking {
        val changed = mutableListOf<String>()
        val http = FakeHttp { ByteArrayInputStream(sample.toByteArray()) }
        val p = packs(http) { changed += it }
        assertFalse(p.installed("fr"))
        assertEquals(PackState.NotInstalled, p.state.value["fr"])
        val progress = mutableListOf<Long>()
        assertTrue(p.download("fr") { progress += it }.isSuccess)
        assertEquals(listOf("https://raw.githubusercontent.com/michmech/lemmatization-lists/master/lemmatization-fr.txt"), http.urls)
        assertTrue(p.installed("fr"))
        assertEquals(File(tmp.root, "lang/lemmas-fr.bin"), p.file("fr"))
        assertEquals(PackState.Installed, p.state.value["fr"])
        assertEquals(listOf("fr"), changed)
        assertTrue(progress.isNotEmpty())
        val l = Lemmatizer { p.file("fr").inputStream() }
        assertEquals(listOf("aller"), l.lemmas("vais"))
        assertEquals(listOf("Aller"), l.lemmas("ALLONS"))
        assertEquals(listOf("être"), l.lemmas("êtes"))
        assertEquals(emptyList<String>(), l.lemmas("zèbre"))
        assertEquals(File(tmp.root, "lang").list()!!.toList(), listOf("lemmas-fr.bin"))
    }

    @Test fun failingStreamLeavesNothingAndReportsFailed() = runBlocking {
        val changed = mutableListOf<String>()
        val http = FakeHttp {
            object : InputStream() {
                val src = ByteArrayInputStream(sample.toByteArray())
                var n = 0
                override fun read(): Int = if (++n > 40) throw IOException("boom") else src.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val r = src.read(b, off, minOf(len, 16))
                    n += 16
                    if (n > 40) throw IOException("boom")
                    return r
                }
            }
        }
        val p = packs(http) { changed += it }
        val r = p.download("es") {}
        assertTrue(r.isFailure)
        assertFalse(p.installed("es"))
        val leftovers = File(tmp.root, "lang").list()?.toList() ?: emptyList()
        assertEquals(emptyList<String>(), leftovers)
        val s = p.state.value["es"]
        assertTrue(s is PackState.Failed)
        assertTrue((s as PackState.Failed).message.contains("boom"))
        assertEquals(emptyList<String>(), changed)
    }

    @Test fun openFailureAndEmptyAndUnsupportedAreFailures() = runBlocking {
        val p = packs(FakeHttp { throw IOException("HTTP 404") })
        assertTrue(p.download("it") {}.isFailure)
        assertTrue(p.state.value["it"] is PackState.Failed)
        val empty = packs(FakeHttp { ByteArrayInputStream("<html>nope</html>".toByteArray()) })
        assertTrue(empty.download("ru") {}.isFailure)
        assertFalse(empty.installed("ru"))
        assertTrue(empty.download("de") {}.isFailure)
        assertTrue(empty.download("../x") {}.isFailure)
        assertFalse(File(tmp.root, "lang").exists() && File(tmp.root, "lang").list()!!.isNotEmpty())
    }

    @Test fun builtFileMatchesBuildLemmasByteForByte() = runBlocking {
        val p = packs(FakeHttp { ByteArrayInputStream(sample.toByteArray()) })
        assertTrue(p.download("fr") {}.isSuccess)
        assertArrayEquals(reference(sample), p.file("fr").readBytes())
    }

    @Test fun largerInputMatchesToo() = runBlocking {
        val rnd = java.util.Random(7)
        val words = listOf("é", "e", "ß", "ss", "Ab", "ab", "zz", "ж", "я", "x")
        val sb = StringBuilder()
        repeat(5000) {
            val lemma = words[rnd.nextInt(words.size)] + rnd.nextInt(300)
            val form = words[rnd.nextInt(words.size)] + words[rnd.nextInt(words.size)] + rnd.nextInt(800)
            sb.append(lemma).append('\t').append(form).append('\n')
        }
        val text = sb.toString()
        val p = packs(FakeHttp { ByteArrayInputStream(text.toByteArray()) })
        assertTrue(p.download("ru") {}.isSuccess)
        assertArrayEquals(reference(text), p.file("ru").readBytes())
    }

    @Test fun deleteRemovesPackAndInvalidates() = runBlocking {
        val changed = mutableListOf<String>()
        val p = packs(FakeHttp { ByteArrayInputStream(sample.toByteArray()) }) { changed += it }
        p.download("fr") {}
        p.delete("fr")
        assertFalse(p.installed("fr"))
        assertEquals(PackState.NotInstalled, p.state.value["fr"])
        assertEquals(listOf("fr", "fr"), changed)
    }

    @Test fun existingFileIsReportedInstalledOnStart() {
        File(tmp.root, "lang").mkdirs()
        FileOutputStream(File(tmp.root, "lang/lemmas-it.bin")).use { it.write(1) }
        assertEquals(PackState.Installed, packs(FakeHttp { throw IOException() }).state.value["it"])
    }

    @Test fun deleteDuringDownloadWaitsAndEndsConsistent() = runBlocking {
        val opened = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val http = FakeHttp {
            object : InputStream() {
                val src = ByteArrayInputStream(sample.toByteArray())
                override fun read(): Int { opened.countDown(); release.await(); return src.read() }
                override fun read(b: ByteArray, off: Int, len: Int): Int { opened.countDown(); release.await(); return src.read(b, off, len) }
            }
        }
        val p = packs(http)
        val d = async(Dispatchers.IO) { p.download("fr") {} }
        opened.await()
        assertTrue(p.download("fr") {}.isFailure) // second download while one runs
        val del = async(Dispatchers.IO) { p.delete("fr") }
        delay(100)
        assertTrue(del.isActive) // waits for the download
        release.countDown()
        assertTrue(d.await().isSuccess)
        del.await()
        assertFalse(p.installed("fr"))
        assertEquals(PackState.NotInstalled, p.state.value["fr"])
        assertEquals(emptyList<String>(), File(tmp.root, "lang").list()!!.toList())
    }

    @Test fun failedRedownloadKeepsInstalledPack() = runBlocking {
        var fail = false
        val p = packs(FakeHttp { if (fail) throw IOException("HTTP 500") else ByteArrayInputStream(sample.toByteArray()) })
        p.download("fr") {}
        val before = p.file("fr").readBytes()
        fail = true
        assertTrue(p.download("fr") {}.isFailure)
        assertEquals(PackState.Installed, p.state.value["fr"])
        assertArrayEquals(before, p.file("fr").readBytes())
        assertEquals(listOf("lemmas-fr.bin"), File(tmp.root, "lang").list()!!.toList())
    }

    @Test fun knownContentLengthStillMatches() = runBlocking {
        val bytes = sample.toByteArray()
        for (len in listOf(bytes.size.toLong(), 10L)) {
            val http = FakeHttp { ByteArrayInputStream(bytes) }.also { it.length = len }
            val p = packs(http)
            assertTrue(p.download("it") {}.isSuccess)
            assertArrayEquals(reference(sample), p.file("it").readBytes())
        }
    }

    @Test fun hugeContentLengthDoesNotPreSizeTheBuffer() = runBlocking {
        val http = FakeHttp { ByteArrayInputStream(sample.toByteArray()) }.also { it.length = 3_000_000_000L }
        val p = packs(http)
        assertTrue(p.download("it") {}.isSuccess)
        assertArrayEquals(reference(sample), p.file("it").readBytes())
    }
}
