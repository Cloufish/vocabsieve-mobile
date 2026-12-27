package app.vsmobile.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the transcript auto-scrolls with playback. A manual scroll pauses it until the user taps "Follow", or (see
 * TranscriptView's followAfterMs) until the book has played on for a while after the last scroll.
 */
class FollowState {
    var following by mutableStateOf(true)
        private set

    /** Counts manual scrolls, so a wait for the next one starts again with each. */
    var scrolls by mutableIntStateOf(0)
        private set

    fun onUserScroll() {
        following = false
        scrolls++
    }

    fun onFollowTapped() { following = true }

    /** Call when the current cue changes; returns whether to auto-scroll to it. */
    fun onCueChanged(): Boolean = following
}
