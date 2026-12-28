package app.vsmobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class WordFlowTest {
    /** Lines as "index@x" lists; [s] marks the spaces. */
    private fun lines(maxWidth: Int, vararg items: Pair<Int, Boolean>): List<List<String>> =
        flowLines(items.map { it.first }, items.map { it.second }, maxWidth).map { line -> line.map { "${it.index}@${it.x}" } }

    private fun w(width: Int) = width to false
    private fun s(width: Int) = width to true

    @Test fun aSpaceThatWouldStartALineIsLeftOut() {
        // "aaaaa bbbb ccc": the space after "bbbb" doesn't fit, but "ccc" must start its line at the edge, not after it.
        assertEquals(listOf(listOf("0@0", "1@50", "2@60"), listOf("4@0")), lines(100, w(50), s(10), w(40), s(10), w(30)))
    }

    @Test fun aWordThatFitsOnlyWithoutTheSpaceBeforeItMovesDown() {
        assertEquals(listOf(listOf("0@0"), listOf("2@0")), lines(100, w(50), s(10), w(45)))
    }

    @Test fun spacesAtTheVeryStartAndEndTakeNoRoom() {
        assertEquals(listOf(listOf("1@0")), lines(100, s(10), w(20), s(10)))
    }

    @Test fun aWordWiderThanTheLineGetsALineOfItsOwn() {
        assertEquals(listOf(listOf("0@0"), listOf("2@0"), listOf("4@0")), lines(100, w(20), s(10), w(150), s(10), w(20)))
    }

    @Test fun withoutSpacesALineBreaksBetweenAnyTwoItems() {
        // CJK text has no spaces: each character may end a line.
        assertEquals(listOf(listOf("0@0", "1@40"), listOf("2@0")), lines(100, w(40), w(40), w(40)))
    }

    @Test fun spacesInsideALineAreKept() {
        assertEquals(listOf(listOf("0@0", "1@20", "2@25", "3@30")), lines(100, w(20), s(5), s(5), w(20)))
    }

    @Test fun nothingGivesNoLines() {
        assertEquals(emptyList<List<String>>(), lines(100))
    }
}
