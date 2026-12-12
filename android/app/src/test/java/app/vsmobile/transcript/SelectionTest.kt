package app.vsmobile.transcript

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionTest {
    private val text = "Er fängt, so scheint's, morgen an."
    private val words = tokenize(text).filter { it.isWord }

    @Test fun multiWordSelectionKeepsInnerPunctuationAndSpaces() {
        assertEquals("fängt, so scheint's, morgen", selectionText(words, text, WordSpan(0, 1, 4)))
    }

    @Test fun singleWordIsJustTheWord() {
        assertEquals("fängt", selectionText(words, text, WordSpan(0, 1, 1)))
    }

    @Test fun reversedAndOutOfRangeSpansClampToTheCue() {
        assertEquals("morgen an", selectionText(words, text, WordSpan(0, 99, 4)))
        assertEquals("Er fängt", selectionText(words, text, WordSpan(0, 1, -5)))
    }

    @Test fun fullTokenListGivesTheSameResultAsWordsOnly() {
        assertEquals("fängt, so", selectionText(tokenize(text), text, WordSpan(0, 1, 2)))
    }

    @Test fun cueWithoutWordsGivesEmptyText() {
        assertEquals("", selectionText(tokenize("...").filter { it.isWord }, "...", WordSpan(0, 0, 0)))
    }
}
