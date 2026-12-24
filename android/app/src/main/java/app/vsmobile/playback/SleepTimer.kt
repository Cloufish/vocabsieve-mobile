package app.vsmobile.playback

/** Countdown sleep timer. "End of chapter" is a separate flag handled by the service. */
class SleepTimer(private val clock: () -> Long) {
    private var deadline: Long? = null

    fun start(durationMs: Long) { deadline = clock() + durationMs }

    fun extend(ms: Long) { deadline = deadline?.plus(ms) }

    fun cancel() { deadline = null }

    fun remainingMs(): Long? = deadline?.let { (it - clock()).coerceAtLeast(0) }

    fun isExpired(): Boolean = deadline?.let { clock() > it } ?: false
}

/** The timer plus the "end of chapter" flag, which exclude each other; a cancel (no duration, no flag) clears both. */
class SleepState(clock: () -> Long) {
    val timer = SleepTimer(clock)
    var endOfChapter = false
        private set

    fun apply(durationMs: Long, endOfChapter: Boolean) {
        timer.cancel()
        this.endOfChapter = endOfChapter
        if (!endOfChapter && durationMs > 0) timer.start(durationMs)
    }

    fun clearEndOfChapter() { endOfChapter = false }

    /** Opening another book ends "end of chapter" (it was for the old book); a running countdown carries on. */
    fun onBookSwitch() { clearEndOfChapter() }
}

/** The sleep timer fades out over its last [SLEEP_FADE_MS]: full volume before, quieter each second, silent at 0. */
const val SLEEP_FADE_MS = 10_000L

fun sleepFadeVolume(remainingMs: Long?): Float =
    if (remainingMs == null || remainingMs >= SLEEP_FADE_MS) 1f else (remainingMs.toFloat() / SLEEP_FADE_MS).coerceIn(0f, 1f)
