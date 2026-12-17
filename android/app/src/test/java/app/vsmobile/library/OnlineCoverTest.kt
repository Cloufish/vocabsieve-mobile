package app.vsmobile.library

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class OnlineCoverTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeHttp(val texts: Map<String, String>, val image: ByteArray = ByteArray(500) { 7 }) : CoverHttp {
        val requests = mutableListOf<String>()
        var fail = false
        override suspend fun text(url: String): String? {
            requests += url
            if (fail) throw IOException("offline")
            return texts.entries.firstOrNull { url.contains(it.key) }?.value
        }
        override suspend fun bytes(url: String): ByteArray? { requests += url; return image }
    }

    @Test fun queryDropsBracketsNumbersAndAudiobookWords() {
        assertEquals("Der Marsianer", coverQuery("01 - Der Marsianer (Hörbuch) [2015]"))
        assertEquals("Harry Potter und der Stein der Weisen", coverQuery("Harry_Potter_und_der_Stein_der_Weisen_ungekürzt"))
    }

    @Test fun itunesAudiobookArtworkIsDownloadedAtLargeSize() = runTest {
        val http = FakeHttp(mapOf("media=audiobook" to """{"resultCount":1,"results":[{"artworkUrl100":"https://is1.example/a/100x100bb.jpg"}]}"""))
        val f = onlineCover("Der Marsianer", tmp.root, "book1", http)!!
        assertArrayEquals(http.image, f.readBytes())
        assertEquals("https://is1.example/a/600x600bb.jpg", http.requests.last())
        // Cached: no further requests.
        val before = http.requests.size
        assertEquals(f, onlineCover("Der Marsianer", tmp.root, "book1", http))
        assertEquals(before, http.requests.size)
    }

    @Test fun fallsBackToPodcastThenOpenLibrary() = runTest {
        val http = FakeHttp(mapOf(
            "media=" to """{"resultCount":0,"results":[]}""",
            "openlibrary.org/search" to """{"docs":[{"cover_i":12345}]}""",
        ))
        onlineCover("Something", tmp.root, "k", http)!!
        assertEquals("https://covers.openlibrary.org/b/id/12345-L.jpg?default=false", http.requests.last())
        assert(http.requests.any { "media=podcast" in it })
    }

    @Test fun nothingFoundIsRememberedForAWeek() = runTest {
        var now = 1_000_000_000L
        val http = FakeHttp(mapOf("media=" to """{"results":[]}""", "openlibrary" to """{"docs":[]}"""))
        assertNull(onlineCover("Nope", tmp.root, "k", http) { now })
        val n = http.requests.size
        assertNull(onlineCover("Nope", tmp.root, "k", http) { now + 1000 })
        assertEquals(n, http.requests.size)
        now += 8L * 24 * 3600 * 1000
        assertNull(onlineCover("Nope", tmp.root, "k", http) { now })
        assert(http.requests.size > n)
    }

    @Test fun networkFailureIsNotRemembered() = runTest {
        val http = FakeHttp(mapOf("media=audiobook" to """{"results":[{"artworkUrl100":"https://x/100x100bb.jpg"}]}"""))
        http.fail = true
        assertNull(onlineCover("Der Marsianer", tmp.root, "k", http))
        http.fail = false
        assertEquals(500, onlineCover("Der Marsianer", tmp.root, "k", http)!!.length())
    }

    @Test fun aBookInACollectionIsSearchedWithTheCollectionNameFirst() {
        assertEquals(listOf("Die Tribute von Panem Band 1", "Band 1"), coverQueries("Band 1", "Die Tribute von Panem"))
        // The title already names the series: one search.
        assertEquals(listOf("Harry Potter 1"), coverQueries("Harry Potter 1", "Harry Potter"))
        assertEquals(listOf("Der Marsianer"), coverQueries("Der Marsianer", null))
    }
}
