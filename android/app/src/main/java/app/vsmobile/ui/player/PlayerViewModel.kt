package app.vsmobile.ui.player

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.library.Book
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
            _mining.value = MiningSession(++miningSerial, miningRequestFor(b, tap))
        }
    }

    fun dismissMining() { _mining.value = null }

    class Factory(
        private val bookId: String,
        private val connection: PlayerConnection,
        private val library: LibraryRepository,
        private val settings: PlayerSettings,
        private val contentResolver: ContentResolver,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PlayerViewModel(bookId, connection, library, settings, contentResolver) as T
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
