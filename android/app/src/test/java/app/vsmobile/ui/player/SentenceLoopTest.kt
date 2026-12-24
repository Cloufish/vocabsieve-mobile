package app.vsmobile.ui.player

import app.vsmobile.transcript.Cue
import org.junit.Assert.assertEquals
import org.junit.Test

class SentenceLoopTest {
    private val cue = Cue(10_000, 13_000, "Ich wusste das nicht.", false)

    @Test fun staysInsideTheSentence() = assertEquals(LoopStep.Stay, loopStep(cue, 11_000))

    @Test fun goesBackAtTheEnd() {
        assertEquals(LoopStep.Seek(10_000), loopStep(cue, 13_000))
        assertEquals(LoopStep.Seek(10_000), loopStep(cue, 13_400))
    }

    @Test fun aJumpAwayEndsTheLoop() {
        assertEquals(LoopStep.Stop, loopStep(cue, 5_000))
        assertEquals(LoopStep.Stop, loopStep(cue, 20_000))
    }

    @Test fun theLineEndIsReachedOnlyByPlayingIntoIt() {
        assertEquals(true, reachedLineEnd(cue, 12_800, 13_100))
        assertEquals(false, reachedLineEnd(cue, 12_000, 12_900)) // still inside
        assertEquals(false, reachedLineEnd(cue, 13_100, 13_500)) // already past
        assertEquals(false, reachedLineEnd(cue, 2_000, 30_000)) // a seek across it
        assertEquals(false, reachedLineEnd(cue, 12_900, 500)) // a jump back (new chapter)
    }
}
