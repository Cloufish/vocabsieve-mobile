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

    @Test fun booksSurviveARoundTrip() {
        val cache = LibraryCache(tmp.newFile("lib.json"))
        cache.write(listOf("content://root"), books)
        assertEquals(books, cache.read(listOf("content://root")))
    }

    @Test fun otherRootsGetNothing() {
        val cache = LibraryCache(tmp.newFile("lib.json"))
        cache.write(listOf("content://root"), books)
        assertNull(cache.read(listOf("content://other")))
    }

    @Test fun aMissingOrBrokenFileGivesNothing() {
        assertNull(LibraryCache(tmp.root.resolve("none.json")).read(emptyList()))
        val f = tmp.newFile("bad.json").apply { writeText("{not json") }
        assertNull(LibraryCache(f).read(emptyList()))
    }
}
