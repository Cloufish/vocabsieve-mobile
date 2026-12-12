package app.vsmobile.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptTest {
    private val t = Transcript(
        listOf(Cue(1000, 2000, "A.", false), Cue(3000, 4000, "B.", false), Cue(6000, 7000, "C.", false)),
    )

    @Test fun indexAtCoversGapsAndEdges() {
        assertEquals(-1, t.indexAt(999))
        assertEquals(0, t.indexAt(1000))
        assertEquals(0, t.indexAt(2500)) // gap: stays on last started
        assertEquals(2, t.indexAt(99_999))
        assertEquals(-1, Transcript(emptyList()).indexAt(5000))
    }

    @Test fun previousAndNextStart() {
        assertEquals(3000L, t.previousStart(4600)) // >1.5 s into cue 1 -> restart cue 1
        assertEquals(1000L, t.previousStart(3500)) // <1.5 s -> previous cue
        assertEquals(6000L, t.nextStart(3500))
        assertNull(t.nextStart(6500))
        assertEquals(1000L, t.nextStart(0))
        assertNull(Transcript(emptyList()).nextStart(0))
    }

    @Test fun previousStartWithNoCurrentCueIsNull() {
        assertNull(t.previousStart(500))
        assertNull(Transcript(emptyList()).previousStart(5000))
    }

    @Test fun previousStartOnFirstCueEarlyReturnsItsOwnStart() {
        assertEquals(1000L, t.previousStart(1200))
    }
}
