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

class ProgressSyncTest {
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

    private fun edition(id: Int, format: Int, pages: Int? = null, seconds: Int? = null) =
        """{"id":$id,"pages":${pages ?: "null"},"audio_seconds":${seconds ?: "null"},"reading_format_id":$format}"""

    /** One library entry with [status], its open read (none when [read] is null) and the book's default editions. */
    private fun entry(
        status: Int = 2,
        read: String? = """{"id":77,"progress":null,"progress_pages":null,"progress_seconds":null,"edition":${edition(3, 2, seconds = 36000)}}""",
        audio: String = "null", ebook: String = "null", physical: String = "null",
    ) = """[{"id":9,"status_id":$status,"user_book_reads":[${read ?: ""}],
        "book":{"default_audio_edition":$audio,"default_ebook_edition":$ebook,"default_physical_edition":$physical}}]"""

    private fun reply(q: String, mine: String = entry(), saveError: String? = null): HttpReply = when {
        "search(" in q -> HttpReply(200, """{"data":{"search":{"results":{"hits":[{"document":$momo}]}}}}""")
        "user_book_reads" in q -> HttpReply(200, """{"data":{"me":[{"user_books":$mine}]}}""")
        "update_user_book_read" in q -> HttpReply(200, """{"data":{"update_user_book_read":{"id":77,"error":${saveError?.let { "\"$it\"" } ?: "null"}}}}""")
        else -> HttpReply(200, """{"data":{}}""")
    }

    private val sent = mutableMapOf<String, Int>()

    private fun sync(http: FakeHttp) =
        ProgressSync(Hardcover(http, token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {}), sent = { sent.toMap() }, markSent = { id, p -> sent[id] = p })

    private fun item(percent: Int, audio: Boolean = true) = ProgressItem("momo", BookRef("Momo", null), percent, audio)

    private fun FakeHttp.saved() = queries.filter { "mutation" in it }

    @Test fun anAudiobookSendsTheSecondsOfItsReadsEdition() = runTest {
        val http = FakeHttp { reply(it) }
        sync(http).sync(listOf(item(25)))
        assertTrue(http.saved().single(), http.saved().single().contains("update_user_book_read(id: 77, object: {progress_seconds: 9000, progress: 25})"))
        assertEquals(mapOf("momo" to 25), sent)
    }

    @Test fun anEbookSendsPages() = runTest {
        val read = """{"id":77,"progress":null,"edition":${edition(4, 4, pages = 200)}}"""
        val http = FakeHttp { reply(it, mine = entry(read = read)) }
        sync(http).sync(listOf(item(30, audio = false)))
        assertTrue(http.saved().single(), http.saved().single().contains("update_user_book_read(id: 77, object: {progress_pages: 60, progress: 30})"))
    }

    @Test fun aReadWithoutAnEditionGetsTheBooksDefaultEditionForItsFormat() = runTest {
        val read = """{"id":77,"progress":null,"edition":null}"""
        val http = FakeHttp {
            reply(it, mine = entry(read = read, audio = edition(12, 2, seconds = 1000), ebook = edition(13, 4, pages = 300), physical = edition(14, 1, pages = 280)))
        }
        sync(http).sync(listOf(item(10)))
        assertTrue(http.saved().single(), http.saved().single().contains("object: {edition_id: 12, progress_seconds: 100, progress: 10}"))

        sent.clear()
        sync(http).sync(listOf(item(10, audio = false)))
        assertTrue(http.saved().last(), http.saved().last().contains("object: {edition_id: 13, progress_pages: 30, progress: 10}"))
    }

    @Test fun anEbookWithNoEbookEditionUsesThePrintedOne() = runTest {
        val read = """{"id":77,"progress":null,"edition":null}"""
        val http = FakeHttp { reply(it, mine = entry(read = read, physical = edition(14, 1, pages = 280))) }
        sync(http).sync(listOf(item(50, audio = false)))
        assertTrue(http.saved().single(), http.saved().single().contains("object: {edition_id: 14, progress_pages: 140, progress: 50}"))
    }

