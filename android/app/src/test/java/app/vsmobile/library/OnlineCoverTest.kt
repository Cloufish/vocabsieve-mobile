package app.vsmobile.library

import app.vsmobile.epub.EpubInfo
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

    @Test fun anEbookIsSearchedByItsOwnTitleAndAuthorInBookStoresNeverPodcasts() = runTest {
        val http = FakeHttp(mapOf(
            "media=" to """{"resultCount":0,"results":[]}""",
            "openlibrary.org/search" to """{"docs":[{"cover_i":777,"title":"Lesebuch"}]}""",
        ))
        onlineCover("lesebuch_v2", tmp.root, "k", http, ebookInfo = { EpubInfo("Lesebuch", "Max Muster") })!!
        val searches = http.requests.filter { "search" in it }
        assert(searches.first().let { "media=ebook" in it && "term=Lesebuch+Max+Muster" in it }) { searches.toString() }
        assert(searches.none { "media=podcast" in it }) { searches.toString() }
        assert(searches.none { "lesebuch" in it }) { searches.toString() }
        assertEquals("https://covers.openlibrary.org/b/id/777-L.jpg?default=false", http.requests.last())
    }

    @Test fun anEbooksMetadataIsReadOnlyWhenTheCacheHasNoAnswer() = runTest {
        val http = FakeHttp(mapOf("media=ebook" to """{"results":[{"trackName":"Der kleine Prinz","artworkUrl100":"https://x/100x100bb.jpg"}]}"""))
        var reads = 0
        val info: suspend () -> EpubInfo? = { reads++; EpubInfo("Der kleine Prinz", null) }
        val f = onlineCover("prinz", tmp.root, "k", http, ebookInfo = info)!!
        assertEquals(f, onlineCover("prinz", tmp.root, "k", http, ebookInfo = info))
        assertEquals(1, reads)
    }

    @Test fun anEbookDoesNotReuseACoverGuessedFromItsFileName() = runTest {
        // Earlier versions searched by the file name and cached what they found under the book's key.
        val http = FakeHttp(mapOf("media=" to """{"results":[]}""", "openlibrary" to """{"docs":[]}"""))
        val old = onlineCover("lesebuch_v2", tmp.root, "k", FakeHttp(mapOf("media=audiobook" to """{"results":[{"artworkUrl100":"https://x/100x100bb.jpg"}]}""")))
        assert(old != null)
        assertNull(onlineCover("lesebuch_v2", tmp.root, "k", http, ebookInfo = { EpubInfo("Lesebuch", null) }))
        assert(http.requests.isNotEmpty())
    }

    @Test fun ebookQueriesPreferItsOwnTitleAndAuthor() {
        assertEquals(
            listOf("Der kleine Prinz Antoine de Saint-Exupéry", "Der kleine Prinz"),
            ebookCoverQueries(EpubInfo("Der kleine Prinz", "Antoine de Saint-Exupéry"), "kleiner_prinz", null),
        )
        assertEquals(listOf("Der kleine Prinz"), ebookCoverQueries(EpubInfo("Der kleine Prinz", null), "x", null))
        // No title of its own: the file name, as for audiobooks.
        assertEquals(listOf("lesebuch v2"), ebookCoverQueries(null, "lesebuch_v2", null))
        assertEquals(listOf("Die Tribute von Panem Band 1", "Band 1"), ebookCoverQueries(EpubInfo(null, "S. Collins"), "Band 1", "Die Tribute von Panem"))
    }

    @Test fun anEbookTakesOnlyAResultThatNamesTheBook() = runTest {
        val http = FakeHttp(mapOf("media=ebook" to """{"results":[
            {"trackName":"Das dicke Ding","artworkUrl100":"https://x/wrong/100x100bb.jpg"},
            {"trackName":"Das dicke Buch: Roman","artworkUrl100":"https://x/right/100x100bb.jpg"}]}"""))
        onlineCover("dickes_buch", tmp.root, "k", http, ebookInfo = { EpubInfo("Das dicke Buch", "Test") })!!
        assertEquals("https://x/right/600x600bb.jpg", http.requests.last())
    }

    @Test fun anEbookWithoutAMatchingResultGetsNoCover() = runTest {
        // Stores answer a generic title with whatever comes closest: another book's cover is worse than none.
        val http = FakeHttp(mapOf(
            "media=ebook" to """{"results":[{"trackName":"Lesestufen: Der große Freundinnen-Test","artworkUrl100":"https://x/100x100bb.jpg"}]}""",
            "media=audiobook" to """{"results":[{"collectionName":"Lesen lernen","artworkUrl100":"https://x/100x100bb.jpg"}]}""",
            "openlibrary.org/search" to """{"docs":[{"cover_i":5,"title":"Lesestunde"}]}""",
        ))
        assertNull(onlineCover("lesebuch_v2", tmp.root, "k", http, ebookInfo = { EpubInfo("Lesebuch", "Test") }))
        assert(http.requests.none { "100x100" in it || "600x600" in it || "covers.openlibrary" in it }) { http.requests.toString() }
    }

    @Test fun aStoreNameNamesTheBookWhenItHasEveryWordOfItsTitle() {
        assert(namesTheBook("Der kleine Prinz", "Der kleine Prinz: Mit Zeichnungen des Verfassers"))
        assert(namesTheBook("1984", "1984 (German Edition)"))
        assert(namesTheBook("Über das Meer", "Uber das Meer"))
        // A subtitle after a colon isn't needed.
        assert(namesTheBook("Der Process: Roman", "Der Process"))
        assert(!namesTheBook("Das dicke Buch", "Das dicke Ding"))
        assert(!namesTheBook("Lesebuch", "Lesestufen: Der große Freundinnen-Test"))
    }
}
