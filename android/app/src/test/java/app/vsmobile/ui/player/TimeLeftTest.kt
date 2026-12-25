package app.vsmobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeLeftTest {
    @Test fun leftAtSpeed() {
        assertEquals(60_000L, timeLeftMs(0, 60_000, 1f))
        assertEquals(30_000L, timeLeftMs(0, 60_000, 2f))
        assertEquals(40_000L, timeLeftMs(20_000, 60_000, 1f))
        assertEquals(0L, timeLeftMs(70_000, 60_000, 1f))
        assertEquals(100_000L, timeLeftMs(50_000, 60_000, 1f, laterChaptersMs = 90_000))
        assertEquals(60_000L, timeLeftMs(0, 60_000, 0f))
    }

    @Test fun labels() {
        val lengths = listOf(520_000L, 600_000L, 3_600_000L)
        assertEquals("8:40", timeLabel(TimeShown.CHAPTER_LENGTH, 6_000, 520_000, 1f, 0, lengths))
        assertEquals("\u22128:34", timeLabel(TimeShown.CHAPTER_LEFT, 6_000, 520_000, 1f, 0, lengths))
        assertEquals("\u22121:18:34 book", timeLabel(TimeShown.BOOK_LEFT, 6_000, 520_000, 1f, 0, lengths))
        assertEquals("\u221248:00 book", timeLabel(TimeShown.BOOK_LEFT, 0, 3_600_000, 1.25f, 2, lengths))
        assertEquals("\u22128:34", timeLabel(TimeShown.BOOK_LEFT, 6_000, 520_000, 1f, 0, null))
    }

    @Test fun cycles() {
        assertEquals(TimeShown.CHAPTER_LEFT, TimeShown.CHAPTER_LENGTH.next())
        assertEquals(TimeShown.BOOK_LEFT, TimeShown.CHAPTER_LEFT.next())
        assertEquals(TimeShown.CHAPTER_LENGTH, TimeShown.BOOK_LEFT.next())
    }
}
