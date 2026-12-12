package app.vsmobile.playback

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PositionSaverTest {
    private var now = 0L
    private val saves = mutableListOf<Pair<Int, Long>>()
    private val saver = PositionSaver(clock = { now }, save = { c, p -> saves += c to p })

    @Test fun savesEvery5sOnlyWhilePlaying() = runTest {
        now = 0; saver.onTick(true, 0, 0)
        assertEquals(listOf(0 to 0L), saves)
        now = 4_000; saver.onTick(true, 0, 4_000)
        assertEquals(1, saves.size)
        now = 5_000; saver.onTick(true, 0, 5_000)
        assertEquals(listOf(0 to 0L, 0 to 5_000L), saves)
        now = 20_000; saver.onTick(false, 0, 20_000)
        assertEquals(2, saves.size)
    }

    @Test fun pauseAlwaysSavesAndChapterChangeSavesZero() = runTest {
        saver.onPauseOrStop(2, 7_000)
        assertEquals(listOf(2 to 7_000L), saves)
        saver.onChapterChanged(3)
        assertEquals(listOf(2 to 7_000L, 3 to 0L), saves)
    }
}
