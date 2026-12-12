package app.vsmobile.transcript

private const val RESTART_THRESHOLD_MS = 1500L

class Transcript(val cues: List<Cue>) {
    /** Index of the last cue with startMs <= positionMs, or -1 if none. */
    fun indexAt(positionMs: Long): Int {
        var lo = 0
        var hi = cues.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /** Start of the current cue if more than 1.5 s into it, else the previous cue's start. Null with no current cue. */
    fun previousStart(positionMs: Long): Long? {
        val i = indexAt(positionMs)
        if (i < 0) return null
        val current = cues[i]
        if (positionMs - current.startMs > RESTART_THRESHOLD_MS || i == 0) return current.startMs
        return cues[i - 1].startMs
    }

    /** Start of the first cue beginning after positionMs, or null. */
    fun nextStart(positionMs: Long): Long? = cues.getOrNull(indexAt(positionMs) + 1)?.startMs
}
