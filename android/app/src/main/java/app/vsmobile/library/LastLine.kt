package app.vsmobile.library

import app.vsmobile.data.BookState
import app.vsmobile.epub.EpubDoc
import app.vsmobile.playback.restoreTarget
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.Transcript
import app.vsmobile.transcript.shiftCues

/** The sentence a listener stopped at, or the paragraph a reader did: the library shows it with the book to go on with. */
class LastLine(
    /** The transcript at a URI; null when it can't be read. */
    private val cues: suspend (uri: String) -> List<Cue>?,
    /** The book's transcript timing correction. */
    private val offsetMs: suspend (bookId: String) -> Long,
    /** The e-book at a URI; null when it can't be read. */
    private val doc: suspend (uri: String) -> EpubDoc?,
) {
    private data class Place(val bookId: String, val chapter: String, val index: Int, val position: Long, val offset: Long)

    /** The place looked up last: the library comes back to it far more often than the book moves on. */
    @Volatile private var last: Pair<Place, String?>? = null

    /** Null when the book has no transcript there, or it can't be read. */
    suspend fun of(book: Book, state: BookState): String? {
        val place = Place(book.id, state.chapterName, state.chapterIndex, state.positionMs, if (book.isEbook) 0L else offsetMs(book.id))
        last?.let { (p, line) -> if (p == place) return line }
        val text = if (book.epubUri != null) paragraph(book.epubUri, state) else cue(book, state, place.offset)
        return text?.trim()?.takeIf { it.isNotEmpty() }.also { last = place to it }
    }

    private suspend fun cue(book: Book, state: BookState, offset: Long): String? {
        val target = restoreTarget(state, book.chapters.map { it.name }, 1f)
        val lines = shiftCues(cues(book.chapters.getOrNull(target.chapterIndex)?.srtUri ?: return null) ?: return null, offset)
        return lines.getOrNull(Transcript(lines).indexAt(target.positionMs).coerceAtLeast(0))?.text
    }

    private suspend fun paragraph(uri: String, state: BookState): String? {
        val book = doc(uri) ?: return null
        val (chapter, paragraph) = readerPlace(book, state)
        return book.chapters.getOrNull(chapter)?.paragraphs?.getOrNull(paragraph)
    }
}

/** Where a reader left [doc]: chapter and paragraph. The chapter is found by its title first, then by its number. */
fun readerPlace(doc: EpubDoc, state: BookState?): Pair<Int, Int> {
    if (state == null || doc.chapters.isEmpty()) return 0 to 0
    val chapter = doc.chapters.indexOfFirst { it.title == state.chapterName }.takeIf { it >= 0 && state.chapterName.isNotEmpty() }
        ?: state.chapterIndex.coerceIn(0, doc.chapters.lastIndex)
    return chapter to state.positionMs.toInt().coerceIn(0, doc.chapters[chapter].paragraphs.lastIndex.coerceAtLeast(0))
}
