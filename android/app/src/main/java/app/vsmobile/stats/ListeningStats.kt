package app.vsmobile.stats

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.vsmobile.settings.GERMAN
import app.vsmobile.settings.activeId
import app.vsmobile.settings.profileKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * How long was listened per day (real time, not book time), per profile: the active one when the time was counted. Kept for
 * [KEEP_DAYS] days. Versions before this kept one shared total; that history counts as profile "German"'s (id 1), the
 * profile every install started with.
 */
class ListeningStats(
    private val dataStore: DataStore<Preferences>,
    /** Today as a local epoch day. */
    private val today: () -> Long,
) {
    /** The active profile's milliseconds listened on [day]. */
    fun listenedMs(day: Long): Flow<Long> = dataStore.data.map { p -> daysOf(p, activeId(p))[day] ?: 0L }

    /** The active profile's milliseconds listened per epoch day, for the days kept. */
    val byDay: Flow<Map<Long, Long>> = dataStore.data.map { p -> daysOf(p, activeId(p)) }

    /** The active profile's milliseconds listened today, as of each change. */
    val todayMs: Flow<Long> = dataStore.data.map { p -> daysOf(p, activeId(p))[today()] ?: 0L }

    /** Adds [ms] to the active profile's [day]. */
    suspend fun add(ms: Long, day: Long = today()) {
        if (ms <= 0) return
        dataStore.edit { p ->
            val key = longPreferencesKey(profileKey(activeId(p), "$PREFIX$day"))
            p[key] = (p[key] ?: 0L) + ms
            // Old days are of no use any more, whichever profile they belong to.
            p.asMap().keys.filter { k -> dayOf(k.name)?.let { it < day - KEEP_DAYS } == true }.forEach { p.remove(it) }
        }
    }

    companion object {
        private const val PREFIX = "listened_ms_"
        const val KEEP_DAYS = 400L

        /** The profile the shared history of older versions belongs to. */
        private val SHARED_HISTORY_OWNER = GERMAN.id

        /** The day of a listening key of any profile ("listened_ms_20000", "p_2_listened_ms_20000"), else null. */
        private fun dayOf(name: String): Long? {
            val rest = if (name.startsWith("p_")) name.substringAfter('_').substringAfter('_', "") else name
            return rest.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.toLongOrNull()
        }

        /** [id]'s days: its own keys, plus the old shared ones for [SHARED_HISTORY_OWNER] (and in legacy mode, [id] null). */
        internal fun daysOf(p: Preferences, id: String?): Map<Long, Long> {
            val own = if (id == null) null else profileKey(id, PREFIX)
            val shared = id == null || id == SHARED_HISTORY_OWNER
            val out = HashMap<Long, Long>()
            for ((k, v) in p.asMap()) {
                val ms = v as? Long ?: continue
                val name = k.name
                val day = when {
                    own != null && name.startsWith(own) -> name.removePrefix(own).toLongOrNull()
                    shared && name.startsWith(PREFIX) -> name.removePrefix(PREFIX).toLongOrNull()
                    else -> null
                } ?: continue
                out[day] = (out[day] ?: 0L) + ms
            }
            return out
        }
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
