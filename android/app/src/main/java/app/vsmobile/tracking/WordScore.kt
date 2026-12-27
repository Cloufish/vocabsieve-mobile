package app.vsmobile.tracking

/** The evidence for one word: heard in transcripts, looked up, and in the user's mature, young or other (new) Anki notes (as target or in context). */
data class WordRecord(
    val seen: Int = 0,
    val lookups: Int = 0,
    val matureTgt: Int = 0,
    val matureCtx: Int = 0,
    val youngTgt: Int = 0,
    val youngCtx: Int = 0,
    val newTgt: Int = 0,
    val newCtx: Int = 0,
)

/** Points per piece of evidence; the defaults are the desktop's. */
data class ScoreWeights(
    val seen: Int = 8,
    val lookup: Int = 15,
    val matureTgt: Int = 70,
    val matureCtx: Int = 30,
    val youngTgt: Int = 40,
    val youngCtx: Int = 20,
)

enum class WordState { UNKNOWN, LEARNING, KNOWN }

fun wordScore(r: WordRecord, w: ScoreWeights): Long =
    r.seen.toLong() * w.seen + r.lookups.toLong() * w.lookup +
        r.matureTgt.toLong() * w.matureTgt + r.matureCtx.toLong() * w.matureCtx +
        r.youngTgt.toLong() * w.youngTgt + r.youngCtx.toLong() * w.youngCtx

/**
 * Known: score at least [threshold]. Learning: below it, with a lookup or an Anki note of its own (a new one gives no points, but it is in Anki).
 * Unknown: the rest, including words that were only heard (one listen must not turn every word "learning") and words only in
 * the sentence of someone else's note (they add their context points, nothing more).
 */
fun wordState(r: WordRecord?, w: ScoreWeights, threshold: Int): WordState {
    if (r == null) return WordState.UNKNOWN
    if (wordScore(r, w) >= threshold) return WordState.KNOWN
    val ankiOrLookup = r.lookups + r.matureTgt + r.youngTgt + r.newTgt
    return if (ankiOrLookup > 0) WordState.LEARNING else WordState.UNKNOWN
}
