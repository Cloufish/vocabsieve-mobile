package app.vsmobile.stats

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.settings.activeId
import app.vsmobile.settings.profileKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val GOAL_REACHED = "Daily goal reached \uD83D\uDD25"

/**
 * Says [GOAL_REACHED] once a day per profile, when the active profile's listening reaches its daily goal: on [messages]
 * while the app's screen collects them, else as a notification (the book usually plays with the screen off).
 */
class GoalCelebration(
    private val dataStore: DataStore<Preferences>,
    private val stats: ListeningStats,
    private val settings: PlayerSettings,
    private val today: () -> Long,
    /** Posts the notification: its text says how long was listened. */
    private val notify: (text: String) -> Unit,
) {
    private val lock = Mutex()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** The message, for the screen to show while it is open. */
    val messages: SharedFlow<String> = _messages

    /** Checks whenever the listened time or the settings change. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(stats.todayMs, settings.prefs) { _, _ -> }.collect { runCatching { check() } }
        }
    }

    suspend fun check() = lock.withLock {
        val goal = settings.prefs.first().dailyGoalMinutes
        if (goal <= 0) return@withLock
        val day = today()
        val listened = stats.listenedMs(day).first()
        if (listened < goal * 60_000L) return@withLock
        val key = longPreferencesKey(profileKey(activeId(dataStore.data.first()), "goal_celebrated_day"))
        var first = false
        dataStore.edit { p -> if (p[key] != day) { p[key] = day; first = true } }
        if (!first) return@withLock
        if (_messages.subscriptionCount.value > 0) _messages.emit(GOAL_REACHED) else notify("${formatListened(listened)} listened today")
    }
}
