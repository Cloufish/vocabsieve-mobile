package app.vsmobile.status

import app.vsmobile.library.Book
import app.vsmobile.library.TranscriptStatus

data class TranscriptCounts(val ready: Int, val missing: Int, val stale: Int)

fun transcriptCounts(books: List<Book>): TranscriptCounts {
    val statuses = books.flatMap { it.chapters }.map { it.status }
    return TranscriptCounts(
        ready = statuses.count { it == TranscriptStatus.READY },
        missing = statuses.count { it == TranscriptStatus.MISSING },
        stale = statuses.count { it == TranscriptStatus.STALE },
    )
}
