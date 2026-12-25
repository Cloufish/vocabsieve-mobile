package app.vsmobile.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import app.vsmobile.MainActivity
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.vsmobile.VsApp
import app.vsmobile.tracking.ChapterKey
import app.vsmobile.tracking.SeenRecorder
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.readTranscript
import kotlinx.coroutines.flow.first
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

const val ACTION_BOOKMARK_SENTENCE = "app.vsmobile.BOOKMARK_SENTENCE"
const val ACTION_SET_SLEEP = "app.vsmobile.SET_SLEEP"
/** Sent when another book is opened: clears only the "end of chapter" flag. */
const val ACTION_BOOK_SWITCHED = "app.vsmobile.BOOK_SWITCHED"
const val EXTRA_CUE_TEXT = "cueText"
/** Sleep duration in ms; absent or negative cancels. */
const val EXTRA_SLEEP_MS = "sleepMs"
const val EXTRA_SLEEP_END_OF_CHAPTER = "sleepEndOfChapter"
/** Session extras published by the service every second. */
const val SESSION_EXTRA_SLEEP_REMAINING = "sleepRemainingMs"
const val SESSION_EXTRA_SLEEP_END_OF_CHAPTER = "sleepEndOfChapter"

fun mediaIdFor(bookId: String, index: Int) = "$bookId#$index"
/** Book ids may contain '#', so split on the last one. */
fun bookIdFromMediaId(mediaId: String): String? = mediaId.substringBeforeLast('#', "").ifEmpty { null }

