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

    @Test fun cardsAreCountedPerLocalDay() {
        val utc = java.time.ZoneOffset.UTC
        val day = 86_400_000L
        val cards = cardsPerDay(listOf(10 * day + 1, 10 * day + 5_000, 11 * day, 3 * day), utc)
        assertEquals(mapOf(10L to 2, 11L to 1, 3L to 1), cards)
        assertEquals(3, cardsThisWeek(cards, today = 11)) // day 3 is outside the week
        assertEquals("1 card", cardsLabel(1))
    }

    @Test fun listenedTodayLineShowsTheGoal() {
        assertEquals("Listened today: 12 min", listenedTodayLine(12 * min, 0, null, 0))
        assertEquals("Listened today: 12 min of 30 \u00B7 3 cards \u00B7 streak 4 days", listenedTodayLine(12 * min, 30, 3, 4))
        assertEquals("Listened today: 30 min of 30 \u2713", listenedTodayLine(30 * min, 30, null, 0))
    }
}
