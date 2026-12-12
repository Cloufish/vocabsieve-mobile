package app.vsmobile.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowStateTest {
    @Test fun followPausesOnScrollAndResumesOnTap() {
        val f = FollowState()
        assertTrue(f.onCueChanged())
        f.onUserScroll()
        assertFalse(f.following)
        assertFalse(f.onCueChanged())
        f.onFollowTapped()
        assertTrue(f.following)
        assertTrue(f.onCueChanged())
    }
}
