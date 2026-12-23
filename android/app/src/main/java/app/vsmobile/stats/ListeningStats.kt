package app.vsmobile.stats

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** How long was listened per day (real time, not book time), kept for [KEEP_DAYS] days. */
class ListeningStats(
    private val dataStore: DataStore<Preferences>,
    /** Today as a local epoch day. */
    private val today: () -> Long,
) {
    /** Milliseconds listened on [day]. */
    fun listenedMs(day: Long): Flow<Long> = dataStore.data.map { it[key(day)] ?: 0L }

    /** Milliseconds listened per epoch day, for the days kept. */
    val byDay: Flow<Map<Long, Long>> = dataStore.data.map { p ->
        p.asMap().mapNotNull { (k, v) -> k.name.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.toLongOrNull()?.let { d -> d to (v as? Long ?: 0L) } }.toMap()
    }

    /** Milliseconds listened today, as of each change. */
    val todayMs: Flow<Long> = dataStore.data.map { it[key(today())] ?: 0L }

    suspend fun add(ms: Long, day: Long = today()) {
        if (ms <= 0) return
        dataStore.edit { p ->
            p[key(day)] = (p[key(day)] ?: 0L) + ms
            // Old days are of no use any more.
            p.asMap().keys.filter { k -> k.name.startsWith(PREFIX) && (k.name.removePrefix(PREFIX).toLongOrNull() ?: day) < day - KEEP_DAYS }
                .forEach { p.remove(it) }
        }
    }

    private fun key(day: Long) = longPreferencesKey("$PREFIX$day")

    companion object {
        private const val PREFIX = "listened_ms_"
        const val KEEP_DAYS = 400L
    }
}

/**
 * Counts playing time from the player's once-a-second tick. Gaps longer than [maxStepMs] (the device slept, the service
 * was stalled) count as [maxStepMs]. The total is written every [flushEveryMs] and on [flush] (pause, stop).
 */
class ListenRecorder(
    private val scope: CoroutineScope,
    private val add: suspend (ms: Long) -> Unit,
    private val clock: () -> Long,
    private val maxStepMs: Long = 5_000,
    private val flushEveryMs: Long = 30_000,
) {
    private var lastAt = -1L
    private var pending = 0L

    @Synchronized fun tick(isPlaying: Boolean) {
        val now = clock()
        if (isPlaying && lastAt >= 0) pending += (now - lastAt).coerceIn(0, maxStepMs)
        lastAt = if (isPlaying) now else -1L
        if (pending >= flushEveryMs) flush()
    }

    /** Playback stopped: count up to now and write. */
    @Synchronized fun flush() {
        val ms = pending
        pending = 0
        if (ms > 0) scope.launch { add(ms) }
    }

    @Synchronized fun onPaused() {
        tick(false)
        flush()
    }
}

/** "1 h 05 min", "12 min", "0 min". */
fun formatListened(ms: Long): String {
    val min = ms / 60_000
    return if (min >= 60) "${min / 60} h %02d min".format(min % 60) else "$min min"
}
