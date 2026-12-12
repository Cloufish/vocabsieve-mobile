package app.vsmobile.playback

import app.vsmobile.data.BookState

data class RestoreTarget(val chapterIndex: Int, val positionMs: Long, val speed: Float)

/**
 * Decides where to start a book: saved state, or chapter 0 at 0 ms. A finished book restarts from the
 * beginning. Out-of-range chapter indices fall back to 0; speed is clamped to 0.5-3.0.
 */
fun restoreTarget(state: BookState?, chapterCount: Int, defaultSpeed: Float): RestoreTarget {
    if (state == null) return RestoreTarget(0, 0L, defaultSpeed.coerceIn(0.5f, 3.0f))
    val speed = state.speed.coerceIn(0.5f, 3.0f)
    if (state.finished || state.chapterIndex !in 0 until chapterCount) return RestoreTarget(0, 0L, speed)
    return RestoreTarget(state.chapterIndex, state.positionMs.coerceAtLeast(0), speed)
}
