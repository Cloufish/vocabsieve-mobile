package app.vsmobile.library

import app.vsmobile.USER_AGENT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private val json = Json { ignoreUnknownKeys = true }

/** Artwork URL of the first iTunes result in [media] (audiobook, podcast or ebook), enlarged to 600 px. */
private suspend fun itunesArtwork(http: CoverHttp, query: String, media: String): String? {
    val body = http.text("https://itunes.apple.com/search?term=${enc(query)}&media=$media&limit=1") ?: return null
    val results = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArray }.getOrNull() ?: return null
    val first = results.firstOrNull() as? JsonObject ?: return null
    val art = first["artworkUrl100"]?.jsonPrimitive?.contentOrNull ?: first["artworkUrl60"]?.jsonPrimitive?.contentOrNull ?: return null
    return art.replace(Regex("""/\d+x\d+(bb)?\.(jpg|png)$"""), "/600x600bb.jpg")
}

/** Cover URL of the first Open Library match. */
private suspend fun openLibraryArtwork(http: CoverHttp, query: String): String? {
    val body = http.text("https://openlibrary.org/search.json?q=${enc(query)}&limit=1&fields=cover_i") ?: return null
    val docs = runCatching { json.parseToJsonElement(body).jsonObject["docs"]?.jsonArray }.getOrNull() ?: return null
    val id = (docs.firstOrNull() as? JsonObject)?.get("cover_i")?.jsonPrimitive?.intOrNull ?: return null
    return "https://covers.openlibrary.org/b/id/$id-L.jpg?default=false"
}

private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/** How long a "nothing found" answer is trusted before searching again. */
private const val MISS_TTL_MS = 7L * 24 * 3600 * 1000

/**
 * A cover for [title] found online (iTunes audiobooks, then podcasts, then Open Library), cached as
 * `cacheDir/covers/<sha1(key)>-online.img`. A search that found nothing is remembered for a week in a `.none` file;
 * a network failure is not remembered, so the next library view tries again. Only the cleaned-up folder name is sent.
 */
suspend fun onlineCover(
    title: String,
    cacheDir: File,
    key: String,
    http: CoverHttp = UrlCoverHttp(),
    /** The collection the book is in ("Die Tribute von Panem" for "Band 1"): searched together with the title first. */
    series: String? = null,
    now: () -> Long = System::currentTimeMillis,
): File? = withContext(Dispatchers.IO) {
    val dir = File(cacheDir, "covers")
    val file = File(dir, sha1(key) + "-online.img")
    val miss = File(dir, sha1(key) + "-online.none")
    if (file.isFile && file.length() > 0) return@withContext file
    if (miss.isFile && now() - miss.lastModified() < MISS_TTL_MS) return@withContext null
    val queries = coverQueries(title, series)
    if (queries.isEmpty()) return@withContext null
    try {
        var url: String? = null
        for (query in queries) {
            url = itunesArtwork(http, query, "audiobook")
                ?: itunesArtwork(http, query, "podcast")
                ?: itunesArtwork(http, query, "ebook")
                ?: openLibraryArtwork(http, query)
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
