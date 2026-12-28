package app.vsmobile.library

import app.vsmobile.USER_AGENT
import app.vsmobile.epub.EpubInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/** Plain HTTP for the cover search; a test replaces it. Throws IOException when the network fails. */
interface CoverHttp {
    suspend fun text(url: String): String?
    suspend fun bytes(url: String): ByteArray?
}

class UrlCoverHttp : CoverHttp {
    override suspend fun text(url: String): String? = fetch(url)?.toString(Charsets.UTF_8)
    override suspend fun bytes(url: String): ByteArray? = fetch(url)

    private suspend fun fetch(url: String): ByteArray? = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode !in 200..299) return@withContext null
            conn.inputStream.use { input ->
                // Covers are small; refuse anything over 5 MB.
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 5 * 1024 * 1024) return@withContext null
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * The search text for a book folder name: bracketed parts ("[2015]", "(Hörbuch)"), a leading number ("01 - "),
 * underscores and common audiobook words are removed.
 */
fun coverQuery(title: String): String =
    title.replace(Regex("""[\[(\{][^\])\}]*[\])\}]"""), " ")
        .replace('_', ' ')
        .replace(Regex("""^\s*\d+\s*[-.:)]\s*"""), "")
        .replace(Regex("""(?i)\b(hörbuch|hoerbuch|audiobook|ungekürzt|ungekuerzt|gekürzt|unabridged|mp3)\b"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '-', '.', ',')

/**
 * What to search for: with a [series] whose name the title lacks, "series title" first, then the title alone.
 * Searches shorter than two characters are left out.
 */
fun coverQueries(title: String, series: String?): List<String> {
    val own = coverQuery(title)
    val withSeries = series?.let { coverQuery(it) }?.takeIf { it.length >= 2 && !own.contains(it, ignoreCase = true) }?.let { "$it $own".trim() }
    return listOfNotNull(withSeries, own).filter { it.length >= 2 }.distinct()
}

/**
 * What to search for an e-book: its own "title author", then its title alone. A file name such as "lesebuch_v2" finds
 * unrelated pictures, so it is searched only when the book names no title.
 */
fun ebookCoverQueries(info: EpubInfo?, fileTitle: String, series: String?): List<String> {
    val title = info?.title?.let { coverQuery(it) }?.takeIf { it.length >= 2 } ?: return coverQueries(fileTitle, series)
    val author = info.author?.trim()?.takeIf { it.isNotEmpty() }
    return listOfNotNull(author?.let { "$title $it" }, title).distinct()
}

/**
 * Whether a store's [name] for a result is the book called [title]: it has every word of the title that is three letters
 * or longer (all its words when none is), ignoring case and accents. A subtitle after a colon is not needed.
 */
fun namesTheBook(title: String, name: String): Boolean {
    val want = coverWords(coverQuery(title).substringBefore(':'))
    if (want.isEmpty()) return true
    val have = coverWords(name).toSet()
    return want.filter { it.length >= 3 }.ifEmpty { want }.all { it in have }
}

/** The words of [s] for comparing names: accents dropped, lower case, split on anything but letters and digits. */
internal fun coverWords(s: String): List<String> =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private val json = Json { ignoreUnknownKeys = true }

/**
 * Artwork URL of the first iTunes result in [media] (audiobook, podcast or ebook), enlarged to 600 px. With [accept],
 * the first of a few results whose name it accepts.
 */
private suspend fun itunesArtwork(http: CoverHttp, query: String, media: String, accept: ((String) -> Boolean)? = null): String? {
    val limit = if (accept == null) 1 else 5
    val body = http.text("https://itunes.apple.com/search?term=${enc(query)}&media=$media&limit=$limit") ?: return null
    val results = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArray }.getOrNull() ?: return null
    val first = results.filterIsInstance<JsonObject>().firstOrNull { r ->
        accept == null || listOf("trackName", "collectionName").any { k -> (r[k] as? JsonPrimitive)?.contentOrNull?.let(accept) == true }
    } ?: return null
    val art = first["artworkUrl100"]?.jsonPrimitive?.contentOrNull ?: first["artworkUrl60"]?.jsonPrimitive?.contentOrNull ?: return null
    return art.replace(Regex("""/\d+x\d+(bb)?\.(jpg|png)$"""), "/600x600bb.jpg")
}

/** Cover URL of the first Open Library match; with [accept], of the first of a few whose title it accepts. */
private suspend fun openLibraryArtwork(http: CoverHttp, query: String, accept: ((String) -> Boolean)? = null): String? {
    val limit = if (accept == null) 1 else 5
    val body = http.text("https://openlibrary.org/search.json?q=${enc(query)}&limit=$limit&fields=cover_i,title") ?: return null
    val docs = runCatching { json.parseToJsonElement(body).jsonObject["docs"]?.jsonArray }.getOrNull() ?: return null
    val id = docs.filterIsInstance<JsonObject>().firstNotNullOfOrNull { d ->
        (d["cover_i"] as? JsonPrimitive)?.intOrNull?.takeIf { accept == null || (d["title"] as? JsonPrimitive)?.contentOrNull?.let(accept) == true }
    } ?: return null
    return "https://covers.openlibrary.org/b/id/$id-L.jpg?default=false"
}

private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/** How long a "nothing found" answer is trusted before searching again. */
private const val MISS_TTL_MS = 7L * 24 * 3600 * 1000

/**
 * A cover for [title] found online (iTunes audiobooks, then podcasts, then Open Library), cached as
 * `cacheDir/covers/<sha1(key)>-online.img`. A search that found nothing is remembered for a week in a `.none` file;
 * a network failure is not remembered, so the next library view tries again. Only the cleaned-up folder name is sent.
 * An e-book ([ebookInfo] given) is searched by its own title and author, in e-book stores, Open Library and then
 * audiobooks, never podcasts, and a result must name the book (see [namesTheBook]): stores answer a generic title with
 * whatever comes closest, and another book's cover is worse than none. It is cached as `<sha1(key)>-ebook.img`, so a
 * cover once guessed from its file name is not reused.
 */
suspend fun onlineCover(
    title: String,
    cacheDir: File,
    key: String,
    http: CoverHttp = UrlCoverHttp(),
    /** The collection the book is in ("Die Tribute von Panem" for "Band 1"): searched together with the title first. */
    series: String? = null,
    /** Set for an e-book: its title and author. Called only when the cache has no answer, as it opens the file. */
    ebookInfo: (suspend () -> EpubInfo?)? = null,
    now: () -> Long = System::currentTimeMillis,
): File? = withContext(Dispatchers.IO) {
    val dir = File(cacheDir, "covers")
    val kind = if (ebookInfo != null) "ebook" else "online"
    val file = File(dir, sha1(key) + "-$kind.img")
    val miss = File(dir, sha1(key) + "-$kind.none")
    if (file.isFile && file.length() > 0) return@withContext file
    if (miss.isFile && now() - miss.lastModified() < MISS_TTL_MS) return@withContext null
    val info = ebookInfo?.invoke()
    val queries = if (ebookInfo != null) ebookCoverQueries(info, title, series) else coverQueries(title, series)
    // A result must name the e-book (by its own title, else its file name); an audiobook takes the first result.
    val ownTitle = info?.title?.takeIf { coverQuery(it).length >= 2 } ?: title
    val accept: ((String) -> Boolean)? = if (ebookInfo != null) { name -> namesTheBook(ownTitle, name) } else null
    if (queries.isEmpty()) return@withContext null
    try {
        var url: String? = null
        for (query in queries) {
            url = if (ebookInfo != null) {
                itunesArtwork(http, query, "ebook", accept)
                    ?: openLibraryArtwork(http, query, accept)
                    ?: itunesArtwork(http, query, "audiobook", accept)
            } else {
                itunesArtwork(http, query, "audiobook")
                    ?: itunesArtwork(http, query, "podcast")
                    ?: itunesArtwork(http, query, "ebook")
                    ?: openLibraryArtwork(http, query)
            }
            if (url != null) break
        }
        val bytes = url?.let { http.bytes(it) }?.takeIf { it.size > 100 }
        dir.mkdirs()
        if (bytes == null) {
            miss.writeText("")
            miss.setLastModified(now())
            return@withContext null
        }
        file.writeBytes(bytes)
        miss.delete()
        file
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        null
    }
}
