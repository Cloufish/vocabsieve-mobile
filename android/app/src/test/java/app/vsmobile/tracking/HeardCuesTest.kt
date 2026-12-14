package app.vsmobile.tracking

import app.vsmobile.transcript.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeardCuesTest {
    private val a = Cue(0, 2000, "A", false)
    private val b = Cue(2000, 3000, "B", false)
    private val c = Cue(3000, 3400, "C", false)
    private val d = Cue(10000, 12000, "D", false)
    private val all = listOf(a, b, c, d)

    private fun heard(): HeardCues = HeardCues().also { it.setCues(all) }
    private fun HeardCues.play(pos: Long, speed: Float = 1f, elapsed: Long = 1000) = onPlaying(pos, speed, elapsed)

    @Test fun playingThroughReportsEachCueOnce() {
        val h = heard()
        assertTrue(h.play(0).isEmpty())
        assertTrue(h.play(1000).isEmpty())
        assertEquals(listOf(a), h.play(2000))
        assertEquals(listOf(b), h.play(3000))
        assertTrue(h.play(3000).isEmpty())
    }

    @Test fun aRunStartingAfterTheMidpointDoesNotCountTheCue() {
        val late = heard()
        late.play(1500)
        assertTrue(late.play(2500).isEmpty()) // A is behind the run start
        assertEquals(listOf(b), late.play(3000))
        val early = heard()
        early.play(900)
        assertEquals(listOf(a), early.play(2000))
    }

    @Test fun threeTimesSpeedWithOneSecondTicksCountsEveryPlayedCue() {
        val h = heard()
        h.play(0, 3f)
        val first = h.play(3000, 3f)
        val second = h.play(6000, 3f)
        assertEquals(listOf(a, b, c), first + second)
    }

    @Test fun seekingOverCuesDoesNotCountThem() {
        val h = heard()
        h.play(0); h.play(1000); h.play(2500)
        h.onSeek(9900)
        assertTrue(h.play(10900).isEmpty())
        assertEquals(listOf(d), h.play(12000))
    }

    @Test fun anUnannouncedBackwardJumpIsASeek() {
        val h = heard()
        h.play(0); h.play(1000); h.play(2000); h.play(2900)
        assertTrue(h.play(2700).isEmpty()) // the new run starts after B's midpoint (2500)
        assertTrue(h.play(3000).isEmpty())
    }

    @Test fun aSmallStepBackIsJitterAndKeepsTheRun() {
        val h = heard()
        h.play(0); h.play(1000); h.play(2000); h.play(2900)
        assertTrue(h.play(2800).isEmpty()) // 100 ms back
        assertEquals(listOf(b, c), h.play(3400)) // B still counts: the run went on
    }

    @Test fun anUnannouncedForwardJumpIsASeek() {
        val h = heard()
        h.play(0); h.play(1000)
        assertTrue(h.play(10900).isEmpty()) // 9900 ms in 1 s at 1x
        assertEquals(listOf(d), h.play(12000))
        // within speed * elapsed + 1500 it is still playback
        val g = heard()
        g.play(0)
        assertEquals(listOf(a), g.play(2500))
    }

    @Test fun cuesArrivingLateAreCreditedForEarlierPositions() {
        val h = HeardCues()
        h.play(0); h.play(1000); h.play(2000); h.play(2500)
        assertEquals(listOf(a), h.setCues(all))
        assertTrue(h.play(2600).isEmpty())
    }

    @Test fun cuesArrivingAfterASeekOnlyCountTheNewRun() {
        val h = HeardCues()
        h.play(0); h.play(1000)
        h.onSeek(2600)
        h.play(3500)
        assertEquals(listOf(c), h.setCues(all)) // A and B were skipped
    }

    @Test fun aPauseThenResumeAtTheSamePositionContinuesTheRun() {
        val h = heard()
        h.play(0); h.play(1000)
        assertTrue(h.onStopped(1000).isEmpty())
        h.onPlayStart(1000)
        assertTrue(h.play(1000, elapsed = 60_000).isEmpty())
        assertEquals(listOf(a), h.play(2000))
    }

    @Test fun resumingElsewhereStartsANewRun() {
        val h = heard()
        h.play(0); h.play(1000)
        h.onStopped(1000)
        h.onPlayStart(9000)
        h.play(9000, elapsed = 60_000)
        val got = h.play(10000) + h.play(11000) + h.play(12000)
        assertEquals(listOf(d), got) // the rest of the first run is gone
    }

    @Test fun stoppingCreditsWhatWasPlayedUpToThere() {
        val h = heard()
        h.play(0); h.play(1000)
        assertEquals(listOf(a), h.onStopped(2400))
    }

    @Test fun theNaturalEndCreditsTheTailButNotAfterASeek() {
        val h = heard()
        h.play(9000); h.play(10000); h.play(11000); h.play(11500)
        assertEquals(listOf(d), h.onChapterEnd())
        val s = heard()
        s.play(0); s.play(1000)
        s.onSeek(11500)
        assertTrue(s.onChapterEnd().isEmpty())
    }

    @Test fun endingWithoutAnyPlaybackReportsNothing() {
        assertTrue(heard().onChapterEnd().isEmpty())
    }

    @Test fun resumingAtThreeTimesSpeedKeepsTheRun() {
        val h = heard()
        h.play(0, 3f); h.play(1000, 3f)
        h.onStopped(1000)
        h.onPlayStart(1000)
        // the first tick after resuming can be 3 s of audio later
        assertEquals(listOf(a, b, c), h.onPlaying(3900, 3f, 1000))
    }

    @Test fun aPlayStartCountsTheFirstCueEvenIfTheFirstTickIsLate() {
        val first = Cue(0, 1500, "X", false)
        val h = HeardCues().also { it.setCues(listOf(first)) }
        h.onPlayStart(0)
        assertTrue(h.play(900).isEmpty())
        assertEquals(listOf(first), h.play(1900))
    }

    @Test fun aPlayStartBeforeTheCuesArrivedStillStartsTheRun() {
        val first = Cue(0, 1500, "X", false)
        val h = HeardCues()
        h.onPlayStart(0)
        h.play(900); h.play(1900)
        assertEquals(listOf(first), h.setCues(listOf(first)))
    }

    @Test fun cuesBeyondTheAudioAreNotCreditedAtTheNaturalEnd() {
        val stale = Cue(20000, 21000, "stale", false)
        val h = HeardCues().also { it.setCues(all + stale) }
        h.play(9000); h.play(10000); h.play(11000); h.play(11500)
        assertEquals(listOf(d), h.onChapterEnd())
    }

    @Test fun loweringTheSpeedWithinATickIsNotASeek() {
        val h = heard()
        h.play(0, 3f)
        assertEquals(listOf(a, b), h.play(3000, 3f))
        assertEquals(listOf(c), h.onPlaying(6000, 1f, 1000)) // 3000 ms in 1 s: it was 3x until just now
    }
}
