package app.vsmobile.ui.mining

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * Plays [file] from the start each time [request] changes (and is above 0), with its own short-lived player that is
 * released when it finishes, when a new request arrives, and when this leaves the composition.
 */
@Composable
fun ClipPreview(file: File?, request: Int) {
    val context = LocalContext.current
    DisposableEffect(file, request) {
        var player: ExoPlayer? = null
        if (file != null && request > 0 && file.isFile) {
            player = ExoPlayer.Builder(context).build().also { p ->
                p.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) p.release()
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
