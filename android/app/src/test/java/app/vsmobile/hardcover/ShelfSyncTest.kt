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
import java.time.LocalDate

class ShelfSyncTest {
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
    private val today = LocalDate.of(2026, 12, 29)

    private fun reply(q: String, docs: List<String> = listOf(momo), mine: String = "[]", saveError: String? = null): HttpReply = when {
        "search(" in q -> HttpReply(200, """{"data":{"search":{"results":{"hits":[${docs.joinToString(",") { """{"document":$it}""" }}]}}}}""")
        "user_book_reads(order_by" in q -> HttpReply(200, """{"data":{"me":[{"user_books":[{"user_book_reads":[{"id":77}]}]}]}}""")
        "user_books(where" in q -> HttpReply(200, """{"data":{"me":[{"user_books":$mine}]}}""")
        "update_user_book_read" in q -> HttpReply(200, """{"data":{"update_user_book_read":{"id":77,"error":null}}}""")
        "insert_user_book" in q -> HttpReply(200, """{"data":{"insert_user_book":{"id":1,"error":${saveError?.let { "\"$it\"" } ?: "null"}}}}""")
        "update_user_book" in q -> HttpReply(200, """{"data":{"update_user_book":{"id":9,"error":${saveError?.let { "\"$it\"" } ?: "null"}}}}""")
        else -> HttpReply(200, """{"data":{}}""")
    }

    private val synced = mutableMapOf<String, Int>()

    private fun sync(http: FakeHttp) =
        ShelfSync(Hardcover(http, token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {}), synced = { synced.toMap() }, markSynced = { id, s -> synced[id] = s }, today = { today })

    private fun item(status: Int, date: LocalDate? = null) = ShelfItem("momo", BookRef("Momo", null), status, date)
    private fun mine(status: Int) = """[{"id":9,"rating":null,"status_id":$status}]"""
    private fun FakeHttp.saved() = queries.filter { "mutation" in it }

    @Test fun aStartedBookGoesOnCurrentlyReadingOnce() = runTest {
        val http = FakeHttp { reply(it) }
        val s = sync(http)
        s.sync(listOf(item(STATUS_READING)))
        assertTrue(http.saved().single(), http.saved().single().contains("insert_user_book(object: {book_id: 5, status_id: 2})"))
        assertEquals(mapOf("momo" to 2), synced)
        val n = http.queries.size
        s.sync(listOf(item(STATUS_READING)))
        assertEquals(n, http.queries.size)
    }

    @Test fun anAudiobookGoesOnTheShelfInAnAudiobookEditionOfTheProfilesLanguage() = runTest {
        val http = FakeHttp { q -> if ("language: {code2" in q) HttpReply(200, """{"data":{"editions":[{"id":11,"reading_format_id":1},{"id":12,"reading_format_id":2}]}}""") else reply(q) }
        val hc = Hardcover(http, token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {}, language = { "de" })
        ShelfSync(hc, synced = { synced.toMap() }, markSynced = { id, s -> synced[id] = s }, today = { today }).sync(listOf(item(STATUS_READING)))
        assertTrue(http.saved().single(), http.saved().single().contains("insert_user_book(object: {book_id: 5, status_id: 2, edition_id: 12})"))
    }

    @Test fun aBookWantedToReadOrPausedMovesToCurrentlyReading() = runTest {
        for (status in listOf(STATUS_WANT_TO_READ, STATUS_PAUSED)) {
            synced.clear()
            val http = FakeHttp { reply(it, mine = mine(status)) }
            sync(http).sync(listOf(item(STATUS_READING)))
            assertTrue(http.saved().single(), http.saved().single().contains("update_user_book(id: 9, object: {status_id: 2})"))
        }
    }

    @Test fun aBookReadOrNotFinishedOnHardcoverIsNotStartedAgain() = runTest {
        for (status in listOf(STATUS_READ, STATUS_DNF)) {
            synced.clear()
            val http = FakeHttp { reply(it, mine = mine(status)) }
            sync(http).sync(listOf(item(STATUS_READING)))
            assertTrue(http.saved().isEmpty())
            assertEquals(mapOf("momo" to 2), synced)
        }
    }

    @Test fun anUnstartedBookGoesOnWantToReadOnlyWhenOnNoShelf() = runTest {
        val http = FakeHttp { reply(it) }
        sync(http).sync(listOf(item(STATUS_WANT_TO_READ)))
        assertTrue(http.saved().single(), http.saved().single().contains("insert_user_book(object: {book_id: 5, status_id: 1})"))

        synced.clear()
        val read = FakeHttp { reply(it, mine = mine(STATUS_READ)) }
        sync(read).sync(listOf(item(STATUS_WANT_TO_READ)))
        assertTrue(read.saved().isEmpty())
    }

