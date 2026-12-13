package app.vsmobile.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordNormalizeTest {
    @Test fun normalize() {
        assertEquals("Haus", normalizeWord("„Haus“,"))
        assertEquals("z.B", normalizeWord("z.B."))
        assertEquals("E-Mail", normalizeWord("E-Mail"))
        assertEquals("Haus", normalizeWord("—«Haus»…"))
        assertEquals("", normalizeWord("...") )
    }

    @Test fun lookupForms() {
        assertEquals(listOf("Haus", "Häuser", "häuser"), lookupForms("Häuser", listOf("Haus"), LemmaPolicy.LEMMA_FIRST))
        assertEquals(listOf("Häuser", "häuser", "Haus"), lookupForms("Häuser", listOf("Haus"), LemmaPolicy.ORIGINAL_FIRST))
        assertEquals(listOf("Haus"), lookupForms("Häuser", listOf("Haus"), LemmaPolicy.LEMMA_ONLY))
        assertEquals(listOf("Haus"), lookupForms("Haus", emptyList(), LemmaPolicy.ORIGINAL_ONLY).take(1))
        assertEquals(listOf("häuser"), lookupForms("häuser", emptyList(), LemmaPolicy.LEMMA_FIRST))
    }

    @Test fun elisionPrefixesPerLanguage() {
        assertTrue("l" in languageInfo("fr").elisionPrefixes)
        assertTrue("dell" in languageInfo("it").elisionPrefixes)
        assertTrue(languageInfo("de").elisionPrefixes.isEmpty())
    }

    @Test fun elisionSplitsOnlyOnKnownPrefixes() {
        val fr = languageInfo("fr")
        assertEquals("homme", elisionRest("l'homme", fr))
        assertEquals("accord", elisionRest("D’accord", fr))
        assertEquals(null, elisionRest("aujourd'hui", fr))
        assertEquals(null, elisionRest("l'", fr))
        assertEquals(null, elisionRest("l'homme", languageInfo("de")))
    }
}
