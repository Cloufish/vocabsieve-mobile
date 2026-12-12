package app.vsmobile.playback

import app.vsmobile.data.BookState

data class RestoreTarget(val chapterIndex: Int, val positionMs: Long, val speed: Float)

/**
 * Decides where to start a book: saved state, or chapter 0 at 0 ms. A finished book restarts from the
 * beginning. The saved chapter is resolved by name in [chapterNames] first (files may have been added or
 * removed since), then by saved index, then falls back to 0. Speed is clamped to 0.5-3.0.
 */
fun restoreTarget(state: BookState?, chapterNames: List<String>, defaultSpeed: Float): RestoreTarget {
    if (state == null) return RestoreTarget(0, 0L, defaultSpeed.coerceIn(0.5f, 3.0f))
    val speed = state.speed.coerceIn(0.5f, 3.0f)
    if (state.finished) return RestoreTarget(0, 0L, speed)
    val byName = chapterNames.indexOf(state.chapterName)
    val index = when {
        byName >= 0 -> byName
        state.chapterIndex in chapterNames.indices -> state.chapterIndex
        else -> return RestoreTarget(0, 0L, speed)
    }
    return RestoreTarget(index, state.positionMs.coerceAtLeast(0), speed)
}
