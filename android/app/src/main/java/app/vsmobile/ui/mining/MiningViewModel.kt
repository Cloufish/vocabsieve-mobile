package app.vsmobile.ui.mining

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.BookPrefs
import app.vsmobile.data.BookPrefsDao
import app.vsmobile.dict.DictProcessing
import app.vsmobile.dict.LookupResult
import app.vsmobile.dict.PreprocessRule
import app.vsmobile.dict.applyPreprocessing
import app.vsmobile.dict.processDefinition
import app.vsmobile.dict.escapeHtml
import app.vsmobile.dict.firstFoundIndex
import app.vsmobile.lang.LanguageInfo
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.lang.Lemmatizer
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.library.Book
import app.vsmobile.mining.ClipResult
import app.vsmobile.mining.NoteBuilder
import app.vsmobile.mining.NoteDraft
import app.vsmobile.mining.sameWordQuery
import app.vsmobile.mining.UNVERIFIED_TAG
import app.vsmobile.mining.clipWindow
import app.vsmobile.mining.resolveDeck
import app.vsmobile.mining.suggestedBookDeck
import app.vsmobile.pron.PronOutcome
import app.vsmobile.pron.Pronunciation
import app.vsmobile.settings.AnkiPrefs
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.status.Conn
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

const val WIKTIONARY_SOURCE = "Wiktionary (English)"
const val GROUP1_FALLBACK_NOTICE =
    "No Group 1 dictionary installed yet (import local dictionaries in Settings) — showing Wiktionary (English)"
const val CLIP_FAILED_MESSAGE = "Couldn't cut audio clip"
const val NUDGE_MS = 500L
const val NO_FORVO_WARNING = "No Forvo key: cards from books get no pronunciation audio"

/** The Pronunciation row: [selected] indexes [items] (null is "None"); the sheet plays [playUrl] whenever [playRequest] rises. */
data class PronState(
    val enabled: Boolean = false,
    /** The word [items] were looked up for; a recording is only attached while this is the current word and nothing is loading. */
    val word: String = "",
    val playError: String? = null,
    val loading: Boolean = false,
    val items: List<Pronunciation> = emptyList(),
    val statuses: List<String> = emptyList(),
    val selected: Int? = null,
    val playUrl: String? = null,
    val playRequest: Int = 0,
    /** Sources are enabled but the Anki Pronunciation field is unmapped, so an Add attaches nothing. */
    val fieldUnmapped: Boolean = false,
)

/** What the player hands the sheet: a tapped word today, later a selection, bookmark or "Mine this moment". */
data class MiningRequest(
    val book: Book,
    val chapterIndex: Int,
    val sentence: String,
    val cueStartMs: Long,
    val cueEndMs: Long,
    val selection: String,
    /** The cue's tokens, punctuation included (see [app.vsmobile.transcript.tokenize]); empty without a cue. */
    val sentenceTokens: List<String>,
    val maybePartial: Boolean,
    val unverified: Boolean = false,
    /** The word field's start value when it differs from the selection (a CJK tap's deinflected dictionary form). */
    val prefilledWord: String? = null,
    /** Where [selection] starts in the cue text ([sentence] as first shown), so the Sentence field bolds that very span; null when unknown. */
    val selectionStart: Int? = null,
    /** From an e-book: there is no audio to cut, so the card gets no clip and the sheet shows no Audio section. */
    val textOnly: Boolean = false,
) {
    /** Two or more words selected (a phrase): no lemma, and the word field starts as the phrase itself. */
    val isMultiWord: Boolean get() = app.vsmobile.transcript.tokenize(selection).count { it.isWord } >= 2
}

