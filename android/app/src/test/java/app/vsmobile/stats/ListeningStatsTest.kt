package app.vsmobile.stats

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.vsmobile.settings.ProfileStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ListeningStatsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.stats(day: () -> Long) =
        ListeningStats(PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(tmp.root, "s.preferences_pb") }), day)

    @Test fun timeAddsUpPerDayAndANewDayStartsAtZero() = runTest {
        var day = 100L
        val s = stats { day }
        assertEquals(0L, s.todayMs.first())
        s.add(60_000)
        s.add(30_000)
        assertEquals(90_000L, s.todayMs.first())
        day = 101
        assertEquals(0L, s.todayMs.first())
        assertEquals(90_000L, s.listenedMs(100).first())
    }

    @Test fun eachProfileCountsItsOwnTimeAndTheOldSharedHistoryIsGermans() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(tmp.root, "p.preferences_pb") })
        val day = 100L
        // An older version's shared total, written before there were profiles.
        store.edit { it[longPreferencesKey("listened_ms_99")] = 40 * 60_000L; it[longPreferencesKey("listened_ms_100")] = 10 * 60_000L }
        val profiles = ProfileStore(store)
        profiles.migrateIfNeeded() // German (id 1)
        val s = ListeningStats(store) { day }
        assertEquals(10 * 60_000L, s.todayMs.first())
        s.add(5 * 60_000L)
        assertEquals(15 * 60_000L, s.todayMs.first())
        val french = profiles.create("French", "fr", switchTo = true)
        assertEquals(0L, s.todayMs.first())
        assertEquals(emptyMap<Long, Long>(), s.byDay.first())
        s.add(7 * 60_000L)
        assertEquals(7 * 60_000L, s.todayMs.first())
        profiles.switchTo("1")
        assertEquals(15 * 60_000L, s.todayMs.first())
        assertEquals(mapOf(99L to 40 * 60_000L, 100L to 15 * 60_000L), s.byDay.first())
        profiles.switchTo(french.id)
        assertEquals(mapOf(100L to 7 * 60_000L), s.byDay.first())
    }

    @Test fun oldDaysOfEveryProfileAreDropped() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(tmp.root, "q.preferences_pb") })
        var day = 100L
        val profiles = ProfileStore(store)
        profiles.migrateIfNeeded()
        val s = ListeningStats(store) { day }
        s.add(1_000)
        val french = profiles.create("French", "fr", switchTo = true)
        s.add(1_000)
        day = 100 + ListeningStats.KEEP_DAYS + 1
        s.add(1_000)
        assertEquals(0L, s.listenedMs(100).first())
        profiles.switchTo("1")
        assertEquals(0L, s.listenedMs(100).first())
        assertEquals(listOf("p_${french.id}_listened_ms_${day}"), store.data.first().asMap().keys.map { it.name }.filter { "listened" in it })
    }

    @Test fun daysOlderThanTheKeptRangeAreDropped() = runTest {
        var day = 100L
        val s = stats { day }
        s.add(1_000)
        day = 100 + ListeningStats.KEEP_DAYS + 1
        s.add(1_000)
        assertEquals(0L, s.listenedMs(100).first())
    }

    @Test fun theRecorderCountsPlayingTimeOnlyAndCapsGaps() = runTest {
        var now = 0L
        var added = 0L
        val r = ListenRecorder(this, { added += it }, { now }, maxStepMs = 5_000, flushEveryMs = 30_000)
        r.tick(true) // starts counting
        repeat(10) { now += 1_000; r.tick(true) } // 10 s
        now += 60_000; r.tick(true) // a stall counts as 5 s
        now += 1_000; r.tick(false) // paused: this second isn't counted
        now += 20_000; r.tick(false)
        r.onPaused()
        advanceUntilIdle()
        assertEquals(15_000L, added)
    }

    @Test fun theRecorderWritesEvery30SecondsWhilePlaying() = runTest {
        var now = 0L
        var added = 0L
        val r = ListenRecorder(this, { added += it }, { now })
        r.tick(true)
        repeat(31) { now += 1_000; r.tick(true) }
        advanceUntilIdle()
        assertEquals(30_000L, added)
    }

    @Test fun listenedTimeReads() {
        assertEquals("0 min", formatListened(59_000))
        assertEquals("12 min", formatListened(12 * 60_000L))
        assertEquals("1 h 05 min", formatListened(65 * 60_000L))
    }

    @Test fun byDayListsEveryKeptDay() = runTest {
        var day = 100L
        val s = stats { day }
        s.add(1_000); day = 102; s.add(2_000)
        assertEquals(mapOf(100L to 1_000L, 102L to 2_000L), s.byDay.first())
    }
}
