package app.vsmobile.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class SleepFadeTest {
    @Test fun fullVolumeUntilTheLastTenSecondsThenFading() {
        assertEquals(1f, sleepFadeVolume(null))
        assertEquals(1f, sleepFadeVolume(60_000))
        assertEquals(1f, sleepFadeVolume(10_000))
        assertEquals(0.5f, sleepFadeVolume(5_000))
        assertEquals(0f, sleepFadeVolume(0))
    }
}
