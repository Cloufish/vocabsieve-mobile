package app.vsmobile.ui.library

import app.vsmobile.library.Book
import app.vsmobile.library.Chapter
import app.vsmobile.library.TranscriptStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryScreenHelpersTest {
    private fun ch(s: TranscriptStatus) = Chapter("c", "m", null, s)

    @Test fun srtSummaryCountsReadyAndStale() {
        val book = Book("id", "t", listOf(ch(TranscriptStatus.READY), ch(TranscriptStatus.STALE), ch(TranscriptStatus.MISSING)), null)
        assertEquals("2 of 3 transcripts, 1 older than the audio", srtSummary(book))
    }

    @Test fun srtSummaryWithoutStale() {
        assertEquals("With transcript", srtSummary(Book("id", "t", listOf(ch(TranscriptStatus.READY)), null)))
        assertEquals("No transcript", srtSummary(Book("id", "t", listOf(ch(TranscriptStatus.MISSING), ch(TranscriptStatus.MISSING)), null)))
    }

    @Test fun initialsTakesFirstTwoWords() {
        assertEquals("HP", initials("harry potter und der stein"))
        assertEquals("K", initials("Kapitel"))
        assertEquals("", initials(""))
    }

    @Test fun tabsSplitNewStartedFinished() {
        val a = Book("a", "A", emptyList(), null); val b = Book("b", "B", emptyList(), null); val c = Book("c", "C", emptyList(), null)
        val states = mapOf(
            "b" to app.vsmobile.data.BookState("b", 0, "x", 5, 1f, false, 0),
            "c" to app.vsmobile.data.BookState("c", 0, "x", 0, 1f, true, 0),
        )
        assertEquals(listOf(a, b, c), filterBooks(listOf(a, b, c), states, LibraryTab.ALL))
        assertEquals(listOf(a), filterBooks(listOf(a, b, c), states, LibraryTab.NEW))
        assertEquals(listOf(b), filterBooks(listOf(a, b, c), states, LibraryTab.STARTED))
        assertEquals(listOf(c), filterBooks(listOf(a, b, c), states, LibraryTab.FINISHED))
    }

    @Test fun startedAndFinishedListMostRecentFirst() {
        val a = Book("a", "A", emptyList(), null); val b = Book("b", "B", emptyList(), null)
        val c = Book("c", "C", emptyList(), null); val d = Book("d", "D", emptyList(), null)
        val states = mapOf(
            "a" to app.vsmobile.data.BookState("a", 0, "x", 5, 1f, false, 100),
            "b" to app.vsmobile.data.BookState("b", 0, "x", 5, 1f, false, 300),
            "c" to app.vsmobile.data.BookState("c", 0, "x", 0, 1f, true, 50),
            "d" to app.vsmobile.data.BookState("d", 0, "x", 0, 1f, true, 70),
        )
        assertEquals(listOf(b, a), filterBooks(listOf(a, b, c, d), states, LibraryTab.STARTED))
        assertEquals(listOf(d, c), filterBooks(listOf(a, b, c, d), states, LibraryTab.FINISHED))
        // Favourites keep that order too, ahead of the rest.
        val rows = app.vsmobile.library.libraryRows(listOf(b, a), setOf("a", "b"), grouped = false, keepOrder = true)
        assertEquals(listOf("b", "a"), rows.map { (it as app.vsmobile.library.LibraryRow.BookItem).book.id })
        val byTitle = app.vsmobile.library.libraryRows(listOf(b, a), setOf("a", "b"), grouped = false)
        assertEquals(listOf("a", "b"), byTitle.map { (it as app.vsmobile.library.LibraryRow.BookItem).book.id })
    }

    @Test fun toggleSelectionAddsAndRemoves() {
        assertEquals(setOf("a", "b"), toggled(setOf("a"), "b"))
        assertEquals(setOf("a"), toggled(setOf("a", "b"), "b"))
    }

    @Test fun searchIgnoresCaseAccentsAndWordOrder() {
        val a = Book("a", "Brandon Sanderson - Der Weg der Könige", emptyList(), null)
        val b = Book("b", "Andy Weir - Der Marsianer", emptyList(), null)
        assertEquals(listOf(a), searchBooks(listOf(a, b), "konige sanderson"))
        assertEquals(listOf(a, b), searchBooks(listOf(a, b), "  "))
        assertEquals(listOf(b), searchBooks(listOf(a, b), "MARS"))
    }

    private fun panemBooks(): List<Book> {
        val ref = app.vsmobile.library.CollectionRef("root/Panem", "Die Tribute von Panem", null)
        return (1..3).map { Book("root/Panem/Band $it", "Band $it", emptyList(), null, ref) } + Book("root/Solo", "Solo", emptyList(), null)
    }

    @Test fun searchFindsBooksByTheirCollectionNameAndTitleTogether() {
        val books = panemBooks()
        assertEquals(listOf("Band 1", "Band 2", "Band 3"), searchBooks(books, "panem").map { it.title })
        assertEquals(listOf("Band 2"), searchBooks(books, "panem 2").map { it.title })
        val accented = listOf(Book("a", "K\u00f6nige", emptyList(), null, app.vsmobile.library.CollectionRef("r/c", "Caf\u00e9 S\u00e9rie", null)))
        assertEquals(1, searchBooks(accented, "KONIGE").size)
        assertEquals(1, searchBooks(accented, "cafe serie").size)
        assertEquals(1, searchCollections(app.vsmobile.library.collectionsOf(accented), "CAFE SERIE").size)
        assertEquals(1, searchBooks(accented, "caf\u00e9 s\u00e9rie k\u00f6nige").size)
    }

    @Test fun searchCollectionsMatchesTheNameOnTheSameFolding() {
        val cs = app.vsmobile.library.collectionsOf(panemBooks())
        assertEquals(listOf("Die Tribute von Panem"), searchCollections(cs, "tribute PANEM").map { it.name })
        assertEquals(emptyList<String>(), searchCollections(cs, "panem 2").map { it.name })
        assertEquals(emptyList<String>(), searchCollections(cs, "  ").map { it.name })
    }

    @Test fun timeLines() {
        assertEquals("2h 56m / 12h 35m · 23%", timeLine(app.vsmobile.library.BookProgress(0.2333f, 176 * 60_000L, 755 * 60_000L), false, 755 * 60_000L))
        assertEquals("10h 31m", timeLine(null, false, 631 * 60_000L)) // not started
        assertEquals("0m / 10h 31m · 0%", timeLine(app.vsmobile.library.BookProgress(0f, 0L, 631 * 60_000L), false, 631 * 60_000L))
        assertEquals("✓ Finished · 10h 31m · 100%", timeLine(null, true, 631 * 60_000L))
        assertEquals("", timeLine(null, false, null))
        assertEquals("33%", timeLine(app.vsmobile.library.BookProgress(0.335f, null, null), false, null))
    }
}
