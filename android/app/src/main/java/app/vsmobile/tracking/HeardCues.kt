package app.vsmobile.tracking

import app.vsmobile.transcript.Cue

/**
 * Finds the cues of one chapter that were heard: playback ran through the cue's end, and the same uninterrupted run
 * started no later than the cue's midpoint. Skipping over a cue never counts it. Not thread-safe.
 */
class HeardCues {
    private var cues: List<Cue> = emptyList()
    private val reported = HashSet<Long>()
    /** Where the current uninterrupted run started; null before playback and after the chapter end. */
    private var runStart: Long? = null
    private var lastPos = 0L
    private var lastSpeed = 1f

    /** Cues may arrive after playback started; positions before that are still credited. */
    fun setCues(cues: List<Cue>): List<Cue> {
        this.cues = cues.sortedBy { it.startMs }
        reported.clear()
        return if (runStart == null) emptyList() else finishedUpTo(lastPos, fromExclusive = Long.MIN_VALUE)
    }

    /** Playback starts or resumes at [positionMs]: the run continues if that is about where it stopped, else a new one begins. */
    fun onPlayStart(positionMs: Long) {
        if (runStart == null || kotlin.math.abs(positionMs - lastPos) > RESUME_SLACK_MS) startRun(positionMs)
        else lastPos = minOf(lastPos, positionMs)
    }

    /** A new position while playing at [speed]; returns the cues finished since the last call. */
    fun onPlaying(positionMs: Long, speed: Float, elapsedMs: Long): List<Cue> {
        if (runStart == null) return startRun(positionMs)
        // A speed change within the interval must not look like a jump: allow the faster of the two.
        val allowed = (maxOf(speed, lastSpeed) * elapsedMs).toLong() + JUMP_SLACK_MS
        lastSpeed = speed
        // A step back of a few ms is position jitter: it neither ends the run nor credits anything.
        if (positionMs < lastPos - BACK_JITTER_MS || positionMs - lastPos > allowed) return startRun(positionMs)
        if (positionMs <= lastPos) return emptyList()
        return advanceTo(positionMs)
    }

    /** Pause (or the position just before a seek): credits what was played up to [positionMs]. */
    fun onStopped(positionMs: Long): List<Cue> =
        if (runStart != null && positionMs > lastPos) advanceTo(positionMs) else emptyList()

    fun onSeek(toMs: Long) {
        startRun(toMs)
    }

    /** The chapter played to its natural end; cues starting beyond the last known position (a stale .srt) don't count. */
    fun onChapterEnd(): List<Cue> {
        if (runStart == null) return emptyList()
        val out = finishedUpTo(Long.MAX_VALUE, fromExclusive = lastPos, startBefore = lastPos)
        runStart = null
        return out
    }

    private fun startRun(positionMs: Long): List<Cue> {
        runStart = positionMs
        lastPos = positionMs
        return emptyList()
    }

    private fun advanceTo(positionMs: Long): List<Cue> {
        val out = finishedUpTo(positionMs, fromExclusive = lastPos)
        lastPos = positionMs
        return out
    }

    /** Unreported cues ending in (fromExclusive, toInclusive] whose midpoint is not before the run start. */
    private fun finishedUpTo(toInclusive: Long, fromExclusive: Long, startBefore: Long = Long.MAX_VALUE): List<Cue> {
        val start = runStart ?: return emptyList()
        val out = ArrayList<Cue>()
        for (c in cues) {
            if (c.endMs <= fromExclusive || c.endMs > toInclusive || c.startMs >= startBefore) continue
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
        /** A step back of up to this much while playing is jitter, not a seek. */
        const val BACK_JITTER_MS = 150L
    }
}
