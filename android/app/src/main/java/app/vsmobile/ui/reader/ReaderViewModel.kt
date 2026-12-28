package app.vsmobile.ui.reader

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.BookStateRepository
import app.vsmobile.data.Bookmark
import app.vsmobile.epub.EpubDoc
import app.vsmobile.epub.EpubException
import app.vsmobile.epub.parseEpub
import java.util.concurrent.atomic.AtomicReference
import app.vsmobile.epub.readerRequest
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.library.Book
import app.vsmobile.tracking.WordColours
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.WordSpan
import app.vsmobile.transcript.tokenize
import app.vsmobile.ui.mining.MiningRequest
import app.vsmobile.ui.player.MiningSession
import app.vsmobile.ui.player.TapDictionary
import app.vsmobile.ui.player.resolveTap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

sealed interface ReaderUi {
    data object Loading : ReaderUi
    /** The book can't be shown; [message] says why (DRM, a damaged file, a missing file). */
    data class Failed(val message: String) : ReaderUi
    data class Ready(val doc: EpubDoc) : ReaderUi
}

/**
 * Where the reader is: the chapter and the first paragraph on screen. [jump] changes when the list must scroll there
 * (opening the book, a chapter, a bookmark, a Find result), not when the reader scrolls by hand.
 */
data class ReaderPosition(val chapter: Int, val paragraph: Int, val jump: Int)

/** What the reader needs from the app; functions, so tests can stand in for the library and the file. */
class ReaderDeps(
    val books: StateFlow<List<Book>>,
    val loaded: StateFlow<Boolean>,
    val ensureLoaded: suspend () -> Unit,
    /** A fresh stream of the .epub file. */
    val open: (epubUri: String) -> InputStream,
    /** The book with its cover filled in, for the card. */
    val withCover: suspend (Book) -> Book,
    val bookStates: BookStateRepository,
    /** The Forvo API key; blank when none is set. */
    val forvoKey: Flow<String>,
    val wordColours: (List<Cue>) -> Flow<WordColours?>,
    val tapDictionary: suspend () -> TapDictionary,
    val io: CoroutineDispatcher = Dispatchers.IO,
)

