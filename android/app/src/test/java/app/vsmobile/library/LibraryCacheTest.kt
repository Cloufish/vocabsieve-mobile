package app.vsmobile.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private val books = listOf(
        Book(
            "b1", "Author - Title",
            listOf(Chapter("01", "content://a/01.mp3", "content://a/01.srt", TranscriptStatus.READY), Chapter("02", "content://a/02.mp3", null, TranscriptStatus.MISSING)),
            coverUri = null,
            collection = CollectionRef("c", "Series", "content://a/cover.jpg"),
        ),
        Book("b2", "Other", emptyList(), coverUri = "content://b/cover.jpg"),
        Book("content://root/Momo.epub", "Momo", emptyList(), null, epubUri = "content://root/Momo.epub"),
    )
    private val japanese = listOf(Book("j1", "ノルウェイの森", emptyList(), null))

    @Test fun booksSurviveARoundTrip() {
        val cache = LibraryCache(tmp.newFolder("lib"))
        cache.write(listOf("content://root"), books)
        assertEquals(books, cache.read(listOf("content://root")))
    }

    @Test fun otherRootsGetNothing() {
        val cache = LibraryCache(tmp.newFolder("lib"))
        cache.write(listOf("content://root"), books)
        assertNull(cache.read(listOf("content://other")))
    }

    @Test fun eachSetOfFoldersKeepsItsOwnScanSoSwitchingProfilesBackAndForthHitsBoth() {
        val cache = LibraryCache(tmp.newFolder("lib"))
        cache.write(listOf("content://german"), books)
        cache.write(listOf("content://japanese"), japanese)
        assertEquals(books, cache.read(listOf("content://german")))
        assertEquals(japanese, cache.read(listOf("content://japanese")))
    }

    @Test fun onlyTheMostRecentlyWrittenSetsAreKept() {
        val dir = tmp.newFolder("lib")
        val cache = LibraryCache(dir)
        cache.write(listOf("content://0"), japanese)
        dir.listFiles()!!.single().setLastModified(1_000L)
        for (i in 1..LibraryCache.MAX_ENTRIES) cache.write(listOf("content://$i"), japanese)
        assertEquals(LibraryCache.MAX_ENTRIES, dir.listFiles()!!.size)
        assertNull(cache.read(listOf("content://0")))
        assertEquals(japanese, cache.read(listOf("content://${LibraryCache.MAX_ENTRIES}")))
    }

    @Test fun theOldSingleCacheFileStillServesItsFolders() {
        val legacy = tmp.newFile("library-cache.json").apply { writeText(LibraryCache.encode(listOf("content://root"), books)) }
        val cache = LibraryCache(tmp.newFolder("lib"), legacy)
        assertEquals(books, cache.read(listOf("content://root")))
        assertNull(cache.read(listOf("content://other")))
    }

    @Test fun aMissingOrBrokenFileGivesNothing() {
        val dir = tmp.newFolder("lib")
        assertNull(LibraryCache(dir).read(emptyList()))
        val cache = LibraryCache(dir)
        cache.write(listOf("content://root"), books)
        dir.listFiles()!!.single().writeText("{not json")
        assertNull(cache.read(listOf("content://root")))
    }
}
