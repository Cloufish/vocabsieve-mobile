package app.vsmobile.tracking

import app.vsmobile.dict.HttpStream
import app.vsmobile.dict.StreamResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** The lists the app downloads, as they are in the repository. */
internal val COGNATE_LISTS = File("../../data/cognates")

class CognatesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val urls = mutableListOf<String>()

    /** Serves [body] for any address. */
    private fun http(code: Int = 200, body: () -> ByteArray) = object : HttpStream {
        override suspend fun open(url: String, timeoutMs: Int): StreamResponse { urls += url; return StreamResponse(code, body().inputStream()) }
    }
    private fun list(lang: String) = File(COGNATE_LISTS, "cognates-$lang.bin").readBytes()

    @Test fun realTables() = runBlocking {
        val c = Cognates(COGNATE_LISTS)
        assertTrue(c.isCognate("de", "tragisch", listOf("en")))
        assertFalse(c.isCognate("de", "tragisch", listOf("ja")))
        assertTrue(c.isCognate("de", "haus", listOf("en")))
        assertTrue(c.isCognate("de", "haus", listOf("ja", "nl")))
        assertTrue(c.isCognate("fr", "tragique", listOf("en")))
        assertFalse(c.isCognate("de", "haus", emptyList()))
        assertFalse(c.isCognate("de", "xyzzyqq", listOf("en")))
    }

    @Test fun languageWithoutATableIsNeverACognate() = runBlocking {
        val c = Cognates(COGNATE_LISTS)
        assertFalse(c.isCognate("pl", "dom", listOf("en")))
        assertFalse(c.isCognate("ja", "犬", listOf("en")))
    }

    @Test fun aListWorksOnceDownloadedAndIsGoneOnceDeleted() = runBlocking {
        val c = Cognates(tmp.root, http { list("de") })
        assertFalse(c.installed("de"))
        assertFalse(c.isCognate("de", "tragisch", listOf("en")))
        assertTrue(c.download("de").getOrThrow() > 10_000)
        assertEquals("https://raw.githubusercontent.com/Cloufish/vocabsieve-mobile/main/data/cognates/cognates-de.bin", urls.single())
        assertTrue(c.installed("de"))
        assertFalse(c.installed("fr"))
        assertEquals(1, c.version.value)
        assertTrue(c.isCognate("de", "tragisch", listOf("en")))
        c.delete("de")
        assertFalse(c.installed("de"))
        assertFalse(c.isCognate("de", "tragisch", listOf("en")))
        assertEquals(2, c.version.value)
    }

    @Test fun aBadDownloadKeepsTheListThatIsThere() = runBlocking {
        Cognates(tmp.root, http { list("de") }).download("de").getOrThrow()
        suspend fun failure(h: HttpStream) = Cognates(tmp.root, h).run { download("de").exceptionOrNull()?.message.also { assertTrue(isCognate("de", "tragisch", listOf("en"))) } }
        assertEquals("Download failed (HTTP 404)", failure(http(404) { ByteArray(0) }))
        assertEquals(Cognates.NOT_COGNATES_MESSAGE, failure(http { "<html>".toByteArray() }))
        assertEquals(Cognates.NOT_COGNATES_MESSAGE, failure(http { list("de").copyOf(5_000) })) // cut off
        assertEquals("offline", failure(object : HttpStream { override suspend fun open(url: String, timeoutMs: Int) = throw IOException("offline") }))
        assertEquals(listOf("cognates-de.bin"), tmp.root.list()!!.toList())
    }
}
