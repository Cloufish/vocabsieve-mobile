package app.vsmobile.ui.player

import app.vsmobile.data.Bookmark
import app.vsmobile.library.Book
import app.vsmobile.library.Chapter
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.transcript.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiningRequestsTest {
    private val book = Book(
        "b", "Buch",
        listOf(
            Chapter("c0", "content://0.mp3", null, TranscriptStatus.MISSING),
            Chapter("c1", "content://1.mp3", null, TranscriptStatus.READY),
        ),
        null,
    )
    private val cues = listOf(Cue(0, 4000, "Eins.", false), Cue(4000, 9000, "Er fängt an.", true))
    private fun bookmark(pos: Long, chapter: Int = 1, name: String = "c1") =
        Bookmark(1, "b", chapter, name, pos, null, 0)

    @Test fun tapRequestCarriesTheSpanThePrefilledWordAndTheModesTokens() {
        val cue = Cue(0, 1000, "食べました。", false)
        val tap = app.vsmobile.transcript.WordTap(1, 0, cue, 0, "食べました")
        val r = miningRequestFor(book, tap, app.vsmobile.lang.TokenizerMode.CJK, prefilledWord = "食べる")
        assertEquals("食べました", r.selection)
        assertEquals("食べる", r.prefilledWord)
        assertEquals(listOf("食", "べ", "ま", "し", "た", "。"), r.sentenceTokens)
        assertEquals(null, miningRequestFor(book, tap).prefilledWord)
    }

    @Test fun tapRequestCarriesTheSelectionStartWithinTheCue() = kotlinx.coroutines.runBlocking {
        val text = "学生は学校へ"
        val cue = Cue(0, 1000, text, false)
        val mode = app.vsmobile.lang.TokenizerMode.CJK
        val tokens = app.vsmobile.transcript.tokenize(text, mode)
        val sel = resolveTap(text, tokens, 3, "学", TapDictionary("ja") { it == "学校" }).selection
        val r = miningRequestFor(book, app.vsmobile.transcript.WordTap(1, 0, cue, 3, sel), mode)
        assertEquals("学校", r.selection)
        assertEquals(3, r.selectionStart)
        val spaced = miningRequestFor(book, app.vsmobile.transcript.WordTap(1, 1, cues[1], 2, "fängt"))
        assertEquals(3, spaced.selectionStart)
        // A token index that does not hold the selection gives no offset rather than a wrong one.
        assertEquals(null, miningRequestFor(book, app.vsmobile.transcript.WordTap(1, 1, cues[1], 0, "fängt")).selectionStart)
    }

    @Test fun bookmarkRequestTokenizesTheCueWithTheProfilesMode() {
        val ja = listOf(Cue(4000, 9000, "食べた。", false))
        val r = bookmarkRequest(book, bookmark(5_000), ja, 10, app.vsmobile.lang.TokenizerMode.CJK)
        assertEquals(listOf("食", "べ", "た", "。"), r.sentenceTokens)
        assertEquals(listOf("食べた", "。"), bookmarkRequest(book, bookmark(5_000), ja, 10).sentenceTokens)
        assertEquals(null, r.selectionStart)
    }

    @Test fun momentRequestCoversTheLastNSecondsAndIsUnverified() {
        val r = momentRequest(book, 1, 30_000, 10)
        assertEquals("", r.sentence)
        assertEquals("", r.selection)
        assertEquals(20_000L, r.cueStartMs)
        assertEquals(30_000L, r.cueEndMs)
        assertEquals(1, r.chapterIndex)
        assertTrue(r.unverified)
    }

    @Test fun momentRequestClampsTheStartAtZero() {
        val r = momentRequest(book, 0, 3_000, 10)
        assertEquals(0L, r.cueStartMs)
        assertEquals(3_000L, r.cueEndMs)
    }

    @Test fun bookmarkInsideACueOpensThatCueWithEmptySelection() {
        val r = bookmarkRequest(book, bookmark(5_000), cues, 10)
        assertEquals("Er fängt an.", r.sentence)
        assertEquals(4000L, r.cueStartMs)
        assertEquals(9000L, r.cueEndMs)
        assertEquals("", r.selection)
        assertTrue(r.maybePartial)
        assertFalse(r.unverified)
        assertEquals(1, r.chapterIndex)
    }

    @Test fun bookmarkWithoutACueFallsBackToMineThisMoment() {
        val before = bookmark(5_000)
        assertTrue(bookmarkRequest(book, before, null, 10).unverified)
        val r = bookmarkRequest(book, bookmark(5_000), emptyList(), 10)
        assertEquals("", r.sentence)
        assertEquals(0L, r.cueStartMs)
        assertEquals(5_000L, r.cueEndMs)
        assertTrue(r.unverified)
        val early = bookmarkRequest(book, bookmark(100), listOf(Cue(500, 900, "x", false)), 10)
        assertTrue(early.unverified)
    }

    @Test fun bookmarkFindsItsChapterByNameWhenIndicesShifted() {
        val r = bookmarkRequest(book, bookmark(5_000, chapter = 7, name = "c1"), cues, 10)
        assertEquals(1, r.chapterIndex)
    }
}
