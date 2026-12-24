package app.vsmobile.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupResumeTest {
    @Test fun resumesWhatTheLookupPaused() {
        val r = LookupResume()
        assertTrue(r.onOpen(isPlaying = true, autoPause = true, resumeAfter = true))
        assertTrue(r.onClose())
        assertFalse("only once", r.onClose())
    }

    @Test fun leavesAPausedBookPaused() {
        val r = LookupResume()
        assertFalse(r.onOpen(isPlaying = false, autoPause = true, resumeAfter = true))
        assertFalse(r.onClose())
    }

    @Test fun nothingWhenSwitchedOff() {
        val r = LookupResume()
        assertTrue(r.onOpen(isPlaying = true, autoPause = true, resumeAfter = false))
        assertFalse(r.onClose())
        assertFalse(r.onOpen(isPlaying = true, autoPause = false, resumeAfter = true))
        assertFalse(r.onClose())
    }

    @Test fun aSecondLookupWhilePausedDoesNotResumeLater() {
        val r = LookupResume()
        r.onOpen(isPlaying = true, autoPause = true, resumeAfter = true)
        r.onClose()
        // The user then paused the book themselves and looked up another word.
        assertFalse(r.onOpen(isPlaying = false, autoPause = true, resumeAfter = true))
        assertFalse(r.onClose())
    }
}
