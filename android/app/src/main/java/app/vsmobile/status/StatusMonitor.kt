package app.vsmobile.status

import app.vsmobile.anki.AnkiClient
import app.vsmobile.anki.AnkiError
import app.vsmobile.anki.AnkiProblem
import app.vsmobile.anki.ConfigIssue
import app.vsmobile.anki.checkAnkiConfig
import app.vsmobile.settings.AnkiConnection
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.AnkiTarget
import app.vsmobile.settings.FieldMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AnkiStatus(
    val conn: Conn = Conn.UNKNOWN,
    val connection: AnkiConnection = AnkiConnection.ANKIDROID,
    /** What the user can fix, when that is why AnkiDroid can't be used. */
    val problem: AnkiProblem? = null,
    val apiUrl: String = "",
    val apiVersion: Int? = null,
    val latencyMs: Long? = null,
    val lastSeenMs: Long? = null,
    val lastError: String? = null,
    val history: CheckHistory = CheckHistory(),
    /** Null means not checked yet. */
    val configIssues: List<ConfigIssue>? = null,
    val configCheckedMs: Long? = null,
    val configError: String? = null,
)

class StatusMonitor(
    private val client: AnkiClient,
    private val settings: AnkiSettings,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val intervalMs: Long = 5000,
    /** Suspends until the startup profile migration is done; checks wait for it (see AppContainer.ready). */
    private val awaitReady: suspend () -> Unit = {},
) {
    private val _status = MutableStateFlow(AnkiStatus())
    val status: StateFlow<AnkiStatus> = _status

    private val _connected = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits each time the connection goes from not-CONNECTED to CONNECTED. */
    val connected: Flow<Unit> = _connected

    private val checkLock = Mutex()
    private var pollJob: Job? = null
    private var configJob: Job? = null

    @Volatile private var configDirty = true
    @Volatile private var disabled = false
    private var lastTarget: AnkiTarget? = null

    fun start() {
        configDirty = true
        if (pollJob?.isActive != true) pollJob = scope.launch {
            awaitReady()
            settings.prefs.map { it.enabled to it.target }.distinctUntilChanged().collectLatest { (enabled, target) ->
                // The client reads the target from settings' cache, which trails the prefs flow by a hair: wait until it
                // holds the one of this emission (a newer emission cancels this).
                settings.awaitTarget(target)
                forgetOtherTarget(target)
                if (!enabled) {
                    markDisabled()
                } else {
                    disabled = false
                    configDirty = true
                    while (true) {
                        try {
                            checkNow()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            recordUnexpected(e)
                        }
                        delay(intervalMs)
                    }
                }
            }
        }
        if (configJob?.isActive != true) configJob = scope.launch {
            awaitReady()
            try {
                settings.prefs
                    .map { ConfigKey(it.deck, it.noteType, it.fields) }
                    .distinctUntilChanged()
                    .drop(1)
                    .collectLatest { recheckRecordingErrors() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recordConfigError(e)
            }
        }
    }

    private data class ConfigKey(val deck: String, val noteType: String, val fields: FieldMap)

    private suspend fun recheckRecordingErrors() {
        try {
            recheckConfig()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordConfigError(e)
        }
    }

    private fun recordConfigError(e: Exception) {
        _status.update { s -> s.copy(configError = e.message ?: e.javaClass.simpleName) }
    }

    fun stop() {
        pollJob?.cancel()
        configJob?.cancel()
        pollJob = null
        configJob = null
    }

    /** What the last checks said about another Anki says nothing about this one. */
    private suspend fun forgetOtherTarget(target: AnkiTarget) = checkLock.withLock {
        val old = lastTarget
        lastTarget = target
        if (old != null && old != target) _status.value = AnkiStatus()
        _status.update { it.copy(connection = target.connection, apiUrl = target.apiUrl) }
    }

    private suspend fun markDisabled() = checkLock.withLock {
        disabled = true
        _status.update { it.copy(conn = Conn.DISABLED, latencyMs = null, lastError = null, problem = null) }
    }

    /** One version check, plus a config check when connected and one is due. */
    suspend fun checkNow() = checkLock.withLock {
        if (disabled) return@withLock
        val target = settings.awaitTarget()
        val before = _status.value.conn
        val started = System.nanoTime()
        val result = try {
            client.version()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        val latency = (System.nanoTime() - started) / 1_000_000
        val now = clock()
        val err = result.exceptionOrNull()
        val conn = when {
            err == null -> Conn.CONNECTED
            err is AnkiError.Unreachable -> Conn.UNREACHABLE
            else -> Conn.ERROR
        }
        _status.update { s ->
            s.copy(
                conn = conn,
                connection = target.connection,
                problem = (err as? AnkiError.Unreachable)?.problem,
                apiUrl = target.apiUrl,
                apiVersion = result.getOrNull(),
                latencyMs = if (err == null) latency else null,
                lastSeenMs = if (err == null) now else s.lastSeenMs,
                lastError = err?.message ?: err?.javaClass?.simpleName,
                history = s.history.add(Check(now, conn, if (err == null) latency else null)),
            )
        }
        if (conn == Conn.CONNECTED) {
            if (before != Conn.CONNECTED) _connected.tryEmit(Unit)
            if (before != Conn.CONNECTED || configDirty) runConfigCheck()
        }
    }

    /** Re-runs the configuration check now (no-op while not connected; the next connect checks anyway). */
    suspend fun recheckConfig() = checkLock.withLock {
        if (_status.value.conn == Conn.CONNECTED) runConfigCheck()
    }

    private suspend fun runConfigCheck() {
        configDirty = false
        val result = try {
            val prefs = settings.prefs.first()
            checkAnkiConfig(client, prefs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        result.onSuccess { issues ->
            _status.update { it.copy(configIssues = issues, configCheckedMs = clock(), configError = null) }
        }.onFailure { e ->
            _status.update { it.copy(configError = e.message ?: e.javaClass.simpleName) }
            // Connection dropped mid-check: retry on the next tick. Other failures wait for a reconnect or prefs change.
            if (e is AnkiError.Unreachable) configDirty = true
        }
    }

    private fun recordUnexpected(e: Exception) {
        _status.update { s ->
            s.copy(
                conn = Conn.ERROR,
                problem = null,
                latencyMs = null,
                lastError = e.message ?: e.javaClass.simpleName,
                history = s.history.add(Check(clock(), Conn.ERROR, null)),
            )
        }
    }
}
