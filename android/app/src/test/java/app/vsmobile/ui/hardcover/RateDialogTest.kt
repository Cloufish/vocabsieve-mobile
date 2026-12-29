package app.vsmobile.ui.hardcover

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import app.vsmobile.hardcover.BookRef
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.HardcoverHttp
import app.vsmobile.hardcover.HardcoverStore
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.HttpReply
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RateDialogTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private class FakeHttp(var reply: (String) -> HttpReply) : HardcoverHttp {
        val queries = mutableListOf<String>()
        override suspend fun post(token: String, body: String): HttpReply {
            val q = Json.parseToJsonElement(body).jsonObject["query"]!!.jsonPrimitive.content
            queries += q
            return reply(q)
        }
    }

    private class MemStore : HardcoverStore {
        val chosen = mutableMapOf<String, HcBook>()
        override suspend fun chosen(bookId: String): HcBook? = chosen[bookId]
        override suspend fun choose(bookId: String, book: HcBook) { chosen[bookId] = book }
    }

    private val momo = """{"id":"5","title":"Momo","slug":"momo","author_names":["Michael Ende"],"release_year":1973,"rating":4.3,"ratings_count":250}"""
    private val jim = """{"id":"6","title":"Jim Knopf und Lukas der Lokomotivführer","slug":"jim-knopf","author_names":["Michael Ende"],"release_year":1960,"rating":4.1,"ratings_count":90}"""

    private fun reply(q: String, docs: List<String>, mine: String = "[]", saveError: String? = null): HttpReply = when {
        "search(" in q -> HttpReply(200, """{"data":{"search":{"results":{"hits":[${docs.joinToString(",") { """{"document":$it}""" }}]}}}}""")
        "user_books(where" in q -> HttpReply(200, """{"data":{"me":[{"user_books":$mine}]}}""")
        "insert_user_book" in q -> HttpReply(200, """{"data":{"insert_user_book":{"id":1,"error":${saveError?.let { "\"$it\"" } ?: "null"}}}}""")
        "update_user_book" in q -> HttpReply(200, """{"data":{"update_user_book":{"id":9,"error":null}}}""")
        else -> HttpReply(200, """{"data":{}}""")
    }

    private val saved = mutableListOf<String>()

    private fun show(http: FakeHttp, store: MemStore = MemStore(), title: String = "Momo") {
        val hc = Hardcover(http, token = { "tok" }, store = store, cacheDir = tmp.root, pause = {})
        rule.setContent { HardcoverRateDialog(hc, "book", BookRef(title, null), onDismiss = {}, onSaved = { saved += it }) }
    }

    private fun waitForText(text: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theMatchIsShownAndHalfAStarIsSavedAsRead() {
        val http = FakeHttp { reply(it, listOf(momo)) }
        show(http)
        waitForText("Michael Ende \u00B7 1973")
        rule.onNodeWithText("\u2605 4.3 \u00B7 250 ratings").assertExists()
        rule.onNodeWithTag("star-5").performScrollTo().performClick()
        rule.onNodeWithTag("star-5").performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { saved.isNotEmpty() }
        assertEquals(listOf("Rated 4.5 \u2605 on Hardcover"), saved)
        assertTrue(http.queries.last(), http.queries.last().contains("insert_user_book(object: {book_id: 5, status_id: 3, rating: 4.5})"))
    }

    @Test fun aRatingAlreadyGivenIsShownAndUpdated() {
        val http = FakeHttp { reply(it, listOf(momo), mine = """[{"id":9,"rating":3,"status_id":3}]""") }
        show(http)
        waitForText("You rated it 3 \u2605 on Hardcover")
        rule.onNodeWithTag("star-4").performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { saved.isNotEmpty() }
        assertTrue(http.queries.last(), http.queries.last().contains("update_user_book(id: 9, object: {status_id: 3, rating: 4.0})"))
    }

    @Test fun aReviewWrittenInTheDialogIsSavedWithTheRating() {
        val http = FakeHttp { reply(it, listOf(momo), mine = """[{"id":9,"rating":3,"status_id":3,"review_markdown":"Schön."}]""") }
        val hc = Hardcover(http, token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {})
        rule.setContent { HardcoverRateDialog(hc, "book", BookRef("Momo", null), onDismiss = {}, onSaved = { saved += it }, language = "German") }
        waitForText("Schön.")
        rule.onNodeWithText("Review in German (optional)").assertExists()
        rule.onNodeWithTag("hardcover-review").performScrollTo().performTextReplacement("Sehr schön.")
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { saved.isNotEmpty() }
        assertTrue(http.queries.last(), http.queries.last().contains("""rating: 3.0, review_markdown: "Sehr schön."})"""))
    }

    @Test fun anotherBookCanBePickedAndIsRemembered() {
        val store = MemStore()
        val http = FakeHttp { reply(it, listOf(momo, jim)) }
        show(http, store)
        waitForText("Not this book?")
        rule.onNodeWithText("Not this book?").performClick()
        rule.onNodeWithTag("hardcover-query").performTextReplacement("Jim Knopf")
        rule.onNodeWithTag("hardcover-search").performClick()
        waitForText("Jim Knopf und Lukas der Lokomotivführer")
        rule.onNodeWithText("Jim Knopf und Lukas der Lokomotivführer").performScrollTo().performClick()
        rule.waitUntil(5_000) { store.chosen["book"] != null }
        assertEquals(6L, store.chosen["book"]?.id)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("star-3").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("star-3").performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { saved.isNotEmpty() }
        assertTrue(http.queries.last(), http.queries.last().contains("book_id: 6"))
    }

    @Test fun withoutAMatchTheUserCanSearch() {
        val http = FakeHttp { reply(it, emptyList()) }
        show(http, title = "Unbekannt")
        waitForText("Hardcover has no book called \"Unbekannt\"")
        rule.onNodeWithTag("hardcover-query").assertExists()
        rule.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test fun aRatingHardcoverRefusesSaysWhyAndStaysOpen() {
        val http = FakeHttp { reply(it, listOf(momo), saveError = "Book not found") }
        show(http)
        waitForText("Michael Ende \u00B7 1973")
        rule.onNodeWithTag("star-2").performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        waitForText("Hardcover: Book not found")
        assertEquals(emptyList<String>(), saved)
        rule.onNodeWithText("Save").assertExists()
    }

    @Test fun tappingAStarGivesItAndTappingItAgainTakesHalfAway() {
        assertEquals(4.0, nextRating(0.0, 4), 0.0)
        assertEquals(3.5, nextRating(4.0, 4), 0.0)
        assertEquals(4.0, nextRating(3.5, 4), 0.0)
        assertEquals(0.5, nextRating(1.0, 1), 0.0)
        assertEquals(2.0, nextRating(4.5, 2), 0.0)
    }

    @Test fun aRatingReadsAsWholeOrHalfStars() {
        assertEquals("3", starsText(3.0))
        assertEquals("4.5", starsText(4.5))
    }
}
