package app.vsmobile.ui.mining

import app.vsmobile.anki.NewNote
import app.vsmobile.data.BookPrefs
import app.vsmobile.data.BookPrefsDao
import app.vsmobile.dict.Definition
import app.vsmobile.dict.LookupResult
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.library.Book
import app.vsmobile.library.Chapter
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.mining.ClipResult
import app.vsmobile.mining.NoteDraft
import app.vsmobile.settings.AnkiPrefs
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.status.Conn
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
internal fun testProfile() = MiningProfile(app.vsmobile.lang.languageInfo("de"), "en", null)

class MiningViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun resetMain() = Dispatchers.resetMain()

    private data class LookupCall(val names: List<String>, val word: String, val useLemma: Boolean)
    private data class Enqueued(val draft: NoteDraft, val deck: String, val allowDuplicate: Boolean, val profileId: String? = null)

    private val book = Book("b1", "Testbuch", listOf(Chapter("c1", "content://x/c1.mp3", null, TranscriptStatus.READY)), null)
    private val request = MiningRequest(
        book, 0, "Er läuft schnell.", 1000, 2000, "läuft", listOf("Er", "läuft", "schnell"), maybePartial = false,
    )

    private val lookups = mutableListOf<LookupCall>()
    private val policiesSeen = mutableListOf<(String) -> LemmaPolicy>()
    private val lookupProfiles = mutableListOf<MiningProfile>()
    private var profileSource: suspend () -> MiningProfile = { testProfile() }
    private val cuts = mutableListOf<Pair<Long, Long>>()
    private val enqueued = mutableListOf<Enqueued>()
    private var cutBytes = 100L
    private var duplicate: Boolean? = true
    private var enqueueFailure: Exception? = null
    private var conn = Conn.CONNECTED
    private var lookupDelayMs = 0L
    /** Lookups that include one of these sources take a minute, like a translation that times out. */
    private var slowSources = emptySet<String>()
    private val deletedWords = mutableListOf<String>()
    private var deleteResult: Result<Int> = Result.success(1)
    private var miningPrefs = TRANSLATING.copy()
    private var processingCfg = MiningProcessing()
    private var headword: String? = "laufen"
    private val overrides = HashMap<String, String?>()
    private val recordedLookups = mutableListOf<String>()
    private var recordLookupFailure: Throwable? = null

    private val bookPrefs = object : BookPrefsDao {
        override suspend fun get(bookId: String) = if (bookId in overrides) BookPrefs(bookId, overrides[bookId]) else null
        override fun observe(bookId: String) = kotlinx.coroutines.flow.flowOf(null as BookPrefs?)
        override suspend fun upsert(prefs: BookPrefs) { overrides[prefs.bookId] = prefs.deckOverride }
    }

    private val freqCalls = mutableListOf<Triple<String, String, Boolean>>()
    private var freqRanks = mapOf<String, Int>()

    private var cutGate: java.util.concurrent.CountDownLatch? = null
    /** How many cuts have begun, including one still held at the gate. */
    private val cutStarts = java.util.concurrent.atomic.AtomicInteger()
    private var ankiPrefsValue = AnkiPrefs(fields = app.vsmobile.settings.FieldMap(pronunciation = "Pron"))
    private val pronCalls = mutableListOf<Triple<List<String>, String, LemmaPolicy>>()
    private var pronResult: suspend () -> app.vsmobile.pron.PronOutcome = { app.vsmobile.pron.PronOutcome(emptyList(), emptyList()) }
    private var pronDownload: suspend (app.vsmobile.pron.Pronunciation) -> File = { throw java.io.IOException("no download") }

    private fun vm(io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined, req: MiningRequest = request): MiningViewModel = MiningViewModel(
        req,
        MiningDeps(
            miningPrefs = { miningPrefs },
            processing = { processingCfg },
            profile = { profileSource() },
            ankiPrefs = { ankiPrefsValue },
            plainLemma = { _, w -> if (w == "läuft") "laufen" else null },
            pronounce = { _, enabled, word, policy -> pronCalls += Triple(enabled, word, policy); pronResult() },
            downloadPron = { pronDownload(it) },
            recordLookup = { _, w -> recordLookupFailure?.let { throw it }; recordedLookups += w },
            freqRank = { _, list, word, lemmatize -> freqCalls += Triple(list, word, lemmatize); if (word == "boom") throw java.io.IOException("db"); freqRanks[word] },
            lookup = { p, names, word, _, _: LemmaPolicy, useLemma, pf ->
                if (lookupDelayMs > 0) kotlinx.coroutines.delay(lookupDelayMs)
                if (names.any { it in slowSources }) kotlinx.coroutines.delay(60_000)
                policiesSeen += pf
                lookupProfiles += p
                lookups += LookupCall(names, word, useLemma)
                names.map { n ->
                    if (n == WIKTIONARY_SOURCE && headword != null) LookupResult.Found(n, listOf(Definition(headword!!, "to <i>run</i>")))
                    else if (n == app.vsmobile.dict.LingvaSource.NAME && headword != null) LookupResult.Found(n, listOf(Definition(word, "run")))
                    else if (n == WIKTIONARY_SOURCE || n == app.vsmobile.dict.LingvaSource.NAME) LookupResult.NotFound(n)
                    else LookupResult.NotInstalled(n)
                }
            },
            cut = { s: Long, e: Long, out: OutputStream ->
                cutStarts.incrementAndGet()
                cutGate?.await()
                cuts += s to e
                if (cutBytes > 0) out.write(ByteArray(cutBytes.toInt()))
                ClipResult(s, e, cutBytes)
            },
            outbox = object : MiningOutbox {
                override suspend fun enqueue(draft: NoteDraft, anki: AnkiPrefs, deck: String, allowDuplicate: Boolean, profileId: String?): Long {
                    enqueueFailure?.let { throw it }
                    enqueued += Enqueued(draft, deck, allowDuplicate, profileId)
                    return 1
                }
                override suspend fun checkDuplicate(note: NewNote, wordField: String) = duplicate
                override suspend fun deleteSameWord(model: String, wordField: String, word: String): Result<Int> { deletedWords += word; return deleteResult }
            },
            bookPrefs = bookPrefs,
            deckNames = { listOf("Global", "Other") },
            connection = { conn },
            lastSentNoteId = { 42L },
            openNote = { Result.success(Unit) },
            clipFile = File(tmp.root, "clips/current.mp3"),
            io = io,
            warn = { _, _ -> },
            appScope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined),
            cpu = Dispatchers.Unconfined,
        ),
    )

    @Test fun sessionUsesOneProfileEvenIfTheActiveProfileChanges() = runTest {
        var reads = 0
        val fr = MiningProfile(app.vsmobile.lang.languageInfo("fr"), "en", null)
        val pl = MiningProfile(app.vsmobile.lang.languageInfo("de"), "pl", null)
        profileSource = { if (reads++ == 0) fr else pl } // the "active profile" flips after the first read
        val vm = vm()
        advanceUntilIdle()
        vm.setUseLemma(false)
        advanceUntilIdle()
        assertEquals(1, reads)
        assertTrue(lookupProfiles.size >= 3)
        assertTrue(lookupProfiles.all { it === fr })
    }

    @Test fun theDeckIsKnownOnceTheSettingsAreRead() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertTrue(vm.state.value.deckKnown)
    }

    @Test fun addNoteTagsTheNoteWithTheSessionProfile() = runTest {
        var reads = 0
        profileSource = { MiningProfile(app.vsmobile.lang.languageInfo("de"), "en", null, profileId = if (reads++ == 0) "3" else "4") }
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertEquals("3", enqueued.single().profileId)
    }

    @Test fun frequencyRankFollowsTheWordField() = runTest {
        miningPrefs = TRANSLATING.copy(freqList = "L", lemmatizeFreq = false)
        freqRanks = mapOf("laufen" to 1200, "gehen" to 90000)
        val vm = vm()
        advanceUntilIdle()
        assertEquals(1200, vm.state.value.freqRank)
        assertEquals(Triple("L", "laufen", false), freqCalls.last())
        vm.setWord("gehen")
        advanceUntilIdle()
        assertEquals(90000, vm.state.value.freqRank)
        vm.setWord("unbekannt")
        advanceUntilIdle()
        assertNull(vm.state.value.freqRank)
    }

    @Test fun noFrequencyListMeansNoRankAndNoQuery() = runTest {
        freqRanks = mapOf("laufen" to 5)
        val vm = vm()
        advanceUntilIdle()
        assertNull(vm.state.value.freqRank)
        assertTrue(freqCalls.isEmpty())
    }

    @Test fun aFailingRankQueryHidesTheRank() = runTest {
        miningPrefs = TRANSLATING.copy(freqList = "L")
        freqRanks = mapOf("laufen" to 5)
        val vm = vm()
        advanceUntilIdle()
        assertEquals(5, vm.state.value.freqRank)
        vm.setWord("boom")
        advanceUntilIdle()
        assertNull(vm.state.value.freqRank)
    }

    @Test fun initialWordIsFirstLemmaAndToggleRerunsWithTheOriginal() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertEquals("laufen", vm.state.value.word)
        assertTrue(vm.state.value.useLemma)
        assertTrue(lookups.all { it.word == "läuft" && it.useLemma })

        vm.setUseLemma(false)
        advanceUntilIdle()
        assertEquals("läuft", vm.state.value.word)
        assertTrue(lookups.takeLast(2).all { it.word == "läuft" && !it.useLemma })
        assertTrue(lookups.takeLast(2).any { it.names == listOf(WIKTIONARY_SOURCE) })

        vm.setUseLemma(true)
        advanceUntilIdle()
        assertEquals("laufen", vm.state.value.word)
        assertTrue(lookups.takeLast(2).all { it.useLemma })
    }

    @Test fun preprocessingRulesRewriteTheTappedWordBeforeLookup() = runTest {
        processingCfg = MiningProcessing(rules = listOf(app.vsmobile.dict.PreprocessRule("ä", "a"), app.vsmobile.dict.PreprocessRule("(", "")))
        val vm = vm()
        advanceUntilIdle()
        assertTrue(lookups.isNotEmpty() && lookups.all { it.word == "lauft" })
        vm.setUseLemma(false)
        advanceUntilIdle()
        assertEquals("lauft", vm.state.value.word)
    }

    @Test fun definitionsAreProcessedPerSourceForDisplayAndNote() = runTest {
        processingCfg = MiningProcessing(perSource = mapOf(WIKTIONARY_SOURCE to app.vsmobile.dict.DictProcessing(mode = app.vsmobile.dict.DisplayMode.PLAINTEXT)))
        val vm = vm()
        advanceUntilIdle()
        assertEquals("to run", vm.state.value.definitionText(1))
        vm.addNote()
        advanceUntilIdle()
        assertEquals("to run", enqueued.single().draft.definition1)
    }

    @Test fun perSourcePolicyIsPassedToTheLookup() = runTest {
        processingCfg = MiningProcessing(perSource = mapOf(WIKTIONARY_SOURCE to app.vsmobile.dict.DictProcessing(policy = LemmaPolicy.ORIGINAL_ONLY)))
        vm()
        advanceUntilIdle()
        assertEquals(LemmaPolicy.ORIGINAL_ONLY, policiesSeen.first()(WIKTIONARY_SOURCE))
        assertEquals(LemmaPolicy.LEMMA_FIRST, policiesSeen.first()("other"))
    }

    @Test fun nudgeStartRecutsWithTheTrim() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertEquals(900L to 2100L, cuts.last()) // cue 1000..2000 with 100 ms padding
        vm.nudgeStart(-500)
        advanceUntilIdle()
        assertEquals(-500L, vm.state.value.trimStartMs)
        assertEquals(400L to 2100L, cuts.last())
        vm.nudgeEnd(500)
        advanceUntilIdle()
        assertEquals(400L to 2600L, cuts.last())
        assertNotNull(vm.state.value.file)
    }

    @Test fun deletingTheExistingNoteClearsTheDuplicateWarning() = runTest {
        duplicate = false
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertTrue(vm.state.value.duplicateWarning)
        vm.deleteExisting()
        advanceUntilIdle()
        assertEquals(listOf("laufen"), deletedWords)
        assertFalse(vm.state.value.duplicateWarning)
        assertEquals(MiningEvent.Message("Deleted \"laufen\" from Anki"), vm.events.first())
    }

    @Test fun aFailedDeleteKeepsTheWarningAndSaysWhy() = runTest {
        duplicate = false
        deleteResult = Result.failure(java.io.IOException("AnkiDroid is busy"))
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        vm.deleteExisting()
        advanceUntilIdle()
        assertTrue(vm.state.value.duplicateWarning)
        assertEquals(MiningEvent.Message("Couldn't delete: AnkiDroid is busy"), vm.events.first())
    }

    @Test fun anEmptyGroup1FallsBackToWiktionary() = runTest {
        miningPrefs = TRANSLATING.copy(group1 = emptyList())
        val vm = vm()
        advanceUntilIdle()
        assertEquals(GROUP1_FALLBACK_NOTICE, vm.state.value.group1Notice)
        assertEquals(WIKTIONARY_SOURCE, vm.state.value.group1.single().source)
    }

    @Test fun noDefinitionMeansNoNote() = runTest {
        headword = null // the dictionary has no entry
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertTrue(enqueued.isEmpty())
        assertEquals(MiningEvent.Message(noDefinitionMessage("laufen", listOf("Definition", "Definition#2"))), vm.events.first())
        assertFalse(vm.state.value.adding)
    }

    @Test fun aTypedDefinitionIsEnough() = runTest {
        headword = null
        val vm = vm()
        advanceUntilIdle()
        vm.setDef1("to run")
        vm.addNote()
        advanceUntilIdle()
        assertEquals("to run", enqueued.single().draft.definition1)
    }

    @Test fun oneGroupWithADefinitionIsEnough() = runTest {
        headword = null // group 1 finds nothing
        val vm = vm()
        advanceUntilIdle()
        vm.setDef2("run") // as if group 2 (Google Translate) had answered
        vm.addNote()
        advanceUntilIdle()
        assertEquals("", enqueued.single().draft.definition1)
        assertEquals("run", enqueued.single().draft.definition2)
    }

    @Test fun addingBeforeTheLookupFinishesWaitsForTheDefinitions() = runTest {
        lookupDelayMs = 3_000
        val vm = vm()
        vm.addNote()
        advanceUntilIdle()
        assertEquals("to <i>run</i>", enqueued.single().draft.definition1)
    }

    @Test fun addingWhileOnlyTheTranslationIsLoadingDoesNotWaitForIt() = runTest {
        slowSources = setOf(app.vsmobile.dict.LingvaSource.NAME)
        val vm = vm()
        runCurrent()
        assertTrue(vm.state.value.group2Loading)
        vm.addNote()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("to <i>run</i>", enqueued.single().draft.definition1)
        assertEquals("", enqueued.single().draft.definition2)
        val close = vm.events.first() as MiningEvent.Close
        assertTrue(close.text, close.text!!.contains("Translation not attached"))
    }

    @Test fun addNoteEnqueuesTheFormattedDraft() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        val e = enqueued.single()
        assertEquals("Er <b>läuft</b> schnell.", e.draft.sentence)
        assertEquals(listOf("vocabsieve", "Testbuch"), e.draft.tags)
        assertEquals("laufen", e.draft.word)
        assertEquals("to <i>run</i>", e.draft.definition1)
        assertEquals(vm.state.value.file, e.draft.clipFile)
        assertFalse(e.allowDuplicate)
        // Added while connected: the event carries the search that finds the note, for "View in Anki".
        assertEquals(MiningEvent.Close("Added \"laufen\"", "\"note:${AnkiPrefs().noteType}\" \"Word:laufen\""), vm.events.first())
    }

    @Test fun editedDefinitionIsEscapedWithLineBreaks() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.setDef1("a < b\nsecond")
        vm.addNote()
        advanceUntilIdle()
        assertEquals("a &lt; b<br>second", enqueued.single().draft.definition1)
    }

    @Test fun duplicateWarnsThenForceAddsWithAllowDuplicate() = runTest {
        duplicate = false
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertTrue(vm.state.value.duplicateWarning)
        assertTrue(enqueued.isEmpty())
        vm.addNote(force = true)
        advanceUntilIdle()
        assertTrue(enqueued.single().allowDuplicate)
        assertFalse(vm.state.value.duplicateWarning)
    }

    @Test fun unknownDuplicateStatusQueuesWithTheUnreachableMessage() = runTest {
        duplicate = null
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertEquals(1, enqueued.size)
        assertEquals(MiningEvent.Close("Queued \"laufen\" \u2014 Anki unreachable"), vm.events.first())
    }

    @Test fun allGroup1NotInstalledFallsBackToWiktionary() = runTest {
        val vm = vm()
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals(GROUP1_FALLBACK_NOTICE, s.group1Notice)
        assertEquals("No Group 1 dictionary installed yet (import local dictionaries in Settings) \u2014 showing Wiktionary (English)", s.group1Notice)
        assertEquals(listOf(WIKTIONARY_SOURCE), s.group1.map { it.source })
        assertEquals(MiningPrefs().group1, lookups.first().names)
        assertEquals(listOf(WIKTIONARY_SOURCE), lookups.first { it.names.size == 1 && it.names[0] == WIKTIONARY_SOURCE }.names)
    }

    @Test fun failedClipIsNoClipAndTheNoteIsAddedWithoutAudio() = runTest {
        cutBytes = 0
        val vm = vm()
        advanceUntilIdle()
        assertNull(vm.state.value.file)
        assertEquals("Couldn't cut audio clip", vm.state.value.clipError)
        assertFalse(File(tmp.root, "clips/current.mp3").exists())
        vm.playClip()
        assertEquals(0, vm.state.value.playRequest)
        vm.addNote()
        advanceUntilIdle()
        assertNull(enqueued.single().draft.clipFile)
    }

    @Test fun enqueueFailureShowsTheErrorAndKeepsTheSheetOpen() = runTest {
        enqueueFailure = IllegalStateException("disk full")
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertEquals(MiningEvent.Message("Couldn't save note: disk full"), vm.events.first())
        assertFalse(vm.state.value.adding)
    }

    @Test fun theBookDeckIsKeptOnTheNoteEvenIfAnkiLacksIt() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.setDeckOverride("Nope::Deck")
        advanceUntilIdle()
        assertEquals("Nope::Deck", overrides["b1"])
        assertEquals(MiningEvent.Message(DECK_MISSING_MESSAGE), vm.events.first())
        vm.addNote()
        advanceUntilIdle()
        assertEquals("Nope::Deck", enqueued.single().deck) // the outbox falls back to the global deck when sending
    }

    @Test fun knownBookDeckIsUsed() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.setDeckOverride("Other")
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertEquals("Other", enqueued.single().deck)
    }

    private suspend fun awaitReal(cond: () -> Boolean) = kotlinx.coroutines.withContext(Dispatchers.Default) {
        kotlinx.coroutines.withTimeout(5_000) { while (!cond()) kotlinx.coroutines.delay(10) }
    }

    @Test fun addNoteDuringTheFirstCutWaitsForTheClip() = runTest {
        cutGate = java.util.concurrent.CountDownLatch(1)
        val vm = vm(io = Dispatchers.IO)
        vm.addNote()
        cutGate!!.countDown()
        awaitReal { enqueued.isNotEmpty() }
        assertNotNull(enqueued.single().draft.clipFile)
    }

    @Test fun nudgeDuringTheFirstCutDoesNotRunTwoCutsAtOnce() = runTest {
        cutGate = java.util.concurrent.CountDownLatch(1)
        val vm = vm(io = Dispatchers.IO)
        awaitReal { cutStarts.get() == 1 } // a cut cancelled before it begins never runs at all
        vm.nudgeStart(-500)
        cutGate!!.countDown()
        awaitReal { cuts.size >= 2 }
        awaitReal { vm.state.value.trimStartMs == -500L && vm.state.value.file != null }
        assertEquals(400L to 2100L, cuts.last())
    }

    @Test fun clearWaitsForARunningCutBeforeDeletingTheClip() = runTest {
        cutGate = java.util.concurrent.CountDownLatch(1)
        val vm = vm(io = Dispatchers.IO)
        vm.clear()
        cutGate!!.countDown()
        kotlinx.coroutines.withContext(Dispatchers.Default) { kotlinx.coroutines.withTimeout(5_000) { vm.events.first() } }
        assertFalse(File(tmp.root, "clips/current.mp3").exists())
    }

    @Test fun saveBookDeckStoresTheOverrideAndFlagsAMissingDeck() = runTest {
        assertNull(saveBookDeck(bookPrefs, "b1", " Other ", listOf("Other")))
        assertEquals("Other", overrides["b1"])
        assertEquals(DECK_MISSING_MESSAGE, saveBookDeck(bookPrefs, "b1", "Nope", listOf("Other")))
        assertEquals("Nope", overrides["b1"])
        assertNull(saveBookDeck(bookPrefs, "b1", null, null))
        assertNull(overrides["b1"])
    }

    @Test fun clipRangeFormat() {
        assertEquals("0:00.0\u20130:02.5", formatClipRange(0, 2500))
        assertEquals("1:05.9\u201312:00.0", formatClipRange(65_950, 720_000))
    }

    @Test fun webLookupEncodesTheWord() {
        assertEquals("https://x/wiki/gro%C3%9F#German", webLookupUrl("https://x/wiki/@@@@#German", "groß"))
    }

    // ---- Task 7: selection, bookmarks, mine-this-moment ----

    @Test fun multiWordSelectionPrefillsTheWordAndTurnsLemmaOff() = runTest {
        val sel = request.copy(selection = "läuft schnell")
        val vm = vm(req = sel)
        advanceUntilIdle()
        assertEquals("läuft schnell", vm.state.value.word)
        assertFalse(vm.state.value.useLemma)
        assertTrue(lookups.isNotEmpty() && lookups.all { it.word == "läuft schnell" && !it.useLemma })
    }

    @Test fun cjkProfileTurnsLemmaOffAndUsesThePrefilledDictionaryForm() = runTest {
        profileSource = { MiningProfile(app.vsmobile.lang.languageInfo("ja"), "en", null) }
        val vm = vm(req = request.copy(sentence = "昨日りんごを食べました", selection = "食べました", prefilledWord = "食べる"))
        advanceUntilIdle()
        assertEquals("食べる", vm.state.value.word)
        assertFalse(vm.state.value.useLemma)
        assertTrue(lookups.isNotEmpty() && lookups.all { it.word == "食べる" && !it.useLemma })
    }

    @Test fun cjkProfileWithoutAPrefilledWordUsesTheSpan() = runTest {
        profileSource = { MiningProfile(app.vsmobile.lang.languageInfo("zh"), "en", null) }
        val vm = vm(req = request.copy(sentence = "我喜欢学习中文", selection = "学习"))
        advanceUntilIdle()
        assertEquals("学习", vm.state.value.word)
        assertFalse(vm.state.value.useLemma)
        assertTrue(lookups.isNotEmpty() && lookups.all { it.word == "学习" && !it.useLemma })
    }

    @Test fun theDraftBoldsTheTappedOccurrenceBySelectionStart() = runTest {
        val vm = vm(req = request.copy(sentence = "学生は学校へ", selection = "学", selectionStart = 3))
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertEquals("学生は<b>学</b>校へ", enqueued.single().draft.sentence)
    }

    @Test fun emptySelectionLeavesTheWordBlankAndSkipsLookups() = runTest {
        val vm = vm(req = request.copy(selection = ""))
        advanceUntilIdle()
        assertEquals("", vm.state.value.word)
        assertTrue(lookups.isEmpty())
        assertFalse(vm.state.value.group1Loading)
        assertFalse(vm.state.value.group2Loading)
    }

    @Test fun unverifiedRequestAddsTheTagOnceAndKeepsTheOthers() = runTest {
        val vm = vm(req = request.copy(unverified = true))
        advanceUntilIdle()
        vm.setTags("vocabsieve extra")
        vm.addNote(force = true)
        advanceUntilIdle()
        assertEquals(listOf("vocabsieve", "extra", "Testbuch", "vs-unverified"), enqueued.single().draft.tags)
    }

    @Test fun emptySentenceMomentStillCutsItsClipFromTheCueRange() = runTest {
        val moment = request.copy(sentence = "", selection = "", cueStartMs = 0, cueEndMs = 5_000, unverified = true)
        val vm = vm(req = moment)
        advanceUntilIdle()
        assertEquals(0L to 5_100L, cuts.last()) // start clamped at 0
        assertNotNull(vm.state.value.file)
        vm.setSentence("Hallo")
        vm.setDef1("hello") // nothing was looked up: the definitions are typed in
        vm.setDef2("hi")
        vm.addNote(force = true)
        advanceUntilIdle()
        assertNotNull(enqueued.single().draft.clipFile)
    }
    // ---- pronunciation ----

    private fun pr(id: String) = app.vsmobile.pron.Pronunciation("Forvo", "Forvo · $id", "https://x/$id.ogg", "ogg")
    private fun found(vararg ids: String) = app.vsmobile.pron.PronOutcome(ids.map(::pr), emptyList())

    @Test fun noEnabledSourceMeansNoPronunciationRowAndNoQuery() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertFalse(vm.state.value.pron.enabled)
        assertTrue(pronCalls.isEmpty())
    }

    @Test fun enabledSourcesAreQueriedWithTheWordAndPolicyAndTheFirstResultIsSelected() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"), pronPolicy = LemmaPolicy.ORIGINAL_FIRST)
        pronResult = { found("a", "b") }
        val vm = vm()
        advanceUntilIdle()
        assertEquals(Triple(listOf("Forvo"), "laufen", LemmaPolicy.ORIGINAL_FIRST), pronCalls.last())
        val pron = vm.state.value.pron
        assertTrue(pron.enabled)
        assertEquals(listOf("a", "b"), pron.items.map { it.url.substringAfterLast('/').substringBefore('.') })
        assertEquals(0, pron.selected)
        assertFalse(pron.loading)
        vm.setWord("gehen")
        advanceUntilIdle()
        assertEquals("gehen", pronCalls.last().second)
    }

    @Test fun tappingAChipSelectsAndPlaysItAndNoneClearsTheSelection() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a", "b") }
        val vm = vm()
        advanceUntilIdle()
        vm.playPronunciation(1)
        assertEquals(1, vm.state.value.pron.selected)
        assertEquals("https://x/b.ogg", vm.state.value.pron.playUrl)
        assertEquals(1, vm.state.value.pron.playRequest)
        vm.selectNoPronunciation()
        assertNull(vm.state.value.pron.selected)
    }

    @Test fun aFailingLookupStaysInTheRowAndAddNoteStillWorks() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { throw java.io.IOException("offline") }
        val vm = vm()
        advanceUntilIdle()
        assertTrue(vm.state.value.pron.statuses.single().contains("offline"))
        assertTrue(vm.state.value.pron.items.isEmpty())
        vm.addNote()
        advanceUntilIdle()
        assertEquals(1, enqueued.size)
        assertNull(enqueued.single().draft.pronunciationFile)
    }

    @Test fun addNoteDownloadsTheSelectedPronunciationIntoTheDraft() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a", "b") }
        val file = tmp.newFile("pron.ogg")
        val asked = mutableListOf<String>()
        pronDownload = { asked += it.url; file }
        val vm = vm()
        advanceUntilIdle()
        vm.playPronunciation(1)
        vm.addNote()
        advanceUntilIdle()
        assertEquals(listOf("https://x/b.ogg"), asked)
        assertEquals(file, enqueued.single().draft.pronunciationFile)
    }

    @Test fun flagsAnUnmappedPronunciationFieldOnlyWhenSourcesAreEnabled() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        ankiPrefsValue = AnkiPrefs()
        val unmapped = vm()
        advanceUntilIdle()
        assertTrue(unmapped.state.value.pron.fieldUnmapped)
        ankiPrefsValue = AnkiPrefs(fields = app.vsmobile.settings.FieldMap(pronunciation = "Pron"))
        val mapped = vm()
        advanceUntilIdle()
        assertFalse(mapped.state.value.pron.fieldUnmapped)
    }

    @Test fun anUnmappedPronunciationFieldDownloadsNothing() = runTest {
        ankiPrefsValue = AnkiPrefs()
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a") }
        pronDownload = { error("must not download") }
        val vm = vm()
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertNull(enqueued.single().draft.pronunciationFile)
    }

    @Test fun aWordChangeClearsTheRowAndAddBeforeTheNewLookupAttachesNothing() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a") }
        var downloads = 0
        pronDownload = { downloads++; tmp.newFile() }
        val vm = vm()
        advanceUntilIdle()
        assertEquals(0, vm.state.value.pron.selected)
        pronResult = { kotlinx.coroutines.awaitCancellation() } // the new word's recordings never arrive
        vm.setWord("zurückkommen")
        assertTrue(vm.state.value.pron.loading)
        assertTrue(vm.state.value.pron.items.isEmpty())
        assertNull(vm.state.value.pron.selected)
        vm.addNote()
        advanceUntilIdle() // "+" waits for the dictionaries, not for the recordings
        assertNull(enqueued.single().draft.pronunciationFile)
        assertEquals(0, downloads)
        val close = vm.events.first() as MiningEvent.Close
        assertTrue(close.text, close.text!!.contains("Pronunciation not attached: it was still being looked up"))
    }

    @Test fun aRecordingForAnotherWordIsNeverAttached() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a") }
        pronDownload = { error("must not download") }
        val vm = vm()
        advanceUntilIdle()
        vm.playPronunciation(0)
        pronResult = { kotlinx.coroutines.awaitCancellation() } // the new word's recordings never arrive
        vm.setWord("gehen") // the row is cleared at once; the new lookup has not finished
        vm.addNote()
        advanceUntilIdle() // "+" waits for the dictionaries, not for the recordings
        assertNull(enqueued.single().draft.pronunciationFile)
    }

    @Test fun aFailedPreviewIsShownInTheRow() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a") }
        val vm = vm()
        advanceUntilIdle()
        vm.pronPlayFailed("Source error")
        assertEquals("Can't play: Source error", vm.state.value.pron.playError)
        vm.playPronunciation(0)
        assertNull(vm.state.value.pron.playError)
    }

    @Test fun noneSelectedDownloadsNothing() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a") }
        pronDownload = { error("must not download") }
        val vm = vm()
        advanceUntilIdle()
        vm.selectNoPronunciation()
        vm.addNote()
        advanceUntilIdle()
        assertNull(enqueued.single().draft.pronunciationFile)
    }

    @Test fun aDownloadFailureAddsTheNoteWithoutItAndSaysWhy() = runTest {
        miningPrefs = TRANSLATING.copy(pronSources = listOf("Forvo"))
        pronResult = { found("a") }
        pronDownload = { throw java.io.IOException("HTTP 403") }
        val vm = vm()
        val events = mutableListOf<MiningEvent>()
        val job = launch(Dispatchers.Unconfined) { vm.events.collect { events += it } }
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        job.cancel()
        assertNull(enqueued.single().draft.pronunciationFile)
        val close = events.filterIsInstance<MiningEvent.Close>().single()
        assertTrue(close.text, close.text!!.contains("Pronunciation not attached: HTTP 403"))
    }

    // ---- lookups recorded for word tracking ----

    private fun requestFor(selection: String) = request.copy(selection = selection)

    @Test fun openingOnASingleWordRecordsItOnce() = runTest {
        vm(req = requestFor("Häuser"))
        advanceUntilIdle()
        assertEquals(listOf("Häuser"), recordedLookups)
    }

    @Test fun aMultiWordOrEmptySelectionRecordsNothing() = runTest {
        vm(req = requestFor("Er läuft"))
        vm(req = requestFor(""))
        advanceUntilIdle()
        assertTrue(recordedLookups.isEmpty())
    }

    @Test fun aCjkProfileRecordsNoLookups() = runTest {
        profileSource = { MiningProfile(app.vsmobile.lang.languageInfo("ja"), "en", null) }
        val vm = vm(req = requestFor("食べる"))
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertTrue(recordedLookups.isEmpty())
    }

    @Test fun addingAfterChangingTheWordRecordsTheFinalWordToo() = runTest {
        val vm = vm(req = requestFor("Häuser"))
        advanceUntilIdle()
        vm.setWord("Haus")
        advanceUntilIdle()
        vm.addNote()
        advanceUntilIdle()
        assertEquals(listOf("Häuser", "Haus"), recordedLookups)
    }

    @Test fun addingWithTheSameWordDoesNotRecordItAgain() = runTest {
        val vm = vm(req = requestFor("Häuser"))
        advanceUntilIdle()
        vm.setWord("Häuser")
        vm.addNote()
        advanceUntilIdle()
        assertEquals(listOf("Häuser"), recordedLookups)
    }

    @Test fun aMultiWordFinalWordIsNotRecorded() = runTest {
        val vm = vm(req = requestFor("Häuser"))
        advanceUntilIdle()
        vm.setWord("das Haus")
        vm.addNote()
        advanceUntilIdle()
        assertEquals(listOf("Häuser"), recordedLookups)
    }

    @Test fun closingTheSheetAtOnceStillRecordsTheOpeningLookup() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        profileSource = { gate.await(); testProfile() }
        val vm = vm(req = requestFor("Häuser"))
        vm.viewModelScope.cancel() // the sheet is gone before the profile is even read
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("Häuser"), recordedLookups)
    }

    @Test fun aFailingRecordLookupChangesNothingInTheSheet() = runTest {
        val control = vm(req = requestFor("Häuser"))
        advanceUntilIdle()
        recordLookupFailure = IllegalStateException("word table")
        val vm = vm(req = requestFor("Häuser"))
        advanceUntilIdle()
        assertEquals(control.state.value.word, vm.state.value.word)
        assertTrue(vm.state.value.group1.isNotEmpty())
        vm.addNote()
        advanceUntilIdle()
        assertEquals(1, enqueued.size)
        assertFalse(vm.state.value.adding)
    }

    @Test fun aBookRequestCutsNothingAndAddsTheNoteWithoutAClip() = runTest {
        val vm = vm(req = request.copy(book = Book("e1", "Momo", emptyList(), null, epubUri = "content://x/momo.epub"), textOnly = true))
        advanceUntilIdle()
        assertTrue(cuts.isEmpty())
        assertNull(vm.state.value.clipError)
        vm.nudgeStart(500)
        advanceUntilIdle()
        assertTrue(cuts.isEmpty())
        vm.addNote()
        advanceUntilIdle()
        assertNull(enqueued.single().draft.clipFile)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MiningViewModelFixesTest {
    @get:Rule val tmp = TemporaryFolder()
    @Before fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun resetMain() = Dispatchers.resetMain()

    private val book = Book("b1", "Testbuch", listOf(Chapter("c1", "content://x/c1.mp3", null, TranscriptStatus.READY)), null)
    private val request = MiningRequest(
        book, 0, "Er kommt heute Abend nach Hause zurück.", 1000, 2000, "kommt",
        listOf("Er", " ", "kommt", " ", "heute"), maybePartial = false,
    )
    private var headword: String? = "zurückkommen"
    private val enqueued = mutableListOf<NoteDraft>()
    private val cuts = mutableListOf<Pair<Long, Long>>()
    private var cutGate: java.util.concurrent.CountDownLatch? = null
    private var ankiPrefsValue = AnkiPrefs(fields = app.vsmobile.settings.FieldMap(pronunciation = "Pron"))
    private val pronCalls = mutableListOf<Triple<List<String>, String, LemmaPolicy>>()
    private var pronResult: suspend () -> app.vsmobile.pron.PronOutcome = { app.vsmobile.pron.PronOutcome(emptyList(), emptyList()) }
    private var pronDownload: suspend (app.vsmobile.pron.Pronunciation) -> File = { throw java.io.IOException("no download") }
    private var enqueueGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    private fun vm(req: MiningRequest = request) = MiningViewModel(
        req,
        MiningDeps(
            miningPrefs = { TRANSLATING },
            profile = { testProfile() },
            ankiPrefs = { ankiPrefsValue },
            plainLemma = { _, w -> if (w == "kommt") "kommen" else null },
            lookup = { _, names, _, _, _, _, _ ->
                names.map { n ->
                    if (n == WIKTIONARY_SOURCE && headword != null) LookupResult.Found(n, listOf(Definition(headword!!, "d")))
                    else if (n == app.vsmobile.dict.LingvaSource.NAME && headword != null) LookupResult.Found(n, listOf(Definition(headword!!, "run")))
                    else if (n == WIKTIONARY_SOURCE || n == app.vsmobile.dict.LingvaSource.NAME) LookupResult.NotFound(n)
                    else LookupResult.NotInstalled(n)
                }
            },
            cut = { s: Long, e: Long, out: OutputStream -> cutGate?.await(); cuts += s to e; out.write(ByteArray(10)); ClipResult(s, e, 10) },
            outbox = object : MiningOutbox {
                override suspend fun enqueue(draft: NoteDraft, anki: AnkiPrefs, deck: String, allowDuplicate: Boolean, profileId: String?): Long {
                    enqueueGate?.await()
                    enqueued += draft
                    return 1
                }
                override suspend fun checkDuplicate(note: NewNote, wordField: String) = true
            },
            bookPrefs = object : BookPrefsDao {
                override suspend fun get(bookId: String): BookPrefs? = null
                override fun observe(bookId: String) = kotlinx.coroutines.flow.flowOf(null as BookPrefs?)
                override suspend fun upsert(prefs: BookPrefs) {}
            },
            deckNames = { listOf("Global") },
            connection = { Conn.CONNECTED },
            lastSentNoteId = { null },
            openNote = { Result.success(Unit) },
            clipFile = File(tmp.root, "clips/current.mp3"),
            io = Dispatchers.Unconfined,
            appScope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined),
        ),
    )

    @Test fun wordIsTheFoundHeadwordWhenItDiffersFromThePlainLemma() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertEquals("zurückkommen", vm.state.value.word)
    }

    @Test fun wordFallsBackToThePlainLemmaWhenNothingIsFound() = runTest {
        headword = null
        val vm = vm()
        advanceUntilIdle()
        assertEquals("kommen", vm.state.value.word)
    }

    @Test fun typedWordIsNotReplacedByTheHeadword() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.setWord("Hause")
        advanceUntilIdle()
        assertEquals("Hause", vm.state.value.word)
    }

    @Test fun nudgesAreIgnoredWhileAdding() = runTest {
        val vm = vm()
        advanceUntilIdle()
        val before = cuts.size
        enqueueGate = kotlinx.coroutines.CompletableDeferred()
        vm.addNote(force = true)
        assertTrue(vm.state.value.adding)
        vm.nudgeStart(-500)
        vm.nudgeEnd(500)
        advanceUntilIdle()
        assertEquals(0L, vm.state.value.trimStartMs)
        assertEquals(0L, vm.state.value.trimEndMs)
        assertEquals(before, cuts.size)
        enqueueGate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, enqueued.size)
    }
}

/** The defaults with Google Translate in group 2, as a user who added it has them. */
private val TRANSLATING = MiningPrefs(group2 = listOf("Google Translate"), group2Enabled = true)
