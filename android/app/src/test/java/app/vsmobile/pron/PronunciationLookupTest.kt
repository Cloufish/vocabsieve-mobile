package app.vsmobile.pron

import app.vsmobile.freq.HttpStream
import app.vsmobile.freq.StreamResponse
import app.vsmobile.lang.LemmaPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

private class FakeSource(override val name: String, val answers: Map<String, PronResult>) : PronunciationSource {
    val asked = mutableListOf<String>()
    override suspend fun lookup(term: String, lang: String): PronResult {
        asked += term
        return answers[term] ?: PronResult.NotFound
    }
}

private fun p(source: String, id: String) = Pronunciation(source, "$source · $id", "https://x/$id.ogg", "ogg")

class PronunciationLookupTest {
    @Test fun lemmaFirstQueriesTheLemmaFirstAndStopsAtTheFirstFound() = runBlocking {
        val a = FakeSource("A", mapOf("laufen" to PronResult.Found(listOf(p("A", "1"))), "läuft" to PronResult.Found(listOf(p("A", "2")))))
        val out = PronunciationLookup(listOf(a)).lookup(listOf("A"), "läuft", listOf("laufen"), LemmaPolicy.LEMMA_FIRST, "de")
        assertEquals(listOf("laufen"), a.asked)
        assertEquals(listOf(p("A", "1")), out.items)
    }

    @Test fun triesFurtherFormsOnNotFound() = runBlocking {
        val a = FakeSource("A", mapOf("läuft" to PronResult.Found(listOf(p("A", "2")))))
        val out = PronunciationLookup(listOf(a)).lookup(listOf("A"), "läuft", listOf("laufen"), LemmaPolicy.LEMMA_FIRST, "de")
        assertEquals(listOf("laufen", "läuft"), a.asked)
        assertEquals(listOf(p("A", "2")), out.items)
        assertTrue(out.statuses.isEmpty())
    }

    @Test fun resultsFollowTheEnabledOrderAndOnlyEnabledSourcesAreAsked() = runBlocking {
        val a = FakeSource("A", mapOf("Haus" to PronResult.Found(listOf(p("A", "1")))))
        val b = FakeSource("B", mapOf("Haus" to PronResult.Found(listOf(p("B", "1")))))
        val c = FakeSource("C", mapOf("Haus" to PronResult.Found(listOf(p("C", "1")))))
        val out = PronunciationLookup(listOf(a, b, c)).lookup(listOf("B", "A"), "Haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY, "de")
        assertEquals(listOf("B · 1", "A · 1"), out.items.map { it.label })
        assertTrue(c.asked.isEmpty())
    }

    @Test fun aFailingSourceGivesAStatusAndDoesNotHideTheOthers() = runBlocking {
        val a = FakeSource("A", mapOf("Haus" to PronResult.Unavailable("Needs an API key"), "haus" to PronResult.Found(listOf(p("A", "no")))))
        val b = FakeSource("B", mapOf("Haus" to PronResult.Found(listOf(p("B", "1")))))
        val out = PronunciationLookup(listOf(a, b)).lookup(listOf("A", "B"), "Haus", emptyList(), LemmaPolicy.ORIGINAL_FIRST, "de")
        assertEquals(listOf(p("B", "1")), out.items)
        assertEquals(listOf("A: Needs an API key"), out.statuses)
        assertEquals(listOf("Haus"), a.asked) // an unavailable source is not asked for further forms
    }

    @Test fun aThrowingSourceBecomesAStatus() = runBlocking {
        val boom = object : PronunciationSource {
            override val name = "Boom"
            override suspend fun lookup(term: String, lang: String): PronResult = throw IllegalStateException("kaput")
        }
        val out = PronunciationLookup(listOf(boom)).lookup(listOf("Boom"), "Haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY, "de")
        assertTrue(out.items.isEmpty())
        assertEquals(listOf("Boom: kaput"), out.statuses)
    }
}

class PronunciationDownloadTest {
    private val dir = Files.createTempDirectory("pron").toFile()
    private fun http(code: Int, bytes: ByteArray, urls: MutableList<String> = mutableListOf()) = object : HttpStream {
        override suspend fun open(url: String, timeoutMs: Int): StreamResponse { urls += url; return StreamResponse(code, ByteArrayInputStream(bytes)) }
    }

    @Test fun savesUnderSha1OfTheUrlWithTheExtension() = runBlocking {
        val pr = Pronunciation("Forvo", "l", "https://a/b.ogg", "ogg")
        val f = downloadPronunciation(http(200, byteArrayOf(1, 2, 3)), dir, pr)
        assertEquals(File(File(dir, "pron"), sha1Hex(pr.url) + ".ogg"), f)
        assertEquals(listOf<Byte>(1, 2, 3), f.readBytes().toList())
        assertEquals(40, sha1Hex("x").length)
    }

    @Test fun anHttpErrorFailsAndLeavesNoFile() = runBlocking {
        val pr = Pronunciation("Forvo", "l", "https://a/b.ogg", "ogg")
        try {
            downloadPronunciation(http(404, ByteArray(0)), dir, pr)
            fail()
        } catch (e: IOException) {
            assertTrue(e.message, e.message!!.contains("404"))
        }
        assertTrue(File(dir, "pron").listFiles().orEmpty().isEmpty())
    }

    @Test fun anEmptyBodyFails() = runBlocking {
        val pr = Pronunciation("Forvo", "l", "https://a/b.ogg", "ogg")
        try { downloadPronunciation(http(200, ByteArray(0)), dir, pr); fail() } catch (e: IOException) { assertFalse(e.message.isNullOrBlank()) }
        assertTrue(File(dir, "pron").listFiles().orEmpty().isEmpty())
    }
}
