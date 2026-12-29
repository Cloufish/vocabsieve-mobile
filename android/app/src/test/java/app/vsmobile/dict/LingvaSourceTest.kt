package app.vsmobile.dict

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LingvaSourceTest {
    private val base = "https://lingva.lunar.icu"
    private val google = "https://translate.googleapis.com/translate_a/single"

    @Test fun translationIsFound() = runBlocking {
        val r = LingvaSource(FakeHttp { HttpResponse(200, """{"translation":"to run"}""") }, { base }).lookup("laufen", LookupLang("de", "en"))
        assertEquals(LookupResult.Found("Google Translate", listOf(Definition("laufen", "to run"))), r)
    }

    @Test fun translationIsHtmlEscaped() = runBlocking {
        val r = LingvaSource(FakeHttp { HttpResponse(200, """{"translation":"a <b> & c"}""") }, { base }).lookup("x", LookupLang("de", "en"))
        assertEquals("a &lt;b&gt; &amp; c", (r as LookupResult.Found).definitions.single().html)
    }

    @Test fun errorIsUnavailable() = runBlocking {
        val r = LingvaSource(FakeHttp { HttpResponse(500, """{"error":"x"}""") }, { base }).lookup("laufen", LookupLang("de", "en"))
        assertEquals(LookupResult.Unavailable("Google Translate", "x"), r)
    }

    @Test fun ioErrorIsUnavailable() = runBlocking {
        assertTrue(LingvaSource(FakeHttp.failing(), { base }).lookup("a", LookupLang("de", "en")) is LookupResult.Unavailable)
    }

    @Test fun urlEncodesSpaceAsPercent20() = runBlocking {
        val http = FakeHttp { HttpResponse(200, """{"translation":"at home"}""") }
        LingvaSource(http, { base }).lookup("zu Hause", LookupLang("de", "en"))
        assertEquals("https://lingva.lunar.icu/api/v1/de/en/zu%20Hause", http.urls.single())
    }

    @Test fun umlautIsPercentEncoded() = runBlocking {
        val http = FakeHttp { HttpResponse(200, """{"translation":"runs"}""") }
        LingvaSource(http, { base }).lookup("läuft", LookupLang("de", "en"))
        assertEquals("https://lingva.lunar.icu/api/v1/de/en/l%C3%A4uft", http.urls.single())
    }

    @Test fun directionFollowsTheLookupLanguage() = runBlocking {
        val http = FakeHttp { HttpResponse(200, """{"translation":"house"}""") }
        LingvaSource(http, { base }).lookup("maison", LookupLang("fr", "en"))
        LingvaSource(http, { base }).lookup("Haus", LookupLang("de", "pl"))
        assertEquals(
            listOf("https://lingva.lunar.icu/api/v1/fr/en/maison", "https://lingva.lunar.icu/api/v1/de/pl/Haus"),
            http.urls,
        )
    }

    /** The Google Play build has no address of Google's. */
    @Test fun withoutALingvaServerThePlayBuildAsksNobody() = runBlocking {
        val http = FakeHttp { HttpResponse(200, "") }
        val r = LingvaSource(http, { " " }, googleUrl = "").lookup("Haus", LookupLang("de", "en"))
        assertEquals(LookupResult.Unavailable("Google Translate", "add a Lingva server in Settings → Network"), r)
        assertTrue(http.urls.isEmpty())
    }

    @Test fun withoutALingvaServerGoogleIsAskedDirectly() = runBlocking {
        val http = FakeHttp { HttpResponse(200, """[[["Crew members","Crewmitglieder",null,null,3]],null,"de"]""") }
        val r = LingvaSource(http, { "" }, google).lookup("Crewmitglieder", LookupLang("de", "en"))
        assertEquals(LookupResult.Found("Google Translate", listOf(Definition("Crewmitglieder", "Crew members"))), r)
        assertEquals("https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=de&tl=en&q=Crewmitglieder", http.urls.single())
    }

    @Test fun googleSentencesAreJoinedAndOddAnswersAreUnavailable() = runBlocking {
        assertEquals("One. Two.", LingvaSource.parseGoogle("""[[["One. ","Eins. "],["Two.","Zwei."]]]"""))
        assertEquals(null, LingvaSource.parseGoogle("<html>"))
        val r = LingvaSource(FakeHttp { HttpResponse(429, "") }, { "" }, google).lookup("x", LookupLang("de", "en"))
        assertEquals(LookupResult.Unavailable("Google Translate", "HTTP 429"), r)
    }
}
