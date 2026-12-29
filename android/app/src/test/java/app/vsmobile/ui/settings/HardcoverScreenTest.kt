package app.vsmobile.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.hardcover.HardcoverException
import app.vsmobile.settings.HardcoverSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class HardcoverScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var file: File
    private lateinit var settings: HardcoverSettings

    @Before fun setUp() {
        file = File.createTempFile("hardcover-screen", ".preferences_pb").also { it.delete() }
        settings = HardcoverSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
    }

    @After fun tearDown() { file.delete() }

    @Test fun aPastedTokenIsSavedWithoutBearer() {
        rule.setContent { HardcoverScreen(settings, check = { "leser" }) }
        rule.onNodeWithTag("hardcover-token").performTextInput("Bearer eyJabc")
        rule.waitUntil(5_000) { runBlocking { settings.token.first() } == "eyJabc" }
    }

    @Test fun checkingSaysWhoseTokenItIs() {
        rule.setContent { HardcoverScreen(settings, check = { "leser" }) }
        rule.onNodeWithText("Check").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Works: signed in as leser").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aTokenThatFailsSaysWhy() {
        rule.setContent { HardcoverScreen(settings, check = { throw HardcoverException("Hardcover refused the token") }) }
        rule.onNodeWithText("Check").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Hardcover refused the token").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun thePermissionsTheTokenNeedsAreListedWithWhatEachIsFor() {
        rule.setContent { HardcoverScreen(settings, check = { "leser" }) }
        rule.onNodeWithText("Permissions the token needs").performScrollTo().assertExists()
        for (scope in listOf("read:me", "read:me:content", "read:catalog", "read:library", "write:library", "write:reviews", "read:goals")) {
            rule.onNodeWithText(scope).performScrollTo().assertExists()
        }
        rule.onNodeWithText("Save your review text").performScrollTo().assertExists()
    }

    @Test fun wantToReadAndPausingCanBeSwitched() {
        rule.setContent { HardcoverScreen(settings, check = { "leser" }) }
        rule.onNodeWithTag("hardcover-want-to-read").performScrollTo().performClick()
        rule.waitUntil(5_000) { runBlocking { settings.wantToRead.first() } }
        rule.onNodeWithTag("hardcover-pause").performScrollTo().performClick()
        rule.waitUntil(5_000) { !runBlocking { settings.pause.first() } }
    }
}
