package app.vsmobile.anki

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket

class HttpTransportTest {
    @Test
    fun echoesUtf8Body() = runBlocking {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { ex ->
            val bytes = ex.requestBody.readBytes()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val out = HttpTransport().post("http://127.0.0.1:${server.address.port}", "{\"a\":\"ä\"}", 5000)
            assertEquals("{\"a\":\"ä\"}", out)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun connectionRefusedThrowsIoExceptionQuickly() = runBlocking {
        val port = ServerSocket(0, 0, InetAddress.getLoopbackAddress()).use { it.localPort }
        val start = System.nanoTime()
        try {
            HttpTransport().post("http://127.0.0.1:$port", "{}", 5000)
            fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 4000)
    }

    @Test
    fun nonHttpSchemeThrowsIoException() = runBlocking {
        try {
            HttpTransport().post("ftp://127.0.0.1/", "{}", 5000)
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Unsupported URL scheme"))
        }
    }
}
