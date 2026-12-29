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

/** A started book untouched this long goes on Hardcover's Paused shelf. */
const val PAUSE_AFTER_MS = 30L * 24 * 3600 * 1000

/**
 * The Hardcover shelf (status and day) each library book belongs on, from its saved [states]: Read on the day it was
 * finished, Currently Reading from the day it was first seen started ([startedOn], epoch days), Paused when untouched for
 * 30 days and [pause] is on, Want to Read when not started and [wantToRead] is on.
 */
fun shelvesFor(
    books: List<Book>,
    states: Map<String, app.vsmobile.data.BookState>,
    wantToRead: Boolean,
    pause: Boolean,
    startedOn: Map<String, Long?>,
    now: Long = System.currentTimeMillis(),
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): List<Pair<Book, Pair<Int, java.time.LocalDate?>>> = books.mapNotNull { b ->
    val s = states[b.id]
    val shelf = when {
        s == null -> if (wantToRead) STATUS_WANT_TO_READ to null else null
        s.finished -> STATUS_READ to java.time.Instant.ofEpochMilli(s.updatedAt).atZone(zone).toLocalDate()
        pause && now - s.updatedAt > PAUSE_AFTER_MS -> STATUS_PAUSED to null
        else -> STATUS_READING to startedOn[b.id]?.let(java.time.LocalDate::ofEpochDay)
    }
    shelf?.let { b to it }
}
