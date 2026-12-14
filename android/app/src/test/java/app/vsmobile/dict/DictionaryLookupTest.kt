package app.vsmobile.dict

import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.lang.Lemmatizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import app.vsmobile.lang.languageInfo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

private val DE = languageInfo("de")

class DictionaryLookupTest {
    private class FakeSource(override val name: String, val finds: Set<String>) : DictionarySource {
        val terms = mutableListOf<String>()
        override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
            terms += term
            return if (term in finds) LookupResult.Found(name, listOf(Definition(term, term)))
            else LookupResult.NotFound(name)
        }
    }

    private val lemmatizer = Lemmatizer {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write("läuft\tlaufen\n".toByteArray()) }
        ByteArrayInputStream(out.toByteArray())
    }

    @Test fun unknownNameIsNotInstalledAndOrderKept() = runBlocking {
        val wik = FakeSource("Wiktionary (English)", setOf("laufen"))
        val r = DictionaryLookup({ mapOf(wik.name to wik) })
            .lookupGroup(listOf("duden", wik.name), "läuft", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer)
        assertEquals(LookupResult.NotInstalled("duden"), r[0])
        assertEquals(LookupResult.Found(wik.name, listOf(Definition("laufen", "laufen"))), r[1])
        assertEquals(1, firstFoundIndex(r))
    }

    @Test fun lemmaFirstStopsAtFirstHit() = runBlocking {
        val s = FakeSource("S", setOf("laufen"))
        DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "läuft", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer)
        assertEquals(listOf("laufen"), s.terms)
    }

    @Test fun useLemmaFalseLooksUpOriginalOnly() = runBlocking {
        val s = FakeSource("S", emptySet())
        val r = DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "„läuft“,", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer, useLemma = false)
        assertEquals(listOf("läuft"), s.terms)
        assertEquals(LookupResult.NotFound("S"), r.single())
    }

    @Test fun aCapitalisedLemmaIsLookedUpBeforeItsVerbLikeForm() = runBlocking {
        val l = Lemmatizer {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write("haus\thausen|Haus\nläuft\tlaufen\n".toByteArray()) }
            ByteArrayInputStream(out.toByteArray())
        }
        val s = FakeSource("S", emptySet())
        val d = DictionaryLookup({ mapOf("S" to s) })
        d.lookupGroup(listOf("S"), "Haus", listOf("Das", "Haus"), LemmaPolicy.LEMMA_FIRST, DE, "en", l)
        assertEquals(listOf("Haus", "hausen", "haus"), s.terms)
        s.terms.clear()
        d.lookupGroup(listOf("S"), "haus", listOf("das", "haus"), LemmaPolicy.LEMMA_FIRST, DE, "en", l)
        assertEquals("hausen", s.terms.first())
    }

    @Test fun separableCandidateComesFirst() = runBlocking {
        val s = FakeSource("S", setOf("anlaufen"))
        DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "läuft", listOf("Er", "läuft", "an"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer)
        assertEquals(listOf("anlaufen"), s.terms)
    }

    @Test fun policyForAppliesPerSource() = runBlocking {
        val a = FakeSource("A", emptySet())
        val b = FakeSource("B", emptySet())
        DictionaryLookup({ mapOf("A" to a, "B" to b) }).lookupGroup(
            listOf("A", "B"), "läuft", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer,
            policyFor = { if (it == "A") LemmaPolicy.ORIGINAL_ONLY else LemmaPolicy.LEMMA_ONLY },
        )
        assertEquals(listOf("läuft"), a.terms)
        assertEquals(listOf("laufen"), b.terms)
    }

    @Test fun originalOnlySourceGetsNoSeparableCandidates() = runBlocking {
        val a = FakeSource("A", emptySet())
        val b = FakeSource("B", emptySet())
        DictionaryLookup({ mapOf("A" to a, "B" to b) }).lookupGroup(
            listOf("A", "B"), "läuft", listOf("Er", "läuft", "an"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer,
            policyFor = { if (it == "A") LemmaPolicy.ORIGINAL_ONLY else LemmaPolicy.LEMMA_FIRST },
        )
        assertEquals(listOf("läuft"), a.terms)
        assertEquals("anlaufen", b.terms.first())
    }

    @Test fun unavailableIsKeptWhenNothingFound() = runBlocking {
        val bad = object : DictionarySource {
            override val name = "B"
            override suspend fun lookup(term: String, lang: LookupLang): LookupResult = LookupResult.Unavailable("B", "down")
        }
        val r = DictionaryLookup({ mapOf("B" to bad) })
            .lookupGroup(listOf("B"), "läuft", listOf("läuft"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer)
        assertEquals(LookupResult.Unavailable("B", "down"), r.single())
    }

    @Test fun firstFoundIndexSkipsNonFound() {
        val r = listOf(LookupResult.NotInstalled("a"), LookupResult.NotFound("b"), LookupResult.Found("c", emptyList()))
        assertEquals(2, firstFoundIndex(r))
        assertEquals(0, firstFoundIndex(listOf(LookupResult.NotFound("b"))))
    }

    @Test fun translatorOnlyGetsLemmaForms() = runBlocking {
        val tr = object : DictionarySource {
            val terms = mutableListOf<String>()
            override val name = "T"
            override val usesSeparableCandidates = false
            override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
                terms += term
                return LookupResult.NotFound("T")
            }
        }
        DictionaryLookup({ mapOf("T" to tr) })
            .lookupGroup(listOf("T"), "läuft", listOf("Er", "läuft", "an"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer)
        assertEquals(listOf("laufen", "läuft"), tr.terms)
    }

    @Test fun networkFailureStopsFurtherTerms() = runBlocking {
        var calls = 0
        val down = object : DictionarySource {
            override val name = "D"
            override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
                calls++
                return LookupResult.Unavailable("D", "timeout", network = true)
            }
        }
        DictionaryLookup({ mapOf("D" to down) })
            .lookupGroup(listOf("D"), "läuft", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST, DE, "en", lemmatizer)
        assertEquals(1, calls)
    }
}

