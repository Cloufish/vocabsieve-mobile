package app.vsmobile.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class StreaksTest {
    private val min = 60_000L

    @Test fun nothingListenedIsAllZero() {
        assertEquals(StreakSummary(0, 0, 0, 0), streakSummary(emptyMap(), 10))
    }

    @Test fun streaksAverageAndPercent() {
        // Days 1-3, 5, 7-8 counted; day 6 under a minute doesn't count.
        val days = mapOf(1L to 10 * min, 2L to 20 * min, 3L to 30 * min, 5L to 40 * min, 6L to 30_000L, 7L to 50 * min, 8L to 60 * min)
        val s = streakSummary(days, today = 8)
        assertEquals(3, s.longest)
        assertEquals(2, s.current)
        assertEquals(35 * min, s.dailyAverageMs)
        assertEquals(75, s.daysPercent) // 6 of 8 days
    }

    @Test fun todayNotListenedYetKeepsTheStreakButYesterdayMissedBreaksIt() {
        val days = mapOf(4L to min, 5L to min)
        assertEquals(2, streakSummary(days, today = 6).current)
        assertEquals(0, streakSummary(days, today = 7).current)
        assertEquals(2, streakSummary(days, today = 7).longest)
    }

    @Test fun levelsGrowWithTime() {
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(59_000L, min, 15 * min, 30 * min, 60 * min).map(::heatLevel))
    }
}
