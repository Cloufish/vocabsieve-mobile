package app.vsmobile.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import app.vsmobile.VsApp
import app.vsmobile.library.Book
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "PlayerConnection"

data class PlayerUiState(
    val bookId: String? = null,
    val chapterIndex: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val speed: Float = 1.0f,
    val sleepRemainingMs: Long? = null,
    val sleepEndOfChapter: Boolean = false,
    /** Set if the connection to the playback service failed. */
    val connectionError: String? = null,
    /** Last playback failure reported by the player; cleared when playback next starts or a book is opened. */
    val playbackError: String? = null,
)

/**
 * UI-side wrapper around a [MediaController] bound to [PlaybackService]. Call [release] when done.
 *
 * [state] is refreshed every 200 ms only while it has at least one collector, so collect it only while
 * the UI is visible (e.g. collectAsStateWithLifecycle) and polling stops by itself in the background.
 */
class PlayerConnection(context: Context) {
    private val appContext = context.applicationContext
    private val container = (appContext as VsApp).container
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, e -> Log.e(TAG, "coroutine failed", e) },
    )
    private val controller = CompletableDeferred<MediaController>()
    private val future: ListenableFuture<MediaController>
    private val openMutex = Mutex()
    private var pollJob: Job? = null
    private var released = false
    private var notificationPermissionAsked = false

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    /** Called the first time the user starts playback; the UI uses it to request POST_NOTIFICATIONS (API 33+). */
    var onFirstPlayback: (() -> Unit)? = null

    init {
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        future = MediaController.Builder(appContext, token).buildAsync()
        future.addListener({
            if (released) return@addListener // releaseFuture() already disposed the controller
            runCatching { future.get() }
                .onSuccess { it.addListener(errorListener); controller.complete(it); startPolling(it) }
                .onFailure {
                    Log.e(TAG, "MediaController connection failed", it)
                    _state.value = _state.value.copy(connectionError = it.message ?: it.toString())
                    controller.completeExceptionally(it)
                }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private val errorListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "playback error", error)
            _state.value = _state.value.copy(playbackError = error.message ?: error.errorCodeName)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) _state.value = _state.value.copy(playbackError = null)
        }
    }

    private fun startPolling(c: MediaController) {
        pollJob = scope.launch {
            _state.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { active ->
                while (active) {
                    refresh(c)
                    delay(200)
                }
            }
        }
    }

    private fun refresh(c: MediaController) {
        val extras = c.sessionExtras
        val remaining = extras.getLong(SESSION_EXTRA_SLEEP_REMAINING, -1L).takeIf { it >= 0 }
        _state.value = _state.value.copy(
            bookId = c.currentMediaItem?.mediaId?.let(::bookIdFromMediaId),
            chapterIndex = c.currentMediaItemIndex.coerceAtLeast(0),
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            isPlaying = c.isPlaying,
            speed = c.playbackParameters.speed,
            sleepRemainingMs = remaining,
            sleepEndOfChapter = extras.getBoolean(SESSION_EXTRA_SLEEP_END_OF_CHAPTER, false),
        )
    }

    private fun withController(block: (MediaController) -> Unit) {
        scope.launch {
            val c = runCatching { controller.await() }.getOrNull() ?: return@launch
            block(c)
            refresh(c)
        }
    }

    /**
     * Loads [book] into the player at its saved chapter/position/speed (see [restoreTarget]).
     * No-op if already loaded. Calls are serialised.
     */
    /** Loads [book] where it was left; with [play], also starts it once it is loaded. */
    fun openBook(book: Book, play: Boolean = false) {
        if (book.chapters.isEmpty()) return
        scope.launch {
            openMutex.withLock {
                val c = runCatching { controller.await() }.getOrNull() ?: return@launch
                val alreadyLoaded = c.playbackState != Player.STATE_ENDED && c.mediaItemCount == book.chapters.size &&
                    c.currentMediaItem?.mediaId?.let(::bookIdFromMediaId) == book.id
                if (alreadyLoaded) { if (play) c.play(); refresh(c); return@launch }
                val saved = container.bookStateRepository.load(book.id)
                val target = restoreTarget(saved, book.chapters.map { it.name }, container.playerSettings.prefs.first().defaultSpeed)
                if (saved?.finished == true) container.bookStateRepository.setFinished(book.id, false)
                val items = book.chapters.mapIndexed { i, ch ->
                    MediaItem.Builder()
                        .setMediaId(mediaIdFor(book.id, i))
                        .setUri(ch.mp3Uri)
                        .setMediaMetadata(MediaMetadata.Builder().setTitle(ch.name).setAlbumTitle(book.title).build())
                        .build()
                }
                _state.value = _state.value.copy(playbackError = null)
                c.pause() // lets the service persist the previous book before the playlist is swapped
                // "End of chapter" was set for the previous book and must not carry over; a running countdown does.
                c.sendCustomCommand(SessionCommand(ACTION_BOOK_SWITCHED, Bundle.EMPTY), Bundle.EMPTY)
                c.setMediaItems(items, target.chapterIndex, target.positionMs)
                c.playbackParameters = PlaybackParameters(target.speed)
                c.prepare()
                if (play) c.play()
                refresh(c)
            }
        }
    }

    /** Starts playback (after a lookup paused it); does nothing when already playing. */
    fun play() = withController { if (!it.isPlaying) it.play() }

    /** Pauses without ever starting playback (unlike [playPause]); does not trigger [onFirstPlayback]. */
    fun pause() = withController { it.pause() }

    fun playPause() = withController { c ->
        if (c.isPlaying) c.pause() else {
            if (!notificationPermissionAsked) {
                notificationPermissionAsked = true
                onFirstPlayback?.invoke()
            }
            c.play()
        }
    }

    fun seekTo(ms: Long) = withController { it.seekTo(ms.coerceAtLeast(0)) }

    fun skip(deltaMs: Long) = withController { c ->
        val duration = c.duration.takeIf { it != C.TIME_UNSET }
        val target = (c.currentPosition + deltaMs).coerceAtLeast(0)
        c.seekTo(if (duration != null) target.coerceAtMost(duration) else target)
    }

    fun setSpeed(x: Float) = withController { it.playbackParameters = PlaybackParameters(x.coerceIn(0.5f, 3.0f)) }

    fun seekChapter(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) c.seekTo(index, 0)
    }

    /** Null cancels the timer. */
    fun setSleep(durationMs: Long?) = sendSleep(Bundle().apply { putLong(EXTRA_SLEEP_MS, durationMs ?: -1L) })

    fun setSleepEndOfChapter() = sendSleep(Bundle().apply { putBoolean(EXTRA_SLEEP_END_OF_CHAPTER, true) })

    private fun sendSleep(args: Bundle) = withController { it.sendCustomCommand(SessionCommand(ACTION_SET_SLEEP, Bundle.EMPTY), args) }

    fun bookmark(cueText: String? = null) = withController { c ->
        val args = Bundle().apply { if (cueText != null) putString(EXTRA_CUE_TEXT, cueText) }
        c.sendCustomCommand(SessionCommand(ACTION_BOOKMARK_SENTENCE, Bundle.EMPTY), args)
    }

    fun release() {
        released = true
        pollJob?.cancel()
        scope.cancel()
        MediaController.releaseFuture(future) // safe whether or not the connection has completed
    }
}
