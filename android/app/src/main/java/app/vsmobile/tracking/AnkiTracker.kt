package app.vsmobile.tracking

import android.util.Log
import app.vsmobile.anki.AnkiClient
import app.vsmobile.anki.NoteInfo
import app.vsmobile.data.AnkiRefresh
import app.vsmobile.settings.AnkiConnection
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.AnkiTarget
import app.vsmobile.settings.FieldMatch
import app.vsmobile.settings.Profile
import app.vsmobile.settings.ProfileStore
import app.vsmobile.settings.TrackingPrefs
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.status.AnkiStatus
import app.vsmobile.status.Conn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.drop

/**
 * [error] is the last refresh that failed; [unavailable] is why tracking can't run right now (Anki off, not
 * connected, a Japanese or Chinese profile). The second one goes away by itself when it stops being true.
 */
data class TrackerState(val refreshing: Boolean = false, val error: String? = null, val unavailable: String? = null)

/** Bump when [WordKeys.key] changes what it counts a word under, so that stored Anki word rows are rebuilt. */
internal const val KEY_RULE_VERSION = 4

/** Everything a refresh needs, read once so that it never mixes two profiles or two sets of queries. */
private data class Snapshot(val profile: Profile, val prefs: TrackingPrefs, val ankiEnabled: Boolean, val target: AnkiTarget) {
    /** Which Anki data these settings ask for; scores and thresholds don't change it. */
    val source: String = buildString {
        append(profile.lang).append('\n').append(prefs.matureSearch).append('\n').append(prefs.youngSearch).append('\n').append(prefs.allSearch)
        for ((model, f) in prefs.fields.toSortedMap()) append('\n').append(model).append('\t').append(f.word).append('\t').append(f.context)
        append("\nanki:").append(if (target.connection == AnkiConnection.ANKIDROID) "ankidroid" else target.apiUrl)
        append("\nkeys:").append(KEY_RULE_VERSION)
    }
}

/** The language a refresh [AnkiRefresh.source] was made for: its first line (see [Snapshot.source]). */
internal fun sourceLanguage(source: String): String = source.substringBefore('\n')

/**
 * Counts the words of the user's mature, young and other Anki notes into [TrackingStore]. Reads Anki only. A refresh keeps
 * the counts in memory and stores them at the end in one go, so a refresh that fails leaves the old data whole.
 */
