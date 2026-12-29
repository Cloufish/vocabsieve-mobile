package app.vsmobile.ui.player

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FinishedPromptTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aFinishedBookIsOfferedForRatingOnceAndNotWhenRated() {
        assertTrue(showsRatingPrompt("b", hasToken = true, finished = setOf("b"), done = emptySet(), rated = emptySet()))
        assertFalse(showsRatingPrompt("b", hasToken = false, finished = setOf("b"), done = emptySet(), rated = emptySet()))
        assertFalse(showsRatingPrompt("b", hasToken = true, finished = emptySet(), done = emptySet(), rated = emptySet()))
        assertFalse(showsRatingPrompt("b", hasToken = true, finished = setOf("b"), done = setOf("b"), rated = emptySet()))
        assertFalse(showsRatingPrompt("b", hasToken = true, finished = setOf("b"), done = emptySet(), rated = setOf("b")))
    }

    @Test fun thePromptRatesOrIsPutAway() {
        val clicks = mutableListOf<String>()
        rule.setContent { FinishedPrompt(onRate = { clicks += "rate" }, onDismiss = { clicks += "later" }) }
        rule.onNodeWithText("Finished! Rate it on Hardcover?").assertExists()
        rule.onNodeWithText("Rate").performClick()
        rule.onNodeWithText("Not now").performClick()
        assertEquals(listOf("rate", "later"), clicks)
    }

    @Test fun theNextBookInTheSeriesIsNamed() {
        rule.setContent { FinishedPrompt(onRate = {}, onDismiss = {}, next = "Next in Panem: Das Lied (in your library)") }
        rule.onNodeWithText("Next in Panem: Das Lied (in your library)").assertExists()
    }
}
