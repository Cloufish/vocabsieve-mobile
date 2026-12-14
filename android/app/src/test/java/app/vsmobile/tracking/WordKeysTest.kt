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
        assertEquals(k.key("Haus"), k.key("Häuser"))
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

    private fun check(lang: String, vararg pairs: Pair<String, String>) = runBlocking {
        val k = keys(lang)
        for ((w, want) in pairs) assertEquals("$lang $w", want, k.key(w))
    }

    @Test fun germanLemmaChoice() = check(
        "de",
        "Haus" to "haus", "Häuser" to "haus", "Hause" to "haus", "Tag" to "tag", "Tage" to "tag",
        "weiß" to "weiß", "Weiß" to "weiß", "Stelle" to "stelle", "stelle" to "stellen",
        "die" to "der", "Das" to "der", "dem" to "der", "ist" to "sein", "war" to "sein", "bin" to "sein",
        "kann" to "können", "besser" to "gut", "Weg" to "weg", "weg" to "weg",
    )

    @Test fun frenchLemmaChoice() = check("fr", "maison" to "maison", "maisons" to "maison", "est" to "être")

    @Test fun russianLemmaChoice() = check("ru", "дом" to "дом", "дома" to "дом")

    @Test fun isLemmaIsCaseSensitive() = runBlocking {
        val l = registry.forLanguage("de")!!
        assertEquals(true, l.isLemma("Haus"))
        assertEquals(false, l.isLemma("haus"))
        assertEquals(false, l.isLemma("Häuser"))
        assertEquals(false, l.isLemma(""))
    }
}
