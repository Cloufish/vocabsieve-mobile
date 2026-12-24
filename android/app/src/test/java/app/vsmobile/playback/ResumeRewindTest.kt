package app.vsmobile.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeRewindTest {
    @Test fun longerPausesGoFurtherBack() {
        assertEquals(listOf(0L, 2_000L, 2_000L, 5_000L, 10_000L), listOf(9_999L, 10_000L, 59_999L, 60_000L, 3_600_000L).map(::resumeRewindMs))
    }
}
