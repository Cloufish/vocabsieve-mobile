package app.vsmobile.ui.player

import android.content.ContentResolver
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.Bookmark
import app.vsmobile.data.BookStateRepository
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.deinflectorFor
import app.vsmobile.lang.FoundWord
import app.vsmobile.lang.dictionaryKey
import app.vsmobile.lang.isCjkChar
import app.vsmobile.lang.languageInfo
import app.vsmobile.lang.syllablesAt
import app.vsmobile.lang.matchAt
import app.vsmobile.transcript.Token
import app.vsmobile.library.Book
import app.vsmobile.settings.MiningSettings
import app.vsmobile.transcript.WordSpan
import app.vsmobile.transcript.selectionText
import app.vsmobile.library.LibraryRepository
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.playback.PlayerConnection
import app.vsmobile.playback.PlayerUiState
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.tracking.WordColours
import app.vsmobile.tracking.WordStates
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.shiftCues
import app.vsmobile.transcript.Transcript
import app.vsmobile.transcript.WordTap
import app.vsmobile.transcript.readTranscript
import app.vsmobile.transcript.tokenize
import app.vsmobile.ui.mining.MiningRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.util.Locale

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
    /** What a tap looks for words in where spaces don't show them, resolved once per tap. */
    private val tapDictionary: suspend () -> TapDictionary,
    /** Colours for the transcript words. */
    private val wordStates: WordStates,
) : ViewModel() {
    val book: StateFlow<Book?> = library.books
        .map { books -> books.firstOrNull { it.id == bookId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, library.books.value.firstOrNull { it.id == bookId })

    /** Raw connection state: collect only lifecycle-aware from the UI, since collecting it drives the 200 ms polling. */
    val player: StateFlow<PlayerUiState> = connection.state

    private val bookFlow = book

    /** This book's transcript timing correction, in ms; positive moves the text later. */
    val cueOffsetMs: StateFlow<Long> = settings.cueOffsetMs(bookId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    fun setCueOffsetMs(ms: Long) {
        viewModelScope.launch { settings.setCueOffsetMs(bookId, ms) }
    }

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
                    emit(loadTranscript(chapter.srtUri, stale = chapter.status == TranscriptStatus.STALE))
                }
            }
        }
        // Moved by the book's timing correction; a change re-times the cues without re-reading the file.
        .let { raw -> combine(raw, cueOffsetMs) { t, off -> if (t is TranscriptUi.Ready && off != 0L) t.copy(cues = shiftCues(t.cues, off)) else t } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TranscriptUi.Loading)

    /**
     * Colours for the open transcript, null while there is nothing to colour with; it follows the chapter and
     * starts only for a collector.
     */
    val wordColours: StateFlow<WordColours?> = wordColoursFor(transcript, wordStates::forCues)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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

    private suspend fun loadTranscript(uri: String, stale: Boolean): TranscriptUi =
        readTranscript(contentResolver, uri) { tapDictionary().lang }?.let { TranscriptUi.Ready(it, stale) } ?: TranscriptUi.Unreadable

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

    private val _loop = MutableStateFlow<app.vsmobile.transcript.Cue?>(null)
    /** The sentence played over and over, null when not looping. */
    val loop: StateFlow<app.vsmobile.transcript.Cue?> = _loop
    private var loopJob: kotlinx.coroutines.Job? = null

    /** Repeats the sentence under the playback position until toggled off or the listener moves away. */
    fun toggleLoop() {
        loopJob?.cancel()
        if (_loop.value != null) { _loop.value = null; return }
        val cue = (transcript.value as? TranscriptUi.Ready)?.cues?.getOrNull(currentIndex.value) ?: return
        _loop.value = cue
        loopJob = viewModelScope.launch {
            connection.state.collect { s ->
                when (val step = loopStep(cue, s.positionMs)) {
                    is LoopStep.Seek -> connection.seekTo(step.ms)
                    LoopStep.Stop -> { _loop.value = null; loopJob?.cancel() }
                    LoopStep.Stay -> Unit
                }
            }
        }
    }

    private val _pauseEachLine = MutableStateFlow(false)
    /** Shadowing: playback pauses at the end of every transcript line, ready at the start of the next one. */
    val pauseEachLine: StateFlow<Boolean> = _pauseEachLine
    private var pauseEachLineJob: kotlinx.coroutines.Job? = null

    fun togglePauseEachLine() {
        pauseEachLineJob?.cancel()
        if (_pauseEachLine.value) { _pauseEachLine.value = false; return }
        _pauseEachLine.value = true
        pauseEachLineJob = viewModelScope.launch {
            var prev = -1L
            connection.state.collect { s ->
                val cues = (transcript.value as? TranscriptUi.Ready)?.cues
                // While a sentence repeats, the loop decides where playback goes.
                if (s.isPlaying && cues != null && prev >= 0 && _loop.value == null) {
                    val i = cues.indexOfLast { it.startMs <= prev }
                    val cue = cues.getOrNull(i)
                    if (cue != null && reachedLineEnd(cue, prev, s.positionMs)) {
                        connection.pause()
                        // Waiting at the next line's start: resuming begins it cleanly, without a rewind.
                        cues.getOrNull(i + 1)?.let { connection.seekTo(it.startMs) }
                    }
                }
                prev = s.positionMs
            }
        }
    }

    fun bookmark() {
        val cue = (transcript.value as? TranscriptUi.Ready)?.cues?.getOrNull(currentIndex.value)
        connection.bookmark(cue?.text)
    }

    /**
     * A tap on a word. Where a token is only a character or a syllable, the dictionary word it belongs to is selected
     * (see [resolveTap]); [mode] must be the one the transcript view tokenized the cue with.
     */
    fun onWordTap(cueIndex: Int, tokenIndex: Int, word: String, mode: TokenizerMode = TokenizerMode.SPACED) =
        openWord(cueIndex, tokenIndex, word, mode, findWord = mode != TokenizerMode.SPACED)

    private fun openWord(cueIndex: Int, tokenIndex: Int, word: String, mode: TokenizerMode, findWord: Boolean) {
        val ready = transcript.value as? TranscriptUi.Ready ?: return
        val cue = ready.cues.getOrNull(cueIndex) ?: return
        val b = book.value ?: return
        viewModelScope.launch {
            pauseForLookup(LookupResume.LineStart(connection.state.value.chapterIndex, cue.startMs))
            val found = if (findWord) wordAt(cue.text, mode, tokenIndex, word) else TappedWord(tokenIndex, word)
            val tap = WordTap(connection.state.value.chapterIndex, cueIndex, cue, found.tokenIndex, found.selection)
            openMining(miningRequestFor(library.withEmbeddedCover(b), tap, mode, found.dictionaryForm))
        }
    }

    /** [resolveTap] with the active profile's words; a failed dictionary read selects the tapped token. */
    private suspend fun wordAt(cueText: String, mode: TokenizerMode, tokenIndex: Int, word: String): TappedWord =
        try {
            resolveTap(cueText, tokenize(cueText, mode), tokenIndex, word, tapDictionary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("PlayerViewModel", "Finding the tapped word failed", e)
            TappedWord(tokenIndex, word)
        }

    /** A long-press selection of one or more adjacent words in a cue; the sheet's selection is its exact text. */
    fun onSelection(span: WordSpan, mode: TokenizerMode = TokenizerMode.SPACED) {
        val ready = transcript.value as? TranscriptUi.Ready ?: return
        val cue = ready.cues.getOrNull(span.cueIndex) ?: return
        val tokens = tokenize(cue.text, mode)
        val text = selectionText(tokens, cue.text, span)
        if (text.isEmpty()) return
        val first = tokens.withIndex().filter { it.value.isWord }.getOrNull(span.fromToken.coerceAtLeast(0))?.index ?: 0
        openWord(span.cueIndex, first, text, mode, findWord = false)
    }

    /** "Mine this moment" at the current position, for chapters without a transcript. */
    fun mineThisMoment() {
        val b = book.value ?: return
        viewModelScope.launch {
            val state = connection.state.value
            pauseForLookup()
            val seconds = miningSettings.prefs.first().lastNSeconds
            openMining(momentRequest(library.withEmbeddedCover(b), state.chapterIndex, state.positionMs, seconds))
        }
    }

    val bookmarks: Flow<List<Bookmark>> = bookStates.bookmarks(bookId)

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { bookStates.deleteBookmark(id) }
    }

    /** Opens the sheet for a bookmark: its cue if the chapter's transcript has one there, else "Mine this moment". */
    fun mineBookmark(bookmark: Bookmark, mode: TokenizerMode = TokenizerMode.SPACED) {
        val b = book.value ?: return
        viewModelScope.launch {
            pauseForLookup()
            val chapter = b.chapters.firstOrNull { it.name == bookmark.chapterName } ?: b.chapters.getOrNull(bookmark.chapterIndex)
            val cues = chapter?.srtUri?.let { (loadTranscript(it, stale = false) as? TranscriptUi.Ready)?.cues }?.let { shiftCues(it, cueOffsetMs.value) }
            val seconds = miningSettings.prefs.first().lastNSeconds
            openMining(bookmarkRequest(library.withEmbeddedCover(b), bookmark, cues, seconds, mode))
        }
    }

    private fun openMining(request: MiningRequest) {
        _mining.value = MiningSession(++miningSerial, request)
    }


    /** What the time right of the progress bar shows, kept across sessions. */
    val timeShown: StateFlow<TimeShown> = settings.prefs
        .map { p -> TimeShown.entries.firstOrNull { it.name == p.timeShown } ?: TimeShown.CHAPTER_LENGTH }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TimeShown.CHAPTER_LENGTH)

    fun nextTimeShown() {
        val next = timeShown.value.next()
        viewModelScope.launch { settings.setTimeShown(next.name) }
    }
    private val lookupResume = LookupResume()

    /**
     * Pauses for a lookup when the "pause after tapping" setting asks for it, remembering to resume on close. [line]: where
     * the tapped word's line starts, to go back to on close.
     */
    private suspend fun pauseForLookup(line: LookupResume.LineStart? = null) {
        val prefs = settings.prefs.first()
        if (lookupResume.onOpen(connection.state.value.isPlaying, prefs.autoPauseOnTap, prefs.resumeAfterLookup, line, prefs.rewindAfterLookup)) connection.pause()
    }

    /** Closing the sheet (adding the card closes it too) goes back to the word's line and plays on if the lookup paused the book. */
    fun dismissMining() {
        _mining.value = null
        val close = lookupResume.onClose()
        // Not when the chapter changed meanwhile (the book played into the next one): that line is gone.
        close.rewindTo?.takeIf { it.chapterIndex == connection.state.value.chapterIndex }?.let { connection.seekTo(it.ms) }
        if (close.play) connection.play()
    }

    class Factory(
        private val bookId: String,
        private val connection: PlayerConnection,
        private val library: LibraryRepository,
        private val settings: PlayerSettings,
        private val contentResolver: ContentResolver,
        private val bookStates: BookStateRepository,
        private val miningSettings: MiningSettings,
        private val tapDictionary: suspend () -> TapDictionary,
        private val wordStates: WordStates,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PlayerViewModel(bookId, connection, library, settings, contentResolver, bookStates, miningSettings, tapDictionary, wordStates) as T
    }
}

