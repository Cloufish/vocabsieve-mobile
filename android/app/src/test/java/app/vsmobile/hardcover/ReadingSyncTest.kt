package app.vsmobile.hardcover

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReadingSyncTest {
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
        override suspend fun chosen(bookId: String): HcBook? = null
        override suspend fun choose(bookId: String, book: HcBook) {}
    }

    private val momo = """{"id":"5","title":"Momo","author_names":["Michael Ende"]}"""

    private fun reply(q: String, docs: List<String> = listOf(momo), mine: String = "[]", saveError: String? = null): HttpReply = when {
        "search(" in q -> HttpReply(200, """{"data":{"search":{"results":{"hits":[${docs.joinToString(",") { """{"document":$it}""" }}]}}}}""")
        "user_books(where" in q -> HttpReply(200, """{"data":{"me":[{"user_books":$mine}]}}""")
        "insert_user_book" in q -> HttpReply(200, """{"data":{"insert_user_book":{"id":1,"error":${saveError?.let { "\"$it\"" } ?: "null"}}}}""")
        "update_user_book" in q -> HttpReply(200, """{"data":{"update_user_book":{"id":9,"error":null}}}""")
        else -> HttpReply(200, """{"data":{}}""")
    }

    private val done = mutableSetOf<String>()

    private fun sync(http: FakeHttp) =
        ReadingSync(Hardcover(http, token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {}), done = { done.toSet() }, markDone = { done += it })

    @Test fun aStartedBookGoesOnCurrentlyReadingOnce() = runTest {
        val http = FakeHttp { reply(it) }
        val s = sync(http)
        s.sync(listOf("momo" to BookRef("Momo", null)))
        assertTrue(http.queries.last(), http.queries.last().contains("insert_user_book(object: {book_id: 5, status_id: 2})"))
        assertEquals(setOf("momo"), done)
        val n = http.queries.size
        s.sync(listOf("momo" to BookRef("Momo", null)))
        assertEquals(n, http.queries.size)
    }

    @Test fun aBookWantedToReadMovesToCurrentlyReading() = runTest {
        val http = FakeHttp { reply(it, mine = """[{"id":9,"rating":null,"status_id":1}]""") }
        sync(http).sync(listOf("momo" to BookRef("Momo", null)))
        assertTrue(http.queries.last(), http.queries.last().contains("update_user_book(id: 9, object: {status_id: 2})"))
    }

    @Test fun aBookAlreadyReadOrBeingReadIsLeftAlone() = runTest {
        for (status in listOf(2, 3)) {
            done.clear()
            val http = FakeHttp { reply(it, mine = """[{"id":9,"rating":4,"status_id":$status}]""") }
            sync(http).sync(listOf("momo" to BookRef("Momo", null)))
            assertTrue(http.queries.none { "mutation" in it })
            assertEquals(setOf("momo"), done)
        }
    }

    @Test fun aBookHardcoverDoesntKnowIsTriedAgainLater() = runTest {
        val http = FakeHttp { reply(it, docs = emptyList()) }
        sync(http).sync(listOf("x" to BookRef("Unbekannt", null)))
        assertEquals(emptySet<String>(), done)
    }

    @Test fun aSaveThatFailsIsTriedAgainLater() = runTest {
        val http = FakeHttp { reply(it, saveError = "Something broke") }
        sync(http).sync(listOf("momo" to BookRef("Momo", null)))
        assertEquals(emptySet<String>(), done)
    }
}
