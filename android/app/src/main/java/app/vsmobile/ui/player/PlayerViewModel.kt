package app.vsmobile.ui.player

import android.content.ContentResolver
import android.net.Uri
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

    /** Collect with collectAsStateWithLifecycle: the connection polls only while this has a collector. */
    val player: StateFlow<PlayerUiState> = connection.state

    private val _transcript = MutableStateFlow<TranscriptUi>(TranscriptUi.Loading)
    val transcript: StateFlow<TranscriptUi> = _transcript

    /** Cue under the playback position; -1 before the first cue or without a transcript. */
    val currentIndex: StateFlow<Int> = combine(_transcript, connection.state.map { it.positionMs }.distinctUntilChanged()) { t, pos ->
        (t as? TranscriptUi.Ready)?.transcript?.indexAt(pos) ?: -1
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), -1)

    private val _wordTap = MutableStateFlow<WordTap?>(null)
    val wordTap: StateFlow<WordTap?> = _wordTap

    init {
        viewModelScope.launch { book.collect { b -> if (b != null) connection.openBook(b) } }
        viewModelScope.launch { loadTranscripts() }
    }

    /** Reloads whenever the playing chapter of this book changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun loadTranscripts() {
        combine(book, connection.state.map { if (it.bookId == bookId) it.chapterIndex else -1 }.distinctUntilChanged()) { b, i -> b to i }
            .distinctUntilChanged()
            .collect { (b, index) ->
                val chapter = b?.chapters?.getOrNull(index)
                _transcript.value = when {
                    chapter == null -> TranscriptUi.Loading
                    chapter.srtUri == null -> TranscriptUi.Missing("${chapter.name}.srt")
                    else -> {
                        _transcript.value = TranscriptUi.Loading
                        readTranscript(chapter.srtUri, stale = chapter.status == TranscriptStatus.STALE)
                    }
                }
            }
    }

    private suspend fun readTranscript(uri: String, stale: Boolean): TranscriptUi = withContext(Dispatchers.IO) {
        try {
            val bytes = contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
            when (val r = bytes?.let(::parseSrt)) {
                is SrtResult.Parsed -> TranscriptUi.Ready(r.cues, stale)
                else -> TranscriptUi.Unreadable
            }
        } catch (e: Exception) {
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
        val t = _transcript.value as? TranscriptUi.Ready ?: return
        t.transcript.previousStart(connection.state.value.positionMs)?.let(connection::seekTo)
    }

    fun nextSentence() {
        val t = _transcript.value as? TranscriptUi.Ready ?: return
        t.transcript.nextStart(connection.state.value.positionMs)?.let(connection::seekTo)
    }

    fun seekToCue(index: Int) {
        val t = _transcript.value as? TranscriptUi.Ready ?: return
        t.cues.getOrNull(index)?.let { connection.seekTo(it.startMs) }
    }

    fun bookmark() {
        val cue = (_transcript.value as? TranscriptUi.Ready)?.cues?.getOrNull(currentIndex.value)
        connection.bookmark(cue?.text)
    }

    fun onWordTap(cueIndex: Int, tokenIndex: Int, word: String) {
        val ready = _transcript.value as? TranscriptUi.Ready ?: return
        val cue = ready.cues.getOrNull(cueIndex) ?: return
        viewModelScope.launch {
            if (settings.prefs.first().autoPauseOnTap && connection.state.value.isPlaying) connection.playPause()
            _wordTap.value = WordTap(connection.state.value.chapterIndex, cueIndex, cue, tokenIndex, word)
        }
    }

    fun dismissWordTap() { _wordTap.value = null }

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
