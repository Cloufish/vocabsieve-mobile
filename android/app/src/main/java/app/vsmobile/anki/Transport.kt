package app.vsmobile.anki

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

interface Transport {
    /** Throws [java.io.IOException] on connection failure. */
    suspend fun post(url: String, body: String, timeoutMs: Int): String
}

class HttpTransport : Transport {
    override suspend fun post(url: String, body: String, timeoutMs: Int): String =
        withContext(Dispatchers.IO) {
            val conn = URL(url).openConnection() as? HttpURLConnection
                ?: throw IOException("Unsupported URL scheme: $url")
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = timeoutMs
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            } finally {
                conn.disconnect()
            }
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 3000
    }
}
