package app.vsmobile.tracking

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.lang.LemmatizerRegistry
import app.vsmobile.lang.languageInfo
import app.vsmobile.lang.plainLemma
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

    @Test fun germanParticiplesCountUnderTheirVerb() = check(
        "de",
        "gemacht" to "machen", "gesagt" to "sagen", "angerufen" to "anrufen", "verkauft" to "verkaufen",
        "gegangen" to "gehen", "organisiert" to "organisieren", "wahrgenommen" to "wahrnehmen", "Gemacht" to "machen",
        "gedacht" to "denken", "gerannt" to "rennen", "gestanden" to "stehen",
    )

    @Test fun germanFormsWithSeveralVerbsGetTheLikelyOne() = check(
        "de",
        "gefällt" to "gefallen", "isst" to "essen", "Gefällt" to "gefallen", "gefallen" to "gefallen", "verbracht" to "verbringen",
        "verbrachte" to "verbringen", "erbracht" to "erbringen", "erkannte" to "erkennen", "zugehört" to "zuhören",
        "gelobt" to "loben", "gereicht" to "reichen", "vermißt" to "vermissen", "überdacht" to "überdenken",
        "dachte" to "denken", "Dachte" to "denken", "dachten" to "denken", "gelangt" to "gelangen", "gelangen" to "gelangen",
        "schaltet" to "schalten", "schwor" to "schwören", "maß" to "messen", "fällt" to "fallen",
    )

    @Test fun germanLowercaseWordsAreNotNouns() = check(
        "de",
        "brauche" to "brauchen", "spiele" to "spielen", "Spiele" to "spiel", "schlage" to "schlagen", "taten" to "tun",
        "Taten" to "tat", "gaben" to "geben", "lagen" to "liegen", "Schritte" to "schritt", "Angriffe" to "angriff",
        "Wände" to "wand", "Waren" to "sein", "Würden" to "werden", "verrückte" to "verrückt", "bestimmten" to "bestimmt",
        "einige" to "einige", "anderen" to "ander", "kleinen" to "klein", "Kleinen" to "klein", "Wunder" to "wunder",
        "Maß" to "maß", "Liebe" to "liebe",
        "reiche" to "reich", "runde" to "rund", "einigen" to "einige", "aller" to "alle", "sähen" to "sehen",
        "Abgeordneten" to "abgeordnet", "Gefangenen" to "gefangen",
    )

    @Test fun germanWordsThatAreNotParticiplesStay() = check(
        "de",
        "verkaufen" to "verkaufen", "verführen" to "verführen", "gehören" to "gehören", "führen" to "führen",
        "bekannt" to "bekannt", "bestimmt" to "bestimmt", "verschieden" to "verschieden", "gesamt" to "gesamt",
        "weiß" to "weiß", "sein" to "sein", "sicher" to "sicher", "offen" to "offen", "laut" to "laut",
        "Haus" to "haus", "Verdacht" to "verdacht",
    )

    @Test fun otherLanguagesAreNotAffectedByTheParticipleRule() = check("fr", "maison" to "maison", "est" to "être")

    @Test fun participleShapeIsSafeForAndroidRegex() {
        assertEquals(null, app.vsmobile.RegexLiteralsTest().problem(PARTICIPLE_SHAPE.pattern))
    }
    @Test fun frenchParticiplesCountUnderTheirVerb() = check(
        "fr",
        "écrit" to "écrire", "Écrit" to "écrire", "écrite" to "écrire", "écrits" to "écrire",
        "fait" to "faire", "faite" to "faire", "dit" to "dire", "mort" to "mourir", "morte" to "mourir",
        "connu" to "connaître", "abandonné" to "abandonner", "allé" to "aller",
    )

    @Test fun frenchNounsThatAreAlsoVerbFormsStay() = check(
        "fr",
        "livre" to "livre", "nuit" to "nuit", "porte" to "porte", "lit" to "lit", "point" to "point",
        "reste" to "reste", "place" to "place", "maison" to "maison", "allée" to "allée", "pensée" to "pensée",
    )

    @Test fun frenchLemmaChoice() = check("fr", "maison" to "maison", "maisons" to "maison", "est" to "être")

    @Test fun russianLemmaChoice() = check("ru", "дом" to "дом", "дома" to "дом")

    @Test fun plainLemmaKeepsACapitalisedLemma() = runBlocking {
        val l = registry.forLanguage("de")!!
        assertEquals("Haus", l.plainLemma("Haus"))
        assertEquals("Tag", l.plainLemma("Tag"))
        assertEquals("Frage", l.plainLemma("Frage"))
        assertEquals("wissen", l.plainLemma("weiß"))
        assertEquals("laufen", l.plainLemma("läuft"))
        assertEquals("brauchen", l.plainLemma("brauche"))
        assertEquals("denken", l.plainLemma("dachte"))
        assertEquals("gefallen", l.plainLemma("gefällt"))
    }

    @Test fun isLemmaIsCaseSensitive() = runBlocking {
        val l = registry.forLanguage("de")!!
        assertEquals(true, l.isLemma("Haus"))
        assertEquals(false, l.isLemma("haus"))
        assertEquals(false, l.isLemma("Häuser"))
        assertEquals(false, l.isLemma(""))
    }
}
