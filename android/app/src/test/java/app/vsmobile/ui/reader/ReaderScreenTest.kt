package app.vsmobile.ui.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import app.vsmobile.epub.EpubChapter
import app.vsmobile.epub.EpubDoc
import app.vsmobile.library.Book
import app.vsmobile.ui.mining.NO_FORVO_WARNING
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReaderScreenTest {
    @get:Rule val rule = createComposeRule()

    private val doc = EpubDoc(
        "Momo", "Michael Ende",
        listOf(
            EpubChapter("Erstes Kapitel", listOf("Momo wohnte in einer Ruine.", "Sie hatte viele Freunde.")),
            EpubChapter("Zweites Kapitel", listOf("Die grauen Herren kamen.")),
        ),
        null,
    )

    private val taps = mutableListOf<List<Any>>()
    private val scrolled = mutableListOf<Pair<Int, Int>>()
    private var reachedEnd = 0
    private var dismissed = 0
    private var sources = 0
    private var rates = 0

    private fun show(ui: ReaderUi = ReaderUi.Ready(doc), position: ReaderPosition = ReaderPosition(0, 0, 1), banner: Boolean = false, rate: Boolean = false, next: String? = null) {
        rule.setContent {
            ReaderContent(
                doc = ui, position = position, forvoBanner = banner,
                onDismissBanner = { dismissed++ }, onOpenSources = { sources++ },
                onScrolled = { c, p -> scrolled += c to p }, onReachedEnd = { reachedEnd++ },
                onWordTap = { c, p, t, w -> taps += listOf(c, p, t, w) }, onSelection = { _, _ -> },
                onRate = if (rate) { { rates++ } } else null,
                nextInSeries = next?.let { n -> { n } },
            )
        }
    }

    @Test fun theScreenStaysOnWhileReadingUntilALongIdle() {
        var view: android.view.View? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            view = LocalView.current
            ReaderContent(
                doc = ReaderUi.Ready(doc), position = ReaderPosition(0, 0, 1), forvoBanner = false,
                onDismissBanner = {}, onOpenSources = {}, onScrolled = { _, _ -> }, onReachedEnd = {},
                onWordTap = { _, _, _, _ -> }, onSelection = { _, _ -> },
            )
        }
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(view!!.keepScreenOn)
        rule.mainClock.advanceTimeBy(SCREEN_ON_IDLE_MS + 1_000)
        assertFalse(view!!.keepScreenOn)
    }

    @Test fun theTitleIsTheBooksOwnElseTheFileName() {
        val book = Book("root/momo_v2.epub", "momo_v2", emptyList(), null, epubUri = "content://x/momo_v2.epub")
        assertEquals("Momo", readerTitle(book, ReaderUi.Ready(doc)))
        assertEquals("momo_v2", readerTitle(book, ReaderUi.Ready(doc.copy(title = "  "))))
        assertEquals("momo_v2", readerTitle(book, ReaderUi.Loading))
    }

    @Test fun aStripShowsTheShareReadAndEachChapterOpensWithADivider() {
        // Two of three paragraphs lie before chapter 2's first.
        show(position = ReaderPosition(1, 0, 1))
        rule.onNodeWithTag("reader-progress").assertRangeInfoEquals(ProgressBarRangeInfo(2f / 3f, 0f..1f))
        rule.onNodeWithTag("chapter-divider-1").assertIsDisplayed()
        rule.onNodeWithText("Chapter 2 of 2").assertIsDisplayed()
    }

    @Test fun theTextSizeRowStepsByTenPercentWithinTheRange() {
        var scale by mutableStateOf(1.5f)
        rule.setContent { TextSizeRow(scale, onScale = { scale = it }) }
        rule.onNodeWithTag("text-size").assertTextEquals("Text 150%")
        rule.onNodeWithTag("text-larger").performClick()
        rule.onNodeWithTag("text-size").assertTextEquals("Text 160%")
        rule.onNodeWithTag("text-larger").assertIsNotEnabled()
        rule.onNodeWithTag("text-smaller").performClick()
        assertEquals(1.5f, scale, 0.0001f)
    }

    @Test fun aTextStepNeverDriftsOrLeavesTheRange() {
        var s = 0.8f
        repeat(20) { s = stepScale(s, 1) }
        assertEquals(1.6f, s, 0f)
        repeat(20) { s = stepScale(s, -1) }
        assertEquals(0.8f, s, 0f)
        assertEquals(1.2f, stepScale(stepScale(1.0f, 1), 1), 0f)
    }

    @Test fun showsTheChapterAndATapLooksTheWordUp() {
        show()
        rule.onNodeWithText("Ruine").assertIsDisplayed()
        rule.onNodeWithTag("word-0-6").performClick()
        assertEquals(listOf(listOf(0, 0, 6, "einer")), taps)
    }

    @Test fun scrollingOnPastAChapterGoesIntoTheNextAndToTheEnd() {
        val long = EpubDoc(
            "Lang", null,
            listOf(
                EpubChapter("Eins", (1..30).map { "Absatz $it im ersten Kapitel." }),
                EpubChapter("Zwei", (1..30).map { "Absatz $it im zweiten Kapitel." }),
            ),
            null,
        )
        show(ui = ReaderUi.Ready(long))
        rule.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("the-end"))
        rule.waitForIdle()
        rule.onNodeWithTag("the-end").assertIsDisplayed()
        assertTrue(reachedEnd > 0)
        assertTrue(scrolled.toString(), scrolled.any { it.first == 1 })
    }

    @Test fun theEndOffersToRateTheBookOnHardcover() {
        show(rate = true)
        rule.onNodeWithTag("reader-list").performScrollToNode(hasText("Rate on Hardcover"))
        rule.onNodeWithText("Rate on Hardcover").performClick()
        assertEquals(1, rates)
    }

    @Test fun theEndNamesTheNextBookInTheSeries() {
        show(rate = true, next = "Next in Panem: Das Lied (not in your library)")
        rule.onNodeWithTag("reader-list").performScrollToNode(hasText("Rate on Hardcover"))
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Next in Panem: Das Lied (not in your library)").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun withoutHardcoverTheEndOffersNoRating() {
        show()
        rule.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("the-end"))
        rule.onNodeWithText("Rate on Hardcover").assertDoesNotExist()
    }

    @Test fun aShortLastChapterStillOpensAtTheTop() {
        val long = EpubDoc(
            "Lang", null,
            listOf(EpubChapter("Eins", (1..30).map { "Absatz $it im ersten Kapitel." }), EpubChapter("Zwei", listOf("Kurz."))),
            null,
        )
        show(ui = ReaderUi.Ready(long), position = ReaderPosition(1, 0, 1))
        rule.waitForIdle()
        assertEquals(1 to 0, scrolled.last())
    }

    @Test fun aFirstParagraphThatRepeatsTheTitleIsSetLarger() {
        assertTrue(isHeading("Erstes Kapitel", 0, " Erstes Kapitel "))
        assertFalse(isHeading("Erstes Kapitel", 1, "Erstes Kapitel"))
        assertFalse(isHeading("Erstes Kapitel", 0, "Momo wohnte in einer Ruine."))
        val titled = EpubDoc("Momo", null, listOf(EpubChapter("Erstes Kapitel", listOf("Erstes Kapitel", "Momo wohnte in einer Ruine."))), null)
        show(ui = ReaderUi.Ready(titled))
        assertTrue(fontSize("Erstes") > fontSize("Momo") * 1.3f)
    }

    private fun fontSize(text: String): Float {
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onNodeWithText(text).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(out)
        return out.first().layoutInput.style.fontSize.value
    }

    @Test fun aWordInALaterChapterIsTappedWithItsChapter() {
        show()
        // "Die grauen Herren kamen." is chapter 2's first paragraph, the book's third: word "Herren" is token 4.
        rule.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("word-2-4"))
        rule.onNodeWithTag("word-2-4").performClick()
        assertEquals(listOf(listOf(1, 0, 4, "Herren")), taps)
    }

    @Test fun theForvoBannerOffersSetupAndDismiss() {
        show(banner = true)
        rule.onNodeWithText(NO_FORVO_WARNING).assertIsDisplayed()
        rule.onNodeWithTag("forvo-setup").performClick()
        rule.onNodeWithTag("forvo-dismiss").performClick()
        assertEquals(1, sources)
        assertEquals(1, dismissed)
    }

    @Test fun noBannerWhenAKeyIsSet() {
        show(banner = false)
        rule.onAllNodesWithTag("forvo-banner").assertCountEquals(0)
    }

    @Test fun aBookThatCantBeOpenedSaysWhy() {
        show(ui = ReaderUi.Failed("This book is protected (DRM) and can't be opened"))
        rule.onNodeWithText("This book is protected (DRM) and can't be opened").assertIsDisplayed()
    }

    @Test fun theTitleListsTheChapters() {
        val picked = mutableListOf<Int>()
        rule.setContent { ReaderChapterTitle("Momo", doc.chapters.map { it.title }, 0, onPick = { picked += it }) }
        rule.onNodeWithText("Momo – Erstes Kapitel").performClick()
        rule.onNodeWithTag("reader-chapter-1").performClick()
        assertEquals(listOf(1), picked)
    }
}
