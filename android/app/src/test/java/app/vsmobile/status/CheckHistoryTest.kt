package app.vsmobile.status

import org.junit.Assert.assertEquals
import org.junit.Test

class CheckHistoryTest {
    private val min = 60_000L

    @Test fun dropsOlderThanWindow() {
        val h = CheckHistory()
            .add(Check(0, Conn.CONNECTED, 1))
            .add(Check(10 * min, Conn.CONNECTED, 1))
            .add(Check(31 * min, Conn.CONNECTED, 1))
        assertEquals(listOf(10 * min, 31 * min), h.checks.map { it.atMs })
    }

    @Test fun uptimeFraction() {
        var h = CheckHistory()
        assertEquals(0f, h.uptimeFraction(), 0f)
        h = h.add(Check(1, Conn.CONNECTED, 1)).add(Check(2, Conn.CONNECTED, 1))
            .add(Check(3, Conn.UNREACHABLE, null)).add(Check(4, Conn.CONNECTED, 1))
        assertEquals(0.75f, h.uptimeFraction(), 0f)
    }
}
