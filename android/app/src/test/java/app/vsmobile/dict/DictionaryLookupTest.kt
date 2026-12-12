package app.vsmobile.dict

import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.lang.Lemmatizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class DictionaryLookupTest {
    private class FakeSource(override val name: String, val finds: Set<String>) : DictionarySource {
        val terms = mutableListOf<String>()
        override suspend fun lookup(term: String): LookupResult {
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
        val r = DictionaryLookup({ mapOf(wik.name to wik) }, lemmatizer)
            .lookupGroup(listOf("duden", wik.name), "läuft", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST)
        assertEquals(LookupResult.NotInstalled("duden"), r[0])
        assertEquals(LookupResult.Found(wik.name, listOf(Definition("laufen", "laufen"))), r[1])
        assertEquals(1, firstFoundIndex(r))
    }

    @Test fun lemmaFirstStopsAtFirstHit() = runBlocking {
        val s = FakeSource("S", setOf("laufen"))
        DictionaryLookup({ mapOf("S" to s) }, lemmatizer)
            .lookupGroup(listOf("S"), "läuft", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST)
        assertEquals(listOf("laufen"), s.terms)
    }

    @Test fun useLemmaFalseLooksUpOriginalOnly() = runBlocking {
        val s = FakeSource("S", emptySet())
        val r = DictionaryLookup({ mapOf("S" to s) }, lemmatizer)
            .lookupGroup(listOf("S"), "„läuft“,", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST, useLemma = false)
        assertEquals(listOf("läuft"), s.terms)
        assertEquals(LookupResult.NotFound("S"), r.single())
    }

    @Test fun separableCandidateComesFirst() = runBlocking {
        val s = FakeSource("S", setOf("anlaufen"))
        DictionaryLookup({ mapOf("S" to s) }, lemmatizer)
            .lookupGroup(listOf("S"), "läuft", listOf("Er", "läuft", "an"), LemmaPolicy.LEMMA_FIRST)
        assertEquals(listOf("anlaufen"), s.terms)
    }

    @Test fun unavailableIsKeptWhenNothingFound() = runBlocking {
        val bad = object : DictionarySource {
            override val name = "B"
            override suspend fun lookup(term: String): LookupResult = LookupResult.Unavailable("B", "down")
        }
        val r = DictionaryLookup({ mapOf("B" to bad) }, lemmatizer)
            .lookupGroup(listOf("B"), "läuft", listOf("läuft"), LemmaPolicy.LEMMA_FIRST)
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
            override suspend fun lookup(term: String): LookupResult {
                terms += term
                return LookupResult.NotFound("T")
            }
        }
        DictionaryLookup({ mapOf("T" to tr) }, lemmatizer)
            .lookupGroup(listOf("T"), "läuft", listOf("Er", "läuft", "an"), LemmaPolicy.LEMMA_FIRST)
        assertEquals(listOf("laufen", "läuft"), tr.terms)
    }

    @Test fun networkFailureStopsFurtherTerms() = runBlocking {
        var calls = 0
        val down = object : DictionarySource {
            override val name = "D"
            override suspend fun lookup(term: String): LookupResult {
                calls++
                return LookupResult.Unavailable("D", "timeout", network = true)
            }
        }
        DictionaryLookup({ mapOf("D" to down) }, lemmatizer)
            .lookupGroup(listOf("D"), "läuft", listOf("Er", "läuft"), LemmaPolicy.LEMMA_FIRST)
        assertEquals(1, calls)
    }
}

class DictionaryLookupDynamicSourcesTest {
    private val lemmatizer = Lemmatizer { ByteArrayInputStream(ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write("a\tb\n".toByteArray()) } }.toByteArray()) }

    @Test fun sourcesAreResolvedOnEveryLookup() = runBlocking {
        var current = emptyMap<String, DictionarySource>()
        val lookup = DictionaryLookup({ current }, lemmatizer)
        assertEquals(LookupResult.NotInstalled("D"), lookup.lookupGroup(listOf("D"), "haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY).single())
        current = mapOf("D" to object : DictionarySource {
            override val name = "D"
            override suspend fun lookup(term: String): LookupResult = LookupResult.Found("D", listOf(Definition(term, term)))
        })
        assertTrue(lookup.lookupGroup(listOf("D"), "haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY).single() is LookupResult.Found)
        current = emptyMap()
        assertEquals(LookupResult.NotInstalled("D"), lookup.lookupGroup(listOf("D"), "haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY).single())
    }
}
