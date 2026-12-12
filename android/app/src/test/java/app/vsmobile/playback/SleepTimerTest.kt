package app.vsmobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    private var now = 0L
    private val timer = SleepTimer { now }

    @Test fun sleepTimerCountsDownExtendsAndCancels() {
        assertNull(timer.remainingMs())
        assertFalse(timer.isExpired())
        timer.start(10_000)
        now = 4_000
        assertEquals(6_000L, timer.remainingMs())
        timer.extend(5_000)
        assertEquals(11_000L, timer.remainingMs())
        assertFalse(timer.isExpired())
        now = 15_001
        assertTrue(timer.isExpired())
        timer.cancel()
        assertNull(timer.remainingMs())
        assertFalse(timer.isExpired())
    }
}

class SleepStateTest {
    private var now = 0L
    private val state = SleepState { now }

    @Test fun aCancelClearsBothTheFlagAndTheCountdown() {
        state.apply(durationMs = -1, endOfChapter = true)
        assertTrue(state.endOfChapter)
        state.apply(durationMs = -1, endOfChapter = false)
        assertFalse(state.endOfChapter)
        assertNull(state.timer.remainingMs())
    }

    @Test fun countdownAndEndOfChapterAreExclusive() {
        state.apply(durationMs = 5_000, endOfChapter = false)
        assertEquals(5_000L, state.timer.remainingMs())
        state.apply(durationMs = 5_000, endOfChapter = true)
        assertTrue(state.endOfChapter)
        assertNull(state.timer.remainingMs())
    }
}

class SleepStateBookSwitchTest {
    private var now = 0L
    private val state = SleepState { now }

    @Test fun switchingBooksClearsTheEndOfChapterFlagButKeepsARunningCountdown() {
        state.apply(durationMs = -1, endOfChapter = true)
        state.onBookSwitch()
        assertFalse(state.endOfChapter)

        state.apply(durationMs = 60_000, endOfChapter = false)
        now = 10_000
        state.onBookSwitch()
        assertEquals(50_000L, state.timer.remainingMs())
        assertFalse(state.endOfChapter)
    }
}
