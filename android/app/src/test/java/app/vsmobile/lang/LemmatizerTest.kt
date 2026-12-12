package app.vsmobile.lang

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LemmatizerTest {
    private val asset = File("src/main/assets/lemmas-de.bin")
    private fun lemmatizer() = Lemmatizer { asset.inputStream() }

    @Test fun knownWords() = runBlocking {
        val l = lemmatizer()
        assertTrue("laufen" in l.lemmas("läuft"))
        assertTrue("Haus" in l.lemmas("Häuser"))
        assertTrue("gehen" in l.lemmas("ging"))
        assertTrue("Haus" in l.lemmas("HÄUSER"))
        assertEquals(emptyList<String>(), l.lemmas("xyzzy"))
        assertEquals(emptyList<String>(), l.lemmas(""))
    }

    @Test fun concurrentFirstCallsLoadOnce() = runBlocking {
        var loads = 0
        val l = Lemmatizer { loads++; asset.inputStream() }
        assertFalse(l.isLoaded())
        val r = (1..8).map { async { l.lemmas("ging") } }.awaitAll()
        assertTrue(l.isLoaded())
        assertEquals(1, loads)
        assertTrue(r.all { "gehen" in it })
    }

    @Test fun assetSizeBudget() {
        assertTrue(asset.length() <= 1_700_000)
    }
}
