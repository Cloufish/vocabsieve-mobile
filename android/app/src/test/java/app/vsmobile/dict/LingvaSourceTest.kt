package app.vsmobile.dict

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LingvaSourceTest {
    private val base = "https://lingva.lunar.icu"

    @Test fun translationIsFound() = runBlocking {
        val r = LingvaSource(FakeHttp { HttpResponse(200, """{"translation":"to run"}""") }, { base }).lookup("laufen")
        assertEquals(LookupResult.Found("Google Translate", listOf(Definition("laufen", "to run"))), r)
    }

    @Test fun translationIsHtmlEscaped() = runBlocking {
        val r = LingvaSource(FakeHttp { HttpResponse(200, """{"translation":"a <b> & c"}""") }, { base }).lookup("x")
        assertEquals("a &lt;b&gt; &amp; c", (r as LookupResult.Found).definitions.single().html)
    }

    @Test fun errorIsUnavailable() = runBlocking {
        val r = LingvaSource(FakeHttp { HttpResponse(500, """{"error":"x"}""") }, { base }).lookup("laufen")
        assertEquals(LookupResult.Unavailable("Google Translate", "x"), r)
    }

    @Test fun ioErrorIsUnavailable() = runBlocking {
        assertTrue(LingvaSource(FakeHttp.failing(), { base }).lookup("a") is LookupResult.Unavailable)
    }

    @Test fun urlEncodesSpaceAsPercent20() = runBlocking {
        val http = FakeHttp { HttpResponse(200, """{"translation":"at home"}""") }
        LingvaSource(http, { base }).lookup("zu Hause")
        assertEquals("https://lingva.lunar.icu/api/v1/de/en/zu%20Hause", http.urls.single())
    }

    @Test fun umlautIsPercentEncoded() = runBlocking {
        val http = FakeHttp { HttpResponse(200, """{"translation":"runs"}""") }
        LingvaSource(http, { base }).lookup("läuft")
        assertEquals("https://lingva.lunar.icu/api/v1/de/en/l%C3%A4uft", http.urls.single())
    }
}
