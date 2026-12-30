package app.vsmobile.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.settings.MiningSettings
import app.vsmobile.ui.waitForValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
class SourcesScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var file: File
    private lateinit var settings: MiningSettings

    @Before fun setUp() {
        file = File.createTempFile("sources", ".preferences_pb").also { it.delete() }
        settings = MiningSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
        runBlocking { settings.setGroup1(listOf("A", "B", "C")); settings.setGroup2(listOf("Google Translate")) }
    }

    @After fun tearDown() { file.delete() }

    private fun show(installed: List<String> = listOf("A", "B", "C", "Extra")) {
        rule.setContent { SourcesScreen(settings, flowOf(installed), BUILT_IN_NAMES) }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("sources-loading").fetchSemanticsNodes().isEmpty() }
    }

    private fun prefs() = runBlocking { settings.prefs.first() }

    @Test fun upOnSecondItemSwapsWithFirstAndSaves() {
        show()
        rule.onNodeWithTag("g1-up-1").performClick()
        rule.waitUntil(5_000) { prefs().group1 == listOf("B", "A", "C") }
        assertEquals(listOf("B", "A", "C"), prefs().group1)
    }

    @Test fun movingToGroup2RemovesFromGroup1() {
        show()
        rule.onNodeWithTag("g1-more-0").performClick()
        rule.onNodeWithTag("g1-move-0").performClick()
        rule.waitUntil(5_000) { "A" in prefs().group2 }
        assertEquals(listOf("B", "C"), prefs().group1)
        assertEquals(listOf("Google Translate", "A"), prefs().group2)
    }

    @Test fun uninstalledNameShowsNotInstalled() {
        show(installed = listOf("A", "B"))
        rule.onNodeWithTag("g1-row-2").assertExists()
        rule.onNodeWithText("C (not installed)").assertExists()
        rule.onNodeWithText("A (not installed)").assertDoesNotExist()
    }

    @Test fun availableListOffersInstalledDictionariesNotInGroups() {
        show()
        rule.onNodeWithTag("avail-add1-Extra").performScrollTo().performClick()
        rule.waitUntil(5_000) { "Extra" in prefs().group1 }
        assertEquals(listOf("A", "B", "C", "Extra"), prefs().group1)
    }

    @Test fun googleTranslateSaysWhereWordsGoBeforeItIsAdded() {
        runBlocking { settings.setGroup2(emptyList()); settings.setGroup2Enabled(false) }
        show()
        rule.onNodeWithText("Sends the words you look up to Google", substring = true).assertExists()
        rule.onNodeWithTag("avail-add2-Google Translate").performScrollTo().performClick()
        rule.waitForValue(settings.prefs) { it.group2 == listOf("Google Translate") && it.group2Enabled }
    }

    @Test fun thePlayBuildSaysGoogleTranslateNeedsAServer() {
        assertEquals("Needs a Lingva server, which passes the words you look up on to Google. Add its address in Settings → Network.", googleTranslateNote(direct = false, lingvaUrl = ""))
        assertEquals("Sends the words you look up to your Lingva server.", googleTranslateNote(direct = false, lingvaUrl = "https://x.example"))
    }

    @Test fun pronunciationSourcesAreCheckboxesSavedPerProfile() {
        show()
        rule.onNodeWithText("Pronunciation sources: Forvo (coming in a later update)").assertDoesNotExist()
        rule.onNodeWithTag("pron-source-Wiktionary audio").performScrollTo().performClick()
        rule.waitUntil(5_000) { prefs().pronSources == listOf("Wiktionary audio") }
        rule.onNodeWithTag("pron-source-Forvo").performScrollTo().performClick()
        rule.waitUntil(5_000) { prefs().pronSources.size == 2 }
        assertEquals(listOf("Forvo", "Wiktionary audio"), prefs().pronSources) // always in the fixed order
        rule.onNodeWithTag("pron-source-Forvo").performClick()
        rule.waitUntil(5_000) { prefs().pronSources == listOf("Wiktionary audio") }
    }

    @Test fun tappingAPronunciationLabelTogglesAndTheRowIsOneCheckbox() {
        show()
        val row = rule.onNodeWithTag("pron-source-Wiktionary audio").performScrollTo()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        row.assertIsOff()
        rule.onNodeWithText("Wiktionary audio").performClick()
        rule.waitUntil(5_000) { prefs().pronSources == listOf("Wiktionary audio") }
        rule.onNodeWithTag("pron-source-Wiktionary audio").assertIsOn()
    }

    @Test fun forvoKeyFieldSavesAndHasAHelper() {
        show()
        rule.onNodeWithText("Get a key at api.forvo.com").performScrollTo().assertExists()
        rule.onNodeWithTag("forvo-key").performScrollTo().performTextInput("abc123")
        rule.waitUntil(5_000) { prefs().forvoKey == "abc123" }
    }

    @Test fun showsWhichProfileIsBeingEdited() {
        rule.setContent { SourcesScreen(settings, flowOf(listOf("A")), BUILT_IN_NAMES, profileName = "Français") }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("sources-loading").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Profile: Français").assertExists()
    }
}
