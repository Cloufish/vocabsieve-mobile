package app.vsmobile.ui.reader

import app.vsmobile.epub.EpubChapter
import app.vsmobile.epub.EpubDoc
import org.junit.Assert.assertEquals
import org.junit.Test

class BookItemsTest {
    // Items: 0-2 chapter 1, 3 divider, 4 chapter 2, 5 divider, 6-7 chapter 3, 8 the end.
    private val items = BookItems(
        EpubDoc(
            "B", null,
            listOf(
                EpubChapter("Eins", listOf("a", "b", "c")),
                EpubChapter("Zwei", listOf("d")),
                EpubChapter("Drei", listOf("e", "f")),
            ),
            null,
        ),
    )

    @Test fun countsEveryParagraphADividerPerLaterChapterAndTheEnd() {
        assertEquals(9, items.count)
        assertEquals(8, items.endItem)
        assertEquals(7, items.lastParagraphItem)
    }

    @Test fun eachItemKnowsItsChapterAndParagraph() {
        val all = (0 until items.count).map { items.positionAt(it) }
        assertEquals(
            listOf(0 to 0, 0 to 1, 0 to 2, 1 to 0, 1 to 0, 2 to 0, 2 to 0, 2 to 1, 2 to 1),
            all,
        )
    }

    @Test fun aChapterOpensAtItsDividerAndALaterParagraphAtItself() {
        assertEquals(0, items.indexOf(0, 0))
        assertEquals(2, items.indexOf(0, 2))
        assertEquals(3, items.indexOf(1, 0))
        assertEquals(5, items.indexOf(2, 0))
        assertEquals(7, items.indexOf(2, 1))
        assertEquals(4, items.paragraphItem(1, 0))
    }

    @Test fun paragraphsAreNumberedThroughTheBook() {
        assertEquals(0, items.bookParagraph(0, 0))
        assertEquals(3, items.bookParagraph(1, 0))
        assertEquals(5, items.bookParagraph(2, 1))
    }
}
