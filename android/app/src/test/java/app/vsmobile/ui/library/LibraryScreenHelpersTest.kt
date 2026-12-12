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
}
