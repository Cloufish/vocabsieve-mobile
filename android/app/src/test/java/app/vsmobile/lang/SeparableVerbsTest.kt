package app.vsmobile.lang

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SeparableVerbsTest {
    private val lemmasOf: suspend (String) -> List<String> =
        { mapOf("fängt" to listOf("fangen")).getOrDefault(it, emptyList()) }
    private val sentence = listOf("Er", "fängt", "morgen", "an")

    @Test fun tappedVerbGetsPrefixedFirst() = runBlocking {
        assertEquals(listOf("anfangen", "fangen"), SeparableVerbs.candidates("fängt", sentence, lemmasOf))
    }

    @Test fun tappedParticle() = runBlocking {
        assertEquals(listOf("anfangen"), SeparableVerbs.candidates("an", sentence, lemmasOf))
    }

    @Test fun particleAtEnd() = runBlocking {
        assertEquals("anfangen", SeparableVerbs.candidates("fängt", listOf("Er", "fängt", "an"), lemmasOf).first())
    }

    @Test fun noParticle() = runBlocking {
        assertEquals(listOf("gehen"), SeparableVerbs.candidates("geht", listOf("Er", "geht"), { listOf("gehen") }))
    }

    @Test fun particleBeforeVerbIsIgnoredAndPunctuationTolerated() = runBlocking {
        assertEquals(listOf("fangen"), SeparableVerbs.candidates("fängt", listOf("An", "fängt,"), lemmasOf))
        assertEquals(listOf("anfangen", "fangen"), SeparableVerbs.candidates("fängt", listOf("Er", "„fängt“", "an."), lemmasOf))
    }

    @Test fun nounLemmaIsNotVerbLike() = runBlocking {
        assertEquals(emptyList<String>(), SeparableVerbs.candidates("Häuser", listOf("Häuser", "an"), { listOf("Haus") }))
    }
}

class SeparableVerbsInfinitiveFormTest {
    private val none: suspend (String) -> List<String> = { emptyList() }

    @Test fun formEqualToInfinitiveIsItsOwnLemma() = runBlocking {
        assertEquals(listOf("anfangen", "fangen"),
            SeparableVerbs.candidates("fangen", listOf("Sie", "fangen", "morgen", "an"), none))
    }

    @Test fun particleFindsFormEqualToInfinitive() = runBlocking {
        assertEquals(listOf("anfangen"), SeparableVerbs.candidates("an", listOf("Sie", "fangen", "morgen", "an"), none))
    }

    @Test fun capitalisedSentenceInitialVerb() = runBlocking {
        assertEquals(listOf("anfangen"), SeparableVerbs.candidates("an", listOf("Fangen", "wir", "morgen", "an"), none))
        assertEquals(listOf("mitgehen"), SeparableVerbs.candidates("mit", listOf("Gehen", "wir", "mit?"), none))
    }

    @Test fun nonVerbBetweenIsNotUsed() = runBlocking {
        val r = SeparableVerbs.candidates("an", listOf("Sie", "fangen", "gegen", "Abend", "an"), none)
        assertEquals(listOf("anfangen"), r)
    }
}
