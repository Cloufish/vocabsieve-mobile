package app.vsmobile.hardcover

import app.vsmobile.library.Book
import app.vsmobile.library.coverQuery
import app.vsmobile.library.coverWords
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.util.Locale

/** Where a book stands in its series: [position] (null when unnumbered) of [count] main books, and the [next] one. */
data class HcSeries(val name: String, val position: Double?, val count: Int, val next: HcBook?)

/** What Hardcover knows about a book, for its info sheet. */
data class HcDetails(
    val book: HcBook,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val pages: Int? = null,
    /** The length of its default audiobook edition, else the book's own. */
    val audioSeconds: Int? = null,
    val narrators: List<String> = emptyList(),
    val series: HcSeries? = null,
)

/** A reading goal on Hardcover: [progress] of [goal] [metric]s ("book", "page", …). */
data class HcGoal(val goal: Int, val progress: Double, val metric: String)

private const val DETAILS_FOR_MS = 60L * 60 * 1000
internal const val BOOK_FIELDS = "id title slug release_year rating ratings_count cached_contributors"

/** The details of Hardcover book [id] in one request; null when Hardcover has no such book. Kept for an hour. */
suspend fun Hardcover.details(id: Long, background: Boolean = false): HcDetails? {
    detailsSeen[id]?.let { (at, d) -> if (now() - at < DETAILS_FOR_MS) return d }
    val query = "query { books(where: {id: {_eq: $id}}) { $BOOK_FIELDS pages audio_seconds description cached_tags " +
        "default_audio_edition { audio_seconds contributions { contribution author { name } } } " +
        "book_series(where: {series: {canonical_id: {_is_null: true}}}, order_by: {featured: desc}, limit: 1) { position " +
        "series { name books_count primary_books_count book_series(where: {compilation: {_eq: false}}, order_by: {position: asc}, limit: 100) { position book { id title slug } } } } } }"
    val o = (ask(query, background)["books"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
    val book = bookOfRow(o) ?: return null
    val tags = jsonValue(o["cached_tags"]) as? JsonObject
    val audio = o["default_audio_edition"] as? JsonObject
    val narrators = (audio?.get("contributions") as? JsonArray).orEmpty().mapNotNull { c ->
        val obj = c as? JsonObject ?: return@mapNotNull null
        if (obj.str("contribution")?.equals("Narrator", ignoreCase = true) != true) return@mapNotNull null
        (obj["author"] as? JsonObject)?.str("name")
    }.distinct()
    return HcDetails(
        book,
        description = o.str("description")?.trim()?.takeIf { it.isNotEmpty() },
        genres = tagNames(tags, "Genre", 5),
        moods = tagNames(tags, "Mood", 4),
        pages = o.str("pages")?.toIntOrNull()?.takeIf { it > 0 },
        audioSeconds = (audio?.str("audio_seconds") ?: o.str("audio_seconds"))?.toIntOrNull()?.takeIf { it > 0 },
        narrators = narrators,
        series = seriesOf((o["book_series"] as? JsonArray)?.firstOrNull() as? JsonObject),
    ).also { detailsSeen[id] = now() to it }
}

/** The user's reading goal running on [today], or null. */
suspend fun Hardcover.goal(today: LocalDate, background: Boolean = false): HcGoal? {
    val query = "query { me { goals(where: {archived: {_eq: false}}, order_by: {end_date: desc}, limit: 5) { goal progress metric start_date end_date } } }"
    val me = ask(query, background)["me"] as? JsonArray
    val goals = ((me?.firstOrNull() as? JsonObject)?.get("goals") as? JsonArray).orEmpty()
    val day = today.toString()
    for (g in goals) {
        val o = g as? JsonObject ?: continue
        val start = o.str("start_date") ?: continue
        val end = o.str("end_date") ?: continue
        if (start > day || end < day) continue
        val goal = o.str("goal")?.toDoubleOrNull()?.toInt() ?: continue
        return HcGoal(goal, o.str("progress")?.toDoubleOrNull() ?: 0.0, o.str("metric") ?: "book")
    }
    return null
}

/** The books most read in language [lang] (ISO 639-1), from their audiobook editions or their printed and e-book ones. */
suspend fun Hardcover.popular(lang: String, audio: Boolean): List<HcBook> {
    val format = if (audio) "reading_format_id: {_eq: $FORMAT_AUDIOBOOK}" else "reading_format_id: {_in: [1, 4]}"
    val query = "query { editions(where: {language: {code2: {_eq: ${gql(lang)}}}, $format}, order_by: {users_count: desc}, limit: 60) { book { $BOOK_FIELDS } } }"
    val rows = (ask(query, background = false)["editions"] as? JsonArray).orEmpty()
    return rows.mapNotNull { ((it as? JsonObject)?.get("book") as? JsonObject)?.let(::bookOfRow) }.distinctBy { it.id }.take(30)
}

/** The books on the user's Want to Read shelf, newest first. */
suspend fun Hardcover.wantToRead(): List<HcBook> {
    val query = "query { me { user_books(where: {status_id: {_eq: $STATUS_WANT_TO_READ}}, order_by: {date_added: desc}, limit: 100) { book { $BOOK_FIELDS } } } }"
    val me = ask(query, background = false)["me"] as? JsonArray
    val rows = ((me?.firstOrNull() as? JsonObject)?.get("user_books") as? JsonArray).orEmpty()
    return rows.mapNotNull { ((it as? JsonObject)?.get("book") as? JsonObject)?.let(::bookOfRow) }
}

/** The library book that is Hardcover's [book]: one whose title and series have every word of its title. */
fun libraryBookFor(book: HcBook, books: List<Book>): Book? {
    val words = coverWords(coverQuery(book.title)).filter { it.length >= 3 && it !in SERIES_WORDS }
    if (words.isEmpty()) return null
    return books.firstOrNull { b ->
        val have = coverWords(b.title + " " + b.collection?.name.orEmpty()).toSet()
        words.all { it in have }
    }
}

/** "Book 3 of 4 in Panem", "Book 1.5 in Panem", "Part of Panem". */
fun seriesLabel(s: HcSeries): String {
    val pos = s.position ?: return "Part of ${s.name}"
    val n = if (pos % 1.0 == 0.0) pos.toLong().toString() else pos.toString()
    return if (s.count > 0) "Book $n of ${s.count} in ${s.name}" else "Book $n in ${s.name}"
}

/** "12h 34m audiobook · 430 pages"; null when neither length is known. */
fun lengthLabel(pages: Int?, audioSeconds: Int?): String? {
    val parts = listOfNotNull(
        audioSeconds?.takeIf { it > 0 }?.let { "${it / 3600}h %02dm audiobook".format(Locale.ROOT, it % 3600 / 60) },
        pages?.takeIf { it > 0 }?.let { "$it pages" },
    )
    return parts.joinToString(" \u00b7 ").ifEmpty { null }
}

/** "Hardcover goal: 14 of 30 books". */
fun goalLine(g: HcGoal): String {
    val unit = g.metric.removeSuffix("s")
    val fmt = java.text.NumberFormat.getIntegerInstance(Locale.US)
    return "Hardcover goal: ${fmt.format(g.progress.toLong())} of ${fmt.format(g.goal)} $unit${if (g.goal == 1) "" else "s"}"
}

/** A book row with its authors from cached_contributors (contributors without a role, or with "Author"). */
internal fun bookOfRow(o: JsonObject): HcBook? {
    val id = o.str("id")?.toLongOrNull() ?: return null
    val title = o.str("title") ?: return null
    val authors = (jsonValue(o["cached_contributors"]) as? JsonArray).orEmpty().mapNotNull { c ->
        val obj = c as? JsonObject ?: return@mapNotNull null
        val role = obj.str("contribution")
        if (role != null && !role.equals("Author", ignoreCase = true)) return@mapNotNull null
        (obj["author"] as? JsonObject)?.str("name")
    }.distinct()
    return HcBook(
        id, title, o.str("slug"), authors, o.str("release_year")?.toIntOrNull(),
        o.str("rating")?.toDoubleOrNull(), o.str("ratings_count")?.toIntOrNull() ?: 0,
    )
}

/** A JSON column, which may come as a value or as a string holding one. */
private fun jsonValue(e: JsonElement?): JsonElement? =
    if (e is JsonPrimitive && e.isString) runCatching { Json.parseToJsonElement(e.content) }.getOrNull() else e

private fun tagNames(tags: JsonObject?, category: String, max: Int): List<String> =
    (tags?.get(category) as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("tag") }.distinct().take(max)

private fun seriesOf(o: JsonObject?): HcSeries? {
    val series = o?.get("series") as? JsonObject ?: return null
    val name = series.str("name") ?: return null
    val position = o.str("position")?.toDoubleOrNull()
    val count = series.str("primary_books_count")?.toIntOrNull() ?: series.str("books_count")?.toIntOrNull() ?: 0
    val entries = (series["book_series"] as? JsonArray).orEmpty().mapNotNull { e ->
        val obj = e as? JsonObject ?: return@mapNotNull null
        val p = obj.str("position")?.toDoubleOrNull() ?: return@mapNotNull null
        val b = (obj["book"] as? JsonObject)?.let(::bookOfRow) ?: return@mapNotNull null
        p to b
    }
    val later = if (position == null) emptyList() else entries.filter { it.first > position }
    val next = (later.filter { it.first % 1.0 == 0.0 }.ifEmpty { later }).minByOrNull { it.first }?.second
    return HcSeries(name, position, count, next)
}

/** "Next in Panem: Das Lied von Vogel und Schlange (in your library)"; null when there is no next book. */
fun nextInSeriesLine(series: HcSeries?, books: List<Book>): String? {
    val next = series?.next ?: return null
    val where = if (libraryBookFor(next, books) != null) "in your library" else "not in your library"
    return "Next in ${series.name}: ${next.title} ($where)"
}
