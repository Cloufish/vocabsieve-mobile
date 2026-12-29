package app.vsmobile.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.settings.MiningSettings
import app.vsmobile.ui.waitForValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GeneralScreenTest {
    @get:Rule val rule = createComposeRule()
    private val file = File.createTempFile("general", ".preferences_pb").also { it.delete() }
    private val settings = MiningSettings(PreferenceDataStoreFactory.create(produceFile = { file }))

    @After fun tearDown() { file.delete() }

    @Test fun forvoFormatIsChosenWithAnIosHint() {
        rule.setContent { GeneralScreen(settings, null, flowOf(emptyList()), onOpenProfiles = {}) }
        rule.onNodeWithText("Forvo audio format").performScrollTo().assertExists()
        rule.onNodeWithText("mp3 plays on iOS").performScrollTo().assertExists()
        rule.onNodeWithTag("forvo-format-mp3").performScrollTo().performClick()
        rule.waitForValue(settings.prefs) { it.forvoFormat == "mp3" }
        assertEquals("mp3", runBlocking { settings.prefs.first().forvoFormat })
    }
}
