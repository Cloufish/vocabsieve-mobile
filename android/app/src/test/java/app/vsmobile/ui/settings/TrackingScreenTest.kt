package app.vsmobile.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.anki.AnkiError
import app.vsmobile.settings.ColourBy
import app.vsmobile.settings.FieldMatch
import app.vsmobile.settings.Profile
import app.vsmobile.settings.ProfileStore
import app.vsmobile.settings.TrackingPrefs
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.tracking.TrackerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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
class TrackingScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var file: File
    private lateinit var settings: TrackingSettings
    private lateinit var profiles: ProfileStore
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tracker = MutableStateFlow(TrackerState())
    private val de = Profile("1", "Deutsch", "de")
    private val messages = mutableListOf<String>()
    private val counted = mutableListOf<Pair<String, String?>>()
    private val browsed = mutableListOf<String>()

    private var counts: (String, String?) -> Result<Int> = { _, _ -> Result.success(6410) }
    private var models: Result<List<String>> = Result.success(listOf("Basic", "Cloze"))
    private var fieldsOf: (String) -> Result<List<String>> = {
        when (it) {
            "Basic" -> Result.success(listOf("Word", "Sentence", "Back"))
            else -> Result.success(listOf("Text", "Extra"))
        }
    }
    private var browse: (String) -> Result<Unit> = { Result.success(Unit) }

    private val anki = TrackingAnki(
        count = { q, ex -> counted += q to ex; counts(q, ex) },
        modelNames = { models },
        modelFieldNames = { fieldsOf(it) },
        guiBrowse = { browsed += it; browse(it) },
    )

    @Before fun setUp() {
        file = File.createTempFile("tracking-screen", ".preferences_pb").also { it.delete() }
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = TrackingSettings(ds)
        profiles = ProfileStore(ds)
        runBlocking { profiles.migrateIfNeeded() }
    }

    @After fun tearDown() { appScope.cancel(); file.delete() }

    private fun show(profile: Profile? = de) {
        rule.setContent { TrackingScreen(settings, profile, tracker, anki, appScope, onMessage = { messages += it }) }
    }

    private fun prefs(): TrackingPrefs = runBlocking { settings.prefs.first() }

    private fun type(tag: String, text: String) {
        rule.onNodeWithTag(tag).performScrollTo().performTextReplacement(text)
    }

    private fun blur(tag: String = "lifetime") { rule.onNodeWithTag(tag).performScrollTo().performClick() }

    @Test fun showsTheDefaultsAndTheProfile() {
        show()
        rule.onNodeWithText("Profile: Deutsch").assertExists()
        rule.onNodeWithTag("mature-query").performScrollTo().assertTextContains("prop:ivl>=14")
        rule.onNodeWithTag("young-query").performScrollTo().assertTextContains("prop:ivl<14 is:review")
        rule.onNodeWithTag("known-langs").performScrollTo().assertTextContains("en")
        rule.onNodeWithTag("lifetime").performScrollTo().assertTextContains("1800")
        rule.onNodeWithTag("threshold").performScrollTo().assertTextContains("100")
        rule.onNodeWithTag("cognate-threshold").performScrollTo().assertTextContains("25")
        rule.onNodeWithTag("w-lookup").performScrollTo().assertTextContains("15")
        rule.onNodeWithText("Score: lookup (max 1 per day)").assertExists()
    }

    @Test fun colourByDefaultsToAnkiCardsAndChangesTheLegend() {
        show()
        rule.onNodeWithText("Mature").performScrollTo().assertExists()
        rule.onNodeWithText("Young").assertExists()
        rule.onNodeWithText("Not in Anki").assertExists()
        rule.onNodeWithText("Known").assertDoesNotExist()
        rule.onNodeWithText("Only \"Known data lifetime\" affects the colours in this mode.").assertExists()
        rule.onNodeWithTag("colour-by-SCORE").performScrollTo().performClick()
        rule.waitUntil(5_000) { prefs().colourBy == ColourBy.SCORE }
        rule.waitUntil(5_000) { rule.onAllText("Known").isNotEmpty() }
        rule.onNodeWithText("Learning").assertExists()
        rule.onNodeWithText("Unknown").assertExists()
        rule.onNodeWithText("Mature").assertDoesNotExist()
        rule.onNodeWithText("Only \"Known data lifetime\" affects the colours in this mode.").assertDoesNotExist()
    }

    @Test fun theColourSwitchIsSaved() {
        show()
        rule.onNodeWithTag("colours-switch").performScrollTo().performClick()
        rule.waitUntil(5_000) { !prefs().colours }
    }

    @Test fun aQueryIsSavedWhenTheFieldLosesFocusNotPerKeystroke() {
        show()
        type("mature-query", "prop:ivl>=21")
        rule.waitForIdle()
        Thread.sleep(300)
        assertEquals("prop:ivl>=14", prefs().matureQuery)
        blur()
        rule.waitUntil(5_000) { prefs().matureQuery == "prop:ivl>=21" }
    }

    @Test fun leavingTheScreenWhileAFieldHasFocusSavesIt() {
        var visible by mutableStateOf(true)
        rule.setContent { if (visible) TrackingScreen(settings, de, tracker, anki, appScope, onMessage = {}) }
        type("young-query", "is:learn")
        rule.runOnIdle { visible = false }
        rule.waitUntil(5_000) { prefs().youngQuery == "is:learn" }
    }

    @Test fun aQueryEditedToBlankShowsTheDefaultAgain() {
        runBlocking { settings.update { it.copy(matureQuery = "deck:x") } }
        show()
        rule.onNodeWithTag("mature-query").performScrollTo().assertTextContains("deck:x")
        type("mature-query", "  ")
        blur()
        rule.waitUntil(5_000) { prefs().matureQuery == "prop:ivl>=14" }
        rule.onNodeWithTag("mature-query").assertTextContains("prop:ivl>=14")
    }

    @Test fun aProfileSwitchNeverWritesTheOldTextIntoTheNewProfile() {
        val fr = runBlocking { profiles.create("Francais", "fr") }
        var shown by mutableStateOf(de)
        rule.setContent { TrackingScreen(settings, shown, tracker, anki, appScope, onMessage = {}) }
        type("mature-query", "deck:typed-for-de")
        runBlocking { profiles.switchTo(fr.id) }
        rule.runOnIdle { shown = fr }
        rule.waitForIdle()
        Thread.sleep(300)
        rule.onNodeWithTag("mature-query").performScrollTo().assertTextContains("prop:ivl>=14")
        assertEquals("prop:ivl>=14", prefs().matureQuery)
        runBlocking { profiles.switchTo("1") }
        assertEquals("prop:ivl>=14", prefs().matureQuery)
    }

    @Test fun outOfRangeAndNonNumbersShowAnErrorAndAreNotSaved() {
        show()
        type("threshold", "5000")
        blur("cognate-threshold")
        rule.onNodeWithText("1–1000").performScrollTo().assertExists()
        type("lifetime", "abc")
        blur("threshold")
        rule.onNodeWithText("0–1000000").performScrollTo().assertExists()
        rule.waitForIdle()
        Thread.sleep(300)
        assertEquals(100, prefs().threshold)
        assertEquals(1800, prefs().lifetimeSeconds)
    }

    @Test fun aValidNumberIsSavedOnBlur() {
        show()
        type("w-young-ctx", "33")
        blur()
        rule.waitUntil(5_000) { prefs().weights.youngCtx == 33 }
        type("threshold", "150")
        blur()
        rule.waitUntil(5_000) { prefs().threshold == 150 }
    }

    @Test fun knownLanguagesAreNormalisedAndValidated() {
        show()
        type("known-langs", "en, PL ,,")
        blur()
        rule.waitUntil(5_000) { prefs().knownLangs == listOf("en", "pl") }
        type("known-langs", "en, xx")
        blur()
        rule.onNodeWithText("Unknown language code: xx").performScrollTo().assertExists()
        rule.waitForIdle()
        Thread.sleep(300)
        assertEquals(listOf("en", "pl"), prefs().knownLangs)
    }

    @Test fun countsReadMatchedNotesAndTheYoungCountLeavesOutMature() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 2 }
        assertEquals(listOf("prop:ivl>=14" to null, "prop:ivl<14 is:review" to "prop:ivl>=14").toSet(), counted.toSet())
        rule.onNodeWithTag("preview-mature").performScrollTo().assertIsEnabled()
    }

    @Test fun countsAreNotRunPerKeystrokeButAfterASave() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 2 }
        val before = counted.size
        type("mature-query", "deck:a")
        rule.waitForIdle()
        Thread.sleep(300)
        assertEquals(before, counted.size)
        blur()
        rule.waitUntil(5_000) { counted.size > before }
        assertEquals("deck:a", counted.last { it.second == null }.first)
    }

    @Test fun withAnkiOffTheCountsSayNotConnectedAndPreviewIsDisabled() {
        tracker.value = TrackerState(unavailable = "Anki is turned off in Anki settings")
        show()
        rule.waitUntil(5_000) { rule.onAllText("Anki is not connected").size == 2 }
        rule.onNodeWithTag("preview-mature").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("preview-young").assertIsNotEnabled()
        assertEquals(emptyList<Pair<String, String?>>(), counted)
    }

    @Test fun anUnreachableAnkiAlsoReadsNotConnected() {
        counts = { _, _ -> Result.failure(AnkiError.Unreachable(RuntimeException("refused"))) }
        show()
        rule.waitUntil(5_000) { rule.onAllText("Anki is not connected").size == 2 }
        rule.onNodeWithTag("preview-mature").performScrollTo().assertIsNotEnabled()
    }

    @Test fun countsReturnWhenAnkiConnects() {
        tracker.value = TrackerState(unavailable = "Anki is not connected")
        show()
        rule.waitUntil(5_000) { rule.onAllText("Anki is not connected").size == 2 }
        tracker.value = TrackerState()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 2 }
    }

    @Test fun previewOpensTheQueryInTheAnkiBrowser() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 2 }
        rule.onNodeWithTag("preview-mature").performScrollTo().performClick()
        rule.waitUntil(5_000) { browsed.isNotEmpty() }
        assertEquals(listOf("prop:ivl>=14"), browsed)
        rule.onNodeWithTag("preview-young").performScrollTo().performClick()
        rule.waitUntil(5_000) { browsed.size == 2 }
        assertEquals("(prop:ivl<14 is:review) -(prop:ivl>=14)", browsed[1])
    }

    @Test fun aFailedPreviewShowsAMessage() {
        browse = { Result.failure(RuntimeException("no AnkiDroid")) }
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 2 }
        rule.onNodeWithTag("preview-mature").performScrollTo().performClick()
        rule.waitUntil(5_000) { messages.isNotEmpty() }
        assertEquals("Couldn't open AnkiDroid: no AnkiDroid", messages.single())
    }

    @Test fun aJapaneseProfileSaysTrackingIsNotAvailable() {
        show(Profile("1", "Nihongo", "ja"))
        rule.onNodeWithText("Word tracking isn't available for Japanese").assertExists()
        rule.waitForIdle()
        assertEquals(emptyList<Pair<String, String?>>(), counted)
    }

    @Test fun choosingAFieldSavesItForThatNoteTypeOnlyAndFailedTypesDontHideTheOthers() {
        fieldsOf = { if (it == "Cloze") Result.failure(RuntimeException("boom")) else Result.success(listOf("Word", "Sentence", "Back")) }
        runBlocking { settings.update { it.copy(fields = mapOf("Other" to FieldMatch("X", "Y"))) } }
        show()
        rule.onNodeWithTag("match-fields").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllText("Couldn't load the fields of this note type").isNotEmpty() }
        rule.onNodeWithTag("word-Basic").assertTextContains("Word: Word") // preset by matchFor
        rule.onNodeWithTag("context-Basic").assertTextContains("Context: Sentence")
        rule.onNodeWithTag("word-Basic").performClick()
        rule.onNodeWithTag("word-Basic-option-Back").performClick()
        rule.waitUntil(5_000) { prefs().fields["Basic"]?.word == "Back" }
        assertEquals(FieldMatch("Back", null), prefs().fields["Basic"])
        assertEquals(FieldMatch("X", "Y"), prefs().fields["Other"])
        rule.onNodeWithTag("context-Basic").performClick()
        rule.onNodeWithTag("context-Basic-option-Ignore").performClick()
        rule.waitUntil(5_000) { prefs().fields["Basic"]?.context == "" }
        assertEquals(FieldMatch("Back", ""), prefs().fields["Basic"])
        assertEquals(null, prefs().fields["Cloze"])
    }

    @Test fun theDialogSaysSoWhenNoteTypesCantBeLoaded() {
        models = Result.failure(AnkiError.Unreachable(RuntimeException("refused")))
        show()
        rule.onNodeWithTag("match-fields").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllText("Couldn't load note types: refused").isNotEmpty() }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllText(text: String) =
        onAllNodesWithText(text).fetchSemanticsNodes()
}
