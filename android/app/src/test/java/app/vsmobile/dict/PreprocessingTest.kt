package app.vsmobile.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreprocessingTest {
    @Test fun appliesRulesInOrder() {
        assertEquals("Häuser", applyPreprocessing("Häuser!", listOf(PreprocessRule("[!?.]$", ""))))
        assertEquals("c", applyPreprocessing("a", listOf(PreprocessRule("a", "b"), PreprocessRule("b", "c"))))
    }

    @Test fun invalidRuleIsSkipped() {
        assertEquals("x", applyPreprocessing("x", listOf(PreprocessRule("(", ""))))
        assertEquals("x", applyPreprocessing("x", listOf(PreprocessRule("x", "$9"))))
    }

    @Test fun blankResultIsSkipped() {
        assertEquals("abc", applyPreprocessing("abc", listOf(PreprocessRule(".*", ""))))
        assertEquals("ab", applyPreprocessing("abc", listOf(PreprocessRule(".*", ""), PreprocessRule("c", ""))))
    }

    @Test fun catastrophicBacktrackingRuleIsSkippedQuickly() {
        val word = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaab"
        val t = System.nanoTime()
        assertEquals(word, applyPreprocessing(word, listOf(PreprocessRule("(a+)+$", ""))))
        assertTrue((System.nanoTime() - t) / 1_000_000 < 1500)
    }

    @Test fun ruleErrorReportsInvalidOnly() {
        assertNull(ruleError(PreprocessRule("[!?.]$", "")))
        assertNotNull(ruleError(PreprocessRule("(", "")))
        assertNotNull(ruleError(PreprocessRule("", "x")))
    }
}
