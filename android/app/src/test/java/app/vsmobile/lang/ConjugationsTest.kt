package app.vsmobile.lang

import app.vsmobile.dict.Definition
import app.vsmobile.dict.DictionaryLookup
import app.vsmobile.dict.DictionarySource
import app.vsmobile.dict.LookupLang
import app.vsmobile.dict.LookupResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
class ConjugationsTest {
    private val json = """[{"inflected": "te", "dict": ["en"]},
        {"inflected": "t", "dict": ["en"], "prefix": "ge"},
        {"inflected": "og", "dict": ["iegen", "ügen"]},
        {"inflected": "en", "dict": [""]}, {"inflected": "es", "dict": [""]},
        {"odd": 1}, "x"]"""
    private val rules = ConjugationRules.parse(json)
    private val dir = Files.createTempDirectory("conj").toFile()

    @After fun tearDown() { dir.deleteRecursively() }

    private fun stream(s: String) = { ByteArrayInputStream(s.toByteArray()) }

    private fun lemmatizer(vararg lines: String) = Lemmatizer {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(lines.joinToString("") { l -> "$l\n" }.toByteArray()) }
        ByteArrayInputStream(out.toByteArray())
    }

    @Test fun endingsAreReplacedAndThePrefixDropped() {
        assertEquals(5, rules.rules.size)
        assertEquals(listOf("trollen"), rules.candidates("trollte"))
        assertEquals(listOf("trollen"), rules.candidates("getrollt"))
        assertEquals(listOf("biegen", "bügen"), rules.candidates("Bog"))
        assertTrue(rules.candidates("trollt").isEmpty()) // without "ge" that rule doesn't apply
        assertTrue(rules.candidates("Ares").isEmpty()) // "ar" is too short to be a guess
        assertTrue(rules.candidates("").isEmpty())
        assertTrue(rules.candidates("get").isEmpty())
    }

    @Test fun anythingElseIsNotAConjugationsFile() {
        for (bad in listOf("", "{}", "[]", "[1, 2", """["Ich", "ist"]""", """[{"word": "a", "dict": "b"}]""")) {
            assertEquals(bad, NOT_CONJUGATIONS_MESSAGE, runCatching { ConjugationRules.parse(bad) }.exceptionOrNull()?.message)
        }
    }

    @Test fun importedRulesAreKeptPerLanguageAndABadFileChangesNothing() = runBlocking {
        val c = Conjugations(dir)
        assertNull(c.rules("de"))
        assertEquals(5, c.import("de", stream(json)).getOrThrow())
        assertEquals(1, c.version.value)
        assertTrue(c.import("de", stream("nope")).isFailure)
        assertEquals(rules.rules, c.rules("de")!!.rules)
        assertNull(c.rules("fr"))
        assertEquals(rules.rules, Conjugations(dir).rules("de")!!.rules) // after a restart
        assertEquals(1, c.import("de", stream("""[{"inflected": "a", "dict": "b"}]""")).getOrThrow())
        assertNotEquals(rules.rules, c.rules("de")!!.rules)
        c.delete("de")
        assertNull(c.rules("de"))
        assertNull(Conjugations(dir).rules("de"))
    }

    private class Source(override val name: String, vararg val finds: String, override val isLocal: Boolean = true, override val usesSeparableCandidates: Boolean = true) : DictionarySource {
        val terms = mutableListOf<String>()
        override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
            terms += term
            return if (term in finds || !usesSeparableCandidates) LookupResult.Found(name, listOf(Definition(term, term))) else LookupResult.NotFound(name)
        }
    }

    private fun look(policy: LemmaPolicy, word: String, vararg sources: Source, useLemma: Boolean = true) = runBlocking {
        DictionaryLookup({ sources.associateBy { it.name } }, { if (it == "de") rules else null })
            .lookupGroup(sources.map { it.name }, word, listOf(word), policy, languageInfo("de"), "en", lemmatizer("a\tb"), useLemma)
            .map { (it as? LookupResult.Found)?.definitions?.first()?.headword }
    }

    @Test fun guessesAreTriedInImportedDictionariesWhenNothingKnowsTheWord() {
        val local = Source("L", "trollen")
        val web = Source("W", "trollen", isLocal = false)
        val translator = Source("G", isLocal = false, usesSeparableCandidates = false)
        assertEquals(listOf("trollen", null, "getrollt"), look(LemmaPolicy.LEMMA_FIRST, "getrollt", local, web, translator))
        assertEquals(listOf("getrollt"), web.terms)
        assertEquals(listOf("getrollt"), translator.terms)
    }

    @Test fun wiktionaryListingTheFormDoesNotStopTheGuessing() {
        assertEquals(listOf("getrollt", "trollen"), look(LemmaPolicy.LEMMA_FIRST, "getrollt", Source("W", "getrollt", isLocal = false), Source("L", "trollen")))
    }

    @Test fun aDictionaryThatKnowsTheWordItselfStopsTheGuessing() {
        assertEquals(listOf(null, "bog"), look(LemmaPolicy.LEMMA_FIRST, "bog", Source("A", "biegen"), Source("B", "bog")))
    }

    @Test fun noGuessingWhenOneCertainFormWasAskedFor() {
        for (p in listOf(LemmaPolicy.ORIGINAL_ONLY, LemmaPolicy.LEMMA_ONLY)) assertEquals(listOf(null), look(p, "getrollt", Source("L", "trollen")))
        assertEquals(listOf(null), look(LemmaPolicy.LEMMA_FIRST, "getrollt", Source("L", "trollen"), useLemma = false))
    }
}