/** "1.0x", "1.25x", "1.75x": at least one, at most two decimals. */
fun formatSpeed(speed: Float): String {
    val s = String.format(java.util.Locale.US, "%.2f", speed).removeSuffix("0")
    return "${s}x"
}

data class MiningSession(val serial: Int, val request: MiningRequest)

/**
 * The sheet's request for a tapped word: the whole cue is the sentence, the tapped word (or CJK span) the selection,
 * and [prefilledWord] the word field's start when it differs from the selection. [mode] tokenizes the cue.
 */
fun miningRequestFor(
    book: Book,
    tap: WordTap,
    mode: TokenizerMode = TokenizerMode.SPACED,
    prefilledWord: String? = null,
): MiningRequest {
    val tokens = tokenize(tap.cue.text, mode)
    // The tapped token starts the selection (a CJK span or a drag starts there too); anything else gives no offset.
    val start = tokens.getOrNull(tap.tokenIndex)?.start?.takeIf { tap.word.isNotEmpty() && tap.cue.text.startsWith(tap.word, it) }
    return MiningRequest(
        book = book,
        chapterIndex = tap.chapterIndex,
        sentence = tap.cue.text,
        cueStartMs = tap.cue.startMs,
        cueEndMs = tap.cue.endMs,
        selection = tap.word,
        sentenceTokens = tokens.map { it.text },
        maybePartial = tap.cue.maybePartial,
        prefilledWord = prefilledWord,
        selectionStart = start,
    )
}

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
fun bookmarkRequest(
    book: Book,
    bookmark: Bookmark,
    cues: List<Cue>?,
    lastNSeconds: Int,
    mode: TokenizerMode = TokenizerMode.SPACED,
): MiningRequest {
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
        sentenceTokens = tokenize(cue.text, mode).map { it.text },
        maybePartial = cue.maybePartial,
    )
}

