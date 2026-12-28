package app.vsmobile.hardcover

import android.content.Context
import android.net.Uri
import app.vsmobile.library.Book
import app.vsmobile.library.epubInfo

/** How Hardcover is searched for [book]: its title and series, and for an e-book its own title, author and ISBNs. */
fun hardcoverRef(context: Context, book: Book): BookRef =
    BookRef(book.title, book.collection?.name, book.epubUri?.let { epub -> { epubInfo(context.applicationContext, Uri.parse(epub)) } })

/**
 * How far into started [book] its [state] is, in whole percent, at most 99 (reaching the end on Hardcover finishes the
 * read). An audiobook counts the time listened when its chapter lengths ([durations]) are known; null when it has none.
 */
fun progressPercent(book: Book, state: app.vsmobile.data.BookState, durations: List<Long>?): Int? {
    val p = if (book.isEbook) app.vsmobile.library.ebookProgress(state)
    else app.vsmobile.library.bookProgress(state.chapterIndex, state.chapterName, state.positionMs, state.finished, book.chapters, durations) ?: return null
    return (p.fraction * 100).toInt().coerceIn(0, 99)
}
