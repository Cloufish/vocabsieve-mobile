package app.vsmobile.tracking

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.anki.AnkiConnect
import app.vsmobile.anki.Transport
import app.vsmobile.data.AnkiRefresh
import app.vsmobile.data.AppDatabase
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.FieldMatch
import app.vsmobile.settings.ProfileStore
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.status.AnkiStatus
import app.vsmobile.status.Conn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.ConnectException

private class AnkiFake : Transport {
    val queries = mutableMapOf<String, List<Long>>()
    val words = mutableMapOf<Long, String>()
    val calls = mutableListOf<String>()
    val infoSizes = mutableListOf<Int>()
    var infoCalls = 0

    /** Runs before each notesInfo reply; may throw, suspend or return a raw reply. */
    var onInfo: suspend (Int) -> String? = { null }

    fun count(action: String) = calls.count { it == action }

    override suspend fun post(url: String, body: String, timeoutMs: Int): String {
        val req = Json.parseToJsonElement(body).jsonObject
        val action = req["action"]!!.jsonPrimitive.content
        calls += action
        val params = req["params"]?.jsonObject
        return when (action) {
            "findNotes" -> {
                val ids = queries[params!!["query"]!!.jsonPrimitive.content] ?: emptyList()
                """{"result":[${ids.joinToString(",")}],"error":null}"""
            }
            "notesInfo" -> {
                val ids = params!!["notes"]!!.jsonArray.map { it.jsonPrimitive.content.toLong() }
                infoSizes += ids.size
                val n = infoCalls++
                onInfo(n) ?: ids.joinToString(",", """{"result":[""", """],"error":null}""") { id ->
                    val w = words[id]
                    if (w == null) "{}" else """{"noteId":$id,"modelName":"M","fields":{"Word":{"value":"$w","order":0}}}"""
                }
            }
            else -> error("unexpected $action")
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AnkiTrackerTest {
    private val files = mutableListOf<File>()
    private val dbs = mutableListOf<AppDatabase>()

    @After fun tearDown() {
        files.forEach { it.delete() }
        dbs.forEach { it.close() }
    }

    private val mature = "prop:ivl>=14"
    private val young = "prop:ivl<14 is:review"

    private inner class Rig(
        scope: TestScope,
        trackerScope: CoroutineScope = scope.backgroundScope,
        settingsStore: (DataStore<Preferences>) -> DataStore<Preferences> = { it },
        awaitReady: suspend () -> Unit = {},
        statusWaitMs: Long = 0,
    ) {
        var skew = 0L
        val fake = AnkiFake()
        val status = MutableStateFlow(AnkiStatus(conn = Conn.CONNECTED))
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build().also { dbs += it }
        val store = TrackingStore(db) { 0L }
        val file = File.createTempFile("trk", ".preferences_pb").also { it.delete(); files += it }
        val ds = PreferenceDataStoreFactory.create(scope = CoroutineScope(StandardTestDispatcher(scope.testScheduler) + Job()), produceFile = { file })
        val ankiSettings = AnkiSettings(ds).also { it.track(scope.backgroundScope) }
        val profiles = ProfileStore(ds)
        val settings = TrackingSettings(settingsStore(ds))
        val logged = mutableListOf<Throwable>()
        val tracker = AnkiTracker(
            client = AnkiConnect(fake, ankiSettings::apiUrlNow),
            store = store,
            settings = settings,
            ankiSettings = ankiSettings,
            profiles = profiles,
            status = status,
            keysFor = { WordKeys(languageInfo(it), null) },
            scope = trackerScope,
            clock = { scope.currentTime + skew },
            dispatcher = StandardTestDispatcher(scope.testScheduler),
            awaitReady = awaitReady,
            statusWaitMs = statusWaitMs,
            log = { _, e -> logged += e },
        )

        fun notes(q: String, vararg id: Long) { fake.queries[q] = id.toList() }
        fun word(id: Long, w: String) { fake.words[id] = w }
    }

    @Test fun dataFromBeforeTheKeyRuleVersionIsRefreshed() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(10_000)
        val now = r.store.refresh("1")!!
        assertTrue(now.source.endsWith("\nkeys:$KEY_RULE_VERSION"))
        assertEquals("de", sourceLanguage(now.source))
        val old = now.copy(source = now.source.substringBeforeLast("\nkeys:"))
        assertEquals("de", sourceLanguage(old.source))
        r.store.replaceAnki(old, emptyMap())
        val before = r.fake.count("findNotes")
        advanceTimeBy(70_000)
        assertTrue(r.fake.count("findNotes") > before)
        assertEquals(now.source, r.store.refresh("1")!!.source)
    }

    @Test fun afterTheBackgroundTheFirstCheckWaitsForAFreshStatus() = runTest {
        val r = Rig(this, statusWaitMs = 5_000)
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(3_000)
        assertEquals(0, r.fake.count("findNotes")) // the status is still the one from before the pause
        r.status.value = r.status.value.copy(lastSeenMs = 1L)
        advanceTimeBy(1_000)
        assertTrue(r.fake.count("findNotes") > 0)
        assertNull(r.tracker.state.value.error)
    }

    @Test fun withoutAFreshStatusTheCheckStartsAfterTheWait() = runTest {
        val r = Rig(this, statusWaitMs = 5_000)
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(4_000)
        assertEquals(0, r.fake.count("findNotes"))
        advanceTimeBy(3_000)
        assertTrue(r.fake.count("findNotes") > 0)
    }

    @Test fun youngExcludesMature() = runTest {
        val r = Rig(this)
        r.notes(mature, 1, 2); r.notes(young, 2, 3)
        r.word(1, "a"); r.word(2, "b"); r.word(3, "c")
        val refresh = r.tracker.refreshNow().getOrThrow()
        assertEquals(2, refresh.matureNotes)
        assertEquals(1, refresh.youngNotes)
        val rec = r.store.records("de", "1")
        assertEquals(WordRecord(matureTgt = 1), rec.getValue("b"))
        assertEquals(WordRecord(youngTgt = 1), rec.getValue("c"))
        assertEquals(refresh, r.store.refresh("1"))
        assertFalse(r.tracker.state.value.refreshing)
        assertNull(r.tracker.state.value.error)
    }

    @Test fun notesNeitherMatureNorYoungAreNew() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.notes(young, 2); r.notes("deck:*", 1, 2, 3)
        r.word(1, "a"); r.word(2, "b"); r.word(3, "c")
        val refresh = r.tracker.refreshNow().getOrThrow()
        assertEquals(listOf(1, 1, 1), listOf(refresh.matureNotes, refresh.youngNotes, refresh.newNotes))
        val rec = r.store.records("de", "1")
        assertEquals(WordRecord(youngTgt = 1), rec.getValue("b"))
        assertEquals(WordRecord(newTgt = 1), rec.getValue("c"))
    }

    @Test fun anAddedNoteCountsAtOnce() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "haus")
        val fields = mapOf("Word" to "Hund", "Sentence" to "Der <b>Hund</b> im Haus")
        r.tracker.noteAdded("1", "M", fields)
        assertTrue(r.store.records("de", "1").isEmpty()) // no data yet: the first refresh finds the note
        r.tracker.refreshNow().getOrThrow()
        val version = r.store.version.value
        r.tracker.noteAdded("other", "M", fields)
        assertEquals(version, r.store.version.value)
        r.tracker.noteAdded("1", "M", fields)
        val rec = r.store.records("de", "1")
        assertEquals(WordRecord(newTgt = 1), rec.getValue("hund"))
        assertEquals(WordRecord(matureTgt = 1, newCtx = 1), rec.getValue("haus"))
        assertTrue(r.store.version.value > version)
    }

    @Test fun notesInfoIsAskedInChunksOf200() = runTest {
        val r = Rig(this)
        r.notes(mature, *(1L..450L).toList().toLongArray())
        (1L..450L).forEach { r.word(it, "w$it") }
        r.tracker.refreshNow().getOrThrow()
        assertEquals(listOf(200, 200, 50), r.fake.infoSizes)
        assertEquals(450, r.store.refresh("1")!!.matureNotes)
    }

    @Test fun aFailedChunkLeavesTheStoredDataAsItWas() = runTest {
        val r = Rig(this)
        r.notes(mature, *(1L..450L).toList().toLongArray())
        (1L..450L).forEach { r.word(it, "w$it") }
        r.tracker.refreshNow().getOrThrow()
        val before = r.store.records("de", "1")
        val row = r.store.refresh("1")
        r.fake.words.clear(); r.word(1, "other")
        val base = r.fake.infoCalls
        r.fake.onInfo = { n -> if (n == base + 1) throw ConnectException("gone") else null }
        assertTrue(r.tracker.refreshNow().isFailure)
        assertEquals(before, r.store.records("de", "1"))
        assertEquals(row, r.store.refresh("1"))
        assertNotNull(r.tracker.state.value.error)
        assertFalse(r.tracker.state.value.refreshing)
    }

    @Test fun aNullNotesInfoResultIsAFailureNotACrash() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { """{"result":null,"error":null}""" }
        assertTrue(r.tracker.refreshNow().isFailure)
        assertNotNull(r.tracker.state.value.error)
        assertNull(r.store.refresh("1"))
    }

    @Test fun deletedNotesAreLeftOut() = runTest {
        val r = Rig(this)
        r.notes(mature, 1, 2); r.word(1, "a") // note 2 comes back as {}
        assertEquals(1, r.tracker.refreshNow().getOrThrow().matureNotes)
    }

    @Test fun aProfileSwitchedMidRefreshIsStoredUnderTheStartingProfileOnly() = runTest {
        val r = Rig(this)
        r.profiles.migrateIfNeeded()
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { r.profiles.create("Other", "fr", switchTo = true); null }
        r.tracker.refreshNow().getOrThrow()
        assertNotNull(r.store.refresh("1"))
        assertNull(r.store.refresh("2"))
        assertEquals(setOf("a"), r.store.records("de", "1").keys)
        assertTrue(r.store.records("fr", "2").isEmpty())
    }

    @Test fun aQueryChangedMidRefreshStoresTheOldSource() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { r.settings.update { it.copy(matureQuery = "prop:ivl>=21") }; null }
        r.tracker.refreshNow().getOrThrow()
        assertTrue(r.store.refresh("1")!!.source.contains(mature))
        assertFalse(r.store.refresh("1")!!.source.contains("prop:ivl>=21"))
    }

    @Test fun theLoopRefreshesAgainAfterAQueryChangedMidRefresh() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.notes("prop:ivl>=21", 1); r.word(1, "a")
        var once = true
        r.fake.onInfo = { if (once) { once = false; r.settings.update { it.copy(matureQuery = "prop:ivl>=21") } }; null }
        r.tracker.start()
        advanceTimeBy(10_000)
        assertTrue(r.store.refresh("1")!!.source.contains("prop:ivl>=21"))
        r.tracker.stop()
    }

    @Test fun nothingIsCalledWhileTheDataIsFresh() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(10_000)
        val n = r.fake.calls.size
        assertTrue(n > 0)
        advanceTimeBy(600_000)
        assertEquals(n, r.fake.calls.size)
        r.tracker.stop()
    }

    @Test fun dataOlderThanTheLifetimeIsRefreshed() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(10_000)
        val first = r.store.refresh("1")!!.refreshedAt
        advanceTimeBy(1_700_000) // lifetime is 1800 s
        assertEquals(first, r.store.refresh("1")!!.refreshedAt)
        advanceTimeBy(200_000)
        assertTrue(r.store.refresh("1")!!.refreshedAt > first)
        r.tracker.stop()
    }

    @Test fun changedQueriesOrFieldsRefreshAtOnce() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(10_000)
        val a = r.store.refresh("1")!!
        r.settings.update { it.copy(youngQuery = "prop:ivl<7") }
        advanceTimeBy(10_000)
        val b = r.store.refresh("1")!!
        assertNotEquals(a.source, b.source)
        r.settings.update { it.copy(fields = mapOf("M" to FieldMatch(word = "Word"))) }
        advanceTimeBy(10_000)
        assertNotEquals(b.source, r.store.refresh("1")!!.source)
        // Scores and thresholds need no new Anki data.
        val calls = r.fake.calls.size
        r.settings.update { it.copy(threshold = 5) }
        advanceTimeBy(10_000)
        assertEquals(calls, r.fake.calls.size)
        r.tracker.stop()
    }

    @Test fun afterAFailureTheLoopWaitsAMinute() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { throw ConnectException("down") }
        r.tracker.start()
        advanceTimeBy(30_000)
        assertEquals(1, r.fake.infoCalls)
        advanceTimeBy(40_000)
        assertEquals(2, r.fake.infoCalls)
        r.tracker.stop()
    }

    @Test fun noCallsWhenAnkiIsDisabledNotConnectedOrJapanese() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.status.value = AnkiStatus(conn = Conn.UNREACHABLE)
        r.tracker.start()
        advanceTimeBy(70_000)
        assertTrue(r.fake.calls.isEmpty())
        r.tracker.stop()
        val notConnected = r.tracker.refreshNow().exceptionOrNull()
        assertNotNull(notConnected?.message)
        assertTrue(r.fake.calls.isEmpty())

        r.status.value = AnkiStatus(conn = Conn.CONNECTED)
        r.ankiSettings.setEnabled(false)
        assertTrue(r.tracker.refreshNow().isFailure)
        assertTrue(r.fake.calls.isEmpty())

        r.ankiSettings.setEnabled(true)
        r.profiles.migrateIfNeeded()
        r.profiles.create("Japanese", "ja", switchTo = true)
        val ja = r.tracker.refreshNow().exceptionOrNull()
        assertTrue(ja!!.message!!.contains("Japanese", ignoreCase = true))
    }

    @Test fun theLoopSkipsJapaneseProfiles() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.profiles.migrateIfNeeded()
        r.profiles.create("Japanese", "ja", switchTo = true)
        r.tracker.start()
        advanceTimeBy(70_000)
        assertTrue(r.fake.calls.isEmpty())
        r.tracker.stop()
    }

    @Test fun profilesThatNoLongerExistAreDropped() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.store.replaceAnki(AnkiRefresh("gone", 1, 1, 1, "s"), mapOf("x" to WordRecord(matureTgt = 1)))
        r.tracker.refreshNow().getOrThrow()
        assertNull(r.store.refresh("gone"))
        assertNotNull(r.store.refresh("1"))
    }

    @Test fun countExcludesAndTreatsBlankAsNothing() = runTest {
        val r = Rig(this)
        r.notes("a", 1, 2, 3); r.notes("b", 2)
        assertEquals(3, r.tracker.count("a").getOrThrow())
        assertEquals(2, r.tracker.count("a", "b").getOrThrow())
        val before = r.fake.calls.size
        assertEquals(0, r.tracker.count("  ").getOrThrow())
        assertEquals(3, r.tracker.count("a", " ").getOrThrow())
        assertEquals(before + 1, r.fake.calls.size)
    }


    @Test fun refreshingIsResetWhenTheTrackersScopeIsCancelled() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val r = Rig(this, trackerScope = scope)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { awaitCancellation() }
        val caller = launch { r.tracker.refreshNow() }
        advanceTimeBy(100)
        assertTrue(r.tracker.state.value.refreshing)
        // Cancelling the caller (a screen leaving, a rotation) doesn't stop the refresh.
        caller.cancel()
        runCurrent()
        assertTrue(r.tracker.state.value.refreshing)
        scope.cancel()
        runCurrent()
        assertFalse(r.tracker.state.value.refreshing)
        assertNull(r.tracker.state.value.error)
    }

    @Test fun stopDuringARefreshResetsRefreshing() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { awaitCancellation() }
        r.tracker.start()
        advanceTimeBy(5_000)
        assertTrue(r.tracker.state.value.refreshing)
        r.tracker.stop()
        runCurrent()
        assertFalse(r.tracker.state.value.refreshing)
        assertNull(r.tracker.state.value.error)
    }

    @Test fun aSecondRefreshNowJoinsTheRunningOne() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { delay(1_000); null }
        val a = async { r.tracker.refreshNow() }
        advanceTimeBy(100)
        val b = async { r.tracker.refreshNow() }
        assertEquals(a.await().getOrThrow(), b.await().getOrThrow())
        assertEquals(1, r.fake.count("findNotes") / 3)
        assertEquals(1, r.fake.infoCalls)
    }

    @Test fun anErrorIsCaughtAtTheBoundary() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { throw ExceptionInInitializerError("broken class") }
        assertTrue(r.tracker.refreshNow().isFailure)
        assertNotNull(r.tracker.state.value.error)
        assertFalse(r.tracker.state.value.refreshing)
        assertTrue(r.logged.isNotEmpty())
        // The loop survives one too.
        val loop = Rig(this)
        loop.notes(mature, 1); loop.word(1, "a")
        loop.fake.onInfo = { n -> if (n == 0) throw ExceptionInInitializerError("broken class") else null }
        loop.tracker.start()
        advanceTimeBy(70_000)
        assertNotNull(loop.store.refresh("1"))
        loop.tracker.stop()
    }

    @Test fun anUnavailableReasonIsNotKeptWhenItStopsBeingTrue() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.status.value = AnkiStatus(conn = Conn.UNREACHABLE)
        assertTrue(r.tracker.refreshNow().isFailure)
        assertNotNull(r.tracker.state.value.unavailable)
        assertNull(r.tracker.state.value.error)
        r.status.value = AnkiStatus(conn = Conn.CONNECTED)
        r.tracker.start()
        advanceTimeBy(10_000)
        assertNull(r.tracker.state.value.unavailable)
        assertNull(r.tracker.state.value.error)
        r.tracker.stop()
    }

    @Test fun theJapaneseMessageGoesWhenTheProfileIsGermanAgain() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.profiles.migrateIfNeeded()
        r.profiles.create("Japanese", "ja", switchTo = true)
        r.tracker.refreshNow()
        assertTrue(r.tracker.state.value.unavailable!!.contains("Japanese"))
        r.profiles.switchTo("1")
        r.tracker.start()
        advanceTimeBy(10_000)
        assertNull(r.tracker.state.value.unavailable)
        r.tracker.stop()
    }

    @Test fun aFailureIsForgottenWhenTheProfileChanges() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.fake.onInfo = { throw ConnectException("down") }
        r.tracker.start()
        advanceTimeBy(5_000)
        assertNotNull(r.tracker.state.value.error)
        val calls = r.fake.infoCalls
        r.profiles.migrateIfNeeded()
        r.profiles.create("Other", "fr", switchTo = true)
        advanceTimeBy(10_000) // inside the 60 s wait: no new try, but the old profile's error is gone
        assertEquals(calls, r.fake.infoCalls)
        assertNull(r.tracker.state.value.error)
        r.tracker.stop()
    }

    @Test fun theLoopRefreshesOnAReconnect() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.status.value = AnkiStatus(conn = Conn.UNREACHABLE)
        r.tracker.start()
        advanceTimeBy(10_000)
        assertTrue(r.fake.calls.isEmpty())
        r.status.value = AnkiStatus(conn = Conn.CONNECTED)
        advanceTimeBy(10_000) // well before the next 60 s check
        assertNotNull(r.store.refresh("1"))
        r.tracker.stop()
    }

    @Test fun theLoopRefreshesOnAProfileSwitch() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(10_000)
        assertNotNull(r.store.refresh("1"))
        r.profiles.migrateIfNeeded()
        r.profiles.create("French", "fr", switchTo = true)
        advanceTimeBy(10_000)
        assertNotNull(r.store.refresh("2"))
        assertTrue(r.store.refresh("2")!!.source.startsWith("fr\n"))
        r.tracker.stop()
    }

    @Test fun aClockSetBackMakesTheDataStaleAndForgetsAFutureFailure() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.skew = 10_000_000
        r.tracker.start()
        advanceTimeBy(10_000)
        val future = r.store.refresh("1")!!.refreshedAt
        assertTrue(future >= 10_000_000)
        r.skew = 0
        advanceTimeBy(70_000)
        assertTrue(r.store.refresh("1")!!.refreshedAt < future)
        r.tracker.stop()

        val f = Rig(this)
        f.notes(mature, 1); f.word(1, "a")
        f.skew = 10_000_000
        f.fake.onInfo = { n -> if (n == 0) throw ConnectException("down") else null }
        f.tracker.start()
        advanceTimeBy(10_000)
        assertEquals(1, f.fake.infoCalls)
        f.skew = 0
        advanceTimeBy(70_000)
        assertEquals(2, f.fake.infoCalls)
        f.tracker.stop()
    }

    @Test fun aShortLifetimeStillWaitsFiveMinutes() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.settings.update { it.copy(lifetimeSeconds = 30) }
        r.tracker.start()
        advanceTimeBy(10_000)
        val first = r.store.refresh("1")!!.refreshedAt
        advanceTimeBy(250_000)
        assertEquals(first, r.store.refresh("1")!!.refreshedAt)
        advanceTimeBy(100_000)
        assertTrue(r.store.refresh("1")!!.refreshedAt > first)
        r.tracker.stop()
    }

    @Test fun lifetimeZeroStillWaitsFiveMinutes() = runTest {
        val r = Rig(this)
        r.notes(mature, 1); r.word(1, "a")
        r.settings.update { it.copy(lifetimeSeconds = 0) }
        r.tracker.start()
        advanceTimeBy(10_000)
        val first = r.store.refresh("1")!!.refreshedAt
        advanceTimeBy(250_000)
        assertEquals(first, r.store.refresh("1")!!.refreshedAt)
        advanceTimeBy(100_000)
        assertTrue(r.store.refresh("1")!!.refreshedAt > first)
        r.tracker.stop()
    }

    @Test fun theLoopRestartsAfterAnExceptionInTheSettingsFlow() = runTest {
        var broken = true
        val r = Rig(this, settingsStore = { real ->
            object : DataStore<Preferences> {
                override val data = flow<Preferences> {
                    if (broken) { broken = false; throw IOException("corrupt") }
                    emitAll(real.data)
                }
                override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = real.updateData(transform)
            }
        })
        r.notes(mature, 1); r.word(1, "a")
        r.tracker.start()
        advanceTimeBy(10_000)
        assertTrue(r.logged.isNotEmpty())
        assertNull(r.store.refresh("1"))
        advanceTimeBy(70_000)
        assertNotNull(r.store.refresh("1"))
        r.tracker.stop()
    }

    @Test fun refreshNowWaitsForTheStartupGate() = runTest {
        val gate = CompletableDeferred<Unit>()
        val r = Rig(this, awaitReady = gate::await)
        r.notes(mature, 1); r.word(1, "a")
        val d = async { r.tracker.refreshNow() }
        advanceTimeBy(5_000)
        assertTrue(r.fake.calls.isEmpty())
        gate.complete(Unit)
        assertTrue(d.await().isSuccess)
        r.notes("q", 5)
        val c = async { r.tracker.count("q") }
        assertEquals(1, c.await().getOrThrow())
    }
}
