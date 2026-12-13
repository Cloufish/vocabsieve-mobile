package app.vsmobile.freq

import app.vsmobile.settings.FreqDisplay
import org.junit.Assert.assertEquals
import org.junit.Test

class StarsTest {
    @Test fun boundariesFollowRuling5() {
        val expected = listOf(1 to 5, 1500 to 5, 1501 to 4, 5000 to 4, 5001 to 3, 15000 to 3, 15001 to 2, 30000 to 2, 30001 to 1, 60000 to 1, 60001 to 0)
        for ((rank, stars) in expected) assertEquals("rank $rank", stars, stars(rank))
    }

    @Test fun formatsStarsAndRank() {
        assertEquals("★★★★☆", formatFreq(3000, FreqDisplay.STARS))
        assertEquals("☆☆☆☆☆", formatFreq(90000, FreqDisplay.STARS))
        assertEquals("#3000", formatFreq(3000, FreqDisplay.RANK))
    }
}