class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Log.e("PlaybackService", "coroutine failed", e) })
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val sleep = SleepState(SystemClock::elapsedRealtime)
    private var lastPublishedRemaining: Long? = -2
    private var lastPublishedFlag = false
    @Volatile private var headsetNextMines = false
    @Volatile private var rewindOnResume = true
    /** When playback was last paused (elapsedRealtime), or -1: then resuming doesn't rewind. */
    private var pausedAt = -1L

    private val container get() = (application as VsApp).container

    /** Counts the time spent listening, per day ("Listened today"). */
    private val listened by lazy {
        app.vsmobile.stats.ListenRecorder(container.appScope, { ms -> container.listeningStats.add(ms) }, SystemClock::elapsedRealtime)
    }

    /** Counts heard sentences. Its work runs in the app scope, so it needs no UI and its pending writes outlive the service. */
    private val seen by lazy {
        SeenRecorder(
            scope = container.appScope,
            language = { container.profileStore.active.first().lang },
            keysFor = container::wordKeysFor,
            cuesFor = ::transcriptCues,
            record = container.trackingStore::recordSeen,
            clock = SystemClock::elapsedRealtime,
        )
    }

    private suspend fun transcriptCues(bookId: String, chapterName: String): List<Cue>? {
        container.libraryRepository.ensureLoaded()
        val chapter = container.libraryRepository.books.value.firstOrNull { it.id == bookId }
            ?.chapters?.firstOrNull { it.name == chapterName }
        return chapter?.srtUri?.let { readTranscript(contentResolver, it) }
    }

    private fun keyOf(item: MediaItem?): ChapterKey? {
        val bookId = item?.mediaId?.let(::bookIdFromMediaId) ?: return null
        return ChapterKey(bookId, item.mediaMetadata.title?.toString().orEmpty())
    }

    private fun currentKey() = keyOf(player.currentMediaItem)

    private val saver = PositionSaver(clock = SystemClock::elapsedRealtime) { chapter, position ->
        val bookId = currentBookId() ?: return@PositionSaver
        container.bookStateRepository.savePosition(bookId, chapter, chapterNameAt(chapter), position, player.playbackParameters.speed)
    }

    /** Chapter base name; set as the media item title when the book is opened. */
    private fun chapterNameAt(index: Int): String =
        player.getMediaItemAt(index.coerceIn(0, player.mediaItemCount - 1)).mediaMetadata.title?.toString().orEmpty()

    private fun currentBookId(): String? =
        player.currentMediaItem?.mediaId?.let(::bookIdFromMediaId)

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    this,
                    DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(playerListener)
        scope.launch { container.miningSettings.prefs.map { it.headsetNextMines }.distinctUntilChanged().collect { headsetNextMines = it } }
        scope.launch { container.playerSettings.prefs.map { it.rewindOnResume }.distinctUntilChanged().collect { rewindOnResume = it } }
        scope.launch { container.playerSettings.prefs.map { it.skipSilence }.distinctUntilChanged().collect { player.skipSilenceEnabled = it } }

        val bookmarkButton = CommandButton.Builder(CommandButton.ICON_BOOKMARK_UNFILLED)
            .setDisplayName("Bookmark")
            .setSessionCommand(SessionCommand(ACTION_BOOKMARK_SENTENCE, Bundle.EMPTY))
            .build()
        session = MediaSession.Builder(this, HeadsetNextPlayer(player, { headsetNextMines }, ::bookmarkFromHeadset))
            .setCallback(sessionCallback)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setMediaButtonPreferences(ImmutableList.of(bookmarkButton))
            .build()

        scope.launch {
            while (true) {
                delay(1_000)
                tick()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) seen.onPlayStart(currentKey(), player.currentPosition)
            if (!isPlaying) {
                seen.onPaused(currentKey(), player.currentPosition)
                listened.onPaused()
                scope.launch { saver.onPauseOrStop(player.currentMediaItemIndex, player.currentPosition) }
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            when (reason) {
                Player.DISCONTINUITY_REASON_SEEK, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> {
                    // A place chosen while paused (a tapped timestamp) is where playback should start.
                    if (!player.playWhenReady) pausedAt = -1
                    seen.onSeek(keyOf(oldPosition.mediaItem), oldPosition.positionMs, keyOf(newPosition.mediaItem), newPosition.positionMs)
                }
                // positionMs of newPosition already belongs to the new chapter.
                Player.DISCONTINUITY_REASON_AUTO_TRANSITION ->
                    seen.onAutoTransition(keyOf(oldPosition.mediaItem), keyOf(newPosition.mediaItem), newPosition.positionMs, oldPosition.positionMs)
                // Anything else (a replaced playlist included) is neither: the next tick starts fresh.
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) return
            scope.launch { saver.onChapterChanged(player.currentMediaItemIndex) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Paused by the user, a call, unplugged headphones or the sleep timer; not the end of a chapter.
            if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) pausedAt = SystemClock.elapsedRealtime()
            else if (playWhenReady && pausedAt >= 0) {
                val back = if (rewindOnResume) resumeRewindMs(SystemClock.elapsedRealtime() - pausedAt) else 0
                pausedAt = -1
                if (back > 0) player.seekTo((player.currentPosition - back).coerceAtLeast(0))
            }
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                // "Sleep at end of chapter": a natural end. Resuming auto-transitions; nothing is counted twice.
                seen.onEnded(player.currentPosition)
                clearEndOfChapterSleep()
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_ENDED) return
            seen.onEnded(player.currentPosition)
            // Last chapter finished (a following chapter would have caused a transition instead).
            clearEndOfChapterSleep()
            val bookId = currentBookId() ?: return
            scope.launch {
                container.bookStateRepository.setFinished(bookId, true)
                saver.onPauseOrStop(player.currentMediaItemIndex, player.currentPosition)
            }
        }
    }

    private fun clearEndOfChapterSleep() {
        sleep.clearEndOfChapter()
        player.pauseAtEndOfMediaItems = false
    }

    private suspend fun tick() {
        saver.onTick(player.isPlaying, player.currentMediaItemIndex, player.currentPosition)
        seen.tick(currentKey(), player.isPlaying, player.currentPosition, player.playbackParameters.speed)
        listened.tick(player.isPlaying)
        if (sleep.timer.isExpired()) {
            sleep.timer.cancel()
            player.pause()
        }
        // Fade out over the timer's last seconds instead of cutting off mid-sentence; back to full once it's done
        // (or cancelled, or extended), so the next play isn't quiet.
        val volume = if (player.isPlaying) sleepFadeVolume(sleep.timer.remainingMs()) else 1f
        if (player.volume != volume) player.volume = volume
        publishSleepState()
    }

    private fun publishSleepState() {
        val remaining = sleep.timer.remainingMs()
        if (remaining == lastPublishedRemaining && sleep.endOfChapter == lastPublishedFlag) return
        lastPublishedRemaining = remaining
        lastPublishedFlag = sleep.endOfChapter
        session?.setSessionExtras(Bundle().apply {
            putLong(SESSION_EXTRA_SLEEP_REMAINING, remaining ?: -1L)
            putBoolean(SESSION_EXTRA_SLEEP_END_OF_CHAPTER, sleep.endOfChapter)
        })
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_BOOKMARK_SENTENCE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_SET_SLEEP, Bundle.EMPTY))
                .add(SessionCommand(ACTION_BOOK_SWITCHED, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.accept(commands, MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_BOOKMARK_SENTENCE -> addBookmark(args.getString(EXTRA_CUE_TEXT))
                ACTION_SET_SLEEP -> {
                    val ms = args.getLong(EXTRA_SLEEP_MS, -1L)
                    val endOfChapter = args.getBoolean(EXTRA_SLEEP_END_OF_CHAPTER, false)
                    sleep.apply(ms, endOfChapter)
                    player.pauseAtEndOfMediaItems = endOfChapter
                    publishSleepState()
                }
                ACTION_BOOK_SWITCHED -> {
                    sleep.onBookSwitch()
                    player.pauseAtEndOfMediaItems = false
                    publishSleepState()
                }
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun addBookmark(cueText: String?) {
        val bookId = currentBookId() ?: return
        val chapter = player.currentMediaItemIndex
        val name = chapterNameAt(chapter)
        val position = player.currentPosition
        scope.launch { container.bookStateRepository.addBookmark(bookId, chapter, name, position, cueText) }
    }

    private fun bookmarkFromHeadset() {
        addBookmark(null)
        android.widget.Toast.makeText(this, "Bookmarked", android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        if (player.mediaItemCount > 0) {
            runBlocking { saver.onPauseOrStop(player.currentMediaItemIndex, player.currentPosition) }
            seen.onPaused(currentKey(), player.currentPosition)
            listened.onPaused()
        }
        scope.cancel()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }
}
