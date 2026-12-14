package app.vsmobile.tracking

import app.vsmobile.lang.languageInfo
import app.vsmobile.transcript.Cue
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
    private var failStartMs: Long? = null
    private var brokenLemmatizer = false
    private var keysFailure: Throwable? = null
    private var now = 0L
    private val ch = ChapterKey("b1", "c1")
    private val c2 = ChapterKey("b1", "c2")

    private fun recorder() = SeenRecorder(
        scope = CoroutineScope(Dispatchers.Unconfined),
        language = { lang },
        keysFor = { l ->
            keysFailure?.let { throw it }
            WordKeys(languageInfo(l), if (brokenLemmatizer) app.vsmobile.lang.Lemmatizer { throw java.io.IOException("table") } else null)
        },
        cuesFor = { b, c -> cueLoads++; gate?.await(); cueSource(b, c) },
        record = { l, b, c, s, k -> recordFailure?.let { throw it }; if (s == failStartMs) throw java.io.IOException("row"); recs += Rec(l, b, c, s, k); true },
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

    @Test fun aChapterWithNothingLoadedIsLoadedAgainAtTheNextPlayStart() {
        cueSource = { _, _ -> null } // no transcript yet, or the profile was CJK
        val r = recorder()
        r.onPlayStart(ch, 0)
        r.playSeconds(0, 1000)
        assertEquals(1, cueLoads)
        cueSource = { _, _ -> cues } // the transcript was added
        r.onPaused(ch, 1000)
        r.onPlayStart(ch, 1000)
        assertEquals(2, cueLoads)
        r.playSeconds(1000, 3000)
        r.onPlayStart(ch, 3000) // loaded now: no third load
        assertEquals(2, cueLoads)
        assertEquals(listOf(0L, 2000L), recs.map { it.startMs }.sorted().distinct())
        assertEquals(recs.map { it.startMs }.distinct().size, recs.size) // nothing counted twice
    }

    @Test fun aProfileSwitchFromCjkToGermanCountsAfterThePlayStart() {
        lang = "ja"
        val r = recorder()
        r.onPlayStart(ch, 0)
        r.playSeconds(0, 1000)
        assertTrue(recs.isEmpty())
        lang = "de"
        r.onPaused(ch, 1000)
        r.onPlayStart(ch, 1000)
        r.playSeconds(1000, 3000)
        assertTrue(recs.isNotEmpty())
        assertEquals("de", recs.first().lang)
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
        r.onSeek(ch, 1000, c2, 5000)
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

    @Test fun aFailingSentenceDoesNotLoseTheRestOfItsBatch() {
        failStartMs = 0
        val r = recorder()
        r.tick(ch, true, 0, 1f)
        r.onPaused(ch, 3000) // both cues finish in one batch
        assertEquals(listOf(2000L), recs.map { it.startMs })
    }

    @Test fun aThrowFromTheKeyComputationItselfDoesNotEscape() {
        brokenLemmatizer = true
        val r = recorder()
        r.playSeconds(0, 3000)
        r.onEnded(3000)
        assertTrue(recs.isEmpty())
    }

    @Test fun aSeekWhilePlayingKeepsWhatWasPlayedSinceTheLastTick() {
        val r = recorder()
        r.tick(ch, true, 0, 1f)
        now += 1000
        r.tick(ch, true, 1000, 1f)
        r.onSeek(ch, 2100, ch, 9000) // A (ends 2000) played through, then the user jumped
        r.onPaused(ch, 9000)
        r.onPlayStart(ch, 9000)
        r.tick(ch, true, 9000, 1f)
        assertEquals(listOf(0L), recs.map { it.startMs })
    }

    @Test fun aSeekAtThreeTimesSpeedCreditsThePlayedPartInTheSameAndInAnotherChapter() {
        for (target in listOf(ch to 9900L, c2 to 0L)) {
            recs.clear()
            now = 0
            val r = recorder()
            r.tick(ch, true, 0, 3f)
            now += 1000
            r.tick(ch, true, 1000, 3f)
            r.onSeek(ch, 5400, target.first, target.second)
            assertEquals(listOf(0L, 2000L), recs.map { it.startMs })
            r.onEnded(target.second) // the rest of the old chapter is not credited
            assertEquals(2, recs.count { it.chapter == "c1" })
        }
    }

    @Test fun aPlayStartCountsTheFirstCueEvenWhileTheTranscriptIsStillLoading() {
        gate = CompletableDeferred()
        cueSource = { _, _ -> listOf(Cue(0, 1500, "Das Haus", false)) }
        val r = recorder()
        r.onPlayStart(ch, 0)
        now += 900
        r.tick(ch, true, 900, 1f)
        now += 1000
        r.tick(ch, true, 1900, 1f)
        gate!!.complete(Unit)
        assertEquals(listOf(0L), recs.map { it.startMs })
    }

    @Test fun sleepAtTheEndOfAChapterThenResumingCountsEachSentenceOnce() {
        val r = recorder()
        r.playSeconds(0, 1000)
        r.onEnded(3000) // paused at the end of the media item
        r.onPaused(ch, 3000)
        r.onPlayStart(ch, 3000)
        r.onAutoTransition(ch, c2, 0, oldPositionMs = 3000)
        assertEquals(listOf(0L, 2000L), recs.filter { it.chapter == "c1" }.map { it.startMs })
    }
}
