package app.vsmobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatSpeedTest {
    @Test fun formatsWithoutTrailingZeros() {
        assertEquals("1.0x", formatSpeed(1.0f))
        assertEquals("1.25x", formatSpeed(1.25f))
        assertEquals("1.75x", formatSpeed(1.75f))
        assertEquals("2.0x", formatSpeed(2.0f))
        assertEquals("0.5x", formatSpeed(0.5f))
    }
}