data class MiningUiState(
    val prefs: MiningPrefs = MiningPrefs(),
    val sentence: String = "",
    val word: String = "",
    val useLemma: Boolean = true,
    val group1: List<LookupResult> = emptyList(),
    val group1Index: Int = 0,
    val group1Notice: String? = null,
    val group1Loading: Boolean = true,
    val group2: List<LookupResult> = emptyList(),
    val group2Index: Int = 0,
    val group2Loading: Boolean = true,
    /** Plain text the user typed over the shown definition; null while the looked-up one is used. */
    val def1Edit: String? = null,
    val def2Edit: String? = null,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    /** The cut clip, or null when there is none (cutting, or it failed: see [clipError]). */
    val file: File? = null,
    val actualRange: Pair<Long, Long>? = null,
    /** The window the cutter was asked for; shown while there is no [actualRange]. */
    val requestedRange: Pair<Long, Long>? = null,
    val clipError: String? = null,
    /** Bumped by [MiningViewModel.playClip]; the sheet plays [file] whenever it changes. */
    val playRequest: Int = 0,
    /** Sources are enabled but the Anki Pronunciation field is unmapped, so an Add attaches nothing. */
    val fieldUnmapped: Boolean = false,
    /** Incremented by every cut, so a preview of the previous cut is released. */
    val clipVersion: Int = 0,
    val tags: String = "",
    val globalDeck: String = "",
    val deckOverride: String? = null,
    /** The deck settings have been read; until then [globalDeck] is blank only because they are not known yet. */
    val deckKnown: Boolean = false,
    /** Null while unknown (Anki unreachable or not asked yet). */
    val deckNames: List<String>? = null,
    /** Frequency rank of the word field in the profile's chosen list; null when there is no list or the word is not in it. */
    val freqRank: Int? = null,
    val pron: PronState = PronState(),
    val duplicateWarning: Boolean = false,
    /** A "Delete from Anki" is running. */
    val deleting: Boolean = false,
    val adding: Boolean = false,
) {
    val deck: String get() = resolveDeck(globalDeck, deckOverride)
    val hasClip: Boolean get() = file != null

    fun definitionText(group: Int): String = definitionOf(
        if (group == 1) group1.getOrNull(group1Index) else group2.getOrNull(group2Index),
        if (group == 1) def1Edit else def2Edit,
    ).first
}

sealed interface MiningEvent {
    /** Show in the snackbar; the sheet stays open. */
    data class Message(val text: String) : MiningEvent
    /** Close the sheet, optionally telling the user why; [browseQuery] finds the added note in Anki ("View in Anki"). */
    data class Close(val text: String?, val browseQuery: String? = null) : MiningEvent
}

/** The anki side of the sheet, as the sheet needs it (the real one is [app.vsmobile.mining.Outbox]). */
interface MiningOutbox {
    /** [profileId] is the session's profile; the outbox falls back to its deck when Anki lacks [deck]. */
    suspend fun enqueue(draft: NoteDraft, anki: AnkiPrefs, deck: String, allowDuplicate: Boolean, profileId: String?): Long
    suspend fun checkDuplicate(note: app.vsmobile.anki.NewNote, wordField: String = ""): Boolean?
    /** Deletes the notes of [model] whose [wordField] holds [word]; how many. */
    suspend fun deleteSameWord(model: String, wordField: String, word: String): Result<Int> = Result.success(0)
}

/** The active profile's language setup, resolved once per sheet session so Group 1, Group 2 and the headword never mix profiles. */
class MiningProfile(
    val language: LanguageInfo,
    val translateTo: String,
    val lemmatizer: Lemmatizer?,
    /** The profile's id; its notes carry it so the outbox can fall back to that profile's deck. */
    val profileId: String? = null,
)

/** Word preprocessing rules and per-source display processing, resolved once per sheet session. */
class MiningProcessing(
    val rules: List<PreprocessRule> = emptyList(),
    val perSource: Map<String, DictProcessing> = emptyMap(),
)

