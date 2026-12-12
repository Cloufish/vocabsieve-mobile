package app.vsmobile.playback

import app.vsmobile.data.BookState
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreTargetTest {
    private val names = listOf("c0", "c1", "c2", "c3", "c4")

    private fun state(ch: Int = 2, name: String = "c2", pos: Long = 9_000, speed: Float = 1.5f, finished: Boolean = false) =
        BookState("b", ch, name, pos, speed, finished, 0)

    @Test fun noStateUsesDefaults() =
        assertEquals(RestoreTarget(0, 0, 1.2f), restoreTarget(null, names, 1.2f))

    @Test fun savedStateIsRestored() =
        assertEquals(RestoreTarget(2, 9_000, 1.5f), restoreTarget(state(), names, 1.0f))

    @Test fun finishedBookRestartsKeepingSpeed() =
        assertEquals(RestoreTarget(0, 0, 1.5f), restoreTarget(state(finished = true), names, 1.0f))

    @Test fun outOfRangeChapterWithUnknownNameFallsBackToStart() {
        assertEquals(RestoreTarget(0, 0, 1.5f), restoreTarget(state(ch = 7, name = "gone"), names, 1.0f))
        assertEquals(RestoreTarget(0, 0, 1.5f), restoreTarget(state(ch = -1, name = "gone"), names, 1.0f))
    }

    @Test fun resolvesByNameAfterInsert() {
        // A new episode "c0b" was inserted before c2: saved index 2 now points at the wrong file.
        val now = listOf("c0", "c0b", "c1", "c2", "c3")
        assertEquals(RestoreTarget(3, 9_000, 1.5f), restoreTarget(state(ch = 2, name = "c2"), now, 1.0f))
    }

    @Test fun missingNameFallsBackToIndex() {
        assertEquals(RestoreTarget(2, 9_000, 1.5f), restoreTarget(state(ch = 2, name = "renamed"), names, 1.0f))
    }

    @Test fun speedIsClamped() {
        assertEquals(3.0f, restoreTarget(state(speed = 9f), names, 1.0f).speed)
        assertEquals(0.5f, restoreTarget(state(speed = 0.1f), names, 1.0f).speed)
    }
}
