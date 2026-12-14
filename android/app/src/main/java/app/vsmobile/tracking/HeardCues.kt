package app.vsmobile.tracking

import app.vsmobile.transcript.Cue

/**
 * Finds the cues of one chapter that were heard: playback ran through the cue's end, and the same uninterrupted run
 * started no later than the cue's midpoint. Skipping over a cue never counts it. Not thread-safe.
 */
class HeardCues {
    private var cues: List<Cue> = emptyList()
    private val reported = HashSet<Long>()
    /** Where the current uninterrupted run started; null before the first position. */
    private var runStart: Long? = null
    private var lastPos = 0L
    private var stopped = false

    /** Cues may arrive after playback started; positions before that are still credited. */
    fun setCues(cues: List<Cue>): List<Cue> {
        this.cues = cues.sortedBy { it.startMs }
        reported.clear()
        return if (runStart == null) emptyList() else finishedUpTo(lastPos, fromExclusive = Long.MIN_VALUE)
    }

    /** A new position while playing at [speed]; returns the cues finished since the last call. */
    fun onPlaying(positionMs: Long, speed: Float, elapsedMs: Long): List<Cue> {
        if (runStart == null) return startRun(positionMs)
        if (stopped) {
            stopped = false
            if (kotlin.math.abs(positionMs - lastPos) > RESUME_SLACK_MS) return startRun(positionMs)
            // Resuming a little behind where it stopped is the same run; cues already credited stay credited.
            lastPos = minOf(lastPos, positionMs)
        }
        val allowed = (speed * elapsedMs).toLong() + JUMP_SLACK_MS
        if (positionMs < lastPos || positionMs - lastPos > allowed) return startRun(positionMs)
        return advanceTo(positionMs)
    }

    /** Pause: the run continues if playback resumes at about the same position. */
    fun onStopped(positionMs: Long): List<Cue> {
        if (runStart == null) return emptyList()
        stopped = true
        return if (positionMs > lastPos) advanceTo(positionMs) else emptyList()
    }

    fun onSeek(toMs: Long) {
        startRun(toMs)
    }

    /** The chapter played to its natural end. */
    fun onChapterEnd(): List<Cue> {
        if (runStart == null) return emptyList()
        val out = finishedUpTo(Long.MAX_VALUE, fromExclusive = lastPos)
        runStart = null
        return out
    }

    private fun startRun(positionMs: Long): List<Cue> {
        runStart = positionMs
        lastPos = positionMs
        stopped = false
        return emptyList()
    }

    private fun advanceTo(positionMs: Long): List<Cue> {
        val out = finishedUpTo(positionMs, fromExclusive = lastPos)
        lastPos = positionMs
        return out
    }

    /** Unreported cues ending in (fromExclusive, toInclusive] whose midpoint is not before the run start. */
    private fun finishedUpTo(toInclusive: Long, fromExclusive: Long): List<Cue> {
        val start = runStart ?: return emptyList()
        val out = ArrayList<Cue>()
        for (c in cues) {
            if (c.endMs <= fromExclusive || c.endMs > toInclusive) continue
            if ((c.startMs + c.endMs) / 2 < start) continue
            if (reported.add(c.startMs)) out += c
        }
        return out
    }

    private companion object {
        /** A position further ahead than speed * elapsed + this is a seek, not playback. */
        const val JUMP_SLACK_MS = 1_500L
        /** A resume within this distance of where playback stopped continues the run. */
        const val RESUME_SLACK_MS = 1_500L
    }
}
