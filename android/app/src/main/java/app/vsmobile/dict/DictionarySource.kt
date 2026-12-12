package app.vsmobile.dict

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Definition(val headword: String, val html: String)

sealed class LookupResult {
    abstract val source: String

    data class Found(override val source: String, val definitions: List<Definition>) : LookupResult()
    data class NotFound(override val source: String) : LookupResult()
    data class Unavailable(override val source: String, val reason: String) : LookupResult()

    /** A local dictionary name that has not been imported (A4 adds import). */
    data class NotInstalled(override val source: String) : LookupResult()
}

interface DictionarySource {
    val name: String
    suspend fun lookup(term: String): LookupResult
}

data class HttpResponse(val code: Int, val body: String)

interface HttpGet {
    /** Non-2xx statuses are returned, not thrown. Throws [IOException] on connection failure. */
    suspend fun get(url: String, timeoutMs: Int): HttpResponse
}

class HttpUrlGet : HttpGet {
    override suspend fun get(url: String, timeoutMs: Int): HttpResponse = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as? HttpURLConnection
            ?: throw IOException("Unsupported URL scheme: $url")
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            HttpResponse(code, stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val USER_AGENT = "VocabSieveMobile/0.3"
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