/**
 * What a tap finds words in: the profile's language, whether its word table or a Group 1 or 2 local dictionary has a key,
 * and the words of a whole line as the colours show them ([words]; null when the language has no word table).
 */
class TapDictionary(
    val lang: String,
    val words: (suspend (text: String) -> List<FoundWord>?)? = null,
    val hasKey: suspend (key: String) -> Boolean,
)

/** The word a tap selected: it starts at token [tokenIndex]; [dictionaryForm] is set when that is another form of it. */
data class TappedWord(val tokenIndex: Int, val selection: String, val dictionaryForm: String? = null)

/**
 * The word a tap on [tokens]`[tokenIndex]` of [cueText] selects where spaces don't show the words: on one Han, Kana
 * or Hangul character, the word of the line it is inside of, or else the longest dictionary match from it within the cue
 * ([matchAt]) and, when only a deinflected form matched, that dictionary form; on a Vietnamese syllable, the longest dictionary word around it ([syllablesAt]);
 * on anything else (a Latin run, digits) the tapped [word] alone.
 */
suspend fun resolveTap(cueText: String, tokens: List<Token>, tokenIndex: Int, word: String, dict: TapDictionary): TappedWord {
    val alone = TappedWord(tokenIndex, word)
    val token = tokens.getOrNull(tokenIndex)
    if (token == null || token.text != word || word.isEmpty()) return alone
    val known: suspend (String) -> Boolean = { dict.hasKey(dictionaryKey(it)) }
    if (languageInfo(dict.lang).tokenizer == TokenizerMode.SYLLABLES) {
        val m = syllablesAt(cueText, tokens, tokenIndex, known)
        return TappedWord(tokens.indexOfFirst { it.start == m.start }, cueText.substring(m.start, m.end))
    }
    val cp = word.codePointAt(0)
    if (Character.charCount(cp) != word.length || !isCjkChar(cp)) return alone
    // A tap on 欢 in 喜欢 means the whole word, which begins before it.
    dict.words?.invoke(cueText)?.firstOrNull { it.start < token.start && token.start < it.end }?.let { w ->
        val whole = cueText.substring(w.start, w.end)
        return TappedWord(tokens.indexOfFirst { it.start == w.start }, whole, w.word.takeIf { it != whole })
    }
    val m = matchAt(cueText, token.start, known, deinflectorFor(dict.lang))
    return TappedWord(tokenIndex, cueText.substring(token.start, m.end), m.dictionaryForm)
}

/**
 * The colours for whichever transcript is ready: null without one, new ones for a new chapter. Only the cues
 * matter, so a changed "older than audio" flag doesn't start [forCues] again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun wordColoursFor(transcript: Flow<TranscriptUi>, forCues: (List<Cue>) -> Flow<WordColours?>): Flow<WordColours?> =
    transcript
        .map { (it as? TranscriptUi.Ready)?.cues }
        .distinctUntilChanged()
        .flatMapLatest { cues -> if (cues == null) flowOf(null) else forCues(cues) }
