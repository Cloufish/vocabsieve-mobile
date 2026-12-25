package app.vsmobile.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class GoalReminderTest {
    private val zone = ZoneId.of("Europe/Warsaw")

    @Test fun laterTodayOrTomorrow() {
        val morning = ZonedDateTime.of(2026, 12, 24, 9, 30, 0, 0, zone)
        assertEquals(ZonedDateTime.of(2026, 12, 24, 20, 0, 0, 0, zone), nextReminderAt(morning, 20))
        val late = ZonedDateTime.of(2026, 12, 24, 21, 15, 0, 0, zone)
        assertEquals(ZonedDateTime.of(2026, 12, 25, 20, 0, 0, 0, zone), nextReminderAt(late, 20))
        val exactly = ZonedDateTime.of(2026, 12, 24, 20, 0, 0, 0, zone)
        assertEquals(ZonedDateTime.of(2026, 12, 25, 20, 0, 0, 0, zone), nextReminderAt(exactly, 20))
    }

    @Test fun textOnlyWhileTheGoalIsOpen() {
        assertEquals("12 of 30 min listened today \u2014 18 min to go", reminderText(12 * 60_000L + 30_000, 30))
        assertEquals("0 of 15 min listened today \u2014 15 min to go", reminderText(0, 15))
        assertNull(reminderText(30 * 60_000L, 30))
        assertNull(reminderText(0, 0))
    }
}
