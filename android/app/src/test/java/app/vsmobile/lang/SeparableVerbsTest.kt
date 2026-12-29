package app.vsmobile.lang

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SeparableVerbsTest {
    private val lemmasOf: suspend (String) -> List<String> =
        { mapOf("fängt" to listOf("fangen")).getOrDefault(it, emptyList()) }
    private val sentence = listOf("Er", "fängt", "morgen", "an")

    @Test fun tappedVerbGetsPrefixedFirst() = runBlocking {
        assertEquals(listOf("anfangen", "fangen"), SeparableVerbs.GERMAN.candidates("fängt", sentence, lemmasOf))
    }

    @Test fun tappedParticle() = runBlocking {
        assertEquals(listOf("anfangen"), SeparableVerbs.GERMAN.candidates("an", sentence, lemmasOf))
    }

    @Test fun particleAtEnd() = runBlocking {
        assertEquals("anfangen", SeparableVerbs.GERMAN.candidates("fängt", listOf("Er", "fängt", "an"), lemmasOf).first())
    }

    @Test fun noParticle() = runBlocking {
        assertEquals(listOf("gehen"), SeparableVerbs.GERMAN.candidates("geht", listOf("Er", "geht"), { listOf("gehen") }))
    }

    @Test fun particleBeforeVerbIsIgnoredAndPunctuationTolerated() = runBlocking {
        assertEquals(listOf("fangen"), SeparableVerbs.GERMAN.candidates("fängt", listOf("An", "fängt,"), lemmasOf))
        assertEquals(listOf("anfangen", "fangen"), SeparableVerbs.GERMAN.candidates("fängt", listOf("Er", "„fängt“", "an."), lemmasOf))
    }

    @Test fun dutchVerbsComeApartToo() = runBlocking {
        val lemmas: suspend (String) -> List<String> = { mapOf("belt" to listOf("bellen"), "gaat" to listOf("gaan")).getOrDefault(it, emptyList()) }
        assertEquals(listOf("opbellen", "bellen"), SeparableVerbs.DUTCH.candidates("belt", listOf("Hij", "belt", "morgen", "op."), lemmas))
        assertEquals(listOf("uitgaan", "gaan"), SeparableVerbs.DUTCH.candidates("gaat", listOf("Zij", "gaat", "uit"), lemmas))
        assertEquals(listOf("opbellen"), SeparableVerbs.DUTCH.candidates("op", listOf("Hij", "belt", "op"), lemmas))
        val s = "Hij belt morgen op."
        assertEquals(16..17, SeparableVerbs.DUTCH.separatedParticle("opbellen", "belt", s, 8))
        assertEquals(SeparableVerbs.DUTCH, SeparableVerbs.of("nl"))
        assertNull(SeparableVerbs.of("fr"))
    }

    @Test fun nounLemmaIsNotVerbLike() = runBlocking {
        assertEquals(emptyList<String>(), SeparableVerbs.GERMAN.candidates("Häuser", listOf("Häuser", "an"), { listOf("Haus") }))
    }
}

class SeparableVerbsInfinitiveFormTest {
    private val none: suspend (String) -> List<String> = { emptyList() }

    @Test fun formEqualToInfinitiveIsItsOwnLemma() = runBlocking {
        assertEquals(listOf("anfangen", "fangen"),
            SeparableVerbs.GERMAN.candidates("fangen", listOf("Sie", "fangen", "morgen", "an"), none))
    }

    @Test fun particleFindsFormEqualToInfinitive() = runBlocking {
        assertEquals(listOf("anfangen"), SeparableVerbs.GERMAN.candidates("an", listOf("Sie", "fangen", "morgen", "an"), none))
    }

    @Test fun capitalisedSentenceInitialVerb() = runBlocking {
        assertEquals(listOf("anfangen"), SeparableVerbs.GERMAN.candidates("an", listOf("Fangen", "wir", "morgen", "an"), none))
        assertEquals(listOf("mitgehen"), SeparableVerbs.GERMAN.candidates("mit", listOf("Gehen", "wir", "mit?"), none))
    }

    @Test fun nonVerbBetweenIsNotUsed() = runBlocking {
        val r = SeparableVerbs.GERMAN.candidates("an", listOf("Sie", "fangen", "gegen", "Abend", "an"), none)
        assertEquals(listOf("anfangen"), r)
    }
}

class SeparableVerbsClauseTest {
    private val table = mapOf(
        "warte" to listOf("warten"), "fängt" to listOf("fangen"), "kommt" to listOf("kommen"), "läuft" to listOf("laufen"),
    )
    private val lemmasOf: suspend (String) -> List<String> = { table.getOrDefault(it, emptyList()) }
    private fun tokens(text: String) = app.vsmobile.transcript.tokenize(text).map { it.text }
    private fun cands(tapped: String, text: String) = runBlocking { SeparableVerbs.GERMAN.candidates(tapped, tokens(text), lemmasOf) }

    @Test fun prepositionIsNotAParticle() {
        assertEquals(listOf("warten"), cands("warte", "Ich warte auf den Bus."))
    }

    @Test fun clauseFinalParticleStillCounts() {
        assertEquals(listOf("anfangen", "fangen"), cands("fängt", "Er fängt morgen an."))
    }

    @Test fun onlyTheClauseFinalParticleCounts() {
        val r = cands("kommt", "Er kommt heute Abend nach Hause zurück.")
        assertEquals("zurückkommen", r.first())
        assertFalse("nachkommen" in r)
    }

    @Test fun tappedPrepositionGivesNoParticleVerb() {
        assertEquals(emptyList<String>(), cands("über", "Der Hund läuft schnell über die Straße."))
    }

    @Test fun tappedClauseFinalParticle() {
        assertEquals(listOf("zurückkommen"), cands("zurück", "Er kommt heute Abend nach Hause zurück."))
    }

    @Test fun clauseBoundaryStopsTheSearch() {
        assertFalse("anwarten" in cands("warte", "Ich warte. Er kommt an."))
        assertEquals(listOf("ankommen"), cands("an", "Ich warte. Er kommt an."))
    }

    @Test fun commaEndsAClauseToo() {
        assertEquals(listOf("anfangen", "fangen"), cands("fängt", "Er fängt an, und wir warten."))
    }

    @Test fun theSeparatedParticleIsFoundAtTheClauseEnd() {
        val s = "Er fängt morgen an, wenn sie kommt."
        val r = SeparableVerbs.GERMAN.separatedParticle("anfangen", "fängt", s, 8)
        assertEquals("an", s.substring(r!!.first, r.last + 1))
        assertEquals(16, r.first)
        // Not for a plain verb, a word that already has it, or a particle that isn't clause-final.
        assertNull(SeparableVerbs.GERMAN.separatedParticle("fangen", "fängt", s, 8))
        assertNull(SeparableVerbs.GERMAN.separatedParticle("anfangen", "anfangen", "Er will anfangen.", 16))
        assertNull(SeparableVerbs.GERMAN.separatedParticle("ankommen", "kommt", "Sie kommt an der Tür.", 9))
    }
}
