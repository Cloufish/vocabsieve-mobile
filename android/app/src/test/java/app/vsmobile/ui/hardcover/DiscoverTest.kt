package app.vsmobile.ui.hardcover

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.HardcoverHttp
import app.vsmobile.hardcover.HardcoverStore
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.HttpReply
import app.vsmobile.library.Book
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
class DiscoverTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val queries = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val messages = mutableListOf<String>()
    private val opened = mutableListOf<Book>()

    private val http = object : HardcoverHttp {
        override suspend fun post(token: String, body: String): HttpReply {
            val q = Json.parseToJsonElement(body).jsonObject["query"]!!.jsonPrimitive.content
            queries += q
            val book = { id: Int, t: String -> """{"book":{"id":$id,"title":"$t","slug":"s$id","rating":4.2,"ratings_count":12,"cached_contributors":[{"author":{"name":"Autor $id"}}]}}""" }
            return HttpReply(
                200,
                when {
                    "editions(" in q && "_eq: 2" in q -> """{"data":{"editions":[${book(1, "Momo")},${book(2, "Krabat")}]}}"""
                    "editions(" in q -> """{"data":{"editions":[${book(3, "Der Vorleser")}]}}"""
                    "status_id: {_eq: 1}" in q -> """{"data":{"me":[{"user_books":[${book(4, "Tintenherz")}]}]}}"""
                    "user_books(where: {book_id" in q -> """{"data":{"me":[{"user_books":[]}]}}"""
                    "insert_user_book" in q -> """{"data":{"insert_user_book":{"id":1,"error":null}}}"""
                    else -> """{"data":{}}"""
                },
            )
        }
    }

    private fun show() {
        val hc = Hardcover(http, token = { "tok" }, store = object : HardcoverStore {
            override suspend fun chosen(bookId: String): HcBook? = null
            override suspend fun choose(bookId: String, book: HcBook) {}
        }, cacheDir = tmp.root, pause = {})
        val library = listOf(Book("m", "Momo", emptyList(), null))
        rule.setContent { HardcoverDiscover(hc, "de", "German", library, onMessage = { messages += it }, onOpenBook = { opened += it }) }
    }

    private fun waitForText(text: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun popularAudiobooksInTheLanguageAreListedWithWhatTheLibraryHas() {
        show()
        waitForText("Krabat")
        rule.onNodeWithText("Momo").assertExists()
        rule.onNodeWithText("In your library").assertExists()
        assertTrue(queries.first(), queries.first().contains("code2: {_eq: \"de\"}"))
    }

    @Test fun aBookInTheLibraryOpensFromTheList() {
        show()
        waitForText("Krabat")
        rule.onNodeWithText("In your library").performClick()
        assertEquals(listOf("m"), opened.map { it.id })
    }

    @Test fun aBookCanGoOnWantToRead() {
        show()
        waitForText("Krabat")
        rule.onNodeWithTag("want-2").performClick()
        rule.waitUntil(5_000) { messages.isNotEmpty() }
        assertEquals(listOf("Krabat is on your Want to Read shelf"), messages)
        assertTrue(queries.last(), queries.last().contains("insert_user_book(object: {book_id: 2, status_id: 1})"))
    }

    @Test fun theOtherListsAreOneTapAway() {
        show()
        waitForText("Krabat")
        rule.onNodeWithText("Books").performClick()
        waitForText("Der Vorleser")
        rule.onNodeWithText("Your Want to Read").performClick()
        waitForText("Tintenherz")
    }
}
