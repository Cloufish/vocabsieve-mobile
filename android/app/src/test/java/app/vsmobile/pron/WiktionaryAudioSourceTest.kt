package app.vsmobile.pron

import app.vsmobile.dict.FakeHttp
import app.vsmobile.dict.HttpResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WiktionaryAudioSourceTest {
    private fun page(title: String, url: String) =
        """"${title.hashCode().toString().replace("-", "9")}":{"title":"$title","imageinfo":[{"url":"$url"}]}"""

    private val body = """{"query":{"pages":{""" + listOf(
        page("File:De-Haus2.ogg", "https://upload.wikimedia.org/wikipedia/commons/a/ab/De-Haus2.ogg?utm_source=commons.wikimedia.org&utm_campaign=index"),
        page("File:Fr-maison.ogg", "https://upload.wikimedia.org/wikipedia/commons/x/Fr-maison.ogg"),
        page("File:LL-Q188 (deu)-X-Haus.wav", "https://upload.wikimedia.org/wikipedia/commons/y/LL.wav?utm_source=a"),
        page("File:Casa.JPG", "https://upload.wikimedia.org/wikipedia/commons/z/Casa.JPG"),
        page("File:De-Haus.ogg", "https://upload.wikimedia.org/wikipedia/commons/c/cd/De-Haus.ogg?utm_source=commons"),
    ).joinToString(",") + "}}}"

    @Test fun keepsOnlyLanguageAudioWithQueryStrippedSortedByName() = runBlocking {
        val r = WiktionaryAudioSource(FakeHttp { HttpResponse(200, body) }).lookup("Haus", "de") as PronResult.Found
        assertEquals(
            listOf(
                Pronunciation("Wiktionary audio", "Wiktionary · De-Haus", "https://upload.wikimedia.org/wikipedia/commons/c/cd/De-Haus.ogg", "ogg"),
                Pronunciation("Wiktionary audio", "Wiktionary · De-Haus2", "https://upload.wikimedia.org/wikipedia/commons/a/ab/De-Haus2.ogg", "ogg"),
                Pronunciation("Wiktionary audio", "Wiktionary · LL-Q188 (deu)-X-Haus", "https://upload.wikimedia.org/wikipedia/commons/y/LL.wav", "wav"),
            ),
            r.list,
        )
    }

    @Test fun otherLanguagesAreMatchedByTwoLetterPrefix() = runBlocking {
        val r = WiktionaryAudioSource(FakeHttp { HttpResponse(200, body) }).lookup("maison", "fr") as PronResult.Found
        assertEquals(listOf("Wiktionary · Fr-maison"), r.list.map { it.label })
    }

    @Test fun urlIsTheMediaWikiImagesQuery() = runBlocking {
        val http = FakeHttp { HttpResponse(200, """{"batchcomplete":""}""") }
        val r = WiktionaryAudioSource(http).lookup("zu Hause", "de")
        assertEquals(PronResult.NotFound, r)
        assertEquals(
            "https://en.wiktionary.org/w/api.php?action=query&format=json&titles=zu%20Hause&generator=images&gimlimit=50&prop=imageinfo&iiprop=url",
            http.urls.single(),
        )
    }

    @Test fun noMatchingFilesIsNotFound() = runBlocking {
        assertEquals(PronResult.NotFound, WiktionaryAudioSource(FakeHttp { HttpResponse(200, body) }).lookup("Haus", "es"))
    }

    @Test fun ioFailureIsNetworkUnavailable() = runBlocking {
        val r = WiktionaryAudioSource(FakeHttp.failing()).lookup("Haus", "de")
        r as PronResult.Unavailable
        assertTrue(r.network)
    }

    @Test fun httpErrorAndBadBodyAreUnavailable() = runBlocking {
        assertTrue(WiktionaryAudioSource(FakeHttp { HttpResponse(503, "") }).lookup("Haus", "de") is PronResult.Unavailable)
        assertTrue(WiktionaryAudioSource(FakeHttp { HttpResponse(200, "<html>") }).lookup("Haus", "de") is PronResult.Unavailable)
    }
}
