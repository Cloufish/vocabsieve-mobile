package app.vsmobile.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CueShiftTest {
    private val cues = listOf(Cue(200, 1_000, "a", false), Cue(5_000, 6_000, "b", false))

    @Test fun movesLaterAndEarlier() {
        assertEquals(listOf(Cue(700, 1_500, "a", false), Cue(5_500, 6_500, "b", false)), shiftCues(cues, 500))
        assertEquals(listOf(Cue(0, 700, "a", false), Cue(4_700, 5_700, "b", false)), shiftCues(cues, -300))
        assertEquals(listOf(Cue(0, 0, "a", false), Cue(3_000, 4_000, "b", false)), shiftCues(cues, -2_000))
    }

    @Test fun zeroKeepsTheList() = assertSame(cues, shiftCues(cues, 0))

    @Test fun labels() {
        assertEquals("In time with the audio", cueShiftLabel(0))
        assertEquals("0.3 s later", cueShiftLabel(300))
        assertEquals("1.5 s earlier", cueShiftLabel(-1_500))
    }
}
