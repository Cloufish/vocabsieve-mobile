package app.vsmobile.ui.player

import app.vsmobile.transcript.Cue

/** What the sentence loop does at a playback position. */
sealed interface LoopStep {
    data object Stay : LoopStep
    data class Seek(val ms: Long) : LoopStep
    /** The listener moved away on purpose (a seek, another sentence): the loop ends. */
    data object Stop : LoopStep
}

/** Back to [cue]'s start once its end is reached; a jump well outside it ends the loop. */
fun loopStep(cue: Cue, positionMs: Long): LoopStep = when {
    positionMs < cue.startMs - 1_500 || positionMs > cue.endMs + 3_000 -> LoopStep.Stop
    positionMs >= cue.endMs -> LoopStep.Seek(cue.startMs)
    else -> LoopStep.Stay
}

/**
 * "Pause after each line": true when playback just ran past [cue]'s end, moving from [prevMs] to [nowMs] in one
 * ordinary step (a seek or a jump of more than [maxStepMs] doesn't count).
 */
fun reachedLineEnd(cue: Cue, prevMs: Long, nowMs: Long, maxStepMs: Long = 3_000): Boolean =
    prevMs < cue.endMs && nowMs >= cue.endMs && nowMs - prevMs in 0..maxStepMs