    @Test fun aBookLeftAloneIsPausedOnlyFromCurrentlyReading() = runTest {
        val http = FakeHttp { reply(it, mine = mine(STATUS_READING)) }
        sync(http).sync(listOf(item(STATUS_PAUSED)))
        assertTrue(http.saved().single(), http.saved().single().contains("update_user_book(id: 9, object: {status_id: 4})"))

        synced.clear()
        val none = FakeHttp { reply(it) }
        sync(none).sync(listOf(item(STATUS_PAUSED)))
        assertTrue(none.saved().isEmpty())
    }

    @Test fun aFinishedBookIsMarkedReadOnTheDayItWasFinished() = runTest {
        val http = FakeHttp { reply(it, mine = mine(STATUS_READING)) }
        sync(http).sync(listOf(item(STATUS_READ, LocalDate.of(2026, 12, 20))))
        val saved = http.saved()
        assertTrue(saved[0], saved[0].contains("update_user_book(id: 9, object: {status_id: 3})"))
        assertTrue(saved[1], saved[1].contains("""update_user_book_read(id: 77, object: {finished_at: "2026-12-20"})"""))
    }

    @Test fun aBookStartedBeforeTodayKeepsItsStartDate() = runTest {
        val http = FakeHttp { reply(it) }
        sync(http).sync(listOf(item(STATUS_READING, LocalDate.of(2026, 11, 2))))
        assertTrue(http.saved().last(), http.saved().last().contains("""update_user_book_read(id: 77, object: {started_at: "2026-11-02"})"""))
    }

    @Test fun aDateOfTodayNeedsNoFix() = runTest {
        val http = FakeHttp { reply(it, mine = mine(STATUS_READING)) }
        sync(http).sync(listOf(item(STATUS_READ, today)))
        assertEquals(1, http.saved().size)
    }

    @Test fun aBookAlreadyReadIsNotTouchedWhenFinished() = runTest {
        val http = FakeHttp { reply(it, mine = mine(STATUS_READ)) }
        sync(http).sync(listOf(item(STATUS_READ, LocalDate.of(2026, 12, 20))))
        assertTrue(http.saved().isEmpty())
        assertEquals(mapOf("momo" to 3), synced)
    }

    @Test fun aBookHardcoverDoesntKnowIsTriedAgainLater() = runTest {
        val http = FakeHttp { reply(it, docs = emptyList()) }
        sync(http).sync(listOf(ShelfItem("x", BookRef("Unbekannt", null), STATUS_READING)))
        assertEquals(emptyMap<String, Int>(), synced)
    }

    @Test fun aSaveThatFailsIsTriedAgainLater() = runTest {
        val http = FakeHttp { reply(it, saveError = "Something broke") }
        sync(http).sync(listOf(item(STATUS_READING)))
        assertEquals(emptyMap<String, Int>(), synced)
    }
}

class ShelfForTest {
    private val zone = java.time.ZoneOffset.UTC
    private val now = LocalDate.of(2026, 12, 29).atStartOfDay(zone).toInstant().toEpochMilli()
    private val day = 24L * 3600 * 1000
    private fun book(id: String) = app.vsmobile.library.Book(id, id, emptyList(), null)
    private fun state(updatedAt: Long, finished: Boolean = false) = app.vsmobile.data.BookState("x", 0, "a", 0, 1f, finished, updatedAt)

    @Test fun eachBookGetsTheShelfItsStateSays() {
        val books = listOf(book("new"), book("reading"), book("old"), book("done"))
        val states = mapOf(
            "reading" to state(now - day), "old" to state(now - 31 * day), "done" to state(now - 9 * day, finished = true),
        )
        val started = mapOf("reading" to LocalDate.of(2026, 12, 1).toEpochDay())
        val got = shelvesFor(books, states, wantToRead = true, pause = true, startedOn = started, now = now, zone = zone)
            .associate { (b, s) -> b.id to (s.first to s.second) }
        assertEquals(STATUS_WANT_TO_READ to null, got["new"])
        assertEquals(STATUS_READING to LocalDate.of(2026, 12, 1), got["reading"])
        assertEquals(STATUS_PAUSED to null, got["old"])
        assertEquals(STATUS_READ to LocalDate.of(2026, 12, 20), got["done"])
    }

    @Test fun withoutWantToReadOrPausingBooksStayPut() {
        val books = listOf(book("new"), book("old"))
        val got = shelvesFor(books, mapOf("old" to state(now - 31 * day)), wantToRead = false, pause = false, startedOn = emptyMap(), now = now, zone = zone)
            .associate { (b, s) -> b.id to s.first }
        assertEquals(mapOf("old" to STATUS_READING), got)
    }
}
