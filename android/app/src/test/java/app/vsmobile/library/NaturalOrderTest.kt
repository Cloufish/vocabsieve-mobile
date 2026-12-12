package app.vsmobile.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {
    @Test fun naturalOrderSortsNumbersNumerically() {
        assertEquals(
            listOf("01 - Intro", "02 - Start", "Kapitel 2", "Kapitel 10", "kapitel 11"),
            listOf("Kapitel 10", "kapitel 11", "02 - Start", "Kapitel 2", "01 - Intro").sortedWith(naturalOrder),
        )
    }

    @Test fun leadingZerosIgnoredAndTiesFallBackToRawString() {
        assertTrue(naturalOrder.compare("a2", "a010") < 0)
        // numerically equal, so the raw string decides
        assertEquals(listOf("a01", "a1"), listOf("a1", "a01").sortedWith(naturalOrder))
        assertEquals(0, naturalOrder.compare("a1", "a1"))
    }

    @Test fun hugeNumbersDoNotOverflow() {
        val big = "x" + "9".repeat(40)
        assertTrue(naturalOrder.compare("x1", big) < 0)
    }
}
