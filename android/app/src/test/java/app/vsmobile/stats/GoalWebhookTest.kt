package app.vsmobile.stats

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class GoalWebhookTest {
    @get:Rule val tmp = TemporaryFolder()

    private val day = LocalDate.of(2026, 12, 24).toEpochDay()
    private val sent = mutableListOf<Pair<String, String>>()
    private var status = 200
    private var now = 0L
    private lateinit var store: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>

    private fun TestScope.setup(): Triple<GoalWebhook, ListeningStats, PlayerSettings> {
        store = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.newFile("p.preferences_pb") }
        val stats = ListeningStats(store) { day }
        val settings = PlayerSettings(store)
        val hook = GoalWebhook(
            store, stats, settings, cardsToday = { 3 },
            post = { url, body -> sent += url to body; if (status < 0) throw IOException("down") else status },
            today = { day }, clock = { now },
        )
        return Triple(hook, stats, settings)
    }

    @Test fun sendsOnceWhenGoalReached() = runTest(UnconfinedTestDispatcher()) {
        val (hook, stats, settings) = setup()
        settings.setDailyGoalMinutes(30)
        settings.setGoalWebhookUrl("https://n8n.example/webhook/goal")
        stats.add(29 * 60_000L)
        hook.check()
        assertEquals(0, sent.size)
        stats.add(60_000L)
        hook.check()
        assertEquals(1, sent.size)
        val json = JSONObject(sent[0].second)
        assertEquals("daily_goal_reached", json.getString("event"))
        assertEquals("2026-12-24", json.getString("date"))
        assertEquals(30, json.getInt("listened_minutes"))
        assertEquals(30, json.getInt("goal_minutes"))
        assertEquals(3, json.getInt("cards_today"))
        assertEquals(1, json.getInt("streak_days"))
        stats.add(60_000L)
        hook.check()
        assertEquals(1, sent.size)
    }

    @Test fun nothingWithoutUrlOrGoal() = runTest(UnconfinedTestDispatcher()) {
        val (hook, stats, settings) = setup()
        stats.add(90 * 60_000L)
        settings.setGoalWebhookUrl("https://n8n.example/x")
        hook.check()
        settings.setGoalWebhookUrl("  ")
        settings.setDailyGoalMinutes(10)
        hook.check()
        assertEquals(0, sent.size)
    }

    @Test fun failureRetriesAfterAWhile() = runTest(UnconfinedTestDispatcher()) {
        val (hook, stats, settings) = setup()
        settings.setDailyGoalMinutes(10)
        settings.setGoalWebhookUrl("https://n8n.example/x")
        stats.add(10 * 60_000L)
        status = -1
        hook.check()
        status = 500
        now += 60_000
        hook.check()
        assertEquals(1, sent.size)
        now += GoalWebhook.RETRY_AFTER_MS
        hook.check()
        assertEquals(2, sent.size)
        status = 204
        now += GoalWebhook.RETRY_AFTER_MS
        hook.check()
        now += GoalWebhook.RETRY_AFTER_MS
        hook.check()
        assertEquals(3, sent.size)
    }

    @Test fun eachProfileHasItsOwnAddressAndIsToldOnce() = runTest(UnconfinedTestDispatcher()) {
        val (hook, stats, settings) = setup()
        val profiles = app.vsmobile.settings.ProfileStore(store)
        profiles.migrateIfNeeded()
        settings.setDailyGoalMinutes(10)
        settings.setGoalWebhookUrl("https://n8n.example/german")
        val es = profiles.create("Spanish", "es", switchTo = true)
        assertEquals("", settings.prefs.first().goalWebhookUrl)
        settings.setGoalWebhookUrl("https://n8n.example/spanish")
        settings.setDailyGoalMinutes(10) // goals and listening time are per profile too
        stats.add(10 * 60_000L)
        hook.check()
        hook.check()
        profiles.switchTo("1")
        assertEquals("https://n8n.example/german", settings.prefs.first().goalWebhookUrl)
        stats.add(10 * 60_000L)
        hook.check()
        hook.check()
        assertEquals(listOf("https://n8n.example/spanish", "https://n8n.example/german"), sent.map { it.first })
        assertEquals("Spanish", JSONObject(sent[0].second).getString("profile"))
        assertEquals("es", JSONObject(sent[0].second).getString("language"))
        assertEquals("German", JSONObject(sent[1].second).getString("profile"))
        profiles.delete(es.id)
        assertEquals("https://n8n.example/german", settings.prefs.first().goalWebhookUrl)
    }

    @Test fun testSendReportsStatus() = runTest(UnconfinedTestDispatcher()) {
        val (hook, _, settings) = setup()
        assertEquals("n8n.example answered 200", hook.sendTest("https://n8n.example/x"))
        assertEquals("test", JSONObject(sent[0].second).getString("event"))
        status = 404
        assertTrue(hook.sendTest("https://n8n.example/x").contains("404"))
        status = -1
        assertTrue(hook.sendTest("https://n8n.example/x").startsWith("Couldn't reach"))
        assertTrue(hook.sendTest("not a url").startsWith("Enter"))
        assertEquals("", settings.prefs.first().goalWebhookUrl)
    }
}
