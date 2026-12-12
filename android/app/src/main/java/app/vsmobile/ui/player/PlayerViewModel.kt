package app.vsmobile.ui.player

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.Bookmark
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.Book
import app.vsmobile.settings.MiningSettings
import app.vsmobile.transcript.WordSpan
import app.vsmobile.transcript.selectionText
import app.vsmobile.library.LibraryRepository
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.playback.PlayerConnection
import app.vsmobile.playback.PlayerUiState
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.SrtResult
import app.vsmobile.transcript.Transcript
import app.vsmobile.transcript.WordTap
import app.vsmobile.transcript.parseSrt
import app.vsmobile.transcript.tokenize
import app.vsmobile.ui.mining.MiningRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TranscriptUi {
    data object Loading : TranscriptUi
    /** No .srt next to the chapter; [expectedName] is the file that would be picked up. */
    data class Missing(val expectedName: String) : TranscriptUi
    data object Unreadable : TranscriptUi
    data class Ready(val cues: List<Cue>, val stale: Boolean) : TranscriptUi {
        val transcript = Transcript(cues)
    }
}

class PlayerViewModel(
    private val bookId: String,
    private val connection: PlayerConnection,
    private val library: LibraryRepository,
    private val settings: PlayerSettings,
    private val contentResolver: ContentResolver,
    private val bookStates: BookStateRepository,
    private val miningSettings: MiningSettings,
) : ViewModel() {
    val book: StateFlow<Book?> = library.books
        .map { books -> books.firstOrNull { it.id == bookId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, library.books.value.firstOrNull { it.id == bookId })

    /** Raw connection state: collect only lifecycle-aware from the UI, since collecting it drives the 200 ms polling. */
    val player: StateFlow<PlayerUiState> = connection.state

    private val bookFlow = book

    /**
     * Reloads whenever the playing chapter of this book changes (latest wins). Collecting [PlayerConnection.state]
     * starts its polling, so it happens only through this WhileSubscribed flow, which the UI collects lifecycle-aware.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val transcript: StateFlow<TranscriptUi> = combine(
        bookFlow,
        connection.state.map { if (it.bookId == bookId) it.chapterIndex else -1 }.distinctUntilChanged(),
    ) { b, index -> b?.chapters?.getOrNull(index) }
        .distinctUntilChanged()
        .transformLatest { chapter ->
            when {
                chapter == null -> emit(TranscriptUi.Loading)
                chapter.srtUri == null -> emit(TranscriptUi.Missing("${chapter.name}.srt"))
                else -> {
                    emit(TranscriptUi.Loading)
                    emit(readTranscript(chapter.srtUri, stale = chapter.status == TranscriptStatus.STALE))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TranscriptUi.Loading)

    /** Cue under the playback position; -1 before the first cue or without a transcript. */
    val currentIndex: StateFlow<Int> = combine(transcript, connection.state.map { it.positionMs }.distinctUntilChanged()) { t, pos ->
        (t as? TranscriptUi.Ready)?.transcript?.indexAt(pos) ?: -1
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), -1)

    private val _mining = MutableStateFlow<MiningSession?>(null)

    /** The open mining sheet, if any; [MiningSession.serial] keys its view model so every opening starts fresh. */
    val mining: StateFlow<MiningSession?> = _mining
    private var miningSerial = 0

    val loaded: StateFlow<Boolean> = library.loaded

    init {
        // After process death the back stack restores straight to the player, so the library must load here too.
        viewModelScope.launch { library.ensureLoaded() }
        // Library flow only (no connection.state), so this does not keep the player polling.
        viewModelScope.launch { book.collect { b -> if (b != null) connection.openBook(b) } }
    }

    private suspend fun readTranscript(uri: String, stale: Boolean): TranscriptUi = withContext(Dispatchers.IO) {
        try {
            val bytes = contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
            when (val r = bytes?.let(::parseSrt)) {
                is SrtResult.Parsed -> TranscriptUi.Ready(r.cues, stale)
                else -> TranscriptUi.Unreadable
            }
        } catch (e: Exception) {
            Log.w("PlayerViewModel", "Could not read transcript $uri", e)
            TranscriptUi.Unreadable
        }
    }

    fun playPause() = connection.playPause()
    fun seekTo(ms: Long) = connection.seekTo(ms)
    fun setSpeed(x: Float) = connection.setSpeed(x)
    fun seekChapter(index: Int) = connection.seekChapter(index)
    fun setSleep(durationMs: Long?) = connection.setSleep(durationMs)
    fun setSleepEndOfChapter() = connection.setSleepEndOfChapter()

    fun skip(direction: Int) {
        viewModelScope.launch {
            val seconds = settings.prefs.first().skipSeconds
            connection.skip(direction * seconds * 1000L)
        }
    }

    fun previousSentence() {
        val t = transcript.value as? TranscriptUi.Ready ?: return
        t.transcript.previousStart(connection.state.value.positionMs)?.let(connection::seekTo)
    }

    fun nextSentence() {
        val t = transcript.value as? TranscriptUi.Ready ?: return
        t.transcript.nextStart(connection.state.value.positionMs)?.let(connection::seekTo)
    }

    fun seekToCue(index: Int) {
        val t = transcript.value as? TranscriptUi.Ready ?: return
        t.cues.getOrNull(index)?.let { connection.seekTo(it.startMs) }
    }

    fun bookmark() {
        val cue = (transcript.value as? TranscriptUi.Ready)?.cues?.getOrNull(currentIndex.value)
        connection.bookmark(cue?.text)
    }

    fun onWordTap(cueIndex: Int, tokenIndex: Int, word: String) {
        val ready = transcript.value as? TranscriptUi.Ready ?: return
        val cue = ready.cues.getOrNull(cueIndex) ?: return
        val b = book.value ?: return
        viewModelScope.launch {
            if (settings.prefs.first().autoPauseOnTap) connection.pause()
            val tap = WordTap(connection.state.value.chapterIndex, cueIndex, cue, tokenIndex, word)
            openMining(miningRequestFor(library.withEmbeddedCover(b), tap))
        }
    }

    /** A long-press selection of one or more adjacent words in a cue; the sheet's selection is its exact text. */
    fun onSelection(span: WordSpan) {
        val ready = transcript.value as? TranscriptUi.Ready ?: return
        val cue = ready.cues.getOrNull(span.cueIndex) ?: return
        val tokens = tokenize(cue.text)
        val text = selectionText(tokens, cue.text, span)
        if (text.isEmpty()) return
        val first = tokens.withIndex().filter { it.value.isWord }.getOrNull(span.fromToken.coerceAtLeast(0))?.index ?: 0
        onWordTap(span.cueIndex, first, text)
    }

    /** "Mine this moment" at the current position, for chapters without a transcript. */
    fun mineThisMoment() {
        val b = book.value ?: return
        viewModelScope.launch {
            val state = connection.state.value
            if (settings.prefs.first().autoPauseOnTap) connection.pause()
            val seconds = miningSettings.prefs.first().lastNSeconds
            openMining(momentRequest(library.withEmbeddedCover(b), state.chapterIndex, state.positionMs, seconds))
        }
    }

    val bookmarks: Flow<List<Bookmark>> = bookStates.bookmarks(bookId)

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { bookStates.deleteBookmark(id) }
    }

    /** Opens the sheet for a bookmark: its cue if the chapter's transcript has one there, else "Mine this moment". */
    fun mineBookmark(bookmark: Bookmark) {
        val b = book.value ?: return
        viewModelScope.launch {
            if (settings.prefs.first().autoPauseOnTap) connection.pause()
            val chapter = b.chapters.firstOrNull { it.name == bookmark.chapterName } ?: b.chapters.getOrNull(bookmark.chapterIndex)
            val cues = chapter?.srtUri?.let { (readTranscript(it, stale = false) as? TranscriptUi.Ready)?.cues }
            val seconds = miningSettings.prefs.first().lastNSeconds
            openMining(bookmarkRequest(library.withEmbeddedCover(b), bookmark, cues, seconds))
        }
    }

    private fun openMining(request: MiningRequest) {
        _mining.value = MiningSession(++miningSerial, request)
    }

    fun dismissMining() { _mining.value = null }

    class Factory(
        private val bookId: String,
        private val connection: PlayerConnection,
        private val library: LibraryRepository,
        private val settings: PlayerSettings,
        private val contentResolver: ContentResolver,
        private val bookStates: BookStateRepository,
        private val miningSettings: MiningSettings,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PlayerViewModel(bookId, connection, library, settings, contentResolver, bookStates, miningSettings) as T
    }
}

