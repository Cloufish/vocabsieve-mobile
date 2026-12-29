package app.vsmobile.dict

import app.vsmobile.USER_AGENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class StreamResponse(val code: Int, val body: InputStream, private val onClose: () -> Unit = {}) : Closeable {
    override fun close() {
        try { body.close() } finally { onClose() }
    }
}

/** Streaming GET: the body is read as it arrives rather than held in memory. */
interface HttpStream {
    /** Non-2xx statuses are returned, not thrown (the body is then empty). Throws [IOException] on connection failure. */
    suspend fun open(url: String, timeoutMs: Int): StreamResponse
}

class HttpUrlStream : HttpStream {
    override suspend fun open(url: String, timeoutMs: Int): StreamResponse = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as? HttpURLConnection ?: throw IOException("Unsupported URL scheme: $url")
        try {
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("User-Agent", USER_AGENT)
            val code = conn.responseCode
            if (code in 200..299) StreamResponse(code, conn.inputStream) { conn.disconnect() }
            else { conn.disconnect(); StreamResponse(code, InputStream.nullInputStream()) }
        } catch (e: Exception) {
            conn.disconnect()
            throw e
        }
    }
}
