package app.vsmobile.tracking

import app.vsmobile.lang.languageInfo
import app.vsmobile.transcript.Cue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeenRecorderTest {
    private data class Rec(val lang: String, val bookId: String, val chapter: String, val startMs: Long, val keys: List<String>)

    private val cues = listOf(Cue(0, 2000, "Das Haus", false), Cue(2000, 3000, "ein Hund", false))
    private val recs = mutableListOf<Rec>()
    private var lang = "de"
    private var cueSource: (String, String) -> List<Cue>? = { _, _ -> cues }
    private var cueLoads = 0
    private var gate: CompletableDeferred<Unit>? = null
    private var recordFailure: Throwable? = null
    private var keysFailure: Throwable? = null
    private var now = 0L
    private val ch = ChapterKey("b1", "c1")
    private val c2 = ChapterKey("b1", "c2")

    private fun recorder() = SeenRecorder(
        scope = CoroutineScope(Dispatchers.Unconfined),
        language = { lang },
        keysFor = { l -> keysFailure?.let { throw it }; WordKeys(languageInfo(l), null) },
        cuesFor = { b, c -> cueLoads++; gate?.await(); cueSource(b, c) },
        record = { l, b, c, s, k -> recordFailure?.let { throw it }; recs += Rec(l, b, c, s, k); true },
        clock = { now },
        log = { _, _ -> },
    )

    /** One tick per second of playback at 1x. */
    private fun SeenRecorder.playSeconds(from: Long, to: Long, key: ChapterKey = ch) {
        var p = from
        while (p <= to) { tick(key, true, p, 1f); now += 1000; p += 1000 }
    }

    @Test fun countsHeardSentencesUnderTheLanguageTheChapterWasLoadedWith() {
        val r = recorder()
        r.tick(ch, true, 0, 1f)
        lang = "fr" // profile switched during the chapter
        now += 1000
        r.playSeconds(1000, 3000)
        assertEquals(
            listOf(Rec("de", "b1", "c1", 0, listOf("das", "haus")), Rec("de", "b1", "c1", 2000, listOf("ein", "hund"))),
            recs,
        )
    }

    @Test fun cuesLoadedAfterPlaybackStartedAreStillCredited() {
        gate = CompletableDeferred()
        val r = recorder()
        r.playSeconds(0, 2500)
        assertTrue(recs.isEmpty())
        gate!!.complete(Unit)
        assertEquals(listOf(0L), recs.map { it.startMs })
    }

    @Test fun aCjkProfileRecordsNothing() {
        lang = "ja"
        val r = recorder()
        r.playSeconds(0, 3000)
        assertTrue(recs.isEmpty())
        assertEquals(0, cueLoads)
    }

    @Test fun aMissingTranscriptRecordsNothingAndIsNotReloadedEveryTick() {
        cueSource = { _, _ -> null }
        val r = recorder()
        r.playSeconds(0, 5000)
        assertTrue(recs.isEmpty())
        assertEquals(1, cueLoads)
    }

    @Test fun aStoreFailureDoesNotEscape() {
        recordFailure = java.io.IOException("disk")
        val r = recorder()
        r.playSeconds(0, 3000)
        assertTrue(recs.isEmpty())
    }

    @Test fun aWordTableFailureDoesNotEscape() {
        keysFailure = IllegalStateException("table")
        val r = recorder()
        r.playSeconds(0, 3000)
        r.onEnded(3000)
        assertTrue(recs.isEmpty())
    }

    @Test fun aTranscriptSourceFailureDoesNotEscape() {
        cueSource = { _, _ -> throw java.io.IOException("srt") }
        val r = recorder()
        r.playSeconds(0, 3000)
        assertTrue(recs.isEmpty())
    }

    @Test fun seekingIntoAnotherChapterDoesNotCreditTheOldOnesRemainder() {
        val r = recorder()
        r.playSeconds(0, 1000)
        r.onSeek(c2, 5000)
        r.tick(c2, true, 5000, 1f)
        r.onEnded(5000)
        assertTrue(recs.isEmpty())
    }

    @Test fun anAutoTransitionCreditsTheEndedChapterAndStartsTheNextFresh() {
        val long = listOf(Cue(0, 2000, "Das Haus", false), Cue(2000, 4000, "ein Hund", false))
        cueSource = { _, name -> if (name == "c1") long else listOf(Cue(0, 1000, "Katze", false)) }
        val r = recorder()
        r.playSeconds(0, 3000)
        r.onAutoTransition(ch, c2, 0, oldPositionMs = 4000)
        assertEquals(listOf("c1", "c1"), recs.map { it.chapter })
        r.tick(c2, true, 1000, 1f)
        assertEquals("c2", recs.last().chapter)
        assertEquals(listOf("katze"), recs.last().keys)
    }

    @Test fun openingAnotherBookStartsFreshWithoutCreditingTheOldOne() {
        val r = recorder()
        r.playSeconds(0, 1000)
        r.tick(ChapterKey("b2", "x"), true, 0, 1f)
        r.onEnded(0)
        assertTrue(recs.none { it.bookId == "b1" })
    }

    @Test fun theEndOfTheLastChapterCreditsItsTail() {
        val r = recorder()
        r.playSeconds(0, 1000)
        r.onEnded(3000)
        assertEquals(listOf(0L, 2000L), recs.map { it.startMs })
    }
}