class AnkiTracker(
    private val client: AnkiClient,
    private val store: TrackingStore,
    private val settings: TrackingSettings,
    private val ankiSettings: AnkiSettings,
    private val profiles: ProfileStore,
    private val status: StateFlow<AnkiStatus>,
    private val keysFor: suspend (lang: String) -> WordKeys,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Suspends until the startup profile migration is done (see AppContainer.ready). */
    private val awaitReady: suspend () -> Unit = {},
    private val log: (String, Throwable) -> Unit = { m, e -> Log.e("AnkiTracker", m, e) },
    private val checkEveryMs: Long = 60_000,
    private val retryAfterFailureMs: Long = 60_000,
    private val debounceMs: Long = 2_000,
    /** After [start], how long to wait for the status monitor's first check before trusting [status]. */
    private val statusWaitMs: Long = 5_000,
) {
    private val _state = MutableStateFlow(TrackerState())
    val state: StateFlow<TrackerState> = _state

    private val lock = Mutex()
    private var job: Job? = null

    @Volatile private var lastFailureMs: Long? = null
    @Volatile private var lastProfileId: String? = null
    private var manual: Deferred<Result<AnkiRefresh>>? = null

    /** Runs while started (the first check waits for one status check, at most [statusWaitMs]): checks on connect, on a profile or Tracking settings change, and every [checkEveryMs]. */
    @OptIn(FlowPreview::class)
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            awaitStartup()
            // Back from the background, the status still says what it said hours ago: let the monitor check once first.
            if (statusWaitMs > 0) withTimeoutOrNull(statusWaitMs) { status.drop(1).first() }
            while (true) {
                try {
                    val connected: Flow<Unit> = status.map { it.conn }.distinctUntilChanged().map { }
                    val changed: Flow<Unit> = combine(profiles.active, settings.prefs, ankiSettings.prefs.map { it.enabled to it.target }) { a, p, e -> Triple(a, p, e) }
                        .distinctUntilChanged().debounce(debounceMs).map { }
                    val ticks: Flow<Unit> = flow { while (true) { emit(Unit); delay(checkEveryMs) } }
                    // Not collectLatest: a trigger must not cancel a refresh that is half done. Triggers during one are merged.
                    merge(connected, changed, ticks).conflate().collect { checkAndRefresh() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // A failing settings flow must not end the loop for good: log it and collect again later.
                    log("The tracking loop stopped; restarting", e)
                    delay(retryAfterFailureMs)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** DataStore is read asynchronously: don't act on defaults before the stored settings and API URL are known. */
    private suspend fun awaitStartup() {
        awaitReady()
        ankiSettings.awaitTarget()
    }

    private suspend fun checkAndRefresh() {
        try {
            lock.withLock {
                val snap = snapshot()
                val why = unavailable(snap)
                _state.update { it.copy(unavailable = why) }
                if (why != null) return
                val failed = lastFailureMs
                // A failure time in the future (the clock was set back) is ignored.
                if (failed != null && failed <= clock() && clock() - failed < retryAfterFailureMs) return
                if (!stale(snap, store.refresh(snap.profile.id))) return
                runRefresh(snap)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(e)
        }
    }

    /**
     * Refreshes now, whatever the age of the data; the failure says why when it can't. A call while another
     * [refreshNow] is running joins it and returns that call's result. The work belongs to the tracker's scope, so a caller leaving doesn't stop it.
     */
    suspend fun refreshNow(): Result<AnkiRefresh> = synchronized(this) {
        manual?.takeIf { it.isActive } ?: scope.async { refreshNowInScope() }.also { manual = it }
    }.await()

    private suspend fun refreshNowInScope(): Result<AnkiRefresh> = try {
        awaitStartup()
        lock.withLock {
            val snap = snapshot()
            val why = unavailable(snap)
            _state.update { it.copy(unavailable = why) }
            if (why != null) Result.failure(IllegalStateException(why)) else runRefresh(snap)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        fail(e)
        Result.failure(e)
    }

    /** Notes matching [query] that don't match [excluding]. A blank query matches nothing (Anki would match everything). */
    suspend fun count(query: String, excluding: String? = null): Result<Int> = try {
        awaitStartup()
        if (query.isBlank()) {
            Result.success(0)
        } else {
            val anki = client.pinned()
            val ids = anki.findNotes(query).getOrThrow()
            val out = excluding?.takeIf { it.isNotBlank() }?.let { anki.findNotes(it).getOrThrow().toSet() } ?: emptySet()
            Result.success(ids.count { it !in out })
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    /**
     * The active profile with its settings; read again when the profile changed in between so the two belong
     * together. A new active profile also drops the previous profile's error.
     */
    private suspend fun snapshot(): Snapshot {
        repeat(5) {
            val before = profiles.active.first()
            val prefs = settings.prefs.first()
            val enabled = ankiSettings.prefs.first().enabled
            if (profiles.active.first() == before) {
                if (lastProfileId != before.id) {
                    if (lastProfileId != null) _state.update { it.copy(error = null) }
                    lastProfileId = before.id
                }
                return Snapshot(before, prefs, enabled, ankiSettings.awaitTarget())
            }
        }
        throw IllegalStateException("The active profile keeps changing")
    }

    private fun unavailable(s: Snapshot): String? = when {
        !s.ankiEnabled -> "Anki is turned off in Anki settings"
        status.value.conn != Conn.CONNECTED -> "Anki is not connected"
        s.profile.lang == "ja" || s.profile.lang == "zh" -> "Word tracking is not available for Japanese and Chinese"
        else -> null
    }

    /** No data, another source, older than the lifetime, or from the future (the clock was set back). */
    private fun stale(s: Snapshot, stored: AnkiRefresh?): Boolean {
        if (stored == null || stored.source != s.source) return true
        // A short lifetime (0 included) would refresh on every check; keep at least five minutes between automatic refreshes.
        val lifetimeMs = maxOf(s.prefs.lifetimeSeconds * 1000L, MIN_LIFETIME_MS)
        val age = clock() - stored.refreshedAt
        return age < 0 || age >= lifetimeMs
    }

    private suspend fun runRefresh(snap: Snapshot): Result<AnkiRefresh> {
        _state.update { it.copy(refreshing = true) }
        try {
            val refresh = withContext(dispatcher) { collect(snap) }
            lastFailureMs = null
            _state.update { it.copy(error = null) }
            dropDeletedProfiles()
            return Result.success(refresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(e)
            return Result.failure(e)
        } finally {
            _state.update { it.copy(refreshing = false) }
        }
    }

    private fun fail(e: Throwable) {
        log("Anki word data refresh failed", e)
        lastFailureMs = clock()
        _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
    }

    private suspend fun collect(snap: Snapshot): AnkiRefresh {
        val keys = keysFor(snap.profile.lang)
        val anki = client.pinned()
        check(ankiSettings.awaitTarget() == snap.target) { "The Anki connection changed" }
        val matureIds = ids(anki, snap.prefs.matureSearch)
        val matureSet = matureIds.toSet()
        val youngIds = ids(anki, snap.prefs.youngSearch).filter { it !in matureSet }
        val youngSet = youngIds.toSet()
        val newIds = ids(anki, snap.prefs.allSearch).filter { it !in matureSet && it !in youngSet }
        val counts = HashMap<String, WordRecord>()
        val mature = addAll(anki, counts, matureIds, Maturity.MATURE, snap.prefs.fields, keys)
        val young = addAll(anki, counts, youngIds, Maturity.YOUNG, snap.prefs.fields, keys)
        val new = addAll(anki, counts, newIds, Maturity.NEW, snap.prefs.fields, keys)
        val refresh = AnkiRefresh(snap.profile.id, clock(), mature, young, snap.source, new)
        store.replaceAnki(refresh, counts)
        return refresh
    }

    private suspend fun ids(anki: AnkiClient, query: String): List<Long> =
        if (query.isBlank()) emptyList() else anki.findNotes(query).getOrThrow()

    /** Adds the notes chunk by chunk (raw notes are not kept) and returns how many notes Anki still had. */
    private suspend fun addAll(
        anki: AnkiClient,
        into: MutableMap<String, WordRecord>,
        ids: List<Long>,
        maturity: Maturity,
        fields: Map<String, FieldMatch>,
        keys: WordKeys,
    ): Int {
        var found = 0
        for (chunk in ids.chunked(CHUNK)) {
            val notes = anki.notesInfo(chunk).getOrThrow()
            found += notes.size
            addNotes(into, notes, maturity, fields, keys)
        }
        return found
    }

    /**
     * A note of [model] with [fields] was just added to Anki from [profileId] (null: unknown). Its words count as new at once,
     * not only after the next refresh. Waits for a running refresh, which would overwrite them.
     */
    suspend fun noteAdded(profileId: String?, model: String, fields: Map<String, String>) {
        try {
            lock.withLock {
                val snap = snapshot()
                val id = snap.profile.id
                if (profileId != null && profileId != id) return
                // Without data of this language nothing is coloured yet, and the first refresh will find the note.
                if (store.refresh(id)?.let { sourceLanguage(it.source) } != snap.profile.lang) return
                val counts = HashMap<String, WordRecord>()
                withContext(dispatcher) { addNotes(counts, listOf(NoteInfo(0, fields, model)), Maturity.NEW, snap.prefs.fields, keysFor(snap.profile.lang)) }
                store.addAnki(id, counts)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Counting a new note failed", e)
        }
    }

    private suspend fun dropDeletedProfiles() {
        try {
            val keep = profiles.profiles.first().map { it.id }.toSet()
            if (keep.isNotEmpty()) store.deleteOtherProfiles(keep)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Dropping the Anki data of deleted profiles failed", e)
        }
    }

    private companion object {
        const val CHUNK = 200
        const val MIN_LIFETIME_MS = 300_000L
    }
}