class MiningDeps(
    val profile: suspend () -> MiningProfile,
    val miningPrefs: suspend () -> MiningPrefs,
    val processing: suspend () -> MiningProcessing = { MiningProcessing() },
    val ankiPrefs: suspend () -> AnkiPrefs,
    /** The plain (non-separable) lemma of the tapped word, or null when the lemma table has none. */
    val plainLemma: suspend (profile: MiningProfile, word: String) -> String?,
    /** Rank of [word] in the frequency list [listName]; the profile's lemmas of it are tried first when [lemmatize] is set. */
    val freqRank: suspend (profile: MiningProfile, listName: String, word: String, lemmatize: Boolean) -> Int? = { _, _, _, _ -> null },
    /** Recordings of [word] in the enabled sources, under the profile's pronunciation [policy]. Never needed for Add note. */
    val pronounce: suspend (profile: MiningProfile, enabled: List<String>, word: String, policy: LemmaPolicy) -> PronOutcome = { _, _, _, _ -> PronOutcome(emptyList(), emptyList()) },
    /** Downloads a recording into the cache; throws IOException with a short reason. */
    val downloadPron: suspend (Pronunciation) -> File = { throw java.io.IOException("Not available") },
    /** Counts [word] as looked up under the profile's language. Must not block: the caller does not wait for the write. */
    val recordLookup: suspend (profile: MiningProfile, word: String) -> Unit = { _, _ -> },
    val lookup: suspend (profile: MiningProfile, names: List<String>, word: String, tokens: List<String>, policy: LemmaPolicy, useLemma: Boolean, policyFor: (String) -> LemmaPolicy) -> List<LookupResult>,
    val cut: (startMs: Long, endMs: Long, out: OutputStream) -> ClipResult,
    /** Decodes the cover and writes it in [format] (jpg, png or webp) at the given quality; null when that is not possible. */
    val outbox: MiningOutbox,
    val bookPrefs: BookPrefsDao,
    val deckNames: suspend () -> List<String>?,
    val connection: () -> Conn,
    /** Anki's id of the most recently sent note. */
    val lastSentNoteId: suspend () -> Long?,
    val openNote: suspend (noteId: Long) -> Result<Unit>,
    val clipFile: File,
    val io: CoroutineDispatcher = Dispatchers.IO,
    /** Where word preprocessing rules run (a runaway regex must not block the main thread). */
    val cpu: CoroutineDispatcher = Dispatchers.Default,
    val wordDebounceMs: Long = 500,
    /** Outlives the sheet: the opening lookup is resolved and recorded here. */
    val appScope: kotlinx.coroutines.CoroutineScope,
    /** Where swallowed failures are logged. */
    val warn: (message: String, e: Throwable) -> Unit = { m, e -> android.util.Log.w("MiningViewModel", m, e) },
)

