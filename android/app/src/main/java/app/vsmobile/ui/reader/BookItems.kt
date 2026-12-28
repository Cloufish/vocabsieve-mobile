package app.vsmobile.ui.reader

import app.vsmobile.epub.EpubDoc

/**
 * The reader's one scrolling list of the whole book: each chapter's paragraphs in turn, every chapter after the first
 * opening with a divider item, and "The end" last. Maps between list items and (chapter, paragraph).
 */
internal class BookItems(doc: EpubDoc) {
    private val sizes = IntArray(doc.chapters.size) { doc.chapters[it].paragraphs.size }

    /** The item each chapter starts at: its divider, or for the first chapter its first paragraph. */
    private val starts = IntArray(sizes.size)

    /** Each chapter's first paragraph, counted through the whole book. */
    private val bookStarts = IntArray(sizes.size)

    /** Items in the list, "The end" included. */
    val count: Int

    init {
        var item = 0
        var paragraph = 0
        for (c in sizes.indices) {
            starts[c] = item
            bookStarts[c] = paragraph
            item += sizes[c] + dividers(c)
            paragraph += sizes[c]
        }
        count = item + 1
    }

    /** The "The end" item. */
    val endItem: Int get() = count - 1

    /** The book's last paragraph. */
    val lastParagraphItem: Int get() = endItem - 1

    private fun dividers(chapter: Int) = if (chapter > 0) 1 else 0

    /** The chapter [index] lies in. */
    fun chapterAt(index: Int): Int {
        val r = starts.binarySearch(index.coerceIn(0, lastParagraphItem))
        return if (r >= 0) r else -r - 2
    }

    /** The (chapter, paragraph) at [index]: a divider counts as its chapter's first paragraph, the end as the book's last. */
    fun positionAt(index: Int): Pair<Int, Int> {
        val c = chapterAt(index)
        if (index >= endItem) return c to sizes[c] - 1
        return c to (index - starts[c] - dividers(c)).coerceAtLeast(0)
    }

    /** The item to scroll to for [paragraph] of [chapter]: for a chapter's first paragraph, its divider above it. */
    fun indexOf(chapter: Int, paragraph: Int): Int = if (paragraph == 0) starts[chapter] else paragraphItem(chapter, paragraph)

    fun paragraphItem(chapter: Int, paragraph: Int): Int = starts[chapter] + dividers(chapter) + paragraph

    /** [paragraph] of [chapter] counted through the whole book, so each paragraph has its own number. */
    fun bookParagraph(chapter: Int, paragraph: Int): Int = bookStarts[chapter] + paragraph
}
