package app.vsmobile.ui.player

/**
 * Remembers whether opening a word lookup paused the book, so closing it (or adding the card, which closes it)
 * can start the book again. Playback the user had already paused stays paused.
 */
class LookupResume {
    private var resumeOnClose = false

    /** The lookup sheet is opening; returns true when the book should be paused now. */
    fun onOpen(isPlaying: Boolean, autoPause: Boolean, resumeAfter: Boolean): Boolean {
        val pause = autoPause && isPlaying
        resumeOnClose = pause && resumeAfter
        return pause
    }

    /** The lookup sheet closed; returns true when the book should play again. */
    fun onClose(): Boolean = resumeOnClose.also { resumeOnClose = false }
}
