package app.vsmobile.tracking

import app.vsmobile.tracking.WordState.KNOWN
import app.vsmobile.tracking.WordState.LEARNING
import app.vsmobile.tracking.WordState.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Test

class WordScoreTest {
    private val w = ScoreWeights()

    @Test fun scoreWeighsEveryCounter() {
        assertEquals(8 * 2 + 15 + 70 + 30 * 3, wordScore(WordRecord(seen = 2, lookups = 1, matureTgt = 1, matureCtx = 3), w).toInt())
        assertEquals(40 * 2 + 20 * 5, wordScore(WordRecord(youngTgt = 2, youngCtx = 5), w).toInt())
    }

    @Test fun scoreDoesNotOverflowInt() {
        assertEquals(1000L * 2_000_000_000, wordScore(WordRecord(seen = 2_000_000_000), ScoreWeights(seen = 1000)))
    }

    @Test fun states() {
        assertEquals(UNKNOWN, wordState(null, w, 100))
        assertEquals(UNKNOWN, wordState(WordRecord(seen = 12), w, 100)) // 96, only heard
        assertEquals(KNOWN, wordState(WordRecord(seen = 13), w, 100)) // 104
        assertEquals(LEARNING, wordState(WordRecord(lookups = 1), w, 100))
        assertEquals(UNKNOWN, wordState(WordRecord(matureCtx = 1, youngCtx = 1, newCtx = 1), w, 100)) // only in other notes' sentences: 50 points, not learning
        assertEquals(KNOWN, wordState(WordRecord(matureCtx = 4), w, 100)) // context points still add up
        assertEquals(KNOWN, wordState(WordRecord(youngTgt = 1), w, 25)) // cognate threshold
        assertEquals(UNKNOWN, wordState(WordRecord(), ScoreWeights(0, 0, 0, 0, 0, 0), 100))
    }
}
