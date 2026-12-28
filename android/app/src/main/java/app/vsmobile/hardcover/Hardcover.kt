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
data class MyBook(val userBookId: Long, val rating: Double?, val statusId: Int?)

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

/** Where the user finds their API token. */
const val HARDCOVER_TOKEN_PAGE = "https://hardcover.app/account/api"
const val STATUS_WANT_TO_READ = 1
const val STATUS_READING = 2
const val STATUS_READ = 3
private const val ENDPOINT = "https://api.hardcover.app/v1/graphql"

/** Hardcover allows 60 requests a minute; library rows ask at most one every this often, leaving room for the user's own. */
internal const val BACKGROUND_SPACING_MS = 1_500L
private const val BUSY_PAUSE_MS = 60_000L
private const val FOUND_FOR_MS = 14L * 24 * 3600 * 1000
private const val NONE_FOR_MS = 7L * 24 * 3600 * 1000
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
    private val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val dir = File(cacheDir, "hardcover")
    private val backgroundLane = Mutex()
    @Volatile private var lastBackground = Long.MIN_VALUE / 2
    @Volatile private var busyUntil = 0L
    private val unratedSince = java.util.concurrent.ConcurrentHashMap<String, Long>()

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
        val me = ask("query { me { user_books(where: {book_id: {_eq: $bookId}}) { id rating status_id } } }", background)["me"] as? JsonArray
        val entry = ((me?.firstOrNull() as? JsonObject)?.get("user_books") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val id = entry.str("id")?.toLongOrNull() ?: return null
        return MyBook(id, entry.str("rating")?.toDoubleOrNull(), entry.str("status_id")?.toIntOrNull())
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
     * The rating is remembered for [libraryBookId], so the library knows the book is rated.
     */
    suspend fun rate(bookId: Long, rating: Double, existing: MyBook?, libraryBookId: String? = null) {
        val r = String.format(Locale.ROOT, "%.1f", rating)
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
            searchHits(q, background).firstOrNull { namesBook(want, it.names) }?.let { return it.book }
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

    private suspend fun ask(query: String, background: Boolean): JsonObject {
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
            401, 403 -> throw HardcoverException(BAD_TOKEN)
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
        Cached(o.str("at")!!.toLong(), (o["book"] as? JsonObject)?.let(::hcBookOf))
    } catch (e: Exception) {
        null
    }

    private fun writeCache(bookId: String, book: HcBook?) {
        try {
            dir.mkdirs()
            cacheFile(bookId).writeText(buildJsonObject { put("at", now()); if (book != null) put("book", book.toJson()) }.toString())
        } catch (e: IOException) {
            // A cache that can't be written only means asking again.
        }
    }
}

/** A search hit: the book, its ISBNs (13 digits) and every name it goes by, for matching. */
internal class Hit(val book: HcBook, val isbns: Set<String>, val names: String)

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
        Hit(book, d.strings("isbns").mapNotNull(::isbn13).toSet(), names.joinToString(" "))
    }
}

/** Words that name no book on their own ("Band 1", "Teil 2"). */
private val SERIES_WORDS = setOf("band", "teil", "folge", "episode", "staffel", "vol", "volume", "part", "tome", "tomo", "disc", "kapitel", "chapter")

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

private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

private fun JsonObject.strings(key: String): List<String> =
    (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }

private fun sha1(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
