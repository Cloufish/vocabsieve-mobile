package app.vsmobile.hardcover

import app.vsmobile.epub.EpubInfo
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class HardcoverTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeHttp : HardcoverHttp {
        val queries = mutableListOf<String>()
        val tokens = mutableListOf<String>()
        var fail = false
        var reply: (query: String) -> HttpReply = { HttpReply(200, """{"data":{}}""") }
        override suspend fun post(token: String, body: String): HttpReply {
            tokens += token
            val q = Json.parseToJsonElement(body).jsonObject["query"]!!.jsonPrimitive.content
            queries += q
            if (fail) throw IOException("offline")
            return reply(q)
        }
    }

    private class MemStore : HardcoverStore {
        val chosen = mutableMapOf<String, HcBook>()
        val rated = mutableMapOf<String, Double>()
        override suspend fun chosen(bookId: String): HcBook? = chosen[bookId]
        override suspend fun choose(bookId: String, book: HcBook) { chosen[bookId] = book }
        override suspend fun rated(bookId: String): Double? = rated[bookId]
        override suspend fun setRated(bookId: String, rating: Double) { rated[bookId] = rating }
    }

    private fun hit(
        id: Any, title: String, authors: List<String> = emptyList(), rating: Double? = 4.2, count: Int = 100,
        isbns: List<String> = emptyList(), alt: List<String> = emptyList(), year: Int? = 1949,
        series: List<String> = emptyList(), subtitle: String? = null, users: Int = 0, compilation: Boolean = false, featured: String? = null,
    ): JsonObject = buildJsonObject {
        put("users_count", users)
        put("compilation", compilation)
        if (featured != null) put("featured_series", Json.parseToJsonElement(featured))
        put("series_names", JsonArray(series.map(::JsonPrimitive)))
        if (subtitle != null) put("subtitle", subtitle)
        if (id is String) put("id", id) else put("id", (id as Number).toLong())
        put("title", title)
        put("slug", "slug-$id")
        put("author_names", JsonArray(authors.map(::JsonPrimitive)))
        put("isbns", JsonArray(isbns.map(::JsonPrimitive)))
        put("alternative_titles", JsonArray(alt.map(::JsonPrimitive)))
        if (rating != null) put("rating", rating)
        put("ratings_count", count)
        if (year != null) put("release_year", year)
    }

    /** The searches asked: a new match also asks whether its book is a translation kept as a book of its own. */
    private fun FakeHttp.searches() = queries.filter { "search(" in it }

    private fun searchReply(vararg hits: JsonObject) =
        HttpReply(200, """{"data":{"search":{"results":{"found":${hits.size},"hits":[${hits.joinToString(",") { """{"document":$it}""" }}]}}}}""")

    private var clock = 1_000_000_000L
    private val pauses = mutableListOf<Long>()

    private fun client(http: FakeHttp, store: MemStore = MemStore(), token: String = "abc", lang: String? = null) =
        Hardcover(http, token = { token }, store = store, cacheDir = tmp.root, now = { clock }, pause = { pauses += it; clock += it }, language = { lang })

    @Test fun aSearchSendsTheTokenAndReadsEachHit() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit("328491", "1984", listOf("George Orwell"), 4.21, 1500)) } }
        val hits = client(http, token = "  Bearer abc\n").search("George \"Orwell\" 1984")
        assertEquals(listOf("abc"), http.tokens)
        assertTrue(http.queries.single(), http.queries.single().contains("""search(query: "George \"Orwell\" 1984", query_type: "Book", per_page: 5, page: 1)"""))
        assertEquals(listOf(HcBook(328491, "1984", "slug-328491", listOf("George Orwell"), 1949, 4.21, 1500)), hits)
    }

    @Test fun theResultsMayComeAsAJsonString() = runTest {
        val inner = """{"hits":[{"document":${hit(7, "Momo", listOf("Michael Ende"))}}]}"""
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"search":{"results":${JsonPrimitive(inner)}}}}""") } }
        assertEquals("Momo", client(http).search("Momo").single().title)
    }

    @Test fun anEbookIsFoundByItsIsbnFirstWhateverItsTitle() = runTest {
        val http = FakeHttp().apply {
            reply = { q ->
                if ("9780451524935" in q) searchReply(hit(1, "Something else", isbns = listOf("9780306406157")), hit(2, "Nineteen Eighty-Four", listOf("George Orwell"), isbns = listOf("9780451524935")))
                else searchReply()
            }
        }
        val ref = BookRef("1984", null) { EpubInfo("1984", "George Orwell", listOf("9780451524935")) }
        assertEquals(2L, client(http).bookFor("b", ref)?.id)
        assertEquals(1, http.searches().size)
    }

    @Test fun anAudiobookTakesOnlyAHitThatNamesItsTitle() = runTest {
        val http = FakeHttp().apply {
            reply = { searchReply(hit(1, "Animal Farm", listOf("George Orwell")), hit(2, "1984", listOf("George Orwell"))) }
        }
        assertEquals(2L, client(http).bookFor("a", BookRef("George Orwell - 1984 (Ungekürzt)", null))?.id)
        assertTrue(http.searches().single().contains("\"George Orwell - 1984\""))
    }

    @Test fun anAlternativeTitleNamesTheBookToo() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(9, "The Martian", listOf("Andy Weir"), alt = listOf("Der Marsianer"))) } }
        assertEquals(9L, client(http).bookFor("m", BookRef("Der Marsianer", null))?.id)
    }

    @Test fun withoutAHitThatNamesTheBookThereIsNoMatch() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(1, "Das dicke Ding")) } }
        assertNull(client(http).bookFor("d", BookRef("Das dicke Buch", null)))
    }

    @Test fun aTitleOfOnlyNumbersAndSeriesWordsIsNotSearchedAlone() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(1, "Band of Brothers")) } }
        assertNull(client(http).bookFor("x", BookRef("Band 1", null)))
        assertEquals(emptyList<String>(), http.queries)
        // With its series the search names something: the series' words must be in the hit.
        http.reply = { searchReply(hit(3, "Die Tribute von Panem: Tödliche Spiele", listOf("Suzanne Collins"))) }
        assertEquals(3L, client(http).bookFor("y", BookRef("Band 1", "Die Tribute von Panem"))?.id)
    }

    @Test fun aHitWhoseTitleSaysMoreThanTheBooksIsNotTheBook() = runTest {
        // Wrong matches 0.14 put on a real Read shelf: each names the book but is another book.
        val wrong = listOf(
            "Stoner" to hit(1, "The Man Who Wrote the Perfect Novel: John Williams, Stoner, and the Writing Life", listOf("Charles J. Shields")),
            "Dschinns" to hit(2, "Fatma Aydemir und ihr Roman \"Dschinns\"", listOf("Fatma Aydemir")),
            "Der kleine Hobbit" to hit(3, "J.R.R. Tolkien, Der kleine Hobbit. Lektüre", listOf("Sigrid Thielking", "J.R.R. Tolkien")),
            "The Green Mile" to hit(4, "Stephen King Collection: Dolores Claiborne, The Girl Who Loved Tom Gordon, Rose Madder, The Green Mile", listOf("Stephen King")),
        )
        for ((title, h) in wrong) {
            val http = FakeHttp().apply { reply = { searchReply(h) } }
            assertNull(title, client(http).bookFor(title, BookRef(title, null)))
        }
    }

    @Test fun theBookItselfWinsOverOneThatOnlyStartsWithItsTitle() = runTest {
        val http = FakeHttp().apply {
            reply = { searchReply(hit(1, "Das Tagebuch der Anne Frank: Graphic Diary", listOf("Ari Folman"), count = 900), hit(2, "Das Tagebuch der Anne Frank", listOf("Anne Frank"), count = 50)) }
        }
        assertEquals(2L, client(http).bookFor("a", BookRef("Das Tagebuch der Anne Frank", null))?.id)
    }

    @Test fun aTitleWithItsAuthorOrSeriesOrASubtitleStillMatches() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(5, "Stephen King: The Green Mile", listOf("Stephen King"))) } }
        assertEquals(5L, client(http).bookFor("g", BookRef("The Green Mile", null))?.id)
        http.reply = { searchReply(hit(6, "Flammender Zorn", listOf("Suzanne Collins"), series = listOf("Die Tribute von Panem"))) }
        assertEquals(6L, client(http).bookFor("f", BookRef("Flammender Zorn", "Die Tribute von Panem"))?.id)
        http.reply = { searchReply(hit(7, "Stoner", listOf("John Williams"), subtitle = "Roman")) }
        assertEquals(7L, client(http).bookFor("s", BookRef("Stoner", null))?.id)
    }

    @Test fun aMatchFoundBy014IsLookedForAgain() = runTest {
        for (v in listOf("", ",\"v\":\"2\"", ",\"v\":\"3\"")) lookedForAgain(v)
    }

    private suspend fun lookedForAgain(version: String) {
        // 0.14.1 (no version), 0.14.2 ("2") and 0.14.3 ("3") matched more loosely: their cache files must not be trusted.
        val dir = java.io.File(tmp.root, "hardcover").apply { mkdirs() }
        val name = java.security.MessageDigest.getInstance("SHA-1").digest("b".toByteArray()).joinToString("") { "%02x".format(it) }
        java.io.File(dir, "$name.json").writeText("""{"at":$clock$version,"book":{"id":1,"title":"Fatma Aydemir und ihr Roman Dschinns","authors":["Fatma Aydemir"]}}""")
        val http = FakeHttp().apply { reply = { searchReply(hit(2, "Dschinns", listOf("Fatma Aydemir"))) } }
        assertEquals(2L, client(http).bookFor("b", BookRef("Dschinns", null))?.id)
    }

    @Test fun theMostReadOfTheBooksCalledSoWins() = runTest {
        // Hardcover keeps some translations as small books of their own; the original lists the translated title too.
        val http = FakeHttp().apply {
            reply = { q ->
                if ("search(" in q) searchReply(
                    hit(1, "Gesang der Flusskrebse", listOf("Delia Owens"), users = 30),
                    hit(2, "Where the Crawdads Sing", listOf("Delia Owens"), alt = listOf("Gesang der Flusskrebse"), users = 9000),
                )
                else HttpReply(200, """{"data":{"editions":[]}}""")
            }
        }
        assertEquals(2L, client(http).bookFor("g", BookRef("Gesang der Flusskrebse", null))?.id)
        assertTrue(http.queries.first(), http.queries.first().contains("per_page: 10"))
    }

    @Test fun aTranslationKeptAsABookOfItsOwnLeadsToTheOriginal() = runTest {
        val book = { id: Int, title: String, users: Int, author: String ->
            """{"book":{"id":$id,"title":"$title","slug":"s$id","users_count":$users,"cached_contributors":[{"author":{"name":"$author"},"contribution":null}]}}"""
        }
        val http = FakeHttp().apply {
            reply = { q ->
                if ("search(" in q) searchReply(hit(1, "Gesang der Flusskrebse", listOf("Delia Owens"), users = 30))
                else HttpReply(200, """{"data":{"editions":[${book(3, "Gesang der Flusskrebse", 20000, "Someone Else")},${book(2, "Where the Crawdads Sing", 9000, "Delia Owens")}]}}""")
            }
        }
        assertEquals(2L, client(http).bookFor("g", BookRef("Gesang der Flusskrebse", null))?.id)
        assertTrue(http.queries.last(), http.queries.last().contains("""editions(where: {title: {_eq: "Gesang der Flusskrebse"}, book_id: {_neq: 1}}"""))
    }

    @Test fun aCompilationMatchedOnlyByAnotherTitleIsNotTheBook() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(1, "Stephen King Collection", listOf("Stephen King"), alt = listOf("The Green Mile"), compilation = true)) } }
        assertNull(client(http).bookFor("s", BookRef("Stephen King - The Green Mile", null)))
    }

    @Test fun aBookAddedToAShelfGetsAnEditionInTheProfilesLanguage() = runTest {
        val http = FakeHttp().apply {
            reply = { q ->
                if ("editions(" in q) HttpReply(200, """{"data":{"editions":[{"id":11,"reading_format_id":1},{"id":12,"reading_format_id":2}]}}""")
                else HttpReply(200, """{"data":{"insert_user_book":{"id":5,"error":null}}}""")
            }
        }
        client(http, lang = "de").setStatus(2, STATUS_READING, null, audio = true)
        assertTrue(http.queries.first(), http.queries.first().contains("""editions(where: {book_id: {_eq: 2}, language: {code2: {_eq: "de"}}}"""))
        assertTrue(http.queries.last(), http.queries.last().contains("insert_user_book(object: {book_id: 2, status_id: 2, edition_id: 12})"))
        // An e-book takes an e-book edition, else a printed one.
        client(http, lang = "de").setStatus(2, STATUS_READING, null, audio = false)
        assertTrue(http.queries.last(), http.queries.last().contains("edition_id: 11"))
        // Without a language: Hardcover's default edition, nothing asked.
        http.queries.clear()
        client(http).setStatus(2, STATUS_READING, null)
        assertEquals(listOf("insert_user_book(object: {book_id: 2, status_id: 2})"), http.queries.map { Regex("insert_user_book\\(object: \\{[^}]*\\}\\)").find(it)!!.value })
    }

    @Test fun aRatedNewBookGetsAnEditionInTheProfilesLanguageToo() = runTest {
        val http = FakeHttp().apply {
            reply = { q ->
                if ("editions(" in q) HttpReply(200, """{"data":{"editions":[{"id":12,"reading_format_id":2}]}}""")
                else HttpReply(200, """{"data":{"insert_user_book":{"id":5,"error":null}}}""")
            }
        }
        client(http, lang = "de").rate(2, 4.0, null, audio = true)
        assertTrue(http.queries.last(), http.queries.last().contains("insert_user_book(object: {book_id: 2, status_id: 3, rating: 4.0, edition_id: 12})"))
    }

    @Test fun progressGoesToAnEditionInTheProfilesLanguage() {
        val french = HcEdition(1, null, 90000, FORMAT_AUDIOBOOK)
        val german = HcEdition(2, null, 100000, FORMAT_AUDIOBOOK)
        val germanPrint = HcEdition(3, 900, null, 1)
        // 0.14 put the read on the book's default audiobook edition, French here: it moves to the German one.
        val read = HcRead(7, 10.0, french, audioEdition = french, languageEditions = listOf(germanPrint, german))
        assertEquals("edition_id: 2, progress_seconds: 50000, progress: 50", progressFields(read, 50, audio = true))
        // An e-book takes the printed German edition's pages.
        assertEquals("edition_id: 3, progress_pages: 450, progress: 50", progressFields(read.copy(edition = null), 50, audio = false))
        // A read already on an edition in the language stays there.
        assertEquals("progress_seconds: 50000, progress: 50", progressFields(read.copy(edition = german), 50, audio = true))
        // Without editions in the language, as before.
        assertEquals("progress_seconds: 45000, progress: 50", progressFields(read.copy(languageEditions = emptyList()), 50, audio = true))
    }

    @Test fun movingAReadToAnotherEditionMovesTheShelfEntryToo() = runTest {
        val http = FakeHttp().apply {
            reply = { q ->
                if ("update_user_book_read" in q) HttpReply(200, """{"data":{"update_user_book_read":{"id":7,"error":null}}}""")
                else HttpReply(200, """{"data":{"update_user_book":{"id":9,"error":null}}}""")
            }
        }
        val french = HcEdition(1, null, 90000, FORMAT_AUDIOBOOK)
        val read = HcRead(7, 10.0, french, userBookId = 9, userBookEdition = french, languageEditions = listOf(HcEdition(2, null, 100000, FORMAT_AUDIOBOOK)))
        assertTrue(client(http).setProgress(read, 50, audio = true))
        assertTrue(http.queries.first(), http.queries.first().contains("update_user_book_read(id: 7, object: {edition_id: 2, progress_seconds: 50000, progress: 50})"))
        assertTrue(http.queries.last(), http.queries.last().contains("update_user_book(id: 9, object: {edition_id: 2})"))
        // Staying on its edition, the entry is left alone.
        http.queries.clear()
        client(http).setProgress(read.copy(edition = read.languageEditions.single(), userBookEdition = read.languageEditions.single()), 60, audio = true)
        assertEquals(1, http.queries.size)
    }

    @Test fun aReadInProgressKnowsItsEntryAndTheEditionsInTheProfilesLanguage() = runTest {
        val http = FakeHttp().apply {
            reply = { q ->
                if ("language: {code2" in q) HttpReply(200, """{"data":{"editions":[{"id":2,"reading_format_id":2,"audio_seconds":100000}]}}""")
                else HttpReply(200, """{"data":{"me":[{"user_books":[{"id":9,"status_id":2,"edition":{"id":1,"reading_format_id":2,"audio_seconds":90000},"user_book_reads":[{"id":7,"progress":10,"edition":null}],"book":{}}]}]}}""")
            }
        }
        val read = client(http, lang = "de").readInProgress(5)!!
        assertEquals(9L, read.userBookId)
        assertEquals(1L, read.userBookEdition?.id)
        assertEquals(listOf(2L), read.languageEditions.map { it.id })
        assertTrue(http.queries.first(), http.queries.first().contains("user_books(where: {book_id: {_eq: 5}}) { id status_id edition {"))
    }

    @Test fun aBoxSetHardcoverKnowsAsACollectionIsNotTheBook() = runTest {
        // 0.14 put "The Hunger Games" #1-3 (the trilogy in one) on a Read shelf for the first book.
        val http = FakeHttp().apply {
            reply = { q ->
                when {
                    "search(" in q -> searchReply(
                        hit(1, "The Hunger Games", listOf("Suzanne Collins"), alt = listOf("Die Tribute von Panem"), users = 2000),
                        hit(2, "Die Tribute von Panem: Tödliche Spiele", listOf("Suzanne Collins"), users = 1500),
                    )
                    "{_eq: 1}" in q -> HttpReply(200, """{"data":{"this":[{"compilation":false,"book_category_id":1,"book_series":[{"compilation":true,"details":"1-3"}]}],"editions":[]}}""")
                    else -> HttpReply(200, """{"data":{"this":[{"compilation":false,"book_category_id":1,"book_series":[{"compilation":false,"details":"1"}]}],"editions":[]}}""")
                }
            }
        }
        assertEquals(2L, client(http).bookFor("p", BookRef("Band 1", "Die Tribute von Panem"))?.id)
        assertTrue(http.queries.last(), http.queries.last().contains("this: books(where: {id: {_eq: 2}}) { compilation book_category_id book_series { compilation details } }"))
    }

    @Test fun aHitInItsSeriesAsSeveralBooksIsNotOneVolume() = runTest {
        val boxSet = hit(1, "The Hunger Games", listOf("Suzanne Collins"), alt = listOf("Die Tribute von Panem"), featured = """{"details":"1-3","position":1,"compilation":true}""")
        val http = FakeHttp().apply { reply = { searchReply(boxSet) } }
        assertNull(client(http).bookFor("h", BookRef("Suzanne Collins - Die Tribute von Panem 1", "Suzanne Collins - Die Tribute von Panem")))
        http.reply = { searchReply(boxSet, hit(2, "The Hunger Games", listOf("Suzanne Collins"), alt = listOf("Die Tribute von Panem 1"), featured = """{"details":"1","position":1,"compilation":false}""")) }
        assertEquals(2L, client(http).bookFor("i", BookRef("Suzanne Collins - Die Tribute von Panem 1", "Suzanne Collins - Die Tribute von Panem"))?.id)
    }

    @Test fun aNovelFirstPublishedInPartsIsTheBookCalledSo() = runTest {
        // Hardcover has "The Green Mile" as #1-6 of its six serial parts, and each part as a book: the whole one is meant.
        val http = FakeHttp().apply {
            reply = { q ->
                when {
                    "search(" in q -> searchReply(
                        hit(1, "The Green Mile, Teil 1: Der Tod der jungen Mädchen", listOf("Stephen King"), users = 40, featured = """{"details":"1","position":1,"compilation":false}"""),
                        hit(2, "The Green Mile", listOf("Stephen King"), users = 5000, featured = """{"details":"1-6","position":1,"compilation":true}"""),
                    )
                    else -> HttpReply(200, """{"data":{"this":[{"compilation":true,"book_category_id":1,"book_series":[{"compilation":true,"details":"1-6"}]}],"editions":[]}}""")
                }
            }
        }
        assertEquals(2L, client(http).bookFor("g", BookRef("Stephen King - The Green Mile", null))?.id)
    }

    @Test fun aCollectionCategoryIsNotTheBook() {
        assertTrue(isCollection(buildJsonObject { put("compilation", false); put("book_category_id", 8) }))
        assertTrue(isCollection(buildJsonObject { put("compilation", true); put("book_category_id", 1) }))
        assertEquals(false, isCollection(buildJsonObject { put("compilation", false); put("book_category_id", 1) }))
    }

    @Test fun aMatchIsCachedAndNothingFoundIsRememberedForAWeek() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(5, "Momo")) } }
        val hc = client(http)
        assertEquals(5L, hc.bookFor("momo", BookRef("Momo", null))?.id)
        assertEquals(5L, hc.bookFor("momo", BookRef("Momo", null))?.id)
        assertEquals(1, http.searches().size)

        http.reply = { searchReply() }
        assertNull(hc.bookFor("none", BookRef("Nirgendwo", null)))
        clock += 6L * DAY
        assertNull(hc.bookFor("none", BookRef("Nirgendwo", null)))
        assertEquals(2, http.searches().size)
        clock += 2L * DAY
        assertNull(hc.bookFor("none", BookRef("Nirgendwo", null)))
        assertEquals(3, http.searches().size)
    }

    @Test fun aFoundScoreIsLookedUpAgainAfterTwoWeeks() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(5, "Momo", rating = 4.0)) } }
        val hc = client(http)
        hc.bookFor("momo", BookRef("Momo", null))
        http.reply = { searchReply(hit(5, "Momo", rating = 4.5)) }
        clock += 13L * DAY
        assertEquals(4.0, hc.bookFor("momo", BookRef("Momo", null))?.rating)
        clock += 2L * DAY
        assertEquals(4.5, hc.bookFor("momo", BookRef("Momo", null))?.rating)
    }

    @Test fun aFailedLookupIsNotRemembered() = runTest {
        val http = FakeHttp().apply { fail = true; reply = { searchReply(hit(5, "Momo")) } }
        val hc = client(http)
        assertNull(hc.bookFor("momo", BookRef("Momo", null)))
        http.fail = false
        assertEquals(5L, hc.bookFor("momo", BookRef("Momo", null))?.id)
    }

    @Test fun withoutATokenNothingIsAsked() = runTest {
        val http = FakeHttp()
        var opened = 0
        assertNull(client(http, token = " ").bookFor("momo", BookRef("Momo", null) { opened++; null }))
        assertEquals(emptyList<String>(), http.queries)
        assertEquals(0, opened)
    }

    @Test fun anEbooksFileIsOpenedOnlyWhenTheCacheHasNoAnswer() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(5, "Momo", listOf("Michael Ende"))) } }
        val hc = client(http)
        var opened = 0
        val ref = BookRef("momo_v2", null) { opened++; EpubInfo("Momo", "Michael Ende") }
        hc.bookFor("e", ref)
        hc.bookFor("e", ref)
        assertEquals(1, opened)
        assertTrue(http.queries.first().contains("\"Momo Michael Ende\""))
    }

    @Test fun aBookTheUserChoseIsUsedAndItsScoreRefreshedById() = runTest {
        val store = MemStore()
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"books":[{"id":77,"rating":3.5,"ratings_count":12}]}}""") } }
        val hc = client(http, store)
        val chosen = HcBook(77, "Der Prozess", "der-prozess", listOf("Franz Kafka"), 1925, 3.9, 10)
        hc.choose("k", chosen)
        assertEquals(chosen, store.chosen["k"])
        assertEquals(chosen, hc.bookFor("k", BookRef("Kafka - Der Process", null)))
        assertEquals(emptyList<String>(), http.queries)
        clock += 15L * DAY
        assertEquals(chosen.copy(rating = 3.5, ratingsCount = 12), hc.bookFor("k", BookRef("Kafka - Der Process", null)))
        assertTrue(http.queries.single(), http.queries.single().contains("books(where: {id: {_eq: 77}})"))
    }

    @Test fun backgroundLookupsAreSpacedOut() = runTest {
        val http = FakeHttp().apply { reply = { searchReply(hit(5, "Momo"), hit(6, "Jim Knopf")) } }
        val hc = client(http)
        hc.bookFor("1", BookRef("Momo", null), background = true)
        hc.bookFor("2", BookRef("Jim Knopf", null), background = true)
        // Each lookup asks twice (its search, and whether the book is a translation): every request after the first waits.
        assertEquals(4, http.queries.size)
        assertEquals(List(3) { BACKGROUND_SPACING_MS }, pauses)
    }

    @Test fun aBusyAnswerStopsBackgroundLookupsForAMinute() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(429, "") } }
        val hc = client(http)
        assertNull(hc.bookFor("1", BookRef("Momo", null), background = true))
        http.reply = { searchReply(hit(6, "Jim Knopf")) }
        assertNull(hc.bookFor("2", BookRef("Jim Knopf", null), background = true))
        assertEquals(1, http.queries.size)
        clock += 61_000
        assertEquals(6L, hc.bookFor("2", BookRef("Jim Knopf", null), background = true)?.id)
    }

    @Test fun theUserNameShowsTheTokenWorks() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"me":[{"username":"leser"}]}}""") } }
        assertEquals("leser", client(http).username())
        assertTrue(http.queries.single().contains("me { username }"))
    }

    @Test fun aRefusedTokenSaysSo() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(401, """{"error":"Unable to verify token"}""") } }
        try {
            client(http).username(); fail()
        } catch (e: HardcoverException) {
            assertTrue(e.message, e.message!!.contains("token"))
        }
    }

    @Test fun aTokenMissingAPermissionNamesIt() = runTest {
        val http = FakeHttp().apply {
            reply = { HttpReply(403, """{"error":"insufficient_scope","error_description":"no","scope":"write:library"}""") }
        }
        try {
            client(http).username(); fail()
        } catch (e: HardcoverException) {
            assertTrue(e.message, e.message!!.contains("write:library"))
            assertTrue(e.message, e.message!!.contains("new token"))
        }
    }

    @Test fun theTokenPageAsksForThePermissionsTheAppUses() {
        assertEquals("https://hardcover.app/account/api/keys/new?scope=read:me+read:me:content+read:catalog+read:library+write:library+write:reviews+read:goals", HARDCOVER_TOKEN_PAGE)
    }

    @Test fun theTokenPageAsksForExactlyThePermissionsListedInSettings() {
        assertEquals(
            listOf("read:me", "read:me:content", "read:catalog", "read:library", "write:library", "write:reviews", "read:goals"),
            HARDCOVER_SCOPES.map { it.first },
        )
        assertEquals(HARDCOVER_SCOPES.joinToString("+") { it.first }, HARDCOVER_TOKEN_PAGE.substringAfter("scope="))
    }

    @Test fun anErrorHardcoverReportsIsShown() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"errors":[{"message":"field 'serch' not found in type: 'query_root'"}]}""") } }
        try {
            client(http).search("Momo"); fail()
        } catch (e: HardcoverException) {
            assertEquals("Hardcover: field 'serch' not found in type: 'query_root'", e.message)
        }
    }

    @Test fun theUsersOwnRatingIsRead() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"me":[{"user_books":[{"id":7,"rating":4,"status_id":3}]}]}}""") } }
        assertEquals(MyBook(7, 4.0, 3), client(http).myBook(42))
        assertTrue(http.queries.single().contains("user_books(where: {book_id: {_eq: 42}})"))
        http.reply = { HttpReply(200, """{"data":{"me":[{"user_books":[]}]}}""") }
        assertNull(client(http).myBook(42))
    }

    @Test fun ratingANewBookAddsItAsRead() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"insert_user_book":{"id":8,"error":null}}}""") } }
        client(http).rate(42, 4.5, existing = null)
        assertTrue(http.queries.single(), http.queries.single().contains("insert_user_book(object: {book_id: 42, status_id: 3, rating: 4.5})"))
    }

    @Test fun aReviewGoesWithTheRating() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"update_user_book":{"id":7,"error":null}}}""") } }
        client(http).rate(42, 4.0, existing = MyBook(7, null, 2), review = "  Ein \"tolles\" Buch.\nWirklich.  ")
        assertTrue(http.queries.single(), http.queries.single().contains("""object: {status_id: 3, rating: 4.0, review_markdown: "Ein \"tolles\" Buch.\nWirklich."})"""))
    }

    @Test fun theUsersOwnReviewIsRead() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"me":[{"user_books":[{"id":7,"rating":4,"status_id":3,"review_markdown":"Gut."}]}]}}""") } }
        assertEquals(MyBook(7, 4.0, 3, "Gut."), client(http).myBook(42))
    }

    @Test fun ratingABookOnTheShelfUpdatesItsEntry() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"update_user_book":{"id":7,"error":null}}}""") } }
        client(http).rate(42, 3.0, existing = MyBook(7, 2.0, 2))
        assertTrue(http.queries.single(), http.queries.single().contains("update_user_book(id: 7, object: {status_id: 3, rating: 3.0})"))
    }

    @Test fun aRatingSavedInTheAppIsRememberedForTheLibraryBook() = runTest {
        val store = MemStore()
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"insert_user_book":{"id":8,"error":null}}}""") } }
        client(http, store).rate(42, 4.5, existing = null, libraryBookId = "momo")
        assertEquals(mapOf("momo" to 4.5), store.rated)
    }

    @Test fun aRatingGivenOnHardcoverIsLearnedForAFinishedBook() = runTest {
        val store = MemStore()
        val http = FakeHttp().apply {
            reply = { q -> if ("search(" in q) searchReply(hit(5, "Momo")) else HttpReply(200, """{"data":{"me":[{"user_books":[{"id":7,"rating":4,"status_id":3}]}]}}""") }
        }
        val hc = client(http, store)
        assertEquals(4.0, hc.checkRated("momo", BookRef("Momo", null)))
        assertEquals(mapOf("momo" to 4.0), store.rated)
        val n = http.queries.size
        assertEquals(4.0, hc.checkRated("momo", BookRef("Momo", null)))
        assertEquals(n, http.queries.size)
    }

    @Test fun aBookNotRatedYetIsAskedAboutAtMostOnceADay() = runTest {
        val http = FakeHttp().apply {
            reply = { q -> if ("search(" in q) searchReply(hit(5, "Momo")) else HttpReply(200, """{"data":{"me":[{"user_books":[{"id":7,"rating":null,"status_id":3}]}]}}""") }
        }
        val hc = client(http)
        assertNull(hc.checkRated("momo", BookRef("Momo", null)))
        val n = http.queries.size
        clock += 23L * 3600 * 1000
        assertNull(hc.checkRated("momo", BookRef("Momo", null)))
        assertEquals(n, http.queries.size)
        clock += 2L * 3600 * 1000
        assertNull(hc.checkRated("momo", BookRef("Momo", null)))
        assertEquals(n + 1, http.queries.size)
    }

    @Test fun aRatingHardcoverRefusesIsAnError() = runTest {
        val http = FakeHttp().apply { reply = { HttpReply(200, """{"data":{"insert_user_book":{"id":null,"error":"Book not found"}}}""") } }
        try {
            client(http).rate(42, 4.0, existing = null); fail()
        } catch (e: HardcoverException) {
            assertEquals("Hardcover: Book not found", e.message)
        }
    }

    @Test fun aPastedTokenLosesItsBearerPrefixAndSpaces() {
        assertEquals("eyJabc", normalizeToken(" Bearer eyJabc \n"))
        assertEquals("eyJabc", normalizeToken("bearer  eyJabc"))
        assertEquals("eyJabc", normalizeToken("eyJabc"))
        assertEquals("", normalizeToken("  "))
    }

    @Test fun theScoreShowsOnlyWithRatings() {
        assertEquals("★ 4.2", scoreLabel(HcBook(1, "x", rating = 4.21, ratingsCount = 3)))
        assertNull(scoreLabel(HcBook(1, "x", rating = 0.0, ratingsCount = 0)))
        assertNull(scoreLabel(HcBook(1, "x", rating = null, ratingsCount = 5)))
    }

    @Test fun aBookPageIsItsSlugOnHardcover() {
        assertEquals("https://hardcover.app/books/der-prozess", HcBook(1, "x", slug = "der-prozess").pageUrl())
        assertNull(HcBook(1, "x").pageUrl())
    }

    private companion object {
        const val DAY = 24L * 3600 * 1000
    }
}
