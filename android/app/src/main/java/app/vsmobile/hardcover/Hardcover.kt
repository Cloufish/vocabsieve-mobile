package app.vsmobile.hardcover

import app.vsmobile.USER_AGENT
import app.vsmobile.epub.EpubInfo
import app.vsmobile.epub.isbn13
import app.vsmobile.library.coverQueries
import app.vsmobile.library.coverQuery
import app.vsmobile.library.coverWords
import app.vsmobile.library.ebookCoverQueries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/** A book on Hardcover (hardcover.app). */
data class HcBook(
    val id: Long,
    val title: String,
    val slug: String? = null,
    val authors: List<String> = emptyList(),
    val year: Int? = null,
    /** The average of its readers' ratings, 0.5 to 5. */
    val rating: Double? = null,
    val ratingsCount: Int = 0,
)

/** The book's page on Hardcover; null without a slug. */
fun HcBook.pageUrl(): String? = slug?.takeIf { it.isNotBlank() }?.let { "https://hardcover.app/books/$it" }

/** "★ 4.2" for a book its readers rated; null when nobody has. */
fun scoreLabel(book: HcBook): String? =
    book.rating?.takeIf { book.ratingsCount > 0 && it > 0 }?.let { "\u2605 " + String.format(Locale.ROOT, "%.1f", it) }

/** The user's own shelf entry for a book: its id, their rating and its status ([STATUS_READ] when read). */
data class MyBook(val userBookId: Long, val rating: Double?, val statusId: Int?, val review: String? = null)

/** A library book as Hardcover is searched for it. [info] reads an e-book's own title, author and ISBNs. */
class BookRef(val title: String, val series: String?, val info: (suspend () -> EpubInfo?)? = null)

/** What went wrong, in words for the user. */
class HardcoverException(message: String) : Exception(message)

data class HttpReply(val code: Int, val body: String)

/** One GraphQL request; a test replaces it. Throws IOException when the network fails. */
interface HardcoverHttp {
    suspend fun post(token: String, body: String): HttpReply
}

/** What is kept per library book: the Hardcover book the user picked (until they pick another), and their rating. */
interface HardcoverStore {
    suspend fun chosen(bookId: String): HcBook?
    suspend fun choose(bookId: String, book: HcBook)

    /** The user's rating of a library book, as last saved here or seen on Hardcover. */
    suspend fun rated(bookId: String): Double? = null
    suspend fun setRated(bookId: String, rating: Double) {}
}

/** The permissions (scopes) this app's Hardcover token needs, each with what it is for, as Settings → Hardcover lists them. */
val HARDCOVER_SCOPES = listOf(
    "read:me" to "See whose token it is",
    "read:me:content" to "Read your shelves, ratings and reading progress",
    "read:catalog" to "Find books, book info, series and Discover's lists",
    "read:library" to "Find your copy of a book and your Want to Read shelf",
    "write:library" to "Rate books, move them between shelves, set read dates and upload how far you are",
    "write:reviews" to "Save your review text",
    "read:goals" to "Show your reading goal in the library",
)

/** Where the user makes an API token: Hardcover's new-token form with the permissions this app uses already ticked. */
val HARDCOVER_TOKEN_PAGE = "https://hardcover.app/account/api/keys/new?scope=" + HARDCOVER_SCOPES.joinToString("+") { it.first }
const val STATUS_WANT_TO_READ = 1
const val STATUS_READING = 2
const val STATUS_READ = 3
const val STATUS_PAUSED = 4
const val STATUS_DNF = 5
private const val ENDPOINT = "https://api.hardcover.app/v1/graphql"

/** Hardcover allows 60 requests a minute; library rows ask at most one every this often, leaving room for the user's own. */
internal const val BACKGROUND_SPACING_MS = 1_500L
private const val BUSY_PAUSE_MS = 60_000L
private const val FOUND_FOR_MS = 14L * 24 * 3600 * 1000
private const val NONE_FOR_MS = 7L * 24 * 3600 * 1000
private const val CACHE_VERSION = "2"
private const val UNRATED_FOR_MS = 24L * 3600 * 1000
private const val BUSY = "Hardcover is busy; try again in a minute"
private const val NO_TOKEN = "Add your Hardcover token in Settings \u2192 Hardcover"
private const val BAD_TOKEN = "Hardcover refused the token. It may have expired: get a new one at hardcover.app/account/api"

