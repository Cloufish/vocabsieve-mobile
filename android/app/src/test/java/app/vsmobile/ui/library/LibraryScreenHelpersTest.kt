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
        assertEquals("2/3 transcripts, 1 stale", srtSummary(book))
    }

    @Test fun srtSummaryWithoutStale() {
        assertEquals("1/1 transcripts", srtSummary(Book("id", "t", listOf(ch(TranscriptStatus.READY)), null)))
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

    @Test fun timeLines() {
        assertEquals("2h 56m / 12h 35m · 23%", timeLine(app.vsmobile.library.BookProgress(0.2333f, 176 * 60_000L, 755 * 60_000L), false, 755 * 60_000L))
        assertEquals("10h 31m · 0%", timeLine(null, false, 631 * 60_000L))
        assertEquals("✓ Finished · 10h 31m · 100%", timeLine(null, true, 631 * 60_000L))
        assertEquals("0%", timeLine(null, false, null))
        assertEquals("33%", timeLine(app.vsmobile.library.BookProgress(0.335f, null, null), false, null))
    }
}
