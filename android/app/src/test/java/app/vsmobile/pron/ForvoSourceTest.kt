package app.vsmobile.pron

import app.vsmobile.dict.FakeHttp
import app.vsmobile.dict.HttpResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForvoSourceTest {
    private val body = """{"attributes":{"total":2},"items":[
        {"username":"anna","country":"Germany","pathmp3":"https://audio.forvo.com/mp3/1.mp3","pathogg":"https://audio.forvo.com/ogg/1.ogg"},
        {"username":"bob","country":"","pathmp3":"https://audio.forvo.com/mp3/2.mp3"}]}"""

    private fun source(format: String = "ogg", key: String = "K", http: FakeHttp) = ForvoSource({ key }, { format }, http)

    @Test fun oggFormatPicksPathoggAndFallsBackToMp3() = runBlocking {
        val r = source("ogg", http = FakeHttp { HttpResponse(200, body) }).lookup("Haus", "de") as PronResult.Found
        assertEquals(
            listOf(
                Pronunciation("Forvo", "Forvo · anna (Germany)", "https://audio.forvo.com/ogg/1.ogg", "ogg"),
                Pronunciation("Forvo", "Forvo · bob", "https://audio.forvo.com/mp3/2.mp3", "mp3"),
            ),
            r.list,
        )
    }

    @Test fun mp3FormatPicksPathmp3() = runBlocking {
        val r = source("mp3", http = FakeHttp { HttpResponse(200, body) }).lookup("Haus", "de") as PronResult.Found
        assertEquals(listOf("mp3", "mp3"), r.list.map { it.ext })
        assertEquals("https://audio.forvo.com/mp3/1.mp3", r.list[0].url)
    }

    @Test fun urlCarriesKeyWordAndLanguageOnly() = runBlocking {
        val http = FakeHttp { HttpResponse(200, body) }
        source(key = "abc", http = http).lookup("zu Hause", "de")
        assertEquals(
            "https://apifree.forvo.com/key/abc/format/json/action/word-pronunciations/word/zu%20Hause/language/de",
            http.urls.single(),
        )
    }

    @Test fun emptyKeyNeedsAnApiKeyWithoutARequest() = runBlocking {
        val http = FakeHttp { error("no request expected") }
        assertEquals(PronResult.Unavailable("Needs an API key"), source(key = "", http = http).lookup("Haus", "de"))
        assertTrue(http.urls.isEmpty())
    }

    @Test fun http4xxWithArrayBodyReportsTheMessage() = runBlocking {
        val r = source(http = FakeHttp { HttpResponse(400, """["Limit/day reached."]""") }).lookup("Haus", "de")
        r as PronResult.Unavailable
        assertTrue(r.reason, r.reason.contains("Limit"))
        assertFalse(r.network)
    }

    @Test fun errorJsonWithoutItemsIsUnavailable() = runBlocking {
        val r = source(http = FakeHttp { HttpResponse(200, """["Invalid key."]""") }).lookup("Haus", "de")
        r as PronResult.Unavailable
        assertTrue(r.reason, r.reason.contains("Invalid key"))
    }

    @Test fun reasonIsCappedAt120() = runBlocking {
        val r = source(http = FakeHttp { HttpResponse(400, "[\"" + "x".repeat(500) + "\"]") }).lookup("Haus", "de")
        assertEquals(120, (r as PronResult.Unavailable).reason.length)
    }

    @Test fun nonJsonErrorBodyShowsOnlyTheStatus() = runBlocking {
        val r = source(http = FakeHttp { HttpResponse(403, "<html><body>Forbidden by proxy</body></html>") }).lookup("Haus", "de")
        assertEquals(PronResult.Unavailable("HTTP 403"), r)
    }

    @Test fun emptyItemsIsNotFound() = runBlocking {
        assertEquals(PronResult.NotFound, source(http = FakeHttp { HttpResponse(200, """{"attributes":{"total":0},"items":[]}""") }).lookup("Haus", "de"))
    }

    @Test fun ioFailureIsANetworkUnavailableWithoutTheKey() = runBlocking {
        val r = source(key = "SECRETKEY", http = FakeHttp { throw java.io.IOException("failed to reach SECRETKEY host") }).lookup("Haus", "de")
        r as PronResult.Unavailable
        assertTrue(r.network)
        assertFalse(r.reason, r.reason.contains("SECRETKEY"))
    }
}
