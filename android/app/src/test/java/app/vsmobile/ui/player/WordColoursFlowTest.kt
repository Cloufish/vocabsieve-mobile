package app.vsmobile.ui.player

import app.vsmobile.tracking.WordColours
import app.vsmobile.tracking.WordState
import app.vsmobile.transcript.Cue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WordColoursFlowTest {
    private val a = listOf(Cue(0, 1000, "Haus", false))
    private val b = listOf(Cue(0, 1000, "Hund", false))
    private fun colours(w: String) = WordColours(mapOf(w to WordState.KNOWN), anki = true)

    @Test fun followsTheChapterAndIsNullBetweenTranscripts() = runTest(UnconfinedTestDispatcher()) {
        val transcript = MutableStateFlow<TranscriptUi>(TranscriptUi.Loading)
        val asked = mutableListOf<List<Cue>>()
        val forCues = { cues: List<Cue> -> asked += cues; flowOf<WordColours?>(colours(cues.first().text)) }
        val out = mutableListOf<WordColours?>()
        backgroundScope.launch { wordColoursFor(transcript, forCues).collect { out += it } }
        assertEquals(listOf<WordColours?>(null), out)
        transcript.value = TranscriptUi.Ready(a, stale = false)
        transcript.value = TranscriptUi.Missing("x.srt")
        transcript.value = TranscriptUi.Ready(b, stale = false)
        assertEquals(listOf(null, colours("Haus"), null, colours("Hund")), out)
        assertEquals(listOf(a, b), asked)
    }

    @Test fun aChangedStaleFlagDoesNotStartTheColouringAgain() = runTest(UnconfinedTestDispatcher()) {
        val transcript = MutableStateFlow<TranscriptUi>(TranscriptUi.Ready(a, stale = false))
        var calls = 0
        val forCues = { _: List<Cue> -> calls++; flowOf<WordColours?>(colours("Haus")) }
        backgroundScope.launch { wordColoursFor(transcript, forCues).collect { } }
        transcript.value = TranscriptUi.Ready(a, stale = true)
        assertEquals(1, calls)
    }
}
