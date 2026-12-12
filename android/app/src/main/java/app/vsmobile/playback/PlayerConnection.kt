package app.vsmobile.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.C
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import app.vsmobile.VsApp
import app.vsmobile.library.Book
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class PlayerUiState(
    val bookId: String? = null,
    val chapterIndex: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val speed: Float = 1.0f,
    val sleepRemainingMs: Long? = null,
    val sleepEndOfChapter: Boolean = false,
)

/** UI-side wrapper around a [MediaController] bound to [PlaybackService]. Call [release] when done. */
class PlayerConnection(context: Context) {
    private val appContext = context.applicationContext
    private val container = (appContext as VsApp).container
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller = CompletableDeferred<MediaController>()
    private var pollJob: Job? = null
    private var connected: MediaController? = null
    private var notificationPermissionAsked = false

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    /** Called the first time the user starts playback; the UI uses it to request POST_NOTIFICATIONS (API 33+). */
    var onFirstPlayback: (() -> Unit)? = null

    init {
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        future.addListener({
            runCatching { future.get() }
                .onSuccess { connected = it; controller.complete(it); startPolling(it) }
                .onFailure { controller.completeExceptionally(it) }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun startPolling(c: MediaController) {
        pollJob = scope.launch {
            while (true) {
                refresh(c)
                delay(200)
            }
        }
    }

    private fun refresh(c: MediaController) {
        val extras = c.sessionExtras
        val remaining = extras.getLong(SESSION_EXTRA_SLEEP_REMAINING, -1L).takeIf { it >= 0 }
        _state.value = PlayerUiState(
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

    /** Loads [book] into the player at its saved chapter/position/speed (or chapter 0, 0 ms, default speed). No-op if already loaded. */
    fun openBook(book: Book) {
        if (book.chapters.isEmpty()) return
        scope.launch {
            val c = runCatching { controller.await() }.getOrNull() ?: return@launch
            val alreadyLoaded = c.mediaItemCount == book.chapters.size &&
                c.currentMediaItem?.mediaId?.let(::bookIdFromMediaId) == book.id
            if (alreadyLoaded) { refresh(c); return@launch }
            val saved = container.bookStateRepository.load(book.id)
            val speed = saved?.speed ?: container.playerSettings.prefs.first().defaultSpeed
            val index = (saved?.chapterIndex ?: 0).coerceIn(0, book.chapters.lastIndex)
            val position = if (saved != null) saved.positionMs.coerceAtLeast(0) else 0L
            val items = book.chapters.mapIndexed { i, ch ->
                MediaItem.Builder()
                    .setMediaId(mediaIdFor(book.id, i))
                    .setUri(ch.mp3Uri)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(ch.name).setAlbumTitle(book.title).build())
                    .build()
            }
            c.pause() // lets the service persist the previous book before the playlist is swapped
            c.setMediaItems(items, index, position)
            c.playbackParameters = PlaybackParameters(speed)
            c.prepare()
            refresh(c)
        }
    }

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
        pollJob?.cancel()
        scope.cancel()
        connected?.release()
    }
}
