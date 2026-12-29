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

    @Test fun inATextFromRightToLeftLatinWordsKeepTheirOwnOrder() {
        // Placed from the right: ar(0) space(1) "iPhone"(2) space(3) "Pro"(4) space(5) ar(6). "iPhone" must end up left of "Pro".
        val widths = listOf(20, 5, 40, 5, 30, 5, 20)
        val space = listOf(false, true, false, true, false, true, false)
        val latin = listOf(false, false, true, false, true, false, false)
        val line = flowLines(widths, space, 1000).single()
        assertEquals(listOf(0, 20, 25, 65, 70, 100, 105), line.map { it.x })
        val turned = turnLeftToRight(line, widths, space, latin).associate { it.index to it.x }
        assertEquals(mapOf(0 to 0, 1 to 20, 4 to 25, 3 to 55, 2 to 60, 5 to 100, 6 to 105), turned)
        assertEquals(line, turnLeftToRight(line, widths, space, List(7) { it == 2 }))
    }

    @Test fun nothingGivesNoLines() {
        assertEquals(emptyList<List<String>>(), lines(100))
    }
}
