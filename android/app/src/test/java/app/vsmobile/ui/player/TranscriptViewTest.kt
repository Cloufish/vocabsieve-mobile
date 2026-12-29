package app.vsmobile.ui.player

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import app.vsmobile.tracking.WordState
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import app.vsmobile.settings.Accent
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.settings.ThemeMode
import app.vsmobile.ui.theme.VsTheme
import app.vsmobile.ui.theme.accentColorScheme
import app.vsmobile.ui.theme.wordColor
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import app.vsmobile.transcript.WordSpan
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.tokenize
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TranscriptViewTest {
    @get:Rule val rule = createComposeRule()

    private val cues = listOf(
        Cue(0, 1000, "Ich bin.", false),
        Cue(1000, 2500, "Er fängt an.", false),
    )

    private fun show(
        follow: FollowState = FollowState(),
        onSeek: (Int) -> Unit = {},
        onWord: (Int, Int, String) -> Unit = { _, _, _ -> },
    ) = rule.setContent {
        TranscriptView(cues, currentIndex = 0, follow = follow, onSeekToCue = onSeek, onWordTap = onWord)
    }

    @Test fun tappingAWordReportsCueTokenAndWord() {
        val taps = mutableListOf<Triple<Int, Int, String>>()
        show(onWord = { c, t, w -> taps += Triple(c, t, w) })
        rule.onNodeWithText("fängt").performClick()
        val expectedToken = tokenize("Er fängt an.").indexOfFirst { it.text == "fängt" }
        assertEquals(listOf(Triple(1, expectedToken, "fängt")), taps)
        rule.onNodeWithTag("word-1-$expectedToken").assertExists()
    }

    @Test fun cjkModeMakesEachHanCharacterATappableWord() {
        val taps = mutableListOf<Triple<Int, Int, String>>()
        rule.setContent {
            TranscriptView(
                listOf(Cue(0, 1000, "我喜欢学习中文。", false)), currentIndex = 0, follow = FollowState(), onSeekToCue = {},
                onWordTap = { c, t, w -> taps += Triple(c, t, w) }, tokenizerMode = app.vsmobile.lang.TokenizerMode.CJK,
            )
        }
        rule.onNodeWithText("学").performClick()
        assertEquals(listOf(Triple(0, 3, "学")), taps)
    }

    private fun left(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().left

    @Test fun anArabicLineRunsFromRightToLeftAndItsLatinWordsFromLeftToRight() {
        val taps = mutableListOf<String>()
        rule.setContent {
            TranscriptView(
                listOf(Cue(0, 1000, "هاتف iPhone Pro جديد", false), Cue(1000, 2000, "Ein Satz.", false)), currentIndex = 0,
                follow = FollowState(), onSeekToCue = {}, onWordTap = { _, _, w -> taps += w },
            )
        }
        assertTrue(left("word-0-0") > left("word-0-4"))
        assertTrue(left("word-0-4") > left("word-0-2"))
        assertTrue(left("word-0-2") > left("word-0-6"))
        assertTrue(left("word-1-0") < left("word-1-2"))
        rule.onNodeWithTag("word-0-6", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("word-0-2", useUnmergedTree = true).performClick()
        assertEquals(listOf("جديد", "iPhone"), taps)
    }

    @Test fun aCharacterHasTheStateOfTheWordAtItsPlace() {
        val text = "学校。学生"
        rule.setContent {
            TranscriptView(
                listOf(Cue(0, 1000, text, false)), currentIndex = 0, follow = FollowState(), onSeekToCue = {}, onWordTap = { _, _, _ -> },
                tokenizerMode = app.vsmobile.lang.TokenizerMode.CJK, ankiLabels = true,
                wordPlaces = mapOf(text to mapOf(0 to WordState.KNOWN, 1 to WordState.KNOWN, 3 to WordState.UNKNOWN, 4 to WordState.UNKNOWN)),
            )
        }
        fun state(token: Int) = rule.onNodeWithTag("word-0-$token", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertEquals(state(0), state(1))
        assertTrue(state(0) != state(3))
    }

    @Test fun tappingTimestampSeeksToCue() {
        val seeks = mutableListOf<Int>()
        show(onSeek = { seeks += it })
        rule.onNodeWithTag("timestamp-1").performClick()
        assertEquals(listOf(1), seeks)
    }

    @Test fun tappingTheStripBelowTheTimeOfALongLineSeeksToIt() {
        val seeks = mutableListOf<Int>()
        val long = List(6) { "Ablaufpläne verändern, Mittel verschieben, mit Projekten jonglieren." }.joinToString(" ")
        rule.setContent {
            TranscriptView(listOf(Cue(0, 1000, "Kurz.", false), Cue(13_000, 18_000, long, false)), currentIndex = 0, follow = FollowState(), onSeekToCue = { seeks += it }, onWordTap = { _, _, _ -> })
        }
        val strip = rule.onNodeWithTag("timestamp-1").getBoundsInRoot()
        val time = rule.onNodeWithText("0:13", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("strip $strip should be taller than the time $time", strip.bottom - strip.top > time.bottom - time.top + 24.dp)
        rule.onNodeWithTag("timestamp-1").performTouchInput { click(bottomCenter.copy(y = bottom - 2f)) }
        assertEquals(listOf(1), seeks)
    }

    @Test fun followButtonOnlyWhenNotFollowing() {
        val follow = FollowState()
        show(follow = follow)
        rule.onAllNodesWithText("Follow").assertCountEquals(0)
        rule.runOnUiThread { follow.onUserScroll() }
        rule.waitForIdle()
        rule.waitForIdle()
        rule.onAllNodesWithText("Follow").assertCountEquals(1)
        rule.onNodeWithText("Follow").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Follow").assertCountEquals(0)
    }

    @Test fun whilePlayingItFollowsAgainAFewSecondsAfterTheLastScroll() {
        val follow = FollowState()
        rule.mainClock.autoAdvance = false
        rule.setContent { TranscriptView(cues, currentIndex = 0, follow = follow, onSeekToCue = {}, onWordTap = { _, _, _ -> }, followAfterMs = 5_000, playing = true) }
        rule.runOnUiThread { follow.onUserScroll() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(3_000)
        assertEquals(false, follow.following)
        rule.runOnUiThread { follow.onUserScroll() } // scrolling again starts the wait again
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(4_000)
        assertEquals(false, follow.following)
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(true, follow.following)
    }

    @Test fun whilePausedItWaitsForFollow() {
        val follow = FollowState()
        rule.mainClock.autoAdvance = false
        rule.setContent { TranscriptView(cues, currentIndex = 0, follow = follow, onSeekToCue = {}, onWordTap = { _, _, _ -> }, followAfterMs = 5_000, playing = false) }
        rule.runOnUiThread { follow.onUserScroll() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(20_000)
        assertEquals(false, follow.following)
    }

    @Test fun longPressAndDragSelectsAdjacentWordsAndReportsTheSpanOnRelease() {
        val spans = mutableListOf<WordSpan>()
        val taps = mutableListOf<String>()
        rule.setContent {
            TranscriptView(
                cues, currentIndex = 0, follow = FollowState(), onSeekToCue = {},
                onWordTap = { _, _, w -> taps += w }, onSelection = { spans += it },
            )
        }
        val tokens = tokenize("Er fängt an.")
        val first = tokens.indexOfFirst { it.text == "Er" }
        val last = tokens.indexOfFirst { it.text == "an" }
        val cue = rule.onNodeWithTag("cue-1").fetchSemanticsNode().boundsInRoot
        val start = rule.onNodeWithTag("word-1-$first").fetchSemanticsNode().boundsInRoot.center - cue.topLeft
        val end = rule.onNodeWithTag("word-1-$last").fetchSemanticsNode().boundsInRoot.center - cue.topLeft
        rule.onNodeWithTag("cue-1").performTouchInput { down(start) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag("cue-1").performTouchInput { moveTo(end) }
        rule.waitForIdle()
        rule.onNodeWithTag("cue-1").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf(WordSpan(1, 0, 2)), spans)
        assertEquals(emptyList<String>(), taps)
    }

    private fun described(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)
    private val noDescription = SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)
    private val states = mapOf("Ich" to WordState.UNKNOWN, "bin" to WordState.LEARNING, "Er" to WordState.KNOWN)

    @Test fun wordsCarryAStateDescriptionOnlyWhenStatesAreGiven() {
        rule.setContent { TranscriptView(cues, 0, FollowState(), {}, { _, _, _ -> }, wordStates = states) }
        rule.onNodeWithText("Ich").assert(described("unknown"))
        rule.onNodeWithText("bin").assert(described("learning"))
        rule.onNodeWithText("Er").assert(described("known"))
        rule.onNodeWithText("an").assert(noDescription) // no state for this word
    }

    @Test fun ankiModeUsesTheLegendWords() {
        rule.setContent { TranscriptView(cues, 0, FollowState(), {}, { _, _, _ -> }, wordStates = states, ankiLabels = true) }
        rule.onNodeWithText("Ich").assert(described("not in Anki"))
        rule.onNodeWithText("bin").assert(described("young or new"))
        rule.onNodeWithText("Er").assert(described("mature"))
    }

    @Test fun withoutStatesNoWordHasADescription() {
        show()
        rule.onNodeWithText("Ich").assert(noDescription)
    }

    @Test fun tappingAColouredWordStillReportsIt() {
        val taps = mutableListOf<String>()
        rule.setContent {
            TranscriptView(cues, 0, FollowState(), {}, { _, _, w -> taps += w }, wordStates = mapOf("fängt" to WordState.LEARNING))
        }
        rule.onNodeWithText("fängt").performClick()
        assertEquals(listOf("fängt"), taps)
    }

    /** The colour the word's text was really drawn with. */
    private fun drawnColour(text: String): Color {
        val out = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(out)
        return out.first().layoutInput.style.color
    }

    private fun themed(mode: ThemeMode, content: @Composable () -> Unit) =
        rule.setContent { VsTheme(InterfacePrefs(theme = mode, dynamicColor = false), content) }

    @Test fun wordsAreDrawnInTheLightThemeColours() {
        themed(ThemeMode.LIGHT) { TranscriptView(cues, 0, FollowState(), {}, { _, _, _ -> }, wordStates = states) }
        assertEquals(wordColor(WordState.UNKNOWN, false, Color.Unspecified), drawnColour("Ich"))
        assertEquals(wordColor(WordState.LEARNING, false, Color.Unspecified), drawnColour("bin"))
        assertEquals(Color(0xFF0B57D0), drawnColour("Ich"))
    }

    @Test fun wordsAreDrawnInTheDarkThemeColoursWhateverTheSystemSays() {
        themed(ThemeMode.DARK) { TranscriptView(cues, 0, FollowState(), {}, { _, _, _ -> }, wordStates = states) }
        assertEquals(Color(0xFFA8C7FA), drawnColour("Ich"))
        assertEquals(Color(0xFFFFB870), drawnColour("bin"))
    }

    @Test fun aSelectedWordIsDrawnInOnPrimaryContainer() {
        themed(ThemeMode.LIGHT) {
            TranscriptView(cues, 0, FollowState(), {}, { _, _, _ -> }, wordStates = mapOf("Er" to WordState.UNKNOWN, "fängt" to WordState.LEARNING))
        }
        val tokens = tokenize("Er fängt an.")
        val cue = rule.onNodeWithTag("cue-1").fetchSemanticsNode().boundsInRoot
        val start = rule.onNodeWithTag("word-1-${tokens.indexOfFirst { it.text == "Er" }}").fetchSemanticsNode().boundsInRoot.center - cue.topLeft
        val end = rule.onNodeWithTag("word-1-${tokens.indexOfFirst { it.text == "fängt" }}").fetchSemanticsNode().boundsInRoot.center - cue.topLeft
        rule.onNodeWithTag("cue-1").performTouchInput { down(start) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag("cue-1").performTouchInput { moveTo(end) }
        rule.waitForIdle()
        val on = accentColorScheme(Accent.DEFAULT, false).onPrimaryContainer
        assertEquals(on, drawnColour("Er"))
        assertEquals(on, drawnColour("fängt"))
    }
}
