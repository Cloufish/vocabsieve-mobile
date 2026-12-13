package app.vsmobile.ui.profiles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertCountEquals
import app.vsmobile.lang.PackState
import app.vsmobile.settings.Profile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProfilesScreenTest {
    @get:Rule val rule = createComposeRule()

    private val german = Profile("1", "German", "de")
    private val french = Profile("2", "Français", "fr")

    @Test fun switcherListsTheProfilesAndTappingOneSwitches() {
        val switched = mutableListOf<String>()
        var manage = 0
        var new = 0
        rule.setContent {
            ProfileSwitcher(listOf(german, french), german, onSwitch = { switched += it }, onNew = { new++ }, onManage = { manage++ })
        }
        rule.onNodeWithText("German ▾").performClick()
        rule.onNodeWithTag("profile-item-1").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithTag("profile-item-2").assertIsDisplayed().assertIsNotSelected()
        rule.onAllNodesWithText("✓", useUnmergedTree = true).assertCountEquals(1)
        rule.onNodeWithText("+ New profile…").assertIsDisplayed()
        rule.onNodeWithText("Manage profiles").assertIsDisplayed()
        rule.onNodeWithText("Français").performClick()
        rule.waitForIdle()
        assertEquals(listOf("2"), switched)
        rule.onNodeWithText("German ▾").performClick()
        rule.onNodeWithText("Manage profiles").performClick()
        rule.waitForIdle()
        assertEquals(1, manage)
        assertEquals(0, new)
    }

    @Test fun deleteIsDisabledForTheLastProfile() {
        rule.setContent { ProfilesScreen(listOf(german), "1", onNew = {}, onEdit = {}, onDelete = {}) }
        rule.onNodeWithText("German · German").assertIsDisplayed()
        rule.onNodeWithTag("delete-1").assertIsNotEnabled()
        rule.onNodeWithTag("edit-1").assertIsEnabled()
    }

    @Test fun deleteAsksFirstWithTheExactText() {
        val deleted = mutableListOf<Profile>()
        rule.setContent { ProfilesScreen(listOf(german, french), "1", onNew = {}, onEdit = {}, onDelete = { deleted += it }) }
        rule.onNodeWithTag("delete-2").assertIsEnabled().performClick()
        rule.onNodeWithText(
            "Delete profile \"Français\"? Its settings are removed; your books, notes and dictionaries stay.",
        ).assertIsDisplayed()
        assertEquals(emptyList<Profile>(), deleted)
        rule.onNodeWithTag("delete-confirm").performClick()
        rule.waitForIdle()
        assertEquals(listOf(french), deleted)
    }

    @Test fun creatingAFrenchProfileShowsTheDownloadRow() {
        val downloads = mutableListOf<String>()
        rule.setContent {
            ProfileEditDialog(
                initial = null, existingNames = listOf("German"), packs = mapOf("fr" to PackState.NotInstalled),
                onDownload = { downloads += it }, onSave = { _, _, _ -> }, onDismiss = {},
            )
        }
        rule.onNodeWithTag("lang-search").performTextInput("fren")
        rule.onNodeWithText("French (fr)").performClick()
        rule.onNodeWithText("Download French word forms (~5 MB)").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(listOf("fr"), downloads)
    }

    @Test fun downloadShowsMegabytesAndAFailureOffersRetry() {
        var packs by mutableStateOf(mapOf<String, PackState>("fr" to PackState.Downloading(1_572_864)))
        val downloads = mutableListOf<String>()
        rule.setContent {
            ProfileEditDialog(
                initial = french, existingNames = listOf("German", "Français"), packs = packs,
                onDownload = { downloads += it }, onSave = { _, _, _ -> }, onDismiss = {},
            )
        }
        rule.onNodeWithText("Downloading French word forms… 1.5 MB").assertIsDisplayed()
        packs = mapOf("fr" to PackState.Failed("HTTP 503"))
        rule.onNodeWithText("Retry").performClick()
        rule.waitForIdle()
        assertEquals(listOf("fr"), downloads)
    }

    @Test fun japaneseNotesTheDictionaryImport() {
        rule.setContent {
            ProfileEditDialog(
                initial = null, existingNames = emptyList(), packs = emptyMap(),
                onDownload = {}, onSave = { _, _, _ -> }, onDismiss = {},
            )
        }
        rule.onNodeWithTag("lang-search").performTextInput("japan")
        rule.onNodeWithText("Japanese (ja)").performClick()
        rule.onNodeWithText(
            "Import a Japanese dictionary (e.g. JMdict / CC-CEDICT) in Manage local resources to select words",
        ).assertIsDisplayed()
    }

    @Test fun savingANewProfileUsesTheLanguageNameAndEnglishByDefault() {
        val saved = mutableListOf<Triple<String, String, String>>()
        rule.setContent {
            ProfileEditDialog(
                initial = null, existingNames = listOf("German"), packs = emptyMap(),
                onDownload = {}, onSave = { n, l, t -> saved += Triple(n, l, t) }, onDismiss = {},
            )
        }
        rule.onNodeWithTag("profile-save").assertIsNotEnabled()
        rule.onNodeWithTag("lang-search").performTextInput("(es)")
        rule.onNodeWithText("Spanish (es)").performClick()
        rule.onNodeWithTag("profile-save").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(listOf(Triple("Spanish", "es", "en")), saved)
    }

    @Test fun aDuplicateNameCannotBeSaved() {
        rule.setContent {
            ProfileEditDialog(
                initial = null, existingNames = listOf("German"), packs = emptyMap(),
                onDownload = {}, onSave = { _, _, _ -> }, onDismiss = {},
            )
        }
        rule.onNodeWithTag("lang-search").performTextInput("german")
        rule.onNodeWithText("German (de)").performClick()
        rule.onNodeWithTag("profile-save").assertIsNotEnabled()
        rule.onNodeWithText("A profile with this name already exists").assertIsDisplayed()
    }

    @Test fun switcherTitleIsEmptyBeforeTheActiveProfileEmits() {
        rule.setContent { ProfileSwitcher(emptyList(), null, onSwitch = {}, onNew = {}, onManage = {}) }
        rule.onAllNodesWithText("VocabSieve ▾").assertCountEquals(0)
        rule.onNodeWithTag("profile-switcher").assertIsDisplayed()
    }
}
