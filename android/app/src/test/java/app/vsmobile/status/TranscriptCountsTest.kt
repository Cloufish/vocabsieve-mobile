package app.vsmobile.status

import app.vsmobile.library.Book
import app.vsmobile.library.Chapter
import app.vsmobile.library.TranscriptStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptCountsTest {
    private fun ch(s: TranscriptStatus) = Chapter("c", "m", null, s)

    @Test fun countsChaptersAcrossBooks() {
        val books = listOf(
            Book("a", "A", listOf(ch(TranscriptStatus.READY), ch(TranscriptStatus.READY)), null),
            Book("b", "B", listOf(ch(TranscriptStatus.MISSING), ch(TranscriptStatus.STALE)), null),
        )
        assertEquals(TranscriptCounts(2, 1, 1), transcriptCounts(books))
    }
}
