package app.vsmobile.ui.player

import app.vsmobile.transcript.Cue
import org.junit.Assert.assertEquals
import org.junit.Test

class FindSheetTest {
    private val cues = listOf(
        Cue(0, 1_000, "Der Baum bog sich.", false),
        Cue(1_000, 2_000, "Über den Fluss.", false),
        Cue(2_000, 3_000, "Ein Baumhaus!", false),
    )

    @Test fun findsIgnoringCaseAndAccents() {
        assertEquals(listOf(0, 2), findCues(cues, "baum"))
        assertEquals(listOf(1), findCues(cues, "uber"))
        assertEquals(emptyList<Int>(), findCues(cues, "  "))
        assertEquals(emptyList<Int>(), findCues(cues, "Haus am See"))
    }
}
