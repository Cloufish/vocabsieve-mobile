package app.vsmobile.dict

import app.vsmobile.USER_AGENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Definition(val headword: String, val html: String)

sealed class LookupResult {
    abstract val source: String

    data class Found(override val source: String, val definitions: List<Definition>) : LookupResult()
    data class NotFound(override val source: String) : LookupResult()
    /** [network] is true for IO failures (timeout, no connection): further terms are not worth trying. */
    data class Unavailable(override val source: String, val reason: String, val network: Boolean = false) : LookupResult()

    /** A local dictionary name that has not been imported (A4 adds import). */
    data class NotInstalled(override val source: String) : LookupResult()
}

/** The profile language a lookup runs in: the word's language [lang] and the language [translateTo] translators target. */
data class LookupLang(val lang: String, val translateTo: String)

interface DictionarySource {
    val name: String
    suspend fun lookup(term: String, lang: LookupLang): LookupResult

    /** False for sources (translators) that return something for any string, so bogus separable terms must not be tried. */
    val usesSeparableCandidates: Boolean get() = true

    /** True for imported dictionaries: asking costs nothing, so every guess of the conjugation rules can be tried. */
    val isLocal: Boolean get() = false
}

data class HttpResponse(val code: Int, val body: String)

interface HttpGet {
    /** Non-2xx statuses are returned, not thrown. Throws [IOException] on connection failure. */
    suspend fun get(url: String, timeoutMs: Int): HttpResponse
}

class HttpUrlGet : HttpGet {
    override suspend fun get(url: String, timeoutMs: Int): HttpResponse = coroutineScope {
        val conn = URL(url).openConnection() as? HttpURLConnection
            ?: throw IOException("Unsupported URL scheme: $url")
        val call = async(Dispatchers.IO) {
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            HttpResponse(code, stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        }
        try {
            call.await()
        } finally {
            // On cancellation this also unblocks the IO thread stuck in connect/read.
            conn.disconnect()
        }
    }
}

const val SOURCE_TIMEOUT_MS = 10_000

fun escapeHtml(s: String): String = buildString(s.length) {
    for (c in s) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        else -> append(c)
    }
}

/** Short, non-empty reason for an Unavailable panel. */
internal fun reasonOf(e: Exception): String =
    (e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName).take(120)
