package app.vsmobile.playback

import app.vsmobile.data.BookState
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreTargetTest {
    private fun state(ch: Int = 2, pos: Long = 9_000, speed: Float = 1.5f, finished: Boolean = false) =
        BookState("b", ch, pos, speed, finished, 0)

    @Test fun noStateUsesDefaults() =
        assertEquals(RestoreTarget(0, 0, 1.2f), restoreTarget(null, 5, 1.2f))

    @Test fun savedStateIsRestored() =
        assertEquals(RestoreTarget(2, 9_000, 1.5f), restoreTarget(state(), 5, 1.0f))

    @Test fun finishedBookRestartsKeepingSpeed() =
        assertEquals(RestoreTarget(0, 0, 1.5f), restoreTarget(state(finished = true), 5, 1.0f))

    @Test fun outOfRangeChapterFallsBackToStart() {
        assertEquals(RestoreTarget(0, 0, 1.5f), restoreTarget(state(ch = 7), 5, 1.0f))
        assertEquals(RestoreTarget(0, 0, 1.5f), restoreTarget(state(ch = -1), 5, 1.0f))
    }

    @Test fun speedIsClamped() {
        assertEquals(3.0f, restoreTarget(state(speed = 9f), 5, 1.0f).speed)
        assertEquals(0.5f, restoreTarget(state(speed = 0.1f), 5, 1.0f).speed)
    }
}
