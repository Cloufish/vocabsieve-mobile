package app.vsmobile.playback

/** Throttles position persistence: every [intervalMs] while playing, plus explicit pause/chapter saves. */
class PositionSaver(
    private val intervalMs: Long = 5_000,
    private val clock: () -> Long,
    private val save: suspend (chapterIndex: Int, positionMs: Long) -> Unit,
) {
    private var lastSaveAt: Long? = null

    suspend fun onTick(isPlaying: Boolean, chapterIndex: Int, positionMs: Long) {
        if (!isPlaying) return
        val now = clock()
        val last = lastSaveAt
        if (last == null || now - last >= intervalMs) persist(now, chapterIndex, positionMs)
    }

    suspend fun onPauseOrStop(chapterIndex: Int, positionMs: Long) = persist(clock(), chapterIndex, positionMs)

    suspend fun onChapterChanged(newIndex: Int) = persist(clock(), newIndex, 0L)

    private suspend fun persist(now: Long, chapterIndex: Int, positionMs: Long) {
        lastSaveAt = now
        save(chapterIndex, positionMs)
    }
}
