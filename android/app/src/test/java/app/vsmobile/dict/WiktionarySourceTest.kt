package app.vsmobile.dict

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WiktionarySourceTest {
    private val fixture = javaClass.getResource("/fixtures/wiktionary-laufen.json")!!.readText()

    @Test fun foundBuildsPosAndDefinitions() = runBlocking {
        val r = WiktionarySource(FakeHttp { HttpResponse(200, fixture) }).lookup("laufen")
        r as LookupResult.Found
        assertEquals("Wiktionary (English)", r.source)
        val html = r.definitions.single().html
        assertTrue(html, html.startsWith("<i>Verb</i><ol><li>to <a"))
        assertTrue(html.contains("walk"))
        assertEquals(2, Regex("<li>").findAll(html).count())
    }

    @Test fun notFoundOn404() = runBlocking {
        assertEquals(LookupResult.NotFound("Wiktionary (English)"),
            WiktionarySource(FakeHttp { HttpResponse(404, "{}") }).lookup("xyzzy"))
    }

    @Test fun notFoundWithoutTargetLanguage() = runBlocking {
        val body = """{"en":[{"partOfSpeech":"Noun","definitions":[{"definition":"x"}]}]}"""
        assertEquals(LookupResult.NotFound("Wiktionary (English)"),
            WiktionarySource(FakeHttp { HttpResponse(200, body) }).lookup("laufen"))
    }

    @Test fun ioErrorIsUnavailable() = runBlocking {
        val r = WiktionarySource(FakeHttp.failing()).lookup("laufen")
        r as LookupResult.Unavailable
        assertTrue(r.reason.isNotEmpty())
    }

    @Test fun malformedBodyIsUnavailable() = runBlocking {
        assertTrue(WiktionarySource(FakeHttp { HttpResponse(200, "<html>") }).lookup("laufen") is LookupResult.Unavailable)
    }

    @Test fun spaceBecomesUnderscoreInUrl() = runBlocking {
        val http = FakeHttp { HttpResponse(404, "") }
        WiktionarySource(http).lookup("zu Hause")
        assertEquals("https://en.wiktionary.org/api/rest_v1/page/definition/zu_Hause", http.urls.single())
    }

    @Test fun http500IsUnavailable() = runBlocking {
        val r = WiktionarySource(FakeHttp { HttpResponse(500, "oops") }).lookup("laufen")
        assertEquals(LookupResult.Unavailable("Wiktionary (English)", "HTTP 500"), r)
    }

    @Test fun umlautIsPercentEncoded() = runBlocking {
        val http = FakeHttp { HttpResponse(404, "") }
        WiktionarySource(http).lookup("läuft")
        assertEquals("https://en.wiktionary.org/api/rest_v1/page/definition/l%C3%A4uft", http.urls.single())
    }

    @Test fun htmlIsSanitized() = runBlocking {
        val body = """{"de":[{"partOfSpeech":"Verb","definitions":[{"definition":"to <a href=\"javascript:x()\" onclick=\"y()\" style=\"c:red\">walk</a><script>alert(1)</script><style>a{}</style><link rel=\"x\" href=\"u\">!"}]}]}"""
        val html = (WiktionarySource(FakeHttp { HttpResponse(200, body) }).lookup("laufen") as LookupResult.Found)
            .definitions.single().html
        assertEquals("<i>Verb</i><ol><li>to <a>walk</a>!</li></ol>", html)
    }
}