class DictionaryLookupDynamicSourcesTest {
    private val lemmatizer = Lemmatizer { ByteArrayInputStream(ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write("a\tb\n".toByteArray()) } }.toByteArray()) }

    @Test fun sourcesAreResolvedOnEveryLookup() = runBlocking {
        var current = emptyMap<String, DictionarySource>()
        val lookup = DictionaryLookup({ current })
        assertEquals(LookupResult.NotInstalled("D"), lookup.lookupGroup(listOf("D"), "haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY, DE, "en", lemmatizer).single())
        current = mapOf("D" to object : DictionarySource {
            override val name = "D"
            override suspend fun lookup(term: String, lang: LookupLang): LookupResult = LookupResult.Found("D", listOf(Definition(term, term)))
        })
        assertTrue(lookup.lookupGroup(listOf("D"), "haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY, DE, "en", lemmatizer).single() is LookupResult.Found)
        current = emptyMap()
        assertEquals(LookupResult.NotInstalled("D"), lookup.lookupGroup(listOf("D"), "haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY, DE, "en", lemmatizer).single())
    }
}

class DictionaryLookupLanguageTest {
    private class Rec(override val name: String, override val usesSeparableCandidates: Boolean = true) : DictionarySource {
        val calls = mutableListOf<Pair<String, LookupLang>>()
        override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
            calls += term to lang
            return LookupResult.NotFound(name)
        }
    }

    private fun lemmatizer(vararg lines: String) = Lemmatizer {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write((lines.joinToString("\n") + "\n").toByteArray()) }
        ByteArrayInputStream(out.toByteArray())
    }

    @Test fun frenchWithoutPackLooksUpTheWordOnlyAndPassesTheLanguage() = runBlocking {
        val s = Rec("S")
        DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "maisons", listOf("les", "maisons", "an"), LemmaPolicy.LEMMA_FIRST, languageInfo("fr"), "en", null)
        assertEquals(listOf("maisons" to LookupLang("fr", "en")), s.calls)
    }

    @Test fun separableVerbsAreSkippedForNonGermanEvenWithALemmatizer() = runBlocking {
        val s = Rec("S")
        // The same input yields "anlaufen" first for German (see separableCandidateComesFirst).
        DictionaryLookup({ mapOf("S" to s) }).lookupGroup(
            listOf("S"), "läuft", listOf("Er", "läuft", "an"), LemmaPolicy.LEMMA_FIRST,
            languageInfo("fr"), "en", lemmatizer("läuft\tlaufen"),
        )
        assertEquals(listOf("laufen", "läuft"), s.calls.map { it.first })
    }

    @Test fun translateToIsPassedThrough() = runBlocking {
        val s = Rec("S")
        DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "Haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY, languageInfo("de"), "pl", null)
        assertEquals(LookupLang("de", "pl"), s.calls.single().second)
    }


    @Test fun frenchElisionLooksUpTheWordAfterTheApostrophe() = runBlocking {
        val s = Finder("S", setOf("homme"))
        val r = DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "l'homme", emptyList(), LemmaPolicy.LEMMA_FIRST, languageInfo("fr"), "en", null).single()
        assertTrue(r is LookupResult.Found)
        assertEquals(listOf("homme"), s.terms)
    }

    @Test fun elisionRestGoesThroughTheLemmaPath() = runBlocking {
        val s = Finder("S", setOf("avoir"))
        DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "j'ai", emptyList(), LemmaPolicy.LEMMA_FIRST, languageInfo("fr"), "en", lemmatizer("ai\tavoir"))
        assertTrue("avoir" in s.terms)
    }

    @Test fun italianElision() = runBlocking {
        val s = Finder("S", setOf("anno"))
        val r = DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "dell'anno", emptyList(), LemmaPolicy.ORIGINAL_FIRST, languageInfo("it"), "en", null).single()
        assertTrue(r is LookupResult.Found)
    }

    @Test fun germanApostropheIsUntouched() = runBlocking {
        val s = Finder("S", setOf("geht's"))
        DictionaryLookup({ mapOf("S" to s) })
            .lookupGroup(listOf("S"), "l'homme", emptyList(), LemmaPolicy.LEMMA_FIRST, DE, "en", null)
        assertEquals(listOf("l'homme"), s.terms)
    }

    private class Finder(override val name: String, val finds: Set<String>) : DictionarySource {
        val terms = mutableListOf<String>()
        override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
            terms += term
            return if (term in finds) LookupResult.Found(name, listOf(Definition(term, term))) else LookupResult.NotFound(name)
        }
    }
}
