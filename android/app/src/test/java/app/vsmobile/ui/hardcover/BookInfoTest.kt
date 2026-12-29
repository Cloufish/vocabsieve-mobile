package app.vsmobile.ui.hardcover

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import app.vsmobile.hardcover.BookRef
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.HardcoverHttp
import app.vsmobile.hardcover.HardcoverStore
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.HttpReply
import app.vsmobile.library.Book
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BookInfoTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private class FakeHttp(var reply: (String) -> HttpReply) : HardcoverHttp {
        override suspend fun post(token: String, body: String): HttpReply =
            reply(Json.parseToJsonElement(body).jsonObject["query"]!!.jsonPrimitive.content)
    }

    private class MemStore : HardcoverStore {
        override suspend fun chosen(bookId: String): HcBook? = null
        override suspend fun choose(bookId: String, book: HcBook) {}
    }

    private val hit = """{"id":"10","title":"Flammender Zorn","author_names":["Suzanne Collins"]}"""
    private val details = """{"id":10,"title":"Flammender Zorn","slug":"fz","release_year":2010,"rating":4.1,"ratings_count":900,"pages":430,
        "description":"Katniss kämpft.","cached_contributors":[{"author":{"name":"Suzanne Collins"}}],
        "cached_tags":{"Genre":[{"tag":"Dystopian"},{"tag":"Young Adult"}],"Mood":[{"tag":"tense"}]},
        "default_audio_edition":{"audio_seconds":45296,"contributions":[{"contribution":"Narrator","author":{"name":"Maria Koschny"}}]},
        "book_series":[{"position":3,"series":{"name":"Die Tribute von Panem","primary_books_count":4,"book_series":[
            {"position":3,"book":{"id":10,"title":"Flammender Zorn"}},{"position":4,"book":{"id":11,"title":"Das Lied von Vogel und Schlange"}}]}}]}"""

    private fun reply(q: String): HttpReply = when {
        "search(" in q -> HttpReply(200, """{"data":{"search":{"results":{"hits":[{"document":$hit}]}}}}""")
        "books(where" in q -> HttpReply(200, """{"data":{"books":[$details]}}""")
        else -> HttpReply(200, """{"data":{}}""")
    }

    private fun waitForText(text: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theSheetShowsWhatHardcoverKnows() {
        val hc = Hardcover(FakeHttp(::reply), token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {})
        val library = listOf(Book("a", "10 Flammender Zorn", emptyList(), null), Book("b", "Das Lied von Vogel und Schlange", emptyList(), null))
        rule.setContent { HardcoverBookInfo(hc, "a", BookRef("10 Flammender Zorn", null), library, onDismiss = {}) }
        waitForText("Flammender Zorn")
        rule.onNodeWithText("Suzanne Collins \u00B7 2010").assertExists()
        rule.onNodeWithText("Book 3 of 4 in Die Tribute von Panem").assertExists()
        rule.onNodeWithText("Next in Die Tribute von Panem: Das Lied von Vogel und Schlange (in your library)").assertExists()
        rule.onNodeWithText("12h 34m audiobook \u00B7 430 pages").assertExists()
        rule.onNodeWithText("Read by Maria Koschny").assertExists()
        rule.onNodeWithText("Dystopian, Young Adult").assertExists()
        rule.onNodeWithText("tense").assertExists()
        rule.onNodeWithText("Katniss kämpft.").assertExists()
    }

    @Test fun aBookHardcoverDoesntHaveSaysSo() {
        val hc = Hardcover(FakeHttp { q -> if ("search(" in q) HttpReply(200, """{"data":{"search":{"results":{"hits":[]}}}}""") else reply(q) },
            token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {})
        rule.setContent { HardcoverBookInfo(hc, "x", BookRef("Unbekannt", null), emptyList(), onDismiss = {}) }
        waitForText("Hardcover has no book called \"Unbekannt\". Rate it to pick one.")
    }
}
