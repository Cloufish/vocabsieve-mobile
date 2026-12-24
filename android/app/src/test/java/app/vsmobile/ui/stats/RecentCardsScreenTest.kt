package app.vsmobile.ui.stats

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.vsmobile.data.NoteEntity
import app.vsmobile.data.NoteStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class RecentCardsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 24)
    private fun note(id: Long, word: String, day: LocalDate, status: NoteStatus) = NoteEntity(
        id = id, createdAt = day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() + id, bookId = "b", word = word,
        sentence = "Er <b>$word</b> heute.", deck = "D", model = "M", fieldsJson = "{}", tagsJson = "[]",
        audioPath = null, audioFilename = null, audioFieldsJson = "[]", imagePath = null, imageFilename = null,
        imageFieldsJson = "[]", allowDuplicate = false, status = status, ankiNoteId = if (status == NoteStatus.SENT) 99 else null,
        lastError = null, updatedAt = 0,
    )

    @Test fun cardsAreListedUnderTheirDayAndSentOnesOpenInAnki() {
        val opened = mutableListOf<String>()
        val notes = listOf(note(2, "kommt", today, NoteStatus.SENT), note(1, "geht", today.minusDays(1), NoteStatus.PENDING))
        rule.setContent { RecentCardsScreen(notes, onOpenInAnki = { opened += it.word }, zone = ZoneOffset.UTC, today = today) }
        rule.onNodeWithText("Today \u2013 1").assertExists()
        rule.onNodeWithText("Yesterday \u2013 1").assertExists()
        rule.onNodeWithText("Er kommt heute.").assertExists()
        rule.onNodeWithText("Waiting for Anki").assertExists()
        rule.onNodeWithTag("card-1").assertHasNoClickAction()
        rule.onNodeWithTag("card-2").assertHasClickAction().performClick()
        assertEquals(listOf("kommt"), opened)
    }

    @Test fun noCardsSaysHowToAddOne() {
        rule.setContent { RecentCardsScreen(emptyList(), onOpenInAnki = {}) }
        rule.onNodeWithTag("cards-empty").assertExists()
    }
}
