package app.vsmobile.tracking

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AnkiRefresh
import app.vsmobile.data.AppDatabase
import app.vsmobile.lang.LemmatizerRegistry
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.ColourBy
import app.vsmobile.settings.Profile
import app.vsmobile.settings.ProfileStore
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.transcript.Cue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

class AnkiStateTest {
    private fun r(mt: Int = 0, mc: Int = 0, yt: Int = 0, yc: Int = 0, seen: Int = 0, lookups: Int = 0) =
        WordRecord(seen = seen, lookups = lookups, matureTgt = mt, matureCtx = mc, youngTgt = yt, youngCtx = yc)

    @Test fun ownMatureNoteIsKnown() = assertEquals(WordState.KNOWN, ankiState(r(mt = 1)))
    @Test fun ownYoungNoteIsLearningEvenWithMatureContext() = assertEquals(WordState.LEARNING, ankiState(r(yt = 1, mc = 5)))
    @Test fun ownMatureAndYoungIsKnown() = assertEquals(WordState.KNOWN, ankiState(r(mt = 1, yt = 2)))
    @Test fun matureContextAloneIsKnown() = assertEquals(WordState.KNOWN, ankiState(r(mc = 1)))
    @Test fun youngContextAloneIsLearning() = assertEquals(WordState.LEARNING, ankiState(r(yc = 1)))
    @Test fun matureContextBeatsYoungContext() = assertEquals(WordState.KNOWN, ankiState(r(mc = 1, yc = 3)))
    @Test fun seenAndLookedUpOnlyIsUnknown() = assertEquals(WordState.UNKNOWN, ankiState(r(seen = 99, lookups = 9)))
    @Test fun newNoteIsLearningNotUnknown() = assertEquals(WordState.LEARNING, ankiState(WordRecord(newTgt = 1, matureCtx = 5)))
    @Test fun newContextAloneIsLearning() = assertEquals(WordState.LEARNING, ankiState(WordRecord(newCtx = 1)))
    @Test fun matureContextBeatsNewContext() = assertEquals(WordState.KNOWN, ankiState(WordRecord(matureCtx = 1, newCtx = 1)))
    @Test fun inScoreModeANewNoteIsLearningButGivesNoPoints() {
        assertEquals(WordState.LEARNING, wordState(WordRecord(newTgt = 9), ScoreWeights(), 1))
        assertEquals(0L, wordScore(WordRecord(newTgt = 9, newCtx = 9), ScoreWeights()))
    }
    @Test fun noRecordIsUnknown() = assertEquals(WordState.UNKNOWN, ankiState(null))
}

@RunWith(RobolectricTestRunner::class)
class WordStatesTest {
    private val files = mutableListOf<File>()
    private val dbs = mutableListOf<AppDatabase>()
    private val scopes = mutableListOf<CoroutineScope>()

    @After fun tearDown() {
        scopes.forEach { it.cancel() }
        dbs.forEach { it.close() }
        files.forEach { it.deleteRecursively() }
    }

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val cues = listOf(Cue(0, 1000, "Das Haus ist tragisch.", false), Cue(1000, 2000, "Haus und Hund", false))

