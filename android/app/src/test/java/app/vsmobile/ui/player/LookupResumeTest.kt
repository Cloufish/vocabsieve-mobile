package app.vsmobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupResumeTest {
    @Test fun resumesWhatTheLookupPaused() {
        val r = LookupResume()
        assertTrue(r.onOpen(isPlaying = true, autoPause = true, resumeAfter = true))
        assertTrue(r.onClose().play)
        assertFalse("only once", r.onClose().play)
    }

    @Test fun leavesAPausedBookPaused() {
        val r = LookupResume()
        assertFalse(r.onOpen(isPlaying = false, autoPause = true, resumeAfter = true))
        assertFalse(r.onClose().play)
    }

    @Test fun nothingWhenSwitchedOff() {
        val r = LookupResume()
        assertTrue(r.onOpen(isPlaying = true, autoPause = true, resumeAfter = false))
        assertFalse(r.onClose().play)
        assertFalse(r.onOpen(isPlaying = true, autoPause = false, resumeAfter = true))
        assertFalse(r.onClose().play)
    }

    @Test fun aSecondLookupWhilePausedDoesNotResumeLater() {
        val r = LookupResume()
        r.onOpen(isPlaying = true, autoPause = true, resumeAfter = true)
        r.onClose()
        // The user then paused the book themselves and looked up another word.
        assertFalse(r.onOpen(isPlaying = false, autoPause = true, resumeAfter = true))
        assertFalse(r.onClose().play)
    }

    @Test fun closingGoesBackToTheWordsLineWhenTheBookWasPlaying() {
        val r = LookupResume()
        val line = LookupResume.LineStart(2, 61_000)
        r.onOpen(isPlaying = true, autoPause = true, resumeAfter = true, line = line, rewind = true)
        assertEquals(LookupResume.Close(play = true, rewindTo = line), r.onClose())
        assertNull("only once", r.onClose().rewindTo)
    }

    @Test fun goesBackEvenWithoutAutoPause() {
        val r = LookupResume()
        val line = LookupResume.LineStart(0, 5_000)
        assertFalse(r.onOpen(isPlaying = true, autoPause = false, resumeAfter = true, line = line, rewind = true))
        assertEquals(LookupResume.Close(play = false, rewindTo = line), r.onClose())
    }

    @Test fun noRewindForAPausedBookOrWhenSwitchedOff() {
        val r = LookupResume()
        r.onOpen(isPlaying = false, autoPause = true, resumeAfter = true, line = LookupResume.LineStart(0, 5_000), rewind = true)
        assertNull(r.onClose().rewindTo)
        r.onOpen(isPlaying = true, autoPause = true, resumeAfter = true, line = LookupResume.LineStart(0, 5_000), rewind = false)
        assertNull(r.onClose().rewindTo)
    }
}