/** "1.0x", "1.25x", "1.75x": at least one, at most two decimals. */
fun formatSpeed(speed: Float): String {
    val s = String.format(java.util.Locale.US, "%.2f", speed).removeSuffix("0")
    return "${s}x"
}

data class MiningSession(val serial: Int, val request: MiningRequest)

/** The sheet's request for a tapped word: the whole cue is the sentence, the tapped word the selection. */
fun miningRequestFor(book: Book, tap: WordTap): MiningRequest = MiningRequest(
    book = book,
    chapterIndex = tap.chapterIndex,
    sentence = tap.cue.text,
    cueStartMs = tap.cue.startMs,
    cueEndMs = tap.cue.endMs,
    selection = tap.word,
    sentenceTokens = tokenize(tap.cue.text).filter { it.isWord }.map { it.text },
    maybePartial = tap.cue.maybePartial,
)

/** "Mine this moment": no sentence, the audio of the last [lastNSeconds] ending at [positionMs] (start clamped at 0). */
fun momentRequest(book: Book, chapterIndex: Int, positionMs: Long, lastNSeconds: Int): MiningRequest = MiningRequest(
    book = book,
    chapterIndex = chapterIndex,
    sentence = "",
    cueStartMs = (positionMs - lastNSeconds * 1000L).coerceAtLeast(0),
    cueEndMs = positionMs.coerceAtLeast(0),
    selection = "",
    sentenceTokens = emptyList(),
    maybePartial = false,
    unverified = true,
)

/**
 * The sheet's request for a bookmark: the cue containing its position (selection and word empty), or "Mine this
 * moment" at that position when [cues] is null/empty or the position is before the first cue. The chapter is
 * found by name first, since indices shift when files are added or removed.
 */
fun bookmarkRequest(book: Book, bookmark: Bookmark, cues: List<Cue>?, lastNSeconds: Int): MiningRequest {
    val chapterIndex = book.chapters.indexOfFirst { it.name == bookmark.chapterName }
        .takeIf { it >= 0 } ?: bookmark.chapterIndex
    val cueIndex = cues?.let { Transcript(it).indexAt(bookmark.positionMs) } ?: -1
    val cue = cues?.getOrNull(cueIndex) ?: return momentRequest(book, chapterIndex, bookmark.positionMs, lastNSeconds)
    return MiningRequest(
        book = book,
        chapterIndex = chapterIndex,
        sentence = cue.text,
        cueStartMs = cue.startMs,
        cueEndMs = cue.endMs,
        selection = "",
        sentenceTokens = tokenize(cue.text).filter { it.isWord }.map { it.text },
        maybePartial = cue.maybePartial,
    )
}