    private inner class Rig(lemmatizers: LemmatizerRegistry? = null) {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build().also { dbs += it }
        val store = TrackingStore(db) { 0L }
        val file = File.createTempFile("wst", ".preferences_pb").also { it.delete(); files += it }
        val ds = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + Job()).also { scopes += it }, produceFile = { file })
        val profiles = ProfileStore(ds)

        /** Lets the profile flow trail behind the settings flow, as two DataStore reads can. */
        @Volatile var profileLagMs = 0L
        private val laggedProfiles = ProfileStore(object : DataStore<Preferences> {
            override val data = ds.data.onEach { if (profileLagMs > 0) delay(profileLagMs) }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = ds.updateData(transform)
        })
        /** The next read of the settings fails once, as a DataStore read can. */
        @Volatile var failSettingsOnce = false
        val settings = TrackingSettings(object : DataStore<Preferences> {
            override val data = ds.data.onEach { if (failSettingsOnce) { failSettingsOnce = false; throw java.io.IOException("settings read") } }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = ds.updateData(transform)
        })
        val anki = AnkiSettings(ds)
        val cognateDir = java.nio.file.Files.createTempDirectory("cognates").toFile().also { files += it }
        val cognates = Cognates(cognateDir, object : app.vsmobile.dict.HttpStream {
            override suspend fun open(url: String, timeoutMs: Int) = app.vsmobile.dict.StreamResponse(200, java.io.File(COGNATE_LISTS, url.substringAfterLast('/')).inputStream())
        })
        val keysCalls = mutableListOf<String>()
        val keyLookups = java.util.concurrent.atomic.AtomicInteger()
        val logged = mutableListOf<Throwable>()
        var keysFailure: Throwable? = null
        val states = WordStates(
            store, settings, anki, laggedProfiles,
            keysFor = { l ->
                keysCalls += l
                keysFailure?.let { throw it }
                object : WordKeys(languageInfo(l), lemmatizers?.forLanguage(l)) {
                    override suspend fun key(word: String): String? { keyLookups.incrementAndGet(); return super.key(word) }
                }
            },
            cognates = cognates,
            dispatcher = Dispatchers.Default,
            log = { _, e -> logged += e },
            retryAfterMs = 100,
        )
        val out = Channel<WordColours?>(Channel.UNLIMITED)
        val scope = CoroutineScope(Dispatchers.Default + Job()).also { scopes += it }

        fun collect(c: List<Cue> = cues) { scope.launch { states.forCues(c).collect { out.send(it) } } }
        suspend fun next(): WordColours? = withTimeout(10_000) { out.receive() }

        /** The latest emission once nothing more arrives for a moment. */
        suspend fun settle(): WordColours? {
            var last = next()
            while (true) {
                delay(400)
                val r = out.tryReceive()
                if (!r.isSuccess) return last
                last = r.getOrNull() // a null that was emitted is a result too
            }
        }

        suspend fun expectNoEmission() {
            delay(500)
            assertTrue("unexpected emission", out.tryReceive().isFailure)
        }

        suspend fun refreshed(profileId: String = "1", source: String = "de\nq", vararg w: Pair<String, WordRecord>) {
            store.replaceAnki(AnkiRefresh(profileId, 0, 1, 1, source), w.toMap())
        }
    }

    @Test fun ankiModeIsNullBeforeTheFirstRefreshThenColoursByCards() = runBlocking {
        val r = Rig()
        r.collect()
        assertNull(r.next())
        r.refreshed(w = arrayOf("haus" to WordRecord(matureTgt = 1), "hund" to WordRecord(youngTgt = 1)))
        val m = r.next()!!.states
        assertEquals(WordState.KNOWN, m["Haus"])
        assertEquals(WordState.LEARNING, m["Hund"])
        assertEquals(WordState.UNKNOWN, m["tragisch"])
        assertEquals(WordState.UNKNOWN, m["Das"])
    }

    @Test fun ankiModeUsesStoredDataEvenWithAnkiDisabledAndIgnoresScoreSettings() = runBlocking {
        val r = Rig()
        r.anki.setEnabled(false)
        r.refreshed(w = arrayOf("haus" to WordRecord(matureTgt = 1, seen = 500), "hund" to WordRecord(seen = 500, lookups = 3)))
        r.collect()
        val m = r.settle()!!.states
        assertEquals(WordState.KNOWN, m["Haus"])
        assertEquals(WordState.UNKNOWN, m["Hund"])
        r.settings.update { it.copy(threshold = 1, cognateThreshold = 1) }
        assertEquals(m, r.settle()!!.states)
    }

    @Test fun switchingColourByEmitsAgain() = runBlocking {
        val r = Rig()
        r.refreshed()
        r.store.recordLookup("de", "hund")
        r.collect()
        assertEquals(WordState.UNKNOWN, r.settle()!!.states["Hund"])
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        assertEquals(WordState.LEARNING, r.settle()!!.states["Hund"])
    }

    @Test fun nullWhenColoursAreOff() = runBlocking {
        val r = Rig()
        r.refreshed()
        r.settings.update { it.copy(colours = false) }
        r.collect()
        assertNull(r.settle())
    }

    @Test fun wordsWithoutSpacesBetweenThemAreColouredByTheirPlace() = runBlocking {
        val r = Rig(lemmatizers = LemmatizerRegistry { ctx.assets.open(it) })
        r.profiles.create("Japanese", "ja", switchTo = true)
        r.refreshed("2", "ja\nq", "学校" to WordRecord(matureTgt = 1), "食べる" to WordRecord(youngTgt = 1))
        val text = "学校で食べました。"
        r.collect(listOf(Cue(0, 1000, text, false)))
        val colours = r.settle()!!
        assertEquals(emptyMap<String, WordState>(), colours.states)
        val places = colours.places.getValue(text)
        // Both characters of the known word, every character of the inflected one, and the particle between them.
        assertEquals(listOf(WordState.KNOWN, WordState.KNOWN), listOf(places[0], places[1]))
        assertEquals(WordState.UNKNOWN, places[2])
        assertEquals(List(5) { WordState.LEARNING }, (3..7).map { places[it] })
        assertNull(places[8])
    }

    @Test fun bothSyllablesOfAVietnameseWordHaveItsColour() = runBlocking {
        val r = Rig(lemmatizers = LemmatizerRegistry { ctx.assets.open(it) })
        r.profiles.create("Vietnamese", "vi", switchTo = true)
        r.refreshed("2", "vi\nq", "sinh viên" to WordRecord(matureTgt = 1))
        val text = "Tôi là sinh viên."
        r.collect(listOf(Cue(0, 1000, text, false)))
        val places = r.settle()!!.places.getValue(text)
        assertEquals(WordState.UNKNOWN, places[0])
        assertEquals(WordState.KNOWN, places[7])
        assertEquals(WordState.KNOWN, places[12])
    }

    @Test fun scoreModeIsNullWhenAnkiIsEnabledButNeverRefreshedAndColoursWithoutAnki() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        r.store.recordLookup("de", "hund")
        r.collect()
        assertNull(r.next())
        r.anki.setEnabled(false)
        val m = r.settle()
        assertNotNull(m)
        assertEquals(WordState.LEARNING, m!!.states["Hund"])
    }

    @Test fun reemitsAfterVersionOrThresholdChangeWithoutComputingKeysAgain() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        r.anki.setEnabled(false)
        r.collect()
        assertEquals(WordState.UNKNOWN, r.settle()!!.states["Hund"])
        assertEquals(listOf("de"), r.keysCalls)
        val lookups = r.keyLookups.get()
        assertEquals(6, lookups) // the six distinct words of the two cues
        r.store.recordLookup("de", "hund")
        assertEquals(WordState.LEARNING, r.settle()!!.states["Hund"])
        r.settings.update { it.copy(colourBy = ColourBy.SCORE, threshold = 15) }
        assertEquals(WordState.KNOWN, r.settle()!!.states["Hund"]) // one lookup: 15
        assertEquals(listOf("de"), r.keysCalls)
        assertEquals("keys are not looked up again", lookups, r.keyLookups.get())
    }

    @Test fun aCognateUsesTheCognateThreshold() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        r.anki.setEnabled(false)
        // One lookup worth 30: below the known threshold, above the cognate one (25).
        r.settings.update { it.copy(weights = it.weights.copy(lookup = 30)) }
        r.store.recordLookup("de", "tragisch")
        r.collect()
        assertEquals("no list yet", WordState.LEARNING, r.settle()!!.states["tragisch"])
        r.cognates.download("de").getOrThrow()
        assertEquals("coloured again after the download", WordState.KNOWN, r.settle()!!.states["tragisch"])
        r.settings.update { it.copy(knownLangs = listOf("ja")) }
        assertEquals(WordState.LEARNING, r.settle()!!.states["tragisch"])
    }

    @Test fun aFailureMeansNoColoursAndALogLine() = runBlocking {
        val r = Rig()
        r.refreshed()
        r.keysFailure = java.io.IOException("table")
        r.collect()
        assertNull(r.settle())
        assertTrue(r.logged.any { it is java.io.IOException })
    }

    @Test fun editingTheProfileLanguageDropsAnkiColoursUntilANewRefreshInAnkiMode() = runBlocking {
        val r = Rig()
        r.refreshed(w = arrayOf("haus" to WordRecord(matureTgt = 1)))
        r.collect()
        assertEquals(WordState.KNOWN, r.settle()!!.states["Haus"])
        r.profiles.update(Profile("1", "German", "fr"))
        assertNull(r.settle()) // the German counts must not colour French text
        r.refreshed(source = "fr\nq", w = arrayOf("haus" to WordRecord(youngTgt = 1)))
        assertEquals(WordState.LEARNING, r.settle()!!.states["Haus"])
    }

    @Test fun editingTheProfileLanguageInScoreModeKeepsLocalEvidenceButIgnoresOldAnkiCounts() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        r.anki.setEnabled(false)
        r.refreshed(w = arrayOf("haus" to WordRecord(matureTgt = 1)))
        r.store.recordLookup("fr", "hund")
        r.cognates.download("de").getOrThrow() // one mature card is enough for a cognate
        r.collect()
        assertEquals(WordState.KNOWN, r.settle()!!.states["Haus"])
        r.profiles.update(Profile("1", "German", "fr"))
        val m = r.settle()!!.states
        assertEquals(WordState.UNKNOWN, m["Haus"])
        assertEquals(WordState.LEARNING, m["Hund"])
        r.anki.setEnabled(true) // enabled and no French refresh: no colours at all
        assertNull(r.settle())
    }

    @Test fun aProfileSwitchNeverColoursWithOneProfilesRecordsAndTheOthersSettings() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colours = false) } // profile 1: colours off
        val second = r.profiles.create("Second", "de")
        r.refreshed("1", w = arrayOf("haus" to WordRecord(matureTgt = 1)))
        r.refreshed(second.id, w = arrayOf("haus" to WordRecord(youngTgt = 1)))
        r.collect()
        assertNull(r.settle())
        r.profileLagMs = 600 // the profile flow now notices a switch later than the settings flow
        r.profiles.switchTo(second.id)
        val seen = mutableListOf<WordColours?>()
        withTimeout(10_000) { while (seen.lastOrNull()?.states?.get("Haus") != WordState.LEARNING) seen += r.next() }
        // Profile 1's records with profile 2's settings would show Haus as known.
        assertTrue("saw $seen", seen.none { it?.states?.get("Haus") == WordState.KNOWN })
    }

    @Test fun switchingColoursOffWhileAChapterIsOpenEmitsNull() = runBlocking {
        val r = Rig()
        r.refreshed(w = arrayOf("haus" to WordRecord(matureTgt = 1)))
        r.collect()
        assertNotNull(r.settle())
        r.settings.update { it.copy(colours = false) }
        assertNull(r.settle())
    }

    @Test fun theModeTravelsWithTheStatesSoLabelsCannotDisagree() = runBlocking {
        val r = Rig()
        r.refreshed()
        r.collect()
        assertTrue(r.settle()!!.anki)
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        assertEquals(false, r.settle()!!.anki)
    }

    @Test fun anUpstreamFailureEmitsNullAndTriesAgainAfterADelay() = runBlocking {
        val r = Rig()
        r.refreshed(w = arrayOf("haus" to WordRecord(matureTgt = 1)))
        r.failSettingsOnce = true
        r.collect()
        assertNull(r.next())
        assertEquals(WordState.KNOWN, r.next()!!.states["Haus"])
        assertTrue(r.logged.any { it is java.io.IOException })
    }
}
