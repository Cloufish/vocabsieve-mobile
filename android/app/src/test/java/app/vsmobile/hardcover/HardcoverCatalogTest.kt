package app.vsmobile.hardcover

import app.vsmobile.library.Book
import app.vsmobile.library.CollectionRef
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class HardcoverCatalogTest {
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

    private fun client(http: FakeHttp) = Hardcover(http, token = { "tok" }, store = MemStore(), cacheDir = tmp.root, pause = {})

    private val contributors = """[{"author":{"name":"Suzanne Collins"},"contribution":null},{"author":{"name":"Hans Übersetzer"},"contribution":"Translator"}]"""

    private val panem = """{"id":10,"title":"Flammender Zorn","slug":"flammender-zorn","release_year":2010,"rating":4.1,"ratings_count":900,
        "pages":430,"audio_seconds":null,"description":"Katniss kämpft.","cached_contributors":$contributors,
        "cached_tags":{"Genre":[{"tag":"Dystopian"},{"tag":"Young Adult"}],"Mood":[{"tag":"tense"}],"Tag":[{"tag":"rebellion"}]},
        "default_audio_edition":{"audio_seconds":45296,"contributions":[{"contribution":"Narrator","author":{"name":"Maria Koschny"}},{"contribution":null,"author":{"name":"Suzanne Collins"}}]},
        "book_series":[{"position":3,"series":{"name":"Die Tribute von Panem","books_count":7,"primary_books_count":4,"book_series":[
            {"position":1,"book":{"id":8,"title":"Tödliche Spiele","slug":"t"}},
            {"position":2,"book":{"id":9,"title":"Gefährliche Liebe","slug":"g"}},
            {"position":3,"book":{"id":10,"title":"Flammender Zorn","slug":"f"}},
            {"position":3.5,"book":{"id":12,"title":"Eine Novelle","slug":"n"}},
            {"position":4,"book":{"id":11,"title":"Das Lied von Vogel und Schlange","slug":"l"}}]}}]}"""

    @Test fun aBooksDetailsAreReadFromOneRequest() = runTest {
        val http = FakeHttp { HttpReply(200, """{"data":{"books":[$panem]}}""") }
        val d = client(http).details(10)!!
        assertTrue(http.queries.single(), http.queries.single().contains("books(where: {id: {_eq: 10}})"))
        assertEquals(HcBook(10, "Flammender Zorn", "flammender-zorn", listOf("Suzanne Collins"), 2010, 4.1, 900), d.book)
        assertEquals("Katniss kämpft.", d.description)
        assertEquals(listOf("Dystopian", "Young Adult"), d.genres)
        assertEquals(listOf("tense"), d.moods)
        assertEquals(430, d.pages)
        assertEquals(45296, d.audioSeconds)
        assertEquals(listOf("Maria Koschny"), d.narrators)
        assertEquals(HcSeries("Die Tribute von Panem", 3.0, 4, HcBook(11, "Das Lied von Vogel und Schlange", "l")), d.series)
    }

    @Test fun aBooksDetailsAreAskedForOnceAnHour() = runTest {
        var clock = 0L
        val http = FakeHttp { HttpReply(200, """{"data":{"books":[$panem]}}""") }
        val hc = Hardcover(http, token = { "tok" }, store = MemStore(), cacheDir = tmp.root, now = { clock }, pause = {})
        hc.details(10)
        clock += 59 * 60_000L
        assertEquals("Flammender Zorn", hc.details(10)?.book?.title)
        assertEquals(1, http.queries.size)
        clock += 2 * 60_000L
        hc.details(10)
        assertEquals(2, http.queries.size)
    }

    @Test fun aBookWithoutSeriesOrTagsHasNone() = runTest {
        val bare = """{"id":5,"title":"Momo","cached_contributors":"[{\"author\":{\"name\":\"Michael Ende\"}}]","cached_tags":{},"book_series":[]}"""
        val d = client(FakeHttp { HttpReply(200, """{"data":{"books":[$bare]}}""") }).details(5)!!
        assertEquals(listOf("Michael Ende"), d.book.authors)
        assertNull(d.series)
        assertEquals(emptyList<String>(), d.genres)
        assertEquals(emptyList<String>(), d.narrators)
    }

    @Test fun theLastBookOfASeriesHasNoNext() = runTest {
        val last = """{"id":11,"title":"Das Lied","book_series":[{"position":4,"series":{"name":"Panem","books_count":4,"book_series":[
            {"position":3,"book":{"id":10,"title":"Flammender Zorn"}},{"position":4,"book":{"id":11,"title":"Das Lied"}}]}}]}"""
        val d = client(FakeHttp { HttpReply(200, """{"data":{"books":[$last]}}""") }).details(11)!!
        assertEquals(HcSeries("Panem", 4.0, 4, null), d.series)
    }

    @Test fun seriesAndLengthLabels() {
        assertEquals("Book 3 of 4 in Die Tribute von Panem", seriesLabel(HcSeries("Die Tribute von Panem", 3.0, 4, null)))
        assertEquals("Book 1.5 in Panem", seriesLabel(HcSeries("Panem", 1.5, 0, null)))
        assertEquals("Part of Panem", seriesLabel(HcSeries("Panem", null, 4, null)))
        assertEquals("12h 34m audiobook · 430 pages", lengthLabel(430, 45296))
        assertEquals("430 pages", lengthLabel(430, null))
        assertNull(lengthLabel(null, 0))
    }

    @Test fun theGoalUnderwayTodayIsShown() = runTest {
        val goals = """[{"goal":30,"progress":14,"metric":"book","start_date":"2027-01-01","end_date":"2027-12-31"},
            {"goal":20,"progress":20,"metric":"book","start_date":"2026-01-01","end_date":"2026-12-31"}]"""
        val http = FakeHttp { HttpReply(200, """{"data":{"me":[{"goals":$goals}]}}""") }
        assertEquals(HcGoal(20, 20.0, "book"), client(http).goal(LocalDate.of(2026, 12, 28)))
        assertTrue(http.queries.single(), http.queries.single().contains("goals(where: {archived: {_eq: false}}"))
        assertNull(client(FakeHttp { HttpReply(200, """{"data":{"me":[{"goals":[]}]}}""") }).goal(LocalDate.of(2026, 12, 28)))
    }

    @Test fun goalLines() {
        assertEquals("Hardcover goal: 14 of 30 books", goalLine(HcGoal(30, 14.0, "book")))
        assertEquals("Hardcover goal: 1 of 1 book", goalLine(HcGoal(1, 1.0, "book")))
        assertEquals("Hardcover goal: 2,500 of 10,000 pages", goalLine(HcGoal(10000, 2500.0, "page")))
    }

    @Test fun popularBooksInALanguageComeFromItsEditionsOncePerBook() = runTest {
        val row = { id: Int, t: String -> """{"book":{"id":$id,"title":"$t","slug":"s$id","rating":4.0,"ratings_count":10,"cached_contributors":[]}}""" }
        val http = FakeHttp { HttpReply(200, """{"data":{"editions":[${row(1, "Momo")},${row(2, "Krabat")},${row(1, "Momo")}]}}""") }
        val books = client(http).popular("de", audio = true)
        assertEquals(listOf("Momo", "Krabat"), books.map { it.title })
        val q = http.queries.single()
        assertTrue(q, q.contains("""editions(where: {language: {code2: {_eq: "de"}}, reading_format_id: {_eq: 2}}, order_by: {users_count: desc}"""))
        client(http).popular("fr", audio = false)
        assertTrue(http.queries.last(), http.queries.last().contains("""code2: {_eq: "fr"}}, reading_format_id: {_in: [1, 4]}}"""))
    }

    @Test fun theWantToReadShelfIsListed() = runTest {
        val http = FakeHttp { HttpReply(200, """{"data":{"me":[{"user_books":[{"book":{"id":3,"title":"Krabat","cached_contributors":[{"author":{"name":"Otfried Preußler"}}]}}]}]}}""") }
        assertEquals(listOf(HcBook(3, "Krabat", authors = listOf("Otfried Preußler"))), client(http).wantToRead())
        assertTrue(http.queries.single(), http.queries.single().contains("user_books(where: {status_id: {_eq: 1}}"))
    }

    @Test fun aHardcoverBookIsFoundInTheLibraryByItsTitleWords() {
        val books = listOf(
            Book("a", "10 Flammender Zorn", emptyList(), null, CollectionRef("c", "Die Tribute von Panem", null)),
            Book("b", "Momo", emptyList(), null),
        )
        assertEquals("a", libraryBookFor(HcBook(1, "Flammender Zorn"), books)?.id)
        assertEquals("a", libraryBookFor(HcBook(1, "Die Tribute von Panem: Flammender Zorn"), books)?.id)
        assertEquals("b", libraryBookFor(HcBook(2, "Momo"), books)?.id)
        assertNull(libraryBookFor(HcBook(3, "Krabat"), books))
    }

    @Test fun theNextBookInTheSeriesSaysWhetherItIsInTheLibrary() {
        val books = listOf(Book("l", "Das Lied von Vogel und Schlange", emptyList(), null))
        val next = HcSeries("Panem", 3.0, 4, HcBook(11, "Das Lied von Vogel und Schlange"))
        assertEquals("Next in Panem: Das Lied von Vogel und Schlange (in your library)", nextInSeriesLine(next, books))
        assertEquals("Next in Panem: Das Lied von Vogel und Schlange (not in your library)", nextInSeriesLine(next, emptyList()))
        assertNull(nextInSeriesLine(next.copy(next = null), books))
        assertNull(nextInSeriesLine(null, books))
    }
}
