package app.vsmobile.stats

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.settings.activeId
import app.vsmobile.settings.profileKey
import app.vsmobile.settings.profilesIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.LocalDate

/**
 * Tells a webhook (an n8n Webhook node, say) once a day that the daily listening goal was reached: a POST with JSON
 * like `{"event":"daily_goal_reached","date":"2026-12-24","profile":"German","language":"de","listened_minutes":31,"goal_minutes":30,"cards_today":3,
 * "streak_days":4}`. A failed send is tried again after [RETRY_AFTER_MS], while listening goes on.
 */
class GoalWebhook(
    private val dataStore: DataStore<Preferences>,
    private val stats: ListeningStats,
    private val settings: PlayerSettings,
    private val cardsToday: suspend () -> Int,
    /** Returns the HTTP status; throws [IOException] when the address can't be reached. */
    private val post: suspend (url: String, body: String) -> Int = ::httpPost,
    private val today: () -> Long,
    private val clock: () -> Long,
) {
    private val lock = Mutex()
    private var lastFailUrl: String? = null
    private var lastFailAt = 0L

    /** Checks whenever the listened time or the settings change. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(stats.todayMs, settings.prefs) { _, _ -> }.collect { runCatching { check() } }
        }
    }

    suspend fun check() = lock.withLock {
        val prefs = settings.prefs.first()
        val url = prefs.goalWebhookUrl.trim()
        val goal = prefs.dailyGoalMinutes
        if (url.isEmpty() || goal <= 0) return@withLock
        val day = today()
        val listened = stats.listenedMs(day).first()
        if (listened < goal * 60_000L) return@withLock
        // Each profile has its own address, so each one is told once a day.
        val p = dataStore.data.first()
        val id = activeId(p)
        val sentDayKey = longPreferencesKey(profileKey(id, "goal_webhook_sent_day"))
        if (p[sentDayKey] == day) return@withLock
        if (url == lastFailUrl && clock() - lastFailAt < RETRY_AFTER_MS) return@withLock
        val profile = profilesIn(p).firstOrNull { it.id == id } ?: profilesIn(p).first()
        val body = JSONObject()
            .put("event", "daily_goal_reached")
            .put("date", LocalDate.ofEpochDay(day).toString())
            .put("profile", profile.name)
            .put("language", profile.lang)
            .put("listened_minutes", listened / 60_000)
            .put("goal_minutes", goal)
            .put("cards_today", runCatching { cardsToday() }.getOrDefault(0))
            .put("streak_days", streakSummary(stats.byDay.first(), day).current)
            .toString()
        val ok = try { post(url, body) in 200..299 } catch (e: IOException) { false }
        if (ok) {
            lastFailUrl = null
            dataStore.edit { it[sentDayKey] = day }
        } else {
            lastFailUrl = url
            lastFailAt = clock()
        }
    }

    /** Sends a `{"event":"test"}` POST to [url] and says how it went, for the settings screen. */
    suspend fun sendTest(url: String): String {
        val u = url.trim()
        val host = runCatching { URI(u).takeIf { it.scheme in setOf("http", "https") }?.host }.getOrNull()
            ?: return "Enter an address starting with https://"
        return try {
            val code = post(u, JSONObject().put("event", "test").put("date", LocalDate.ofEpochDay(today()).toString()).toString())
            if (code in 200..299) "$host answered $code" else "$host answered $code — check the address and that the workflow is active"
        } catch (e: IOException) {
            "Couldn't reach $host: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    companion object {
        const val RETRY_AFTER_MS = 5 * 60_000L

        suspend fun httpPost(url: String, body: String): Int = withContext(Dispatchers.IO) {
            val conn = URL(url).openConnection() as? HttpURLConnection ?: throw IOException("Unsupported address")
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }
}
