package app.vsmobile.ui.settings

import androidx.compose.runtime.getValue
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import app.vsmobile.tracking.ScoreWeights
import app.vsmobile.ui.waitForValue
import kotlinx.coroutines.CompletableDeferred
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
    private lateinit var raw: DataStore<Preferences>
    private val storeChanges = AtomicInteger()
    private var retryMs = 60_000L
    // Unconfined: a save the screen asks for has reached the store by the time the UI call returns.
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val tracker = MutableStateFlow(TrackerState())
    private val de = Profile("1", "Deutsch", "de")
    private val messages = mutableListOf<String>()
    private val counted = mutableListOf<Pair<String, String?>>()
    private val browsed = mutableListOf<String>()

    private var counts: suspend (String, String?) -> Result<Int> = { _, _ -> Result.success(6410) }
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
        deckNames = { Result.success(listOf("Language Learning::German::GERMAN Sentence Mining", "Language Learning")) },
    )

    @Before fun setUp() {
        file = File.createTempFile("tracking-screen", ".preferences_pb").also { it.delete() }
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        raw = ds
        settings = TrackingSettings(ChangeCountingStore(ds, storeChanges))
        profiles = ProfileStore(ds)
        runBlocking { profiles.migrateIfNeeded() }
    }

    @After fun tearDown() { appScope.cancel(); file.delete() }

    private fun show(profile: Profile? = de) {
        rule.setContent { TrackingScreen(settings, profile, tracker, anki, appScope, onMessage = { messages += it }, retryFailedAfterMs = retryMs) }
    }

    private fun prefs(): TrackingPrefs = runBlocking { settings.prefs.first() }

    /** Waits until the UI is idle and every save asked for so far has reached the store, then says how many changed it. */
    private fun changesSoFar(): Int {
        rule.waitForIdle()
        runBlocking { raw.updateData { it } }
        return storeChanges.get()
    }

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
        rule.onNodeWithText("Young or new").assertExists()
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
        assertEquals(0, changesSoFar())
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
        assertEquals(0, changesSoFar())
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
        assertEquals(0, changesSoFar())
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
        assertEquals(1, changesSoFar())
        assertEquals(listOf("en", "pl"), prefs().knownLangs)
    }

    @Test fun countsReadMatchedNotesAndTheYoungCountLeavesOutMature() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
        assertEquals(listOf("prop:ivl>=14" to null, "prop:ivl<14 is:review" to "prop:ivl>=14", "deck:*" to "(prop:ivl>=14) or (prop:ivl<14 is:review)").toSet(), counted.toSet())
        rule.onNodeWithTag("preview-mature").performScrollTo().assertIsEnabled()
    }

    @Test fun countsAreNotRunPerKeystrokeButAfterASave() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
        val before = counted.size
        type("mature-query", "deck:a")
        changesSoFar()
        assertEquals(before, counted.size)
        blur()
        rule.waitUntil(5_000) { counted.size > before }
        assertEquals("deck:a", counted.last { it.second == null }.first)
    }

    @Test fun withAnkiOffTheCountsSayNotConnectedAndPreviewIsDisabled() {
        tracker.value = TrackerState(unavailable = "Anki is turned off in Anki settings")
        show()
        rule.waitUntil(5_000) { rule.onAllText("Anki is not connected").size == 3 }
        rule.onNodeWithTag("preview-mature").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("preview-young").assertIsNotEnabled()
        assertEquals(emptyList<Pair<String, String?>>(), counted)
    }

    @Test fun anUnreachableAnkiAlsoReadsNotConnected() {
        counts = { _, _ -> Result.failure(AnkiError.Unreachable(RuntimeException("refused"))) }
        show()
        rule.waitUntil(5_000) { rule.onAllText("Anki is not connected").size == 3 }
        rule.onNodeWithTag("preview-mature").performScrollTo().assertIsNotEnabled()
    }

    @Test fun countsReturnWhenAnkiConnects() {
        tracker.value = TrackerState(unavailable = "Anki is not connected")
        show()
        rule.waitUntil(5_000) { rule.onAllText("Anki is not connected").size == 3 }
        tracker.value = TrackerState()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
    }

    @Test fun previewOpensTheQueryInTheAnkiBrowser() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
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
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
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

    @Test fun fieldsUseTheDesktopLabels() {
        show()
        listOf(
            "Known languages (use commas)", "Known data lifetime (seconds)", "Known threshold score", "Known threshold score (cognate)",
            "Score: lookup (max 1 per day)", "Score: mature Anki target word", "Score: mature Anki card context",
            "Score: young Anki target word", "Score: young Anki card context",
        ).forEach { rule.onNodeWithText(it).performScrollTo().assertExists() }
    }

    @Test fun eachScoreFieldEditsItsOwnWeight() {
        show()
        listOf("w-lookup", "w-mature-tgt", "w-mature-ctx", "w-young-tgt", "w-young-ctx").forEachIndexed { i, tag ->
            type(tag, (i + 1).toString())
            blur()
        }
        rule.waitUntil(5_000) { prefs().weights == ScoreWeights(ScoreWeights().seen, 1, 2, 3, 4, 5) }
    }

    @Test fun theColourSwitchHasALabelThatTogglesIt() {
        show()
        rule.onNodeWithTag("colours-switch").performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        rule.onNodeWithText("Colour words in the transcript").performClick()
        rule.waitUntil(5_000) { !prefs().colours }
        rule.onNodeWithText("Colour words in the transcript").performClick()
        rule.waitUntil(5_000) { prefs().colours }
    }

    @Test fun colourByIsARadioGroup() {
        show()
        rule.onNodeWithTag("colour-by-ANKI").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertIsSelected()
        rule.onNodeWithText("Score").performClick()
        rule.waitUntil(5_000) { prefs().colourBy == ColourBy.SCORE }
        rule.onNodeWithTag("colour-by-SCORE").assertIsSelected()
    }

    private fun switchOrderings(storeFirst: Boolean) {
        val fr = runBlocking { profiles.create("Francais", "fr") }
        runBlocking { profiles.switchTo(fr.id); settings.update { it.copy(matureQuery = "deck:fr") }; profiles.switchTo("1") }
        var shown by mutableStateOf(de)
        rule.setContent { TrackingScreen(settings, shown, tracker, anki, appScope, onMessage = {}) }
        rule.onNodeWithTag("mature-query").performScrollTo().assertTextContains("prop:ivl>=14")
        if (storeFirst) {
            runBlocking { profiles.switchTo(fr.id) }
            rule.waitForIdle()
            rule.runOnIdle { shown = fr }
        } else {
            rule.runOnIdle { shown = fr }
            rule.waitForIdle()
            runBlocking { profiles.switchTo(fr.id) }
        }
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("mature-query").assertTextContains("deck:fr") }.isSuccess }
        type("young-query", "is:fr-edit")
        blur()
        rule.waitUntil(5_000) { prefs().youngQuery == "is:fr-edit" }
        runBlocking { profiles.switchTo("1") }
        assertEquals("prop:ivl<14 is:review", prefs().youngQuery)
    }

    @Test fun aProfileSwitchShowsAndEditsTheNewProfileWhenTheStoreChangesFirst() = switchOrderings(storeFirst = true)

    @Test fun aProfileSwitchShowsAndEditsTheNewProfileWhenTheProfilePropChangesFirst() = switchOrderings(storeFirst = false)

    @Test fun aValueChangedOutsideShowsInAnUntouchedField() {
        show()
        rule.onNodeWithTag("threshold").performScrollTo().assertTextContains("100")
        runBlocking { settings.update { it.copy(threshold = 222) } }
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("threshold").assertTextContains("222") }.isSuccess }
    }

    @Test fun aValueChangedOutsideNeverReplacesAnUnsavedEdit() {
        show()
        type("threshold", "150")
        runBlocking { settings.update { it.copy(threshold = 222) } }
        changesSoFar()
        rule.onNodeWithTag("threshold").assertTextContains("150")
    }

    @Test fun theNewerCountWinsOverASlowOlderOne() {
        val gate = CompletableDeferred<Unit>()
        counts = { q, _ ->
            if (q == "prop:ivl>=14") { gate.await(); Result.success(1) } else if (q == "deck:a") Result.success(7) else Result.success(6410)
        }
        show()
        rule.waitUntil(5_000) { counted.isNotEmpty() }
        type("mature-query", "deck:a")
        blur()
        rule.waitUntil(5_000) { rule.onAllText("Matched 7 notes").isNotEmpty() }
        gate.complete(Unit)
        rule.waitForIdle()
        assertEquals(emptyList<Int>(), rule.onAllText("Matched 1 note").map { 1 })
        rule.onNodeWithText("Matched 7 notes").assertExists()
    }

    @Test fun ankiDroppingAfterCountsAreShownGivesNotConnectedAndDisablesPreview() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
        rule.onNodeWithTag("preview-mature").performScrollTo().assertIsEnabled()
        tracker.value = TrackerState(unavailable = "Anki is not connected")
        rule.waitUntil(5_000) { rule.onAllText("Anki is not connected").size == 3 }
        rule.onNodeWithTag("preview-mature").assertIsNotEnabled()
        rule.onNodeWithTag("preview-young").assertIsNotEnabled()
    }

    @Test fun aFailedCountIsNotTriedAgainInTheBackground() {
        val calls = AtomicInteger()
        counts = { _, _ -> calls.incrementAndGet(); Result.failure(AnkiError.Unreachable(RuntimeException("refused"))) }
        retryMs = 50
        val owner = object : androidx.lifecycle.LifecycleOwner {
            val registry = androidx.lifecycle.LifecycleRegistry(this)
            override val lifecycle get() = registry
        }
        rule.runOnUiThread { owner.registry.currentState = androidx.lifecycle.Lifecycle.State.STARTED }
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.lifecycle.compose.LocalLifecycleOwner provides owner) {
                TrackingScreen(settings, de, tracker, anki, appScope, onMessage = { messages += it }, retryFailedAfterMs = retryMs)
            }
        }
        rule.waitUntil(5_000) { calls.get() >= 4 }
        rule.runOnUiThread { owner.registry.currentState = androidx.lifecycle.Lifecycle.State.CREATED }
        rule.waitForIdle()
        val atStop = calls.get()
        // Ten retry delays on the clock that delay() runs on.
        repeat(10) { rule.mainClock.advanceTimeBy(60); Thread.sleep(10); rule.waitForIdle() }
        assertEquals(atStop, calls.get())
        rule.runOnUiThread { owner.registry.currentState = androidx.lifecycle.Lifecycle.State.STARTED }
        rule.waitUntil(5_000) { calls.get() > atStop }
    }

    @Test fun aFailedCountIsTriedAgain() {
        var calls = 0
        counts = { _, _ -> if (calls++ < 2) Result.failure(AnkiError.Unreachable(RuntimeException("refused"))) else Result.success(6410) }
        retryMs = 50
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllText(text: String) =
        onAllNodesWithText(text).fetchSemanticsNodes()

    @Test fun choosingADeckLimitsTheCountsAndIsSaved() {
        show()
        rule.waitUntil(5_000) { rule.onAllText("Matched 6410 notes").size == 3 }
        rule.onNodeWithTag("tracking-deck").performScrollTo().performClick()
        rule.onNodeWithText("Language Learning::German::GERMAN Sentence Mining").performClick()
        val scoped = "\"deck:Language Learning::German::GERMAN Sentence Mining\" (prop:ivl>=14)"
        rule.waitUntil(5_000) { counted.any { it.first == scoped && it.second == null } }
        assertEquals("Language Learning::German::GERMAN Sentence Mining", runBlocking { settings.prefs.first() }.deck)
        rule.onNodeWithTag("tracking-deck").performClick()
        rule.onNodeWithText(ALL_DECKS).performClick()
        rule.waitForValue(settings.prefs) { it.deck == "" }
    }
}

/** Counts the writes through it that changed the stored data. */
private class ChangeCountingStore(private val inner: DataStore<Preferences>, private val changes: AtomicInteger) : DataStore<Preferences> {
    override val data = inner.data
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
        var before: Preferences? = null
        val after = inner.updateData { cur -> before = cur; transform(cur) }
        if (after != before) changes.incrementAndGet()
        return after
    }
}
