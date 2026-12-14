package app.vsmobile.tracking

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AnkiRefresh
import app.vsmobile.data.AppDatabase
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.ColourBy
import app.vsmobile.settings.ProfileStore
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.transcript.Cue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
        files.forEach { it.delete() }
    }

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val cues = listOf(Cue(0, 1000, "Das Haus ist tragisch.", false), Cue(1000, 2000, "Haus und Hund", false))

    private inner class Rig {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build().also { dbs += it }
        val store = TrackingStore(db) { 0L }
        val file = File.createTempFile("wst", ".preferences_pb").also { it.delete(); files += it }
        val ds = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + Job()).also { scopes += it }, produceFile = { file })
        val profiles = ProfileStore(ds)
        val settings = TrackingSettings(ds)
        val anki = AnkiSettings(ds)
        val keysCalls = mutableListOf<String>()
        val logged = mutableListOf<Throwable>()
        var keysFailure: Throwable? = null
        val states = WordStates(
            store, settings, anki, profiles,
            keysFor = { l -> keysCalls += l; keysFailure?.let { throw it }; WordKeys(languageInfo(l), null) },
            cognates = Cognates { ctx.assets.open(it) },
            dispatcher = Dispatchers.Default,
            log = { _, e -> logged += e },
        )
        val out = Channel<Map<String, WordState>?>(Channel.UNLIMITED)
        val scope = CoroutineScope(Dispatchers.Default + Job()).also { scopes += it }

        fun collect(c: List<Cue> = cues) { scope.launch { states.forCues(c).collect { out.send(it) } } }
        suspend fun next(): Map<String, WordState>? = withTimeout(10_000) { out.receive() }

        /** The latest emission once nothing more arrives for a moment. */
        suspend fun settle(): Map<String, WordState>? {
            var last = next()
            while (true) {
                delay(400)
                last = out.tryReceive().getOrNull()?.let { it } ?: return last
            }
        }

        suspend fun expectNoEmission() {
            delay(500)
            assertTrue("unexpected emission", out.tryReceive().isFailure)
        }

        suspend fun refreshed(profileId: String = "1", source: String = "s", vararg w: Pair<String, WordRecord>) {
            store.replaceAnki(AnkiRefresh(profileId, 0, 1, 1, source), w.toMap())
        }
    }

    @Test fun ankiModeIsNullBeforeTheFirstRefreshThenColoursByCards() = runBlocking {
        val r = Rig()
        r.collect()
        assertNull(r.next())
        r.refreshed(w = arrayOf("haus" to WordRecord(matureTgt = 1), "hund" to WordRecord(youngTgt = 1)))
        val m = r.next()!!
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
        val m = r.settle()!!
        assertEquals(WordState.KNOWN, m["Haus"])
        assertEquals(WordState.UNKNOWN, m["Hund"])
        r.settings.update { it.copy(threshold = 1, cognateThreshold = 1) }
        assertEquals(m, r.settle())
    }

    @Test fun switchingColourByEmitsAgain() = runBlocking {
        val r = Rig()
        r.refreshed()
        r.store.recordLookup("de", "hund")
        r.collect()
        assertEquals(WordState.UNKNOWN, r.settle()!!["Hund"])
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        assertEquals(WordState.LEARNING, r.settle()!!["Hund"])
    }

    @Test fun nullWhenColoursAreOff() = runBlocking {
        val r = Rig()
        r.refreshed()
        r.settings.update { it.copy(colours = false) }
        r.collect()
        assertNull(r.settle())
    }

    @Test fun nullForAJapaneseProfile() = runBlocking {
        val r = Rig()
        r.profiles.create("Japanese", "ja", switchTo = true)
        r.refreshed("2")
        r.collect()
        assertNull(r.settle())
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
        assertEquals(WordState.LEARNING, m!!["Hund"])
    }

    @Test fun reemitsAfterVersionOrThresholdChangeWithoutComputingKeysAgain() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        r.anki.setEnabled(false)
        r.store.recordSeen("de", "b", "c", 0, listOf("hund"))
        r.collect()
        assertEquals(WordState.UNKNOWN, r.settle()!!["Hund"])
        assertEquals(listOf("de"), r.keysCalls)
        r.store.recordLookup("de", "hund")
        assertEquals(WordState.LEARNING, r.settle()!!["Hund"])
        r.settings.update { it.copy(colourBy = ColourBy.SCORE, threshold = 20) }
        assertEquals(WordState.KNOWN, r.settle()!!["Hund"]) // 8 seen + 15 lookup
        assertEquals(listOf("de"), r.keysCalls)
    }

    @Test fun doesNotEmitAfterRecordSeen() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        r.anki.setEnabled(false)
        r.collect()
        r.settle()
        r.store.recordSeen("de", "b", "c", 0, listOf("hund"))
        r.expectNoEmission()
    }

    @Test fun aCognateUsesTheCognateThreshold() = runBlocking {
        val r = Rig()
        r.settings.update { it.copy(colourBy = ColourBy.SCORE) }
        r.anki.setEnabled(false)
        // seen 3 x 8 = 24 plus one lookup 15 = 39, plus mature context 30 would be too much: use weights for exactly 30
        r.settings.update { it.copy(weights = it.weights.copy(seen = 10, lookup = 20)) }
        r.store.recordSeen("de", "b", "c", 0, listOf("tragisch", "tragisch", "tragisch"))
        r.collect()
        val known = r.settle()!!
        assertEquals(WordState.KNOWN, known["tragisch"]) // score 30 >= cognate threshold 25
        r.settings.update { it.copy(knownLangs = listOf("ja")) }
        assertEquals(WordState.UNKNOWN, r.settle()!!["tragisch"])
        r.store.recordLookup("de", "tragisch")
        r.settings.update { it.copy(weights = it.weights.copy(seen = 8, lookup = 1)) }
        assertEquals(WordState.LEARNING, r.settle()!!["tragisch"])
    }

    @Test fun aFailureMeansNoColoursAndALogLine() = runBlocking {
        val r = Rig()
        r.refreshed()
        r.keysFailure = java.io.IOException("table")
        r.collect()
        assertNull(r.settle())
        assertTrue(r.logged.any { it is java.io.IOException })
    }
}
