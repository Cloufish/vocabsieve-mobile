package app.vsmobile.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Whether the transcript auto-scrolls with playback. A manual scroll pauses it until the user taps "Follow". */
class FollowState {
    var following by mutableStateOf(true)
        private set

    fun onUserScroll() { following = false }

    fun onFollowTapped() { following = true }

    /** Call when the current cue changes; returns whether to auto-scroll to it. */
    fun onCueChanged(): Boolean = following
}
