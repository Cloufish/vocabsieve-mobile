package app.vsmobile.ui.player

/** What the time to the right of the progress bar shows; a tap moves to the next one. */
enum class TimeShown { CHAPTER_LENGTH, CHAPTER_LEFT, BOOK_LEFT;
    fun next(): TimeShown = entries[(ordinal + 1) % entries.size]
}

/**
 * Listening time still to go: [lengthMs] of audio from [positionMs] on (plus [laterChaptersMs] after this chapter),
 * at [speed]. Rounded up, so "0:01" stays until the very end.
 */
fun timeLeftMs(positionMs: Long, lengthMs: Long, speed: Float, laterChaptersMs: Long = 0): Long {
    val audio = (lengthMs - positionMs).coerceAtLeast(0) + laterChaptersMs.coerceAtLeast(0)
    val s = if (speed > 0f) speed else 1f
    return kotlin.math.ceil(audio / s.toDouble()).toLong()
}

/** "8:40", "−8:34" or "−4:12:05 book". [chapterLengthsMs] is null while the other chapters' lengths are unknown. */
fun timeLabel(shown: TimeShown, positionMs: Long, durationMs: Long, speed: Float, chapterIndex: Int, chapterLengthsMs: List<Long>?): String =
    when (shown) {
        TimeShown.CHAPTER_LENGTH -> formatTime(durationMs)
        TimeShown.CHAPTER_LEFT -> "\u2212" + formatTime(timeLeftMs(positionMs, durationMs, speed))
        TimeShown.BOOK_LEFT -> {
            val later = chapterLengthsMs?.drop(chapterIndex + 1)?.sum()
            if (later == null) "\u2212" + formatTime(timeLeftMs(positionMs, durationMs, speed))
            else "\u2212" + formatTime(timeLeftMs(positionMs, durationMs, speed, later)) + " book"
        }
    }
