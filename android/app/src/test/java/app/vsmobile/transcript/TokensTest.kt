package app.vsmobile.transcript

import org.junit.Assert.assertEquals
import org.junit.Test

class TokensTest {
    @Test fun tokenizeGermanSentence() {
        val s = "»Er fängt's an, z.B. 3-mal…«"
        val toks = tokenize(s)
        assertEquals(listOf("Er", "fängt's", "an", "z", "B", "3-mal"), toks.filter { it.isWord }.map { it.text })
        assertEquals(s, toks.joinToString("") { it.text })
    }

    @Test fun typographicApostropheAndUmlauts() {
        val toks = tokenize("Wie geht’s, Größe?")
        assertEquals(listOf("Wie", "geht’s", "Größe"), toks.filter { it.isWord }.map { it.text })
    }

    @Test fun offsetsAreContiguousAndPunctuationOnlyRunsAreNotWords() {
        val s = "a -- 'b' - "
        val toks = tokenize(s)
        assertEquals(listOf("a", "'b'"), toks.filter { it.isWord }.map { it.text })
        var pos = 0
        for (k in toks) { assertEquals(pos, k.start); assertEquals(k.text, s.substring(k.start, k.end)); pos = k.end }
        assertEquals(s.length, pos)
    }

    @Test fun marksAboveAndBelowALetterStayInTheWord() {
        assertEquals(listOf("كِتَابٌ", "جَدِيدٌ"), tokenize("كِتَابٌ جَدِيدٌ.").filter { it.isWord }.map { it.text })
    }

    @Test fun emptyString() = assertEquals(emptyList<Token>(), tokenize(""))
}
