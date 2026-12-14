package app.vsmobile.ui.mining

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.vsmobile.USER_AGENT
import java.io.File

/** Previews take audio focus, so the audiobook pauses or ducks instead of playing underneath. */
private val PREVIEW_AUDIO = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()

/**
 * Plays [file] from the start each time [request] rises, with its own short-lived player. The player is released when
 * it finishes, when [version] changes (the file was re-cut, so a player still holding it must go) and when this leaves
 * the composition. A re-cut alone never starts playback.
 */
@Composable
fun ClipPreview(file: File?, request: Int, version: Int) {
    val context = LocalContext.current
    val started = remember { mutableIntStateOf(0) }
    DisposableEffect(file, request, version) {
        var player: ExoPlayer? = null
        if (file != null && request > started.intValue && file.isFile) {
            started.intValue = request
            player = ExoPlayer.Builder(context).build().also { p ->
                p.setAudioAttributes(PREVIEW_AUDIO, true)
                p.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            p.release()
                            player = null
                        }
                    }
                })
                p.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
                p.prepare()
                p.play()
            }
        }
        onDispose { player?.release() }
    }
}

/**
 * Streams [url] with its own short-lived player each time [request] rises (a pronunciation preview), releasing it
 * when it finishes, on a later request and when this leaves the composition. A failed stream just ends silently.
 */
@Composable
fun UrlPreview(url: String?, request: Int, onError: (String) -> Unit = {}) {
    val context = LocalContext.current
    val started = remember { mutableIntStateOf(0) }
    DisposableEffect(request) {
        var player: ExoPlayer? = null
        if (url != null && request > started.intValue) {
            started.intValue = request
            // The data source carries the app's User-Agent (ExoPlayer's default would announce itself instead).
            val sources = DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT))
            player = ExoPlayer.Builder(context).setMediaSourceFactory(sources).build().also { p ->
                p.setAudioAttributes(PREVIEW_AUDIO, true)
                p.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            p.release()
                            player = null
                        }
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        onError(error.cause?.message ?: error.errorCodeName)
                        p.release()
                        player = null
                    }
                })
                p.setMediaItem(MediaItem.fromUri(url))
                p.prepare()
                p.play()
            }
        }
        onDispose { player?.release() }
    }
}
