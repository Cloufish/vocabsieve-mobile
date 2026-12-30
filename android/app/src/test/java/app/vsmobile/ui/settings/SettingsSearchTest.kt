package app.vsmobile.ui.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

class SettingsIndexTest {
    @Test fun findsBySettingNameIgnoringCase() {
        assertEquals(SettingsPage.PLAYER, searchSettings("clip PADDING").first().page)
    }

    @Test fun findsByKeywordAndEveryWordMustMatch() {
        assertTrue(searchSettings("forvo").any { it.label == "Forvo API key" })
        assertTrue(searchSettings("forvo key").all { "key" in "${it.label} ${it.keywords}".lowercase() })
        assertTrue(searchSettings("conjugations.json").single().page == SettingsPage.LOCAL_RESOURCES)
    }

    @Test fun labelsStartingWithTheQueryComeFirst() {
        assertEquals("Pronunciation sources", searchSettings("pronunciation").first().label)
    }

    @Test fun thePrivacyPolicyIsFound() {
        assertEquals(SettingsPage.ABOUT, searchSettings("privacy").single().page)
    }

    @Test fun everyPageHasAnIconOfItsOwn() {
        assertEquals(SettingsPage.entries.size, SettingsPage.entries.map { it.icon }.distinct().size)
    }

    @Test fun everyPageButProfilesIsUnderAHeading() {
        assertEquals(listOf(SettingsPage.PROFILES), SettingsPage.entries.filter { it.section == null })
        assertEquals(SettingsSection.entries, SettingsPage.entries.mapNotNull { it.section }.distinct())
    }

    @Test fun blankOrUnknownQueriesFindNothing() {
        assertTrue(searchSettings("   ").isEmpty())
        assertTrue(searchSettings("zzzz").isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
class SettingsSearchTest {
    @get:Rule val rule = createComposeRule()

    @Test fun typingShowsHitsAndTappingOneOpensItsScreen() {
        var opened = ""
        rule.setContent {
            SettingsHome(
                onOpenProfiles = { opened = "profiles" }, onOpenPlayer = { opened = "player" }, onOpenAnki = { opened = "anki" },
                onOpenInterface = {}, onOpenGeneral = {}, onOpenNetwork = {}, onOpenTracking = {}, onOpenMisc = {},
                onOpenSources = {}, onOpenProcessing = {}, onOpenLocalResources = {},
            )
        }
        rule.onNodeWithText("Anki").assertExistsCompat()
        rule.onNodeWithTag("settings-search").performTextInput("padding")
        rule.onAllNodesWithTag("settings-hit").assertCountEquals(1)
        rule.onNodeWithText("Clip padding").performClick()
        assertEquals("player", opened)
    }

    @Test fun everyPageInTheListAndEveryHitShowsItsIcon() {
        rule.setContent {
            SettingsHome({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
        rule.onAllNodesWithTag("settings-icon", useUnmergedTree = true).assertCountEquals(SettingsPage.entries.size)
        rule.onNodeWithTag("settings-search").performTextInput("padding")
        rule.onAllNodesWithTag("settings-icon", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test fun noMatchSaysSo() {
        rule.setContent {
            SettingsHome({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
        rule.onNodeWithTag("settings-search").performTextInput("zzzz")
        rule.onNodeWithText("No settings match \"zzzz\"").assertExistsCompat()
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() { assertExists() }