class MiningViewModel(
    val request: MiningRequest,
    private val deps: MiningDeps,
) : ViewModel() {
    private val _state = MutableStateFlow(
        MiningUiState(
            sentence = request.sentence,
            // A selection of two or more words has no lemma.
            useLemma = !request.isMultiWord,
        ),
    )
    val state: StateFlow<MiningUiState> = _state

    private val _events = Channel<MiningEvent>(Channel.UNLIMITED)
    val events: Flow<MiningEvent> = _events.receiveAsFlow()

    private val normalizedSelection =
        if (request.isMultiWord) request.selection.trim()
        else app.vsmobile.lang.normalizeWord(request.selection).ifEmpty { request.selection }

    /** The original-form text lookups start from: the selection, or what the user typed in the word field. */
    private var basis = request.prefilledWord ?: normalizedSelection
    /** True once the user typed in the word field: a looked-up headword must not overwrite it. */
    private var wordFromUser = false
    private var lookupJob: Job? = null

    /** The running lookup's Group 1 answered (set before its state update, so a collector of the state sees both). */
    @Volatile private var group1Ready = false
    private var cutJob: Job? = null
    /** Completed in init together with the prefs; every lookup of the session uses this one profile. */
    private val profile = kotlinx.coroutines.CompletableDeferred<MiningProfile>()
    private var processing = MiningProcessing()
    /** Words already counted this session, so opening on a word and adding it unchanged counts it once. */
    private val recorded: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    init {
        // Resolved and recorded in the app scope: closing the sheet at once must not lose the opening lookup.
        deps.appScope.launch {
            try {
                profile.complete(deps.profile())
            } catch (e: CancellationException) {
                profile.cancel(e)
                throw e
            } catch (e: Exception) {
                deps.warn("Could not read the active profile", e)
                profile.completeExceptionally(e)
                return@launch
            }
            recordLookup(normalizedSelection)
        }
    }

    init {
        viewModelScope.launch {
            val prefs = deps.miningPrefs()
            processing = try { deps.processing() } catch (e: CancellationException) { throw e } catch (e: Exception) { MiningProcessing() }
            if (processing.rules.isNotEmpty()) basis = withContext(deps.cpu) { applyPreprocessing(basis, processing.rules) }
            // CJK words come from the tap's dictionary match (or deinflection), never from a lemma table.
            if (profile.await().language.tokenizer == TokenizerMode.CJK) _state.update { it.copy(useLemma = false) }
            val anki = deps.ankiPrefs()
            val override = runCatching { deps.bookPrefs.get(request.book.id)?.deckOverride }.getOrNull()
            val firstWord = if (_state.value.useLemma && basis.isNotBlank()) firstCandidate() else basis
            _state.update {
                it.copy(prefs = prefs, tags = anki.tags, globalDeck = anki.deck, deckOverride = override, deckKnown = true, word = firstWord)
            }
            launch { _state.update { it.copy(deckNames = deps.deckNames()) } }
            val list = prefs.freqList
            if (list != null) {
                launch { _state.map { it.word }.distinctUntilChanged().collectLatest { updateRank(list, it, prefs.lemmatizeFreq) } }
            }
            if (prefs.pronSources.isNotEmpty()) {
                _state.update { it.copy(pron = it.pron.copy(enabled = true, fieldUnmapped = anki.fields.pronunciation.isEmpty())) }
                launch {
                    var first = true
                    _state.map { it.word }.distinctUntilChanged().collectLatest { w ->
                        _state.update { it.copy(pron = it.pron.copy(word = w, loading = w.isNotBlank(), items = emptyList(), statuses = emptyList(), selected = null, playError = null)) }
                        if (!first) delay(deps.wordDebounceMs)
                        first = false
                        updatePron(prefs, w)
                    }
                }
            }
            recut()
            startLookup(delayMs = 0)
        }
    }

    /** Counts a single [word] as looked up; phrases, empty words and CJK profiles are skipped. Never throws. */
    private suspend fun recordLookup(word: String) {
        val w = word.trim()
        if (app.vsmobile.transcript.tokenize(w).count { it.isWord } != 1 || !recorded.add(w)) return
        try {
            val p = profile.await()
            if (p.language.tokenizer != TokenizerMode.CJK) deps.recordLookup(p, w)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            deps.warn("Could not record the lookup of \"$w\"", e)
        }
    }

    // ---- editing ----

    fun setSentence(s: String) = _state.update { it.copy(sentence = s, duplicateWarning = false) }
    fun setTags(s: String) = _state.update { it.copy(tags = s) }
    fun setDef1(text: String) = _state.update { it.copy(def1Edit = text) }
    fun setDef2(text: String) = _state.update { it.copy(def2Edit = text) }

    fun setWord(w: String) {
        basis = w
        wordFromUser = true
        _state.update { it.copy(word = w, duplicateWarning = false) }
        startLookup(delayMs = deps.wordDebounceMs)
    }

    fun setUseLemma(on: Boolean) {
        if (on == _state.value.useLemma) return
        _state.update { it.copy(useLemma = on) }
        wordFromUser = false
        startLookup(delayMs = 0) {
            val w = if (on) firstCandidate() else basis
            _state.update { it.copy(word = w) }
        }
    }

    fun pageGroup1(delta: Int) = _state.update {
        it.copy(group1Index = (it.group1Index + delta).coerceIn(0, (it.group1.size - 1).coerceAtLeast(0)), def1Edit = null)
    }

    fun pageGroup2(delta: Int) = _state.update {
        it.copy(group2Index = (it.group2Index + delta).coerceIn(0, (it.group2.size - 1).coerceAtLeast(0)), def2Edit = null)
    }

    private suspend fun updateRank(list: String, word: String, lemmatize: Boolean) {
        val rank = if (word.isBlank()) null else try {
            deps.freqRank(profile.await(), list, word.trim(), lemmatize)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        _state.update { it.copy(freqRank = rank) }
    }

    /** Looks the word up in the enabled pronunciation sources; failures become status text, never an exception. */
    private suspend fun updatePron(prefs: MiningPrefs, word: String) {
        if (word.isBlank()) {
            _state.update { it.copy(pron = it.pron.copy(loading = false, items = emptyList(), statuses = emptyList(), selected = null)) }
            return
        }

        val outcome = try {
            deps.pronounce(profile.await(), prefs.pronSources, word.trim(), prefs.pronPolicy)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PronOutcome(emptyList(), listOf((e.message ?: e.javaClass.simpleName).take(120)))
        }
        val statuses = outcome.statuses.ifEmpty { if (outcome.items.isEmpty()) listOf("No pronunciation found") else emptyList() }
        _state.update {
            it.copy(pron = it.pron.copy(word = word, loading = false, items = outcome.items, statuses = statuses, selected = if (outcome.items.isEmpty()) null else 0))
        }
    }

    /** Selects the recording at [index] and plays it. */
    fun playPronunciation(index: Int) {
        val item = _state.value.pron.items.getOrNull(index) ?: return
        _state.update { it.copy(pron = it.pron.copy(selected = index, playUrl = item.url, playRequest = it.pron.playRequest + 1, playError = null)) }
    }

    fun selectNoPronunciation() = _state.update { it.copy(pron = it.pron.copy(selected = null)) }

    /** A preview that failed to stream: shown in the row, nothing else is affected. */
    fun pronPlayFailed(reason: String) = _state.update { it.copy(pron = it.pron.copy(playError = "Can't play: ${reason.take(120)}")) }

    // ---- lookup ----

    /** The plain lemma (never an invented separable-verb form); the Group 1 headword replaces it once found. */
    private suspend fun firstCandidate(): String =
        try {
            deps.plainLemma(profile.await(), basis) ?: basis
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            basis
        }

    private fun startLookup(delayMs: Long, prepare: (suspend () -> Unit)? = null) {
        lookupJob?.cancel()
        group1Ready = false
        lookupJob = viewModelScope.launch {
            if (delayMs > 0) delay(delayMs)
            prepare?.invoke()
            if (basis.isBlank()) { // bookmark / "Mine this moment": nothing to look up until the user types a word
                _state.update {
                    it.copy(group1 = emptyList(), group2 = emptyList(), group1Notice = null, group1Loading = false, group2Loading = false)
                }
                return@launch
            }
            val s = _state.value
            _state.update { it.copy(group1Loading = true, group2Loading = it.prefs.group2Enabled) }
            val useLemma = _state.value.useLemma
            val prefs = s.prefs
            val word = basis
            val tokens = request.sentenceTokens
            val g1 = launch {
                var names = prefs.group1
                var results = lookupSafe(names, word, tokens, prefs.lemmaPolicy, useLemma)
                var notice: String? = null
                // Nothing set up (no names, or none installed): Wiktionary stands in.
                if (results.all { it is LookupResult.NotInstalled }) {
                    notice = GROUP1_FALLBACK_NOTICE
                    names = listOf(WIKTIONARY_SOURCE)
                    results = lookupSafe(names, word, tokens, prefs.lemmaPolicy, useLemma)
                }
                group1Ready = true
                _state.update {
                    it.copy(
                        group1 = results, group1Index = firstFoundIndex(results), group1Notice = notice,
                        group1Loading = false, def1Edit = null,
                    )
                }
                val headword = (results.getOrNull(firstFoundIndex(results)) as? LookupResult.Found)
                    ?.definitions?.firstOrNull()?.headword?.takeIf { it.isNotBlank() }
                if (useLemma && headword != null && !wordFromUser) _state.update { it.copy(word = headword) }
            }
            val g2 = launch {
                if (!prefs.group2Enabled) return@launch
                val results = lookupSafe(prefs.group2, word, tokens, prefs.lemmaPolicy, useLemma)
                _state.update { it.copy(group2 = results, group2Index = firstFoundIndex(results), group2Loading = false, def2Edit = null) }
            }
            g1.join()
            g2.join()
        }
    }

    private suspend fun lookupSafe(
        names: List<String>, word: String, tokens: List<String>, policy: LemmaPolicy, useLemma: Boolean,
    ): List<LookupResult> =
        try {
            val perSource = processing.perSource
            deps.lookup(profile.await(), names, word, tokens, policy, useLemma) { n -> perSource[n]?.policy ?: policy }.map { r ->
                if (r !is LookupResult.Found) r
                else {
                    val p = perSource[r.source] ?: DictProcessing()
                    r.copy(definitions = r.definitions.map { d -> d.copy(html = processDefinition(d.html, p)) })
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            names.map { LookupResult.Unavailable(it, (e.message ?: e.javaClass.simpleName).take(120)) }
        }

    // ---- clip ----

    fun nudgeStart(deltaMs: Int) {
        if (_state.value.adding) return // the clip is being copied into the outbox
        _state.update { it.copy(trimStartMs = it.trimStartMs + deltaMs) }
        recut()
    }

    fun nudgeEnd(deltaMs: Int) {
        if (_state.value.adding) return
        _state.update { it.copy(trimEndMs = it.trimEndMs + deltaMs) }
        recut()
    }

    fun playClip() {
        if (_state.value.file != null) _state.update { it.copy(playRequest = it.playRequest + 1) }
    }

    private fun recut() {
        if (request.textOnly) return
        val previous = cutJob
        cutJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            cut()
        }
    }

    private suspend fun cut() {
        val s = _state.value
        val padding = s.prefs.clipPaddingMs.toLong()
        val (start, end) = clipWindow(request.cueStartMs, request.cueEndMs, padding, null, s.trimStartMs, s.trimEndMs)
        val chapterOk = request.book.chapters.getOrNull(request.chapterIndex) != null
        val result = if (!chapterOk) null else withContext(deps.io) {
            try {
                deps.clipFile.parentFile?.mkdirs()
                deps.clipFile.outputStream().buffered().use { deps.cut(start, end, it) }
                    .takeIf { it.bytes > 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        if (result == null) withContext(deps.io) { deps.clipFile.delete() }
        _state.update {
            if (result != null) {
                it.copy(clipVersion = it.clipVersion + 1, file = deps.clipFile, actualRange = result.actualStartMs to result.actualEndMs, requestedRange = start to end, clipError = null)
            } else {
                it.copy(clipVersion = it.clipVersion + 1, file = null, actualRange = null, requestedRange = start to end, clipError = CLIP_FAILED_MESSAGE)
            }
        }
    }

    // ---- deck ----

    /** Stores (or with null/blank clears) this book's deck. A deck Anki doesn't know is kept but flagged. */
    fun setDeckOverride(deck: String?) {
        val d = deck?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            val message = saveBookDeck(deps.bookPrefs, request.book.id, d, _state.value.deckNames)
            if (message == null || message == DECK_MISSING_MESSAGE) _state.update { it.copy(deckOverride = d) }
            message?.let { _events.trySend(MiningEvent.Message(it)) }
        }
    }

    /** The text the deck dialog starts with. */
    fun deckDialogInitial(): String =
        _state.value.deckOverride ?: suggestedBookDeck(_state.value.globalDeck, request.book.title)

    // ---- actions ----

    /** Throws the cut clip away and closes the sheet without adding anything. */
    fun clear() {
        if (_state.value.adding) return
        viewModelScope.launch {
            cutJob?.cancelAndJoin()
            withContext(deps.io) { deps.clipFile.delete() }
            _events.trySend(MiningEvent.Close(null))
        }
    }

    /** Deletes the Anki note(s) for this word (same note type, same Word field), so that it can be added again. */
    fun deleteExisting() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val anki = deps.ankiPrefs()
            val word = _state.value.word.trim().ifEmpty { normalizedSelection }
            val r = try {
                deps.outbox.deleteSameWord(anki.noteType, anki.fields.word, app.vsmobile.dict.escapeHtml(word))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val msg = r.fold(
                onSuccess = { n ->
                    if (n == 0) "No note for \"$word\" found in Anki"
                    else {
                        _state.update { it.copy(duplicateWarning = false) }
                        if (n == 1) "Deleted \"$word\" from Anki" else "Deleted $n notes for \"$word\" from Anki"
                    }
                },
                onFailure = { "Couldn't delete: ${it.message ?: it.javaClass.simpleName}" },
            )
            _state.update { it.copy(deleting = false) }
            _events.trySend(MiningEvent.Message(msg))
        }
    }

    fun viewLastNote() {
        viewModelScope.launch {
            val msg = try {
                val id = deps.lastSentNoteId()
                if (id == null) "No note has been sent to Anki yet"
                else deps.openNote(id).exceptionOrNull()?.let { "Couldn't open AnkiDroid: ${it.message}" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't open AnkiDroid: ${e.message}"
            }
            if (msg != null) _events.trySend(MiningEvent.Message(msg))
        }
    }

    fun addNote(force: Boolean = false) {
        if (_state.value.adding) return
        _state.update { it.copy(adding = true, duplicateWarning = false) }
        viewModelScope.launch {
            try {
                add(force)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.trySend(MiningEvent.Message("Couldn't save note: ${e.message ?: e.javaClass.simpleName}"))
            } finally {
                _state.update { it.copy(adding = false) }
            }
        }
    }

    private suspend fun add(force: Boolean) {
        // "+" tapped before the dictionaries answered: wait for them (not forever) so the definitions are on the note. Group 2
        // (Google Translate by default) is only waited for while Group 1 has no definition: a slow translation must not hold
        // up a card that already has one.
        withTimeoutOrNull(LOOKUP_WAIT_MS) {
            val job = lookupJob ?: return@withTimeoutOrNull
            coroutineScope {
                val enough = async { _state.first { group1Ready && hasGroup1Definition(it) } }
                select<Unit> {
                    job.onJoin {}
                    enough.onAwait {}
                }
                enough.cancel()
            }
        }
        cutJob?.join()
        val s = _state.value
        val anki = deps.ankiPrefs()
        val word = s.word.trim().ifEmpty { normalizedSelection }
        val definition1 = definitionOf(s.group1.getOrNull(s.group1Index), s.def1Edit).second
        val definition2 = if (s.prefs.group2Enabled) definitionOf(s.group2.getOrNull(s.group2Index), s.def2Edit).second else ""
        // A card with no definition at all is no use: refused when every mapped definition field (Definition#2 only
        // with group 2 on) would stay empty. One of them is enough.
        val defFields = buildList {
            if (anki.fields.definition.isNotEmpty()) add(anki.fields.definition to definition1)
            if (s.prefs.group2Enabled && anki.fields.definition2.isNotEmpty()) add(anki.fields.definition2 to definition2)
        }
        if (defFields.isNotEmpty() && defFields.all { it.second.isBlank() }) {
            _events.trySend(MiningEvent.Message(noDefinitionMessage(word, defFields.map { it.first })))
            return
        }
        val translationNote = if (s.prefs.group2Enabled && s.group2Loading && s.def2Edit == null && anki.fields.definition2.isNotEmpty()) "Translation not attached: it was still being looked up" else null
        // A recording that can't be fetched never blocks the note: it is added without it and the reason is told.
        var pronNote: String? = null
        val pron = s.pron.selected?.let { s.pron.items.getOrNull(it) }
            ?.takeIf { anki.fields.pronunciation.isNotEmpty() && !s.pron.loading && s.pron.word == s.word }
        if (s.pron.enabled && anki.fields.pronunciation.isNotEmpty() && (s.pron.loading || s.pron.word != s.word)) {
            pronNote = "Pronunciation not attached: it was still being looked up"
        }
        val pronFile = if (pron == null) null else try {
            deps.downloadPron(pron)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pronNote = "Pronunciation not attached: ${(e.message ?: e.javaClass.simpleName).take(120)}"
            null
        }
        // "fängt … an" mined as "anfangen": the particle at the clause end is bolded too.
        val particle = if (!profile.await().language.hasSeparableVerbs) null else
            NoteBuilder.selectionRange(s.sentence, request.selection, request.selectionStart)
                ?.let { app.vsmobile.lang.SeparableVerbs.separatedParticle(word, request.selection, s.sentence, it.last + 1) }
        val draft = NoteDraft(
            bookId = request.book.id,
            bookTitle = request.book.title,
            sentence = NoteBuilder.formatSentence(s.sentence, request.selection, s.prefs.boldWord, s.prefs.capitalizeFirst, request.selectionStart, particle),
            word = word,
            definition1 = definition1,
            definition2 = definition2,
            clipFile = s.file,
            imageFile = null,
            tags = (
                s.tags.split(Regex("\\s+")).filter { it.isNotEmpty() } + NoteBuilder.bookTag(request.book.title) +
                    if (request.unverified) listOf(UNVERIFIED_TAG) else emptyList()
                ).distinct(),
            unverified = request.unverified,
            pronunciationFile = pronFile,
        )
        // The note keeps the book deck; at send time the outbox falls back to this profile's deck if Anki lacks it.
        val deck = resolveDeck(s.globalDeck, s.deckOverride)

        val conn = deps.connection()
        var unreachable = conn != Conn.CONNECTED
        if (!force && conn != Conn.DISABLED) {
            val note = NoteBuilder.build(draft, anki, deck, null, null, null, null)
            val dup = try {
                deps.outbox.checkDuplicate(note, anki.fields.word)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (dup == false) {
                _state.update { it.copy(duplicateWarning = true) }
                return
            }
            unreachable = dup == null
        }
        deps.outbox.enqueue(draft, anki, deck, allowDuplicate = force, profileId = profile.await().profileId)
        recordLookup(word)
        val text = when {
            conn == Conn.DISABLED -> "Saved \"$word\" — Anki is turned off"
            unreachable -> "Queued \"$word\" — Anki unreachable"
            else -> "Added \"$word\""
        }
        // Sent or about to be sent: the note can be looked up by its word. Not while Anki is off or unreachable.
        val browse = if (conn == Conn.CONNECTED && !unreachable && anki.fields.word.isNotEmpty()) sameWordQuery(anki.noteType, anki.fields.word, word) else null
        val notes = listOfNotNull(translationNote, pronNote)
        _events.trySend(MiningEvent.Close(if (notes.isNotEmpty()) "$text — ${notes.joinToString(" — ")}" else text, browse))
    }
}

/** How long "+" waits for dictionary lookups still running before adding without them. */
const val LOOKUP_WAIT_MS = 15_000L

/** Why "+" added nothing: [fields] are the mapped definition fields that would stay empty. */
fun noDefinitionMessage(word: String, fields: List<String>): String =
    "Not added: no definition found for \"$word\" (${fields.joinToString(", ")}). Try another dictionary or type one in Edit."

const val DECK_MISSING_MESSAGE = "Deck not found in Anki — using global deck until it exists"

/** (text shown for a result, definition HTML for the note). [edit] replaces both when the user typed over it. */
fun definitionOf(result: LookupResult?, edit: String?): Pair<String, String> {
    if (edit != null) return edit to escapeHtml(edit).replace("\r\n", "\n").replace("\n", "<br>")
    return when (result) {
        null -> "" to ""
        is LookupResult.Found -> {
            val html = result.definitions.joinToString("<br>") { it.html }
            app.vsmobile.dict.htmlToPlain(html) to html
        }
        is LookupResult.NotFound -> "No definition found in ${result.source}" to ""
        is LookupResult.NotInstalled -> "${result.source} is not installed" to ""
        is LookupResult.Unavailable -> "${result.source} unavailable: ${result.reason}" to ""
    }
}

/** The pattern's `@@@@` replaced by the URL-encoded word. */
fun webLookupUrl(pattern: String, word: String): String =
    pattern.replace("@@@@", java.net.URLEncoder.encode(word, "UTF-8").replace("+", "%20"))

/** `m:ss.s`, tenths truncated. */
fun formatClipTime(ms: Long): String {
    val t = ms.coerceAtLeast(0)
    return "${t / 60_000}:${"%02d".format(t / 1000 % 60)}.${t / 100 % 10}"
}

fun formatClipRange(startMs: Long, endMs: Long): String = "${formatClipTime(startMs)}–${formatClipTime(endMs)}"

/**
 * Stores (null/blank clears) a book's deck override. Returns the message to show: [DECK_MISSING_MESSAGE] when Anki
 * is reachable but lacks the deck (the override is stored anyway), an error text on failure, else null.
 * Callers run it on a scope that outlives their dialog.
 */
suspend fun saveBookDeck(dao: BookPrefsDao, bookId: String, deck: String?, deckNames: List<String>?): String? {
    val d = deck?.trim()?.takeIf { it.isNotEmpty() }
    return try {
        dao.upsert(BookPrefs(bookId, d))
        if (d != null && deckNames != null && d !in deckNames) DECK_MISSING_MESSAGE else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "Couldn't save deck: ${e.message ?: e.javaClass.simpleName}"
    }
}

/** Group 1's chosen definition (or the user's edit of it) has text for the note. */
internal fun hasGroup1Definition(s: MiningUiState): Boolean = definitionOf(s.group1.getOrNull(s.group1Index), s.def1Edit).second.isNotBlank()
