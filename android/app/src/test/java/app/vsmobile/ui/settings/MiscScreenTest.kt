package app.vsmobile.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.settings.MiningSettings
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MiscScreenTest {
    @get:Rule val rule = createComposeRule()
    private val file = File.createTempFile("misc-screen", ".preferences_pb").also { it.delete() }

    @After fun tearDown() { file.delete() }

    private fun show() {
        val settings = MiningSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
        rule.setContent { MiscScreen(settings, onReset = {}, onMessage = {}) }
    }

    @Test fun resetSaysThatTheHistoryOfWordsIsKept() {
        show()
        rule.onNodeWithText("Reset settings").performScrollTo().performClick()
        rule.onNodeWithText("history of heard words and lookups", substring = true).assertExists()
    }

    @Test fun resetNamesTheFavourites() {
        show()
        rule.onNodeWithText("Reset settings").performScrollTo().performClick()
        rule.onNodeWithText("favourites", substring = true).assertExists()
    }

    @Test fun deleteNamesTheFavourites() {
        show()
        rule.onNodeWithText("Delete all user data").performScrollTo().performClick()
        rule.onNodeWithText("favourites", substring = true).assertExists()
    }

    @Test fun deleteSaysThatTheHistoryOfWordsGoes() {
        show()
        rule.onNodeWithText("Delete all user data").performScrollTo().performClick()
        rule.onNodeWithText("history of heard words and lookups", substring = true).assertExists()
    }
}
