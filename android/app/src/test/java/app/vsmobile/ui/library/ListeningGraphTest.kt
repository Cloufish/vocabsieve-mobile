package app.vsmobile.ui.library

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ListeningGraphTest {
    @get:Rule val rule = createComposeRule()

    @Test fun dialogShowsTheGraphAndTheStreaks() {
        val today = 20_000L
        rule.setContent { ListeningStatsDialog(mapOf(today - 1 to 600_000L, today to 1_200_000L), today, onDismiss = {}) }
        rule.onNodeWithTag("listening-graph").assertIsDisplayed()
        rule.onNodeWithTag("current-streak", useUnmergedTree = true).onChildren().filterToOne(hasText("2 days")).assertExists()
        rule.onNodeWithText("15 min").assertIsDisplayed() // daily average
        rule.onNodeWithText("100%").assertIsDisplayed()
    }

    @Test fun dialogShowsCardsAddedToday() {
        rule.setContent { ListeningStatsDialog(emptyMap(), 100L, onDismiss = {}, cards = mapOf(100L to 7, 98L to 2)) }
        rule.onNodeWithTag("cards-today", useUnmergedTree = true).onChildren().filterToOne(hasText("7 cards")).assertExists()
        rule.onNodeWithText("9 cards").assertExists()
    }
}