/** A pasted token without the "Bearer" Hardcover shows before it, or the spaces around it. */
fun normalizeToken(raw: String): String = raw.trim().replace(Regex("""(?i)^bearer\s+"""), "").trim()

class UrlHardcoverHttp : HardcoverHttp {
    override suspend fun post(token: String, body: String): HttpReply = withContext(Dispatchers.IO) {
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            HttpReply(code, stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Hardcover's GraphQL API with the user's own token: finds the Hardcover book for a library book (cached), reads its
 * readers' rating, and saves the user's rating.
 */
class Hardcover(
    private val http: HardcoverHttp,
    private val token: suspend () -> String,
    private val store: HardcoverStore,
    cacheDir: File,
    internal val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val dir = File(cacheDir, "hardcover")
    private val backgroundLane = Mutex()
    @Volatile private var lastBackground = Long.MIN_VALUE / 2
    @Volatile private var busyUntil = 0L
    private val unratedSince = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Book details by Hardcover id, with when they were fetched; see [details]. */
    internal val detailsSeen = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, HcDetails>>()

    /** Whose token this is; throws [HardcoverException] when it doesn't work. */
    suspend fun username(): String {
        val me = ask("query { me { username } }", background = false)["me"] as? JsonArray
        return (me?.firstOrNull() as? JsonObject)?.str("username") ?: throw HardcoverException("Hardcover didn't say whose token this is")
    }

    /** Up to five books for [text], most read first. */
    suspend fun search(text: String): List<HcBook> = searchHits(text, background = false).map { it.book }

    /**
     * The Hardcover book for library book [bookId]: the one the user chose, else one whose ISBN or name matches. Null
     * without a token, when nothing matches, or when Hardcover can't be reached (then the last known answer, if any).
     * [background] lookups (library rows) are spaced out and stop for a minute when Hardcover says it is busy.
     */
    suspend fun bookFor(bookId: String, ref: BookRef, background: Boolean = false): HcBook? {
        if (normalizeToken(token()).isEmpty()) return null
        return try {
            lookup(bookId, ref, background)
        } catch (e: HardcoverException) {
            val chosen = store.chosen(bookId)
            readCache(bookId)?.book?.takeIf { chosen == null || it.id == chosen.id } ?: chosen
        }
    }

    /** As [bookFor], but when Hardcover can't be asked it throws [HardcoverException] saying why. */
    suspend fun lookup(bookId: String, ref: BookRef, background: Boolean = false): HcBook? {
        val cached = readCache(bookId)
        val chosen = store.chosen(bookId)
        if (chosen != null) {
            val known = cached?.book?.takeIf { it.id == chosen.id }
            if (known != null && cached != null && fresh(cached)) return known
            return refresh(known ?: chosen, background).also { writeCache(bookId, it) }
        }
        if (cached != null && fresh(cached)) return cached.book
        return find(ref, background).also { writeCache(bookId, it) }
    }

    /** The user picked [book] for library book [bookId]: it is used from now on. */
    suspend fun choose(bookId: String, book: HcBook) {
        store.choose(bookId, book)
        writeCache(bookId, book)
    }

    /** The user's own entry for Hardcover book [bookId], or null when it isn't on their shelves. */
    suspend fun myBook(bookId: Long, background: Boolean = false): MyBook? {
        val me = ask("query { me { user_books(where: {book_id: {_eq: $bookId}}) { id rating status_id review_markdown } } }", background)["me"] as? JsonArray
        val entry = ((me?.firstOrNull() as? JsonObject)?.get("user_books") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val id = entry.str("id")?.toLongOrNull() ?: return null
        return MyBook(id, entry.str("rating")?.toDoubleOrNull(), entry.str("status_id")?.toIntOrNull(), entry.str("review_markdown")?.takeIf { it.isNotBlank() })
    }

    /** Moves Hardcover book [bookId] to shelf [status], adding it when it is on none ([existing] null). */
    suspend fun setStatus(bookId: Long, status: Int, existing: MyBook?, background: Boolean = false) {
        val (field, mutation) = if (existing != null) {
            "update_user_book" to "update_user_book(id: ${existing.userBookId}, object: {status_id: $status})"
        } else {
            "insert_user_book" to "insert_user_book(object: {book_id: $bookId, status_id: $status})"
        }
        save(field, mutation, background)
    }

    /**
     * Saves [rating] (0.5 to 5) for Hardcover book [bookId] and marks it read, updating [existing] when it is on a shelf.
     * The rating is remembered for [libraryBookId], so the library knows the book is rated. A non-blank [review] is saved with it.
     */
    suspend fun rate(bookId: Long, rating: Double, existing: MyBook?, libraryBookId: String? = null, review: String? = null) {
        val r = String.format(Locale.ROOT, "%.1f", rating) + (review?.trim()?.takeIf { it.isNotEmpty() }?.let { ", review_markdown: ${gql(it)}" } ?: "")
        val (field, mutation) = if (existing != null) {
            "update_user_book" to "update_user_book(id: ${existing.userBookId}, object: {status_id: $STATUS_READ, rating: $r})"
        } else {
            "insert_user_book" to "insert_user_book(object: {book_id: $bookId, status_id: $STATUS_READ, rating: $r})"
        }
        save(field, mutation, background = false)
        if (libraryBookId != null) store.setRated(libraryBookId, rating)
    }

    /**
     * The user's rating of library book [bookId]: as remembered, else as Hardcover has it (then remembered). A book they
     * haven't rated is asked about again after a day at the earliest. A background lookup, for library rows.
     */
    suspend fun checkRated(bookId: String, ref: BookRef): Double? {
        store.rated(bookId)?.let { return it }
        if (normalizeToken(token()).isEmpty()) return null
        unratedSince[bookId]?.let { if (now() - it < UNRATED_FOR_MS) return null }
        val book = bookFor(bookId, ref, background = true) ?: return null
        val rating = try {
            myBook(book.id, background = true)?.rating?.takeIf { it > 0 }
        } catch (e: HardcoverException) {
            return null
        }
        if (rating == null) unratedSince[bookId] = now() else store.setRated(bookId, rating)
        return rating
    }

    /**
     * The read in progress of Hardcover book [bookId], with the book's default editions; null unless the book is on the
     * user's Currently Reading shelf with a read started.
     */
    suspend fun readInProgress(bookId: Long, background: Boolean = false): HcRead? {
        val ed = "id pages audio_seconds reading_format_id"
        val query = "query { me { user_books(where: {book_id: {_eq: $bookId}}) { id status_id " +
            "user_book_reads(where: {finished_at: {_is_null: true}}, order_by: {id: desc}, limit: 1) { id progress progress_pages progress_seconds edition { $ed } } " +
            "book { default_audio_edition { $ed } default_ebook_edition { $ed } default_physical_edition { $ed } } } } }"
        val me = ask(query, background)["me"] as? JsonArray
        val entry = ((me?.firstOrNull() as? JsonObject)?.get("user_books") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        if (entry.str("status_id")?.toIntOrNull() != STATUS_READING) return null
        val read = (entry["user_book_reads"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val readId = read.str("id")?.toLongOrNull() ?: return null
        val book = entry["book"] as? JsonObject
        val edition = editionOf(read["edition"])
        val percent = read.str("progress")?.toDoubleOrNull() ?: edition?.let { e ->
            val seconds = read.str("progress_seconds")?.toIntOrNull()
            val pages = read.str("progress_pages")?.toIntOrNull()
            when {
                seconds != null && (e.audioSeconds ?: 0) > 0 -> seconds * 100.0 / e.audioSeconds!!
                pages != null && (e.pages ?: 0) > 0 -> pages * 100.0 / e.pages!!
                else -> null
            }
        }
        return HcRead(
            readId, percent, edition,
            audioEdition = editionOf(book?.get("default_audio_edition")),
            ebookEdition = editionOf(book?.get("default_ebook_edition")),
            printEdition = editionOf(book?.get("default_physical_edition")),
        )
    }

    /**
     * Records [percent] (0 to 100) on [read], in seconds of an audiobook edition or pages of another. A read without an
     * edition gets the book's default one for an [audio]book or an e-book. False when no edition has a length to count in.
     */
    suspend fun setProgress(read: HcRead, percent: Int, audio: Boolean, background: Boolean = false): Boolean {
        val fields = progressFields(read, percent, audio) ?: return false
        val result = ask("mutation { update_user_book_read(id: ${read.readId}, object: {$fields}) { id error } }", background)["update_user_book_read"] as? JsonObject
            ?: throw HardcoverException("Hardcover didn't save it")
        result.str("error")?.takeIf { it.isNotBlank() }?.let { throw HardcoverException("Hardcover: $it") }
        return true
    }

    private suspend fun save(field: String, mutation: String, background: Boolean) {
        val result = ask("mutation { $mutation { id error } }", background)[field] as? JsonObject
            ?: throw HardcoverException("Hardcover didn't save it")
        result.str("error")?.takeIf { it.isNotBlank() }?.let { throw HardcoverException("Hardcover: $it") }
    }

    private suspend fun find(ref: BookRef, background: Boolean): HcBook? {
        val info = ref.info?.invoke()
        for (isbn in info?.isbns.orEmpty()) {
            searchHits(isbn, background).firstOrNull { isbn in it.isbns }?.let { return it.book }
        }
        val ownTitle = info?.title?.takeIf { coverQuery(it).length >= 2 }
        val queries = if (ref.info != null) ebookCoverQueries(info, ref.title, ref.series) else coverQueries(ref.title, ref.series)
        for (q in queries) {
            val want = ownTitle ?: q
            if (significantWords(want).isEmpty()) continue
            val fits = searchHits(q, background).mapNotNull { h -> fit(want, h)?.let { h.book to it } }
            fits.firstOrNull { it.second == 0 }?.let { return it.first }
            fits.maxByOrNull { it.first.ratingsCount }?.let { return it.first }
        }
        return null
    }

    private suspend fun refresh(book: HcBook, background: Boolean): HcBook {
        val books = ask("query { books(where: {id: {_eq: ${book.id}}}) { id rating ratings_count } }", background)["books"] as? JsonArray
        val o = books?.firstOrNull() as? JsonObject ?: return book
        return book.copy(rating = o.str("rating")?.toDoubleOrNull(), ratingsCount = o.str("ratings_count")?.toIntOrNull() ?: 0)
    }

    private suspend fun searchHits(text: String, background: Boolean): List<Hit> {
        val data = ask("""query { search(query: ${gql(text)}, query_type: "Book", per_page: 5, page: 1) { results } }""", background)
        return parseHits((data["search"] as? JsonObject)?.get("results"))
    }

    internal suspend fun ask(query: String, background: Boolean): JsonObject {
        val t = normalizeToken(token())
        if (t.isEmpty()) throw HardcoverException(NO_TOKEN)
        if (!background) return post(t, query)
        if (now() < busyUntil) throw HardcoverException(BUSY)
        return backgroundLane.withLock {
            val wait = lastBackground + BACKGROUND_SPACING_MS - now()
            if (wait > 0) pause(wait)
            lastBackground = now()
            post(t, query)
        }
    }

    private suspend fun post(token: String, query: String): JsonObject {
        val reply = try {
            http.post(token, buildJsonObject { put("query", query) }.toString())
        } catch (e: IOException) {
            throw HardcoverException("No connection to Hardcover")
        }
        when (reply.code) {
            401 -> throw HardcoverException(BAD_TOKEN)
            403 -> {
                val json = try { Json.parseToJsonElement(reply.body) as? JsonObject } catch (e: Exception) { null }
                val scope = json?.takeIf { it.str("error") == "insufficient_scope" }?.str("scope")
                throw HardcoverException(if (scope != null) "The Hardcover token may not do this (it needs $scope): make a new token in Settings \u2192 Hardcover" else BAD_TOKEN)
            }
            429 -> {
                busyUntil = now() + BUSY_PAUSE_MS
                throw HardcoverException(BUSY)
            }
        }
        val json = try { Json.parseToJsonElement(reply.body) as? JsonObject } catch (e: Exception) { null }
        ((json?.get("errors") as? JsonArray)?.firstOrNull() as? JsonObject)?.str("message")?.let { message ->
            throw HardcoverException(if (message.contains("JWT", ignoreCase = true)) BAD_TOKEN else "Hardcover: $message")
        }
        if (reply.code !in 200..299) throw HardcoverException(json?.str("error")?.let { "Hardcover: $it" } ?: "Hardcover answered HTTP ${reply.code}")
        return json?.get("data") as? JsonObject ?: throw HardcoverException("Hardcover sent no answer")
    }

    private class Cached(val at: Long, val book: HcBook?)

    private fun fresh(c: Cached) = now() - c.at < if (c.book != null) FOUND_FOR_MS else NONE_FOR_MS

    private fun cacheFile(bookId: String) = File(dir, sha1(bookId) + ".json")

    private fun readCache(bookId: String): Cached? = try {
        val o = Json.parseToJsonElement(cacheFile(bookId).readText()) as JsonObject
        // Up to 0.14.1 matches were loose (no version): look those up again.
        if (o.str("v") != CACHE_VERSION) null else
        Cached(o.str("at")!!.toLong(), (o["book"] as? JsonObject)?.let(::hcBookOf))
    } catch (e: Exception) {
        null
    }

    private fun writeCache(bookId: String, book: HcBook?) {
        try {
            dir.mkdirs()
            cacheFile(bookId).writeText(buildJsonObject { put("at", now()); put("v", CACHE_VERSION); if (book != null) put("book", book.toJson()) }.toString())
        } catch (e: IOException) {
            // A cache that can't be written only means asking again.
        }
    }
}

/**
 * A search hit: the book, its ISBNs (13 digits), every name it goes by, its [titles] (with any subtitle, and alternative
 * titles) and the [known] words of its authors and series names, for matching.
 */
internal class Hit(
    val book: HcBook,
    val isbns: Set<String>,
    val names: String,
    val titles: List<String> = listOf(book.title),
    val known: Set<String> = emptySet(),
)

/** The hits of a search's `results` (Typesense's answer, as an object or as a JSON string). */
internal fun parseHits(results: JsonElement?): List<Hit> {
    val obj = when (results) {
        is JsonObject -> results
        is JsonPrimitive -> results.contentOrNull?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        else -> null
    } ?: return emptyList()
    return (obj["hits"] as? JsonArray).orEmpty().mapNotNull { h ->
        val d = (h as? JsonObject)?.get("document") as? JsonObject ?: return@mapNotNull null
        val id = d.str("id")?.toLongOrNull() ?: return@mapNotNull null
        val title = d.str("title") ?: return@mapNotNull null
        val authors = d.strings("author_names")
        val book = HcBook(
            id, title, d.str("slug"), authors, d.str("release_year")?.toIntOrNull(),
            d.str("rating")?.toDoubleOrNull(), d.str("ratings_count")?.toIntOrNull() ?: 0,
        )
        val names = listOfNotNull(title, d.str("subtitle")) + d.strings("alternative_titles") + authors + d.strings("series_names")
        val subtitle = d.str("subtitle")?.takeIf { it.isNotBlank() }
        val titles = listOf(if (subtitle != null) "$title: $subtitle" else title) + d.strings("alternative_titles")
        val known = coverWords((authors + d.strings("series_names")).joinToString(" ")).toSet()
        Hit(book, d.strings("isbns").mapNotNull(::isbn13).toSet(), names.joinToString(" "), titles, known)
    }
}

/** Words that name no book on their own ("Band 1", "Teil 2"). */
internal val SERIES_WORDS = setOf("band", "teil", "folge", "episode", "staffel", "vol", "volume", "part", "tome", "tomo", "disc", "kapitel", "chapter")

/** The words of [title] a match must have: three letters or longer, not a series word, before a subtitle. */
internal fun significantWords(title: String): List<String> =
    coverWords(coverQuery(title).substringBefore(':')).filter { it.length >= 3 && it !in SERIES_WORDS }

/** Whether [names] (a hit's titles, authors and series) has every significant word of [want]. */
internal fun namesBook(want: String, names: String): Boolean {
    val words = significantWords(want)
    if (words.isEmpty()) return false
    val have = coverWords(names).toSet()
    return words.all { it in have }
}

/**
 * How well [hit] is the book called [want]: 0 when one of its titles says nothing besides [want]'s words and its authors'
 * and series' names, 1 when only the part before its subtitle does, null when it is another book that only mentions
 * [want] (a study guide, a book about it, a collection).
 */
internal fun fit(want: String, hit: Hit): Int? {
    if (!namesBook(want, hit.names)) return null
    val wanted = significantWords(want).toSet()
    val allowed = wanted + hit.known
    fun saysMore(title: String) = titleWords(title).any { it !in allowed }
    return when {
        hit.titles.any { !saysMore(it) } -> 0
        hit.titles.any { t -> val main = t.substringBefore(':'); !saysMore(main) && titleWords(main).any { it in wanted } } -> 1
        else -> null
    }
}

/** The words of a hit's [title] that tell books apart: three letters or longer, not a series word. */
private fun titleWords(title: String): List<String> = coverWords(coverQuery(title)).filter { it.length >= 3 && it !in SERIES_WORDS }

/** [s] as a GraphQL string literal. */
internal fun gql(s: String): String = JsonPrimitive(s).toString()

internal fun HcBook.toJson(): JsonObject = buildJsonObject {
    put("id", id)
    put("title", title)
    slug?.let { put("slug", it) }
    put("authors", JsonArray(authors.map(::JsonPrimitive)))
    year?.let { put("year", it) }
    rating?.let { put("rating", it) }
    put("ratings_count", ratingsCount)
}

internal fun hcBookOf(o: JsonObject): HcBook? {
    val id = o.str("id")?.toLongOrNull() ?: return null
    return HcBook(
        id, o.str("title") ?: return null, o.str("slug"), o.strings("authors"), o.str("year")?.toIntOrNull(),
        o.str("rating")?.toDoubleOrNull(), o.str("ratings_count")?.toIntOrNull() ?: 0,
    )
}

/** A Hardcover edition: [audioSeconds] counts an audiobook, [pages] any other. */
data class HcEdition(val id: Long, val pages: Int?, val audioSeconds: Int?, val formatId: Int?) {
    val isAudio get() = formatId == FORMAT_AUDIOBOOK
}

/** A read in progress on Hardcover: how far it is ([percent], null when unknown), its edition and the book's defaults. */
data class HcRead(
    val readId: Long,
    val percent: Double?,
    val edition: HcEdition?,
    val audioEdition: HcEdition? = null,
    val ebookEdition: HcEdition? = null,
    val printEdition: HcEdition? = null,
)

const val FORMAT_AUDIOBOOK = 2

internal fun editionOf(e: JsonElement?): HcEdition? {
    val o = e as? JsonObject ?: return null
    val id = o.str("id")?.toLongOrNull() ?: return null
    return HcEdition(id, o.str("pages")?.toIntOrNull(), o.str("audio_seconds")?.toIntOrNull(), o.str("reading_format_id")?.toIntOrNull())
}

/** How many seconds or pages of [edition] [percent] stands for, or null when it has no length in its own unit. */
private fun position(edition: HcEdition, percent: Int): Pair<String, Int>? {
    val (field, total) = if (edition.isAudio) "progress_seconds" to edition.audioSeconds else "progress_pages" to edition.pages
    if (total == null || total <= 0) return null
    // Rounded up, but short of the end under 100 %: reaching the end finishes the read on Hardcover.
    val at = Math.ceil(percent * total / 100.0).toInt()
    return field to if (percent < 100) minOf(at, total - 1) else at
}

/**
 * The fields to save on [read] for [percent]: its own edition's unit, else (no edition yet) the book's default edition for
 * an [audio]book or an e-book, with that edition. The percent goes along, as Hardcover's own SDK does.
 */
internal fun progressFields(read: HcRead, percent: Int, audio: Boolean): String? {
    read.edition?.let { e -> return position(e, percent)?.let { (f, n) -> "$f: $n, progress: $percent" } }
    val choices = if (audio) listOf(read.audioEdition, read.ebookEdition, read.printEdition) else listOf(read.ebookEdition, read.printEdition, read.audioEdition)
    for (e in choices.filterNotNull()) {
        val (f, n) = position(e, percent) ?: continue
        return "edition_id: ${e.id}, $f: $n, progress: $percent"
    }
    return null
}

internal fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.strings(key: String): List<String> =
    (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }

private fun sha1(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
