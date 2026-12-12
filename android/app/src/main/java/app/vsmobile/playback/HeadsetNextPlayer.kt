package app.vsmobile.playback

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player

/**
 * While [mines] is true, "next" from a headset button or a Bluetooth remote runs [onMine] (bookmark the current
 * sentence) instead of skipping. The UI's own chapter buttons seek to an index, so they are not affected.
 */
class HeadsetNextPlayer(player: Player, private val mines: () -> Boolean, private val onMine: () -> Unit) : ForwardingPlayer(player) {
    override fun seekToNext() {
        if (mines()) onMine() else super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        if (mines()) onMine() else super.seekToNextMediaItem()
    }

    // The session ignores a button whose command is unavailable (e.g. on the last chapter), so offer it while mining.
    override fun getAvailableCommands(): Player.Commands {
        val base = super.getAvailableCommands()
        return if (mines()) {
            base.buildUpon().addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).build()
        } else base
    }

    override fun isCommandAvailable(command: Int): Boolean =
        availableCommands.contains(command)
}
