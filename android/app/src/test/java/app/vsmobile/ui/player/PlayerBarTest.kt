package app.vsmobile.ui.player

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.vsmobile.library.Chapter
import app.vsmobile.library.TranscriptStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlayerBarTest {
    @get:Rule val rule = createComposeRule()

    @Test fun titleWithoutAuthorAndChapter() {
        assertEquals("Der Marsianer - Track 002", playerTitle("Andy Weir - Der Marsianer", "Der Marsianer - Track 002"))
        assertEquals("Der Marsianer – 01 Kapitel", playerTitle("Andy Weir - Der Marsianer", "01 Kapitel"))
        assertEquals("Testbuch – 01", playerTitle("Testbuch", "01"))
        assertEquals("Testbuch", playerTitle("Testbuch", "Testbuch"))
        assertEquals("Testbuch", playerTitle("Testbuch", ""))
        assertEquals("Andy Weir - ", playerTitle("Andy Weir - ", ""))
    }

    @Test fun tappingTheTitleListsTheChapters() {
        val picked = mutableListOf<Int>()
        val chapters = listOf("01", "02").map { Chapter(it, "", null, TranscriptStatus.MISSING) }
        rule.setContent { ChapterTitle("A - Buch", chapters, 0) { picked += it } }
        rule.onNodeWithText("Buch – 01").performClick()
        rule.onNodeWithText("02 — no transcript").performClick()
        assertEquals(listOf(1), picked)
    }

    @Test fun chapterStartsAreTheSumOfTheChaptersBefore() {
        assertEquals(listOf(0L, 1_000L, 13_799_000L), chapterStarts(listOf(1_000L, 13_798_000L, 500L)))
        assertEquals(emptyList<Long>(), chapterStarts(emptyList()))
    }

    @Test fun theChapterListShowsWhereEachChapterStarts() {
        val chapters = listOf("01", "02").map { Chapter(it, "", null, TranscriptStatus.MISSING) }
        rule.setContent { ChapterTitle("A - Buch", chapters, 0, startsMs = listOf(0L, 13_798_000L)) {} }
        rule.onNodeWithText("Buch – 01").performClick()
        rule.onNodeWithText("0:00").assertExists()
        rule.onNodeWithText("3:49:58").assertExists()
    }
}