    @Test fun progressStopsShortOfTheEndSoTheBookIsNotFinished() = runTest {
        val read = """{"id":77,"progress":null,"edition":${edition(4, 4, pages = 50)}}"""
        val http = FakeHttp { reply(it, mine = entry(read = read)) }
        sync(http).sync(listOf(item(99, audio = false)))
        assertTrue(http.saved().single(), http.saved().single().contains("progress_pages: 49, progress: 99"))
    }

    @Test fun progressNeverGoesBackOnHardcover() = runTest {
        val read = """{"id":77,"progress":50.0,"edition":${edition(3, 2, seconds = 36000)}}"""
        val http = FakeHttp { reply(it, mine = entry(read = read)) }
        sync(http).sync(listOf(item(30)))
        assertTrue(http.saved().isEmpty())
        assertEquals(mapOf("momo" to 30), sent)
    }

    @Test fun hardcoversOwnProgressIsWorkedOutFromPagesWhenItHasNoPercent() = runTest {
        val read = """{"id":77,"progress":null,"progress_pages":150,"edition":${edition(4, 4, pages = 200)}}"""
        val http = FakeHttp { reply(it, mine = entry(read = read)) }
        sync(http).sync(listOf(item(60, audio = false)))
        assertTrue(http.saved().isEmpty())
    }

    @Test fun theSamePercentIsSentOnlyOnce() = runTest {
        val http = FakeHttp { reply(it) }
        val s = sync(http)
        s.sync(listOf(item(25)))
        val n = http.queries.size
        s.sync(listOf(item(25)))
        assertEquals(n, http.queries.size)
        s.sync(listOf(item(26)))
        assertEquals(2, http.saved().size)
    }

    @Test fun aBookNotBeingReadOnHardcoverIsLeftAlone() = runTest {
        for (mine in listOf("[]", entry(status = 3), entry(read = null))) {
            sent.clear()
            val http = FakeHttp { reply(it, mine = mine) }
            sync(http).sync(listOf(item(40)))
            assertTrue(http.saved().isEmpty())
        }
    }

    @Test fun anEditionWithNoLengthSendsNothing() = runTest {
        val read = """{"id":77,"progress":null,"edition":${edition(3, 2)}}"""
        val http = FakeHttp { reply(it, mine = entry(read = read)) }
        sync(http).sync(listOf(item(40)))
        assertTrue(http.saved().isEmpty())
    }

    @Test fun aRefusedSaveIsTriedAgainNextTime() = runTest {
        val http = FakeHttp { reply(it, saveError = "nope") }
        sync(http).sync(listOf(item(25)))
        assertTrue(sent.isEmpty())
    }

    private fun chapter(name: String) = app.vsmobile.library.Chapter(name, "$name.mp3", null, app.vsmobile.library.TranscriptStatus.READY)
    private fun state(chapter: String = "a", positionMs: Long = 0, share: Float = 1f) = app.vsmobile.data.BookState("b", 0, chapter, positionMs, share, false, 0)

    @Test fun anAudiobooksPercentCountsTheTimeListened() {
        val book = app.vsmobile.library.Book("b", "Momo", listOf(chapter("a"), chapter("b")), null)
        assertEquals(50, progressPercent(book, state("b", 1000), listOf(1000L, 3000L)))
        // Without chapter lengths, chapters count as equal parts.
        assertEquals(50, progressPercent(book, state("b", 1000), null))
    }

    @Test fun anEbooksPercentIsTheShareRead() {
        val book = app.vsmobile.library.Book("b", "Momo", emptyList(), null, epubUri = "content://momo.epub")
        assertEquals(33, progressPercent(book, state(share = 0.337f), null))
        assertEquals(99, progressPercent(book, state(share = 0.9999f), null))
    }

    @Test fun nothingUnderOnePercentIsSent() = runTest {
        val http = FakeHttp { reply(it) }
        sync(http).sync(listOf(item(0)))
        assertTrue(http.queries.isEmpty())
    }
}
