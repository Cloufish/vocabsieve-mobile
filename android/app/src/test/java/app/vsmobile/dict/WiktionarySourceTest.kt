package app.vsmobile.dict

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WiktionarySourceTest {
    private val fixture = javaClass.getResource("/fixtures/wiktionary-laufen.json")!!.readText()

    @Test fun foundBuildsPosAndDefinitions() = runBlocking {
        val r = WiktionarySource(FakeHttp { HttpResponse(200, fixture) }).lookup("laufen", LookupLang("de", "en"))
        r as LookupResult.Found
        assertEquals("Wiktionary (English)", r.source)
        val html = r.definitions.single().html
        assertTrue(html, html.startsWith("<i>Verb</i><ol><li>to <a"))
        assertTrue(html.contains("walk"))
        assertEquals(2, Regex("<li>").findAll(html).count())
    }

    @Test fun notFoundOn404() = runBlocking {
        assertEquals(LookupResult.NotFound("Wiktionary (English)"),
            WiktionarySource(FakeHttp { HttpResponse(404, "{}") }).lookup("xyzzy", LookupLang("de", "en")))
    }

    @Test fun notFoundWithoutTargetLanguage() = runBlocking {
        val body = """{"en":[{"partOfSpeech":"Noun","definitions":[{"definition":"x"}]}]}"""
        assertEquals(LookupResult.NotFound("Wiktionary (English)"),
            WiktionarySource(FakeHttp { HttpResponse(200, body) }).lookup("laufen", LookupLang("de", "en")))
    }

    @Test fun ioErrorIsUnavailable() = runBlocking {
        val r = WiktionarySource(FakeHttp.failing()).lookup("laufen", LookupLang("de", "en"))
        r as LookupResult.Unavailable
        assertTrue(r.reason.isNotEmpty())
    }

    @Test fun malformedBodyIsUnavailable() = runBlocking {
        assertTrue(WiktionarySource(FakeHttp { HttpResponse(200, "<html>") }).lookup("laufen", LookupLang("de", "en")) is LookupResult.Unavailable)
    }

    @Test fun spaceBecomesUnderscoreInUrl() = runBlocking {
        val http = FakeHttp { HttpResponse(404, "") }
        WiktionarySource(http).lookup("zu Hause", LookupLang("de", "en"))
        assertEquals("https://en.wiktionary.org/api/rest_v1/page/definition/zu_Hause", http.urls.single())
    }

    @Test fun http500IsUnavailable() = runBlocking {
        val r = WiktionarySource(FakeHttp { HttpResponse(500, "oops") }).lookup("laufen", LookupLang("de", "en"))
        assertEquals(LookupResult.Unavailable("Wiktionary (English)", "HTTP 500"), r)
    }

    @Test fun umlautIsPercentEncoded() = runBlocking {
        val http = FakeHttp { HttpResponse(404, "") }
        WiktionarySource(http).lookup("läuft", LookupLang("de", "en"))
        assertEquals("https://en.wiktionary.org/api/rest_v1/page/definition/l%C3%A4uft", http.urls.single())
    }

    @Test fun htmlIsSanitized() = runBlocking {
        val body = """{"de":[{"partOfSpeech":"Verb","definitions":[{"definition":"to <a href=\"javascript:x()\" onclick=\"y()\" style=\"c:red\">walk</a><script>alert(1)</script><style>a{}</style><link rel=\"x\" href=\"u\">!"}]}]}"""
        val html = (WiktionarySource(FakeHttp { HttpResponse(200, body) }).lookup("laufen", LookupLang("de", "en")) as LookupResult.Found)
            .definitions.single().html
        assertEquals("<i>Verb</i><ol><li>to <a>walk</a>!</li></ol>", html)
    }

    /** 먹다 ends with one: a sense the service strips down to its markup. */
    @Test fun aDefinitionWithoutTextIsLeftOut() = runBlocking {
        val empty = """{"definition":"<span class=\"x\"></span> <link rel=\"x\" href=\"u\">"}"""
        val body = """{"de":[{"partOfSpeech":"Verb","definitions":[{"definition":"to <b>eat</b>"},$empty]},{"partOfSpeech":"Noun","definitions":[$empty]}]}"""
        val html = (WiktionarySource(FakeHttp { HttpResponse(200, body) }).lookup("x", LookupLang("de", "en")) as LookupResult.Found).definitions.single().html
        assertEquals("<i>Verb</i><ol><li>to <b>eat</b></li></ol>", html)
    }

    @Test fun readsTheSectionOfTheLookupLanguage() = runBlocking {
        val body = """{"de":[{"partOfSpeech":"Noun","definitions":[{"definition":"german"}]}],
            "fr":[{"partOfSpeech":"Noun","definitions":[{"definition":"french"}]}]}"""
        val http = FakeHttp { HttpResponse(200, body) }
        val fr = WiktionarySource(http).lookup("maison", LookupLang("fr", "en")) as LookupResult.Found
        assertTrue(fr.definitions.single().html, fr.definitions.single().html.contains("french"))
        val es = WiktionarySource(http).lookup("casa", LookupLang("es", "en"))
        assertEquals(LookupResult.NotFound("Wiktionary (English)"), es)
    }
}