class ReaderViewModel(private val bookId: String, private val deps: ReaderDeps) : ViewModel() {
    val book: StateFlow<Book?> = deps.books
        .map { books -> books.firstOrNull { it.id == bookId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, deps.books.value.firstOrNull { it.id == bookId })

    val loaded: StateFlow<Boolean> = deps.loaded

    private val _doc = MutableStateFlow<ReaderUi>(ReaderUi.Loading)
    val doc: StateFlow<ReaderUi> = _doc

    private val _position = MutableStateFlow(ReaderPosition(0, 0, 0))
    val position: StateFlow<ReaderPosition> = _position

    private val _mining = MutableStateFlow<MiningSession?>(null)
    val mining: StateFlow<MiningSession?> = _mining
    private var miningSerial = 0

    /** Shown while no Forvo key is set, until dismissed (for as long as the app runs). */
    val forvoBanner: StateFlow<Boolean> = combine(deps.forvoKey, bannerDismissed) { key, dismissed -> key.isBlank() && !dismissed }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Colours for the open chapter's words. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val wordColours: StateFlow<WordColours?> = combine(_doc, _position.map { it.chapter }.distinctUntilChanged()) { d, ch ->
        (d as? ReaderUi.Ready)?.doc?.chapters?.getOrNull(ch)?.paragraphs
    }
        .distinctUntilChanged()
        .flatMapLatest { ps -> if (ps == null) flowOf(null) else deps.wordColours(ps.map { Cue(0, 0, it, false) }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val bookmarks: Flow<List<Bookmark>> = deps.bookStates.bookmarks(bookId)

    /** The position as last saved, so scrolling back and forth over the same paragraph writes nothing. */
    private var saved: Pair<Int, Int>? = null

    init {
        viewModelScope.launch {
            // After process death the back stack restores straight to the reader, so the library must load here too.
            deps.ensureLoaded()
            val b = book.filterNotNull().first()
            val uri = b.epubUri
            if (uri == null) { _doc.value = ReaderUi.Failed("This book has no EPUB file"); return@launch }
            val cached = lastDoc.get()?.takeIf { it.first == uri }?.second
            val doc = cached ?: try {
                withContext(deps.io) { parseEpub { deps.open(uri) } }.also { lastDoc.set(uri to it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: EpubException) {
                _doc.value = ReaderUi.Failed(e.message ?: "This book can't be opened"); return@launch
            } catch (e: Exception) {
                Log.w("ReaderViewModel", "Couldn't open $uri", e)
                _doc.value = ReaderUi.Failed("Couldn't open the book: ${e.message ?: e.javaClass.simpleName}"); return@launch
            }
            val state = deps.bookStates.load(bookId)
            val chapter = state?.let { s ->
                doc.chapters.indexOfFirst { it.title == s.chapterName }.takeIf { it >= 0 && s.chapterName.isNotEmpty() }
                    ?: s.chapterIndex.coerceIn(0, doc.chapters.lastIndex)
            } ?: 0
            val paragraph = (state?.positionMs ?: 0L).toInt().coerceIn(0, doc.chapters[chapter].paragraphs.lastIndex)
            saved = state?.let { chapter to paragraph }
            _position.value = ReaderPosition(chapter, paragraph, 1)
            _doc.value = ReaderUi.Ready(doc)
            _position.collect { p -> save(doc, p.chapter, p.paragraph) }
        }
    }

    private val readyDoc: EpubDoc? get() = (_doc.value as? ReaderUi.Ready)?.doc

    private suspend fun save(doc: EpubDoc, chapter: Int, paragraph: Int) {
        if (saved == chapter to paragraph) return
        saved = chapter to paragraph
        deps.bookStates.savePosition(bookId, chapter, doc.chapters[chapter].title, paragraph.toLong(), readFraction(doc, chapter, paragraph))
    }

    /** The first paragraph on screen, as the reader scrolls. */
    fun onScrolled(paragraph: Int) {
        val p = _position.value
        if (p.paragraph != paragraph) _position.value = p.copy(paragraph = paragraph)
    }

    /** The last chapter's last paragraph came on screen: the book is finished. */
    fun onReachedEnd() {
        val doc = readyDoc ?: return
        if (_position.value.chapter != doc.chapters.lastIndex) return
        viewModelScope.launch {
            if (deps.bookStates.load(bookId)?.finished == true) return@launch
            deps.bookStates.markFinished(bookId, true, doc.chapters.first().title)
        }
    }

    /** Opens [chapter] at [paragraph], scrolling there. */
    fun goTo(chapter: Int, paragraph: Int = 0) {
        val doc = readyDoc ?: return
        val ch = chapter.coerceIn(0, doc.chapters.lastIndex)
        val par = paragraph.coerceIn(0, doc.chapters[ch].paragraphs.lastIndex)
        _position.value = ReaderPosition(ch, par, _position.value.jump + 1)
    }

    fun dismissForvoBanner() {
        bannerDismissed.value = true
    }

    /** Bookmarks the first paragraph on screen. */
    fun addBookmark() {
        val doc = readyDoc ?: return
        val p = _position.value
        val text = doc.chapters[p.chapter].paragraphs[p.paragraph]
        viewModelScope.launch {
            deps.bookStates.addBookmark(bookId, p.chapter, doc.chapters[p.chapter].title, p.paragraph.toLong(), text.take(BOOKMARK_TEXT_CHARS))
        }
    }

    /** Goes to a bookmark: its chapter by title first, since that survives a changed file. */
    fun openBookmark(bookmark: Bookmark) {
        val doc = readyDoc ?: return
        val ch = doc.chapters.indexOfFirst { it.title == bookmark.chapterName }.takeIf { it >= 0 } ?: bookmark.chapterIndex
        goTo(ch, bookmark.positionMs.toInt())
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { deps.bookStates.deleteBookmark(id) }
    }

    /**
     * A tap on a word of paragraph [paragraphIndex]; [tokenIndex] counts all its tokens as [tokenize] in [mode] gives
     * them. In CJK mode the longest dictionary match from the tapped character is selected, as in the player.
     */
    fun onWordTap(paragraphIndex: Int, tokenIndex: Int, word: String, mode: TokenizerMode = TokenizerMode.SPACED) {
        val para = paragraphText(paragraphIndex) ?: return
        val chapter = _position.value.chapter
        val tokens = tokenize(para, mode)
        val wordNo = tokens.take(tokenIndex).count { it.isWord }
        viewModelScope.launch {
            val (match, prefilled) = if (mode == TokenizerMode.CJK) cjkMatch(para, tokens, tokenIndex, word) else null to null
            open { b -> readerRequest(b, chapter, para, wordNo, wordNo, mode, match, prefilled) }
        }
    }

    /** A long-press selection of adjacent words; [WordSpan.cueIndex] is the paragraph. */
    fun onSelection(span: WordSpan, mode: TokenizerMode = TokenizerMode.SPACED) {
        val para = paragraphText(span.cueIndex) ?: return
        val chapter = _position.value.chapter
        viewModelScope.launch { open { b -> readerRequest(b, chapter, para, span.fromToken, span.toToken, mode) } }
    }

    private suspend fun cjkMatch(para: String, tokens: List<app.vsmobile.transcript.Token>, tokenIndex: Int, word: String): Pair<String?, String?> =
        try {
            resolveTap(para, tokens, tokenIndex, word, deps.tapDictionary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ReaderViewModel", "CJK dictionary match failed", e)
            null to null
        }

    private fun paragraphText(index: Int): String? =
        readyDoc?.chapters?.getOrNull(_position.value.chapter)?.paragraphs?.getOrNull(index)

    private suspend fun open(request: (Book) -> MiningRequest?) {
        val b = book.value ?: return
        val r = request(deps.withCover(b)) ?: return
        _mining.value = MiningSession(++miningSerial, r)
    }

    fun dismissMining() {
        _mining.value = null
    }

    class Factory(private val bookId: String, private val deps: ReaderDeps) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ReaderViewModel(bookId, deps) as T
    }

    companion object {
        /** The Forvo banner's "dismiss" lasts until the app is closed. */
        internal val bannerDismissed = MutableStateFlow(false)
        /** The book opened last, parsed, so going back to it from the library is quick. One book: a parsed novel can be large. */
        private val lastDoc = AtomicReference<Pair<String, EpubDoc>?>(null)
        internal fun forgetLastDoc() = lastDoc.set(null)
        const val BOOKMARK_TEXT_CHARS = 200
    }
}

/** How much of the book lies before [paragraph] of [chapter], by paragraphs: 0..1. */
internal fun readFraction(doc: EpubDoc, chapter: Int, paragraph: Int): Float {
    val total = doc.chapters.sumOf { it.paragraphs.size }
    if (total == 0) return 0f
    val before = doc.chapters.take(chapter).sumOf { it.paragraphs.size } + paragraph
    return (before.toFloat() / total).coerceIn(0f, 1f)
}

/** One Find in book result: where it is, and the paragraph's text. */
data class BookHit(val chapter: Int, val paragraph: Int, val text: String)

/** Paragraphs containing [query] (ignoring case and accents), in reading order, at most [limit]; none for a blank query. */
fun findInBook(doc: EpubDoc, query: String, limit: Int = 200): List<BookHit> {
    val q = app.vsmobile.ui.player.fold(query.trim())
    if (q.isEmpty()) return emptyList()
    val out = ArrayList<BookHit>()
    for ((c, ch) in doc.chapters.withIndex()) {
        for ((p, text) in ch.paragraphs.withIndex()) {
            if (app.vsmobile.ui.player.fold(text).contains(q)) {
                out += BookHit(c, p, text)
                if (out.size >= limit) return out
            }
        }
    }
    return out
}
