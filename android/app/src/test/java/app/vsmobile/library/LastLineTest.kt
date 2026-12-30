package app.vsmobile.library

import app.vsmobile.data.BookState
import app.vsmobile.epub.EpubChapter
import app.vsmobile.epub.EpubDoc
import app.vsmobile.transcript.Cue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LastLineTest {
    private val cues = listOf(Cue(1_000, 2_000, "Eins.", false), Cue(3_000, 4_000, "Zwei.", false), Cue(5_000, 6_000, "Drei.", false))
    private val audio = Book(
        "b", "Buch",
        listOf(Chapter("01", "m1", null, TranscriptStatus.MISSING), Chapter("02", "m2", "s2", TranscriptStatus.READY)), null,
    )
    private val doc = EpubDoc("Buch", null, listOf(EpubChapter("Eins", listOf("a", "b")), EpubChapter("Zwei", listOf("c", " d "))), null)
    private val ebook = Book("e", "Buch", emptyList(), null, epubUri = "epub")
    private var reads = 0

    private fun lines(offset: Long = 0, readable: Boolean = true) = LastLine(
        cues = { uri -> reads++; if (uri == "s2" && readable) cues else null },
        offsetMs = { offset },
        doc = { reads++; if (readable) doc else null },
    )
    private fun state(id: String, chapter: Int, name: String, position: Long, finished: Boolean = false) = BookState(id, chapter, name, position, 1f, finished, 0)
    private fun line(book: Book, s: BookState, l: LastLine = lines()) = runBlocking { l.of(book, s) }

    @Test fun isTheTranscriptLineAtTheSavedPosition() {
        assertEquals("Zwei.", line(audio, state("b", 1, "02", 4_500)))
        assertEquals("Eins.", line(audio, state("b", 1, "02", 0))) // before the first line: the one that comes next
    }

    @Test fun theChapterIsFoundByNameAndTheTimingCorrectionCounts() {
        assertEquals("Zwei.", line(audio, state("b", 0, "02", 4_500)))
        assertEquals("Eins.", line(audio, state("b", 1, "02", 4_500), lines(offset = 2_000)))
    }

    @Test fun aChapterWithoutATranscriptHasNone() {
        assertNull(line(audio, state("b", 0, "01", 4_500)))
        assertNull(line(audio, state("b", 1, "02", 4_500), lines(readable = false)))
    }

    @Test fun inAnEbookItIsTheParagraph() {
        assertEquals("d", line(ebook, state("e", 0, "Zwei", 1)))
        assertEquals("d", line(ebook, state("e", 1, "Zwei", 99)))
        assertNull(line(ebook, state("e", 1, "Zwei", 1), lines(readable = false)))
    }

    @Test fun theSamePlaceIsReadOnce() {
        val l = lines()
        repeat(3) { line(audio, state("b", 1, "02", 4_500), l) }
        assertEquals(1, reads)
        line(audio, state("b", 1, "02", 5_500), l)
        assertEquals(2, reads)
    }
}
