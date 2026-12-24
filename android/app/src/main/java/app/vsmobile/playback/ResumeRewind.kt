package app.vsmobile.playback

/**
 * How far to go back when playback resumes after a pause of [pausedMs], so the listener hears the start of the
 * sentence again: nothing under 10 s (a quick look-up), 2 s up to a minute, 5 s up to an hour, 10 s after that.
 */
fun resumeRewindMs(pausedMs: Long): Long = when {
    pausedMs < 10_000 -> 0
    pausedMs < 60_000 -> 2_000
    pausedMs < 3_600_000 -> 5_000
    else -> 10_000
}
