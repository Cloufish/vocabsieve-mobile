package app.vsmobile.ui.mining

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.vsmobile.dict.Definition
import app.vsmobile.dict.LookupResult
import app.vsmobile.library.Book
import app.vsmobile.settings.MiningPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MiningSheetTest {
    @get:Rule val rule = createComposeRule()

    private val book = Book("b", "Testbuch", emptyList(), null)
    private fun request(partial: Boolean = false) =
        MiningRequest(book, 0, "Er läuft schnell.", 0, 1000, "läuft", listOf("Er", "läuft"), partial)

    private val found = listOf(
        LookupResult.Found("Wiktionary (English)", listOf(Definition("laufen", "to <i>run</i>"))),
        LookupResult.Found("Wiktionary (English)", listOf(Definition("laufen", "to walk"))),
    )

    private fun show(
        request: MiningRequest = request(),
        initial: MiningUiState = MiningUiState(group1 = found, group1Loading = false, group2Loading = false),
        paged: MutableList<Int> = mutableListOf(),
    ) = rule.setContent {
        var state by remember { mutableStateOf(initial) }
        MiningSheetContent(
            state, request,
            MiningActions(onPage1 = { d -> paged += d; state = state.copy(group1Index = state.group1Index + d) }),
        )
    }

    @Test fun showsThePartialHintOnlyWhenMaybePartial() {
        show(request(partial = true))
        rule.onNodeWithText("May be part of a sentence").assertExists()
    }

    @Test fun hidesThePartialHintOtherwise() {
        show()
        rule.onAllNodesWithText("May be part of a sentence").assertCountEquals(0)
    }

    @Test fun arrowsPageThroughTheResults() {
        val paged = mutableListOf<Int>()
        show(paged = paged)
        rule.onNodeWithText("Wiktionary (English), 1 of 2").assertExists()
        rule.onNodeWithTag("def1-prev").assertIsNotEnabled()
        rule.onNodeWithTag("def1-next").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Wiktionary (English), 2 of 2").assertExists()
        assertEquals(listOf(1), paged)
    }

    @Test fun definition2PanelIsAbsentWhenGroup2IsDisabled() {
        show(initial = MiningUiState(prefs = MiningPrefs(group2Enabled = false)))
        rule.onAllNodesWithText("Definition 1").assertCountEquals(1)
        rule.onAllNodesWithText("Definition 2").assertCountEquals(0)
    }

    @Test fun definition2PanelShowsWhenGroup2IsEnabled() {
        show(initial = MiningUiState(prefs = MiningPrefs(group2Enabled = true)))
        rule.onNodeWithText("Definition 2").assertExists()
    }

    @Test fun playIsDisabledAndTheMessageShownWithoutAClip() {
        show(initial = MiningUiState(clipError = CLIP_FAILED_MESSAGE))
        rule.onNodeWithText("Couldn't cut audio clip").assertExists()
        rule.onNodeWithTag("play-clip").assertIsNotEnabled()
    }

    @Test fun theClipsEndsShowWhereTheyAreAndMoveByHalfASecond() {
        val start = mutableListOf<Int>()
        val end = mutableListOf<Int>()
        rule.setContent {
            MiningSheetContent(
                MiningUiState(sentence = "Er lief.", requestedRange = 7_000L to 9_450L), request(),
                MiningActions(onNudgeStart = { start += it }, onNudgeEnd = { end += it }),
            )
        }
        rule.onNodeWithTag("clip-start").assertTextEquals("0:07.0")
        rule.onNodeWithTag("clip-end").assertTextEquals("0:09.4")
        rule.onNodeWithText("Play 2.4 s").assertExists()
        rule.onNodeWithTag("start-minus").performScrollTo().performClick()
        rule.onNodeWithTag("end-plus").performScrollTo().performClick()
        assertEquals(listOf(-500) to listOf(500), start to end)
    }

    @Test fun theWordIsMarkedInItsSentence() {
        val mark = androidx.compose.ui.text.SpanStyle(background = androidx.compose.ui.graphics.Color.Yellow)
        val s = boldSelection("Er lief schnell.", "lief", null, mark)
        assertEquals("Er lief schnell.", s.text)
        assertEquals(listOf(Triple(3, 7, mark)), s.spanStyles.map { Triple(it.start, it.end, it.item) })
    }

    @Test fun aGroupWithoutADefinitionOnlyMattersWhenTheOtherHasNoneEither() {
        val missing = listOf(app.vsmobile.dict.LookupResult.NotFound("duden"))
        val both = MiningUiState(group1 = missing, group2 = found, prefs = MiningPrefs(group2Enabled = true))
        assertEquals(false to true, both.hasDefinition1 to both.hasDefinition2)
        assertEquals(false, both.copy(prefs = MiningPrefs(group2Enabled = false)).hasDefinition2)
    }

    @Test fun deckLineAndDuplicateWarningRender() {
        show(initial = MiningUiState(globalDeck = "G::Deck", duplicateWarning = true))
        rule.onNodeWithText("Deck: G::Deck").assertExists()
        rule.onNodeWithText(DUPLICATE_MESSAGE).assertExists()
        rule.onNodeWithText("Add anyway").assertDoesNotExist()
    }

    @Test fun aBlankDeckIsWarnedAboutInTheSheetAndThePopup() {
        show(initial = MiningUiState(globalDeck = "", deckKnown = true))
        rule.onNodeWithText(NO_DECK_WARNING).assertExists()
    }

    @Test fun thePopupWarnsAboutABlankDeckToo() {
        rule.setContent { MiningPopupContent(MiningUiState(globalDeck = "", deckKnown = true), request(), MiningActions(), onExpand = {}) }
        rule.onNodeWithText(NO_DECK_WARNING).assertExists()
    }

    @Test fun aDeckNotNamedAfterTheBookIsPointedOut() {
        show(initial = MiningUiState(globalDeck = "L::Books::Der Marsianer", deckKnown = true))
        rule.onNodeWithText(otherBookDeckNote("L::Books::Der Marsianer")).assertExists()
        rule.onNodeWithText(NO_DECK_WARNING).assertDoesNotExist()
    }

    @Test fun aDeckNamedAfterTheBookOrNotLoadedYetSaysNothing() {
        show(initial = MiningUiState(globalDeck = "L::Books::Testbuch", deckKnown = true))
        rule.onNodeWithTag("deck-notice").assertDoesNotExist()
    }

    @Test fun theDeckNoticeNamesTheDeckAndOpensTheChoice() {
        var opened = 0
        rule.setContent { MiningPopupContent(MiningUiState(globalDeck = "L::Books::Der Marsianer", deckKnown = true), request(), MiningActions(onDeck = { opened++ }), onExpand = {}) }
        rule.onNodeWithText("Goes to the deck \u201cDer Marsianer\u201d, which isn't named after this book. Tap to change it.").performClick()
        assertEquals(1, opened)
    }

    @Test fun nothingIsSaidBeforeTheDeckIsKnown() {
        show(initial = MiningUiState(globalDeck = ""))
        rule.onNodeWithTag("deck-notice").assertDoesNotExist()
    }

    @Test fun thePopupShowsWordDefinitionSentenceAndAddsTheNote() {
        var added = 0
        var expanded = false
        rule.setContent {
            MiningPopupContent(
                MiningUiState(sentence = "Er lief schnell.", word = "laufen", group1 = found, group1Loading = false),
                request(), MiningActions(onAdd = { f -> if (!f) added++ }), onExpand = { expanded = true },
            )
        }
        rule.onNodeWithTag("popup-word").assertTextEquals("laufen")
        rule.onNodeWithTag("popup-def").assertExists()
        rule.onNodeWithTag("popup-sentence").assertExists()
        rule.onNodeWithTag("popup-add").performClick()
        assertEquals(1, added)
        rule.onNodeWithTag("popup-edit").performClick()
        assertTrue(expanded)
    }

    @Test fun thePopupShowsGroup2TooAndWhyItFailed() {
        rule.setContent {
            MiningPopupContent(
                MiningUiState(
                    sentence = "Er lief.", word = "laufen", group1 = found, group1Loading = false, group2Loading = false,
                    group2 = listOf(app.vsmobile.dict.LookupResult.Unavailable("Google Translate", "HTTP 429")), prefs = MiningPrefs(group2Enabled = true),
                ),
                request(), MiningActions(), onExpand = {},
            )
        }
        rule.onNodeWithTag("popup-def2").assertTextEquals("Google Translate unavailable: HTTP 429")
    }

    @Test fun aDuplicateCanBeDeletedFromAnkiAfterConfirming() {
        var deletes = 0
        rule.setContent {
            MiningPopupContent(
                MiningUiState(sentence = "Er lief.", word = "laufen", group1 = found, group1Loading = false, duplicateWarning = true),
                request(), MiningActions(onDeleteExisting = { deletes++ }), onExpand = {},
            )
        }
        rule.onNodeWithTag("delete-existing").performClick()
        assertEquals(0, deletes) // asks first
        rule.onNodeWithTag("delete-confirm").performClick()
        assertEquals(1, deletes)
    }

    @Test fun thePopupCannotAddADuplicate() {
        rule.setContent {
            MiningPopupContent(MiningUiState(sentence = "Er lief.", word = "laufen", duplicateWarning = true), request(), MiningActions(), onExpand = {})
        }
        rule.onNodeWithTag("popup-add").assertIsNotEnabled()
        rule.onNodeWithText(DUPLICATE_MESSAGE).assertExists()
    }

    @Test fun unverifiedRequestShowsTheWarningAndAddNoteNeedsASentence() {
        val moment = request().copy(sentence = "", selection = "", unverified = true)
        show(moment, MiningUiState(sentence = "", group1Loading = false, group2Loading = false))
        rule.onNodeWithText("Check the sentence \u2014 no transcript for this moment").assertExists()
        rule.onNodeWithText("Add note").assertIsNotEnabled()
    }

    @Test fun addNoteIsEnabledWithASentenceAndNoWarningWhenVerified() {
        show(initial = MiningUiState(sentence = "Er l\u00e4uft.", group1Loading = false, group2Loading = false))
        rule.onAllNodesWithText("Check the sentence \u2014 no transcript for this moment").assertCountEquals(0)
        rule.onNodeWithText("Add note").assertIsEnabled()
    }

    private fun pronState(selected: Int? = 0, statuses: List<String> = emptyList()) = MiningUiState(
        sentence = "Er läuft.",
        group1Loading = false, group2Loading = false,
        pron = PronState(
            enabled = true,
            items = listOf(
                app.vsmobile.pron.Pronunciation("Forvo", "Forvo · anna (Germany)", "https://x/1.ogg", "ogg"),
                app.vsmobile.pron.Pronunciation("Wiktionary audio", "Wiktionary · De-Haus", "https://x/2.ogg", "ogg"),
            ),
            selected = selected, statuses = statuses,
        ),
    )

    @Test fun pronunciationRowIsHiddenWithoutEnabledSources() {
        show()
        rule.onAllNodesWithTag("pron-row").assertCountEquals(0)
    }

    @Test fun pronunciationChipsPlayOnTapAndNoneIsAChoice() {
        val played = mutableListOf<Int>()
        var none = 0
        rule.setContent {
            MiningSheetContent(pronState(), request(), MiningActions(onPlayPron = { played += it }, onNoPron = { none++ }))
        }
        rule.onNodeWithTag("pron-row").assertExists()
        rule.onNodeWithText("Forvo · anna (Germany)").performScrollTo().performClick()
        rule.onNodeWithText("Wiktionary · De-Haus").performScrollTo().performClick()
        rule.onNodeWithTag("pron-none").performScrollTo().performClick()
        assertEquals(listOf(0, 1), played)
        assertEquals(1, none)
    }

    @Test fun pronunciationStatusTextIsShownInTheRow() {
        rule.setContent { MiningSheetContent(pronState(statuses = listOf("Forvo: Needs an API key")), request(), MiningActions()) }
        rule.onNodeWithText("Forvo: Needs an API key").assertExists()
        rule.onNodeWithTag("add-note").assertIsEnabled()
    }

    @Test fun aBookRequestHasNoAudioSectionAndWarnsWithoutAForvoKey() {
        show(request = request().copy(textOnly = true))
        rule.onAllNodesWithText("Audio").assertCountEquals(0)
        rule.onNodeWithTag("no-forvo-note").assertExists()
        rule.onNodeWithText(NO_FORVO_WARNING).assertExists()
    }

    @Test fun aBookRequestWithAForvoKeyShowsNoWarning() {
        show(request = request().copy(textOnly = true), initial = MiningUiState(prefs = MiningPrefs(forvoKey = "k")))
        rule.onAllNodesWithTag("no-forvo-note").assertCountEquals(0)
    }

    @Test fun anAudiobookRequestShowsTheAudioSectionAndNoForvoNote() {
        show()
        rule.onNodeWithText("Audio").assertExists()
        rule.onAllNodesWithTag("no-forvo-note").assertCountEquals(0)
    }
}

@RunWith(RobolectricTestRunner::class)
class MiningSheetBlankWordTest {
    @get:Rule val rule = createComposeRule()

    @Test fun blankWordSaysTypeAWordInBothPanels() {
        val book = Book("b", "Testbuch", emptyList(), null)
        val request = MiningRequest(book, 0, "", 0, 1000, "", emptyList(), false)
        rule.setContent {
            MiningSheetContent(MiningUiState(word = "", group1Loading = false, group2Loading = false, prefs = MiningPrefs(group2Enabled = true)), request, MiningActions())
        }
        rule.onAllNodesWithText("Type a word to look it up").assertCountEquals(2)
        rule.onAllNodesWithText("No dictionary configured").assertCountEquals(0)
    }
}
