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
