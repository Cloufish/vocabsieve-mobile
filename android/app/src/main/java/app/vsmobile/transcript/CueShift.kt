package app.vsmobile.transcript

/** How far a book's transcript may be moved, either way. */
const val MAX_CUE_SHIFT_MS = 10_000L

/**
 * The cues moved by [offsetMs]: positive when the text should come later (the voice lags behind the highlight),
 * negative when earlier. Times never go below zero.
 */
fun shiftCues(cues: List<Cue>, offsetMs: Long): List<Cue> =
    if (offsetMs == 0L) cues
    else cues.map { it.copy(startMs = (it.startMs + offsetMs).coerceAtLeast(0), endMs = (it.endMs + offsetMs).coerceAtLeast(0)) }

/** "In time with the audio", "0.3 s later", "1.5 s earlier". */
fun cueShiftLabel(offsetMs: Long): String = when {
    offsetMs == 0L -> "In time with the audio"
    else -> "%.1f s %s".format(java.util.Locale.ROOT, kotlin.math.abs(offsetMs) / 1000.0, if (offsetMs > 0) "later" else "earlier")
}
