package app.vsmobile.ui.player

/**
 * Remembers whether opening a word lookup paused the book, so closing it (or adding the card, which closes it)
 * can start the book again. Playback the user had already paused stays paused. It also remembers where the tapped
 * word's line starts, so that closing goes back to it: the line went on playing while the word was being tapped.
 */
class LookupResume {
    /** The start of the tapped word's line, in chapter [chapterIndex]. */
    data class LineStart(val chapterIndex: Int, val ms: Long)

    /** What closing the lookup does: seek to [rewindTo] first (when not null), then [play]. */
    data class Close(val play: Boolean, val rewindTo: LineStart?)

    private var resumeOnClose = false
    private var rewindTo: LineStart? = null

    /**
     * The lookup sheet is opening; returns true when the book should be paused now. [line] is where the tapped word's
     * line starts (null: not opened from a word); the book goes back there on close only if it was playing.
     */
    fun onOpen(isPlaying: Boolean, autoPause: Boolean, resumeAfter: Boolean, line: LineStart? = null, rewind: Boolean = false): Boolean {
        val pause = autoPause && isPlaying
        resumeOnClose = pause && resumeAfter
        rewindTo = line?.takeIf { rewind && isPlaying }
        return pause
    }

    /** The lookup sheet closed; says what to do, once. */
    fun onClose(): Close = Close(resumeOnClose, rewindTo).also {
        resumeOnClose = false
        rewindTo = null
    }
}
