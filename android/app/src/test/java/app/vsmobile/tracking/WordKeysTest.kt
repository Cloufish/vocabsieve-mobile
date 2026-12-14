package app.vsmobile.tracking

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.lang.LemmatizerRegistry
import app.vsmobile.lang.languageInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WordKeysTest {
    private val registry = LemmatizerRegistry { ApplicationProvider.getApplicationContext<Context>().assets.open(it) }
    private fun keys(lang: String) = WordKeys(languageInfo(lang), registry.forLanguage(lang))

    @Test fun germanKeysAreLowercaseLemmas() = runBlocking {
        val k = keys("de")
        assertEquals("haus", k.key("Häuser,"))
        assertEquals(k.key("Hauses"), k.key("Häuser")) // the bare "Haus" is also the imperative of "hausen" in the table, so it keys as that
    }

    @Test fun nonWordsHaveNoKey() = runBlocking {
        val k = keys("de")
        assertNull(k.key("2024"))
        assertNull(k.key("—"))
        assertNull(k.key("zwei Wörter"))
        assertNull(k.key(""))
    }

    @Test fun frenchElisionIsStripped() = runBlocking {
        val k = keys("fr")
        assertEquals(k.key("arbre"), k.key("l'arbre"))
        assertEquals("arbre", k.key("l’arbre"))
    }

    @Test fun languageWithoutATableUsesTheLowercasedWord() = runBlocking {
        assertEquals("dom", keys("pl").key("Dom"))
    }

    @Test fun keysOfTextKeepRepeatsAndDropNonWords() = runBlocking {
        assertEquals(listOf("und", "haus", "und"), keys("de").keys("Und, Häuser — 12 und."))
        assertEquals(emptyList<String>(), keys("de").keys(""))
    }
}
