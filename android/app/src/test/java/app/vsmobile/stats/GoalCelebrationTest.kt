package app.vsmobile.stats

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.settings.ProfileStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class GoalCelebrationTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Env(val profiles: ProfileStore, val stats: ListeningStats, val settings: PlayerSettings, val celebration: GoalCelebration, val notified: MutableList<String>)

    private suspend fun TestScope.env(day: Long = 100): Env {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(tmp.root, "g.preferences_pb") })
        val profiles = ProfileStore(store).also { it.migrateIfNeeded() }
        val stats = ListeningStats(store) { day }
        val settings = PlayerSettings(store)
        val notified = mutableListOf<String>()
        return Env(profiles, stats, settings, GoalCelebration(store, stats, settings, { day }) { notified += it }, notified)
    }

    @Test fun reachingTheGoalIsSaidOnceADayOnScreen() = runTest {
        val e = env()
        val shown = mutableListOf<String>()
        backgroundScope.launch { e.celebration.messages.collect { shown += it } }
        runCurrent()
        e.settings.setDailyGoalMinutes(30)
        e.stats.add(29 * 60_000L)
        e.celebration.check()
        runCurrent()
        assertEquals(emptyList<String>(), shown)
        e.stats.add(60_000L)
        e.celebration.check()
        e.stats.add(60_000L)
        e.celebration.check()
        runCurrent()
        assertEquals(listOf("Daily goal reached \uD83D\uDD25"), shown)
        assertEquals(emptyList<String>(), e.notified)
    }

    @Test fun withTheAppClosedItComesAsANotification() = runTest {
        val e = env()
        e.settings.setDailyGoalMinutes(30)
        e.stats.add(31 * 60_000L)
        e.celebration.check()
        e.celebration.check()
        assertEquals(listOf("31 min listened today"), e.notified)
    }

    @Test fun noGoalNoMessage() = runTest {
        val e = env()
        e.stats.add(300 * 60_000L)
        e.celebration.check()
        assertEquals(emptyList<String>(), e.notified)
    }

    @Test fun eachProfileHasItsOwnGoalAndTime() = runTest {
        val e = env()
        e.settings.setDailyGoalMinutes(30)
        e.stats.add(30 * 60_000L)
        e.celebration.check()
        assertEquals(1, e.notified.size)
        // French: its own goal, its own (empty) time; German's half hour doesn't count.
        e.profiles.create("French", "fr", switchTo = true)
        e.settings.setDailyGoalMinutes(10)
        e.celebration.check()
        assertEquals(1, e.notified.size)
        e.stats.add(10 * 60_000L)
        e.celebration.check()
        assertEquals(listOf("30 min listened today", "10 min listened today"), e.notified)
        e.profiles.switchTo("1")
        e.celebration.check()
        assertEquals(2, e.notified.size)
    }
}
