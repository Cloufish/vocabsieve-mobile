package app.vsmobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.vsmobile.settings.Accent
import app.vsmobile.tracking.WordState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordColorsTest {
    private fun contrast(a: Color, b: Color): Float {
        val hi = maxOf(a.luminance(), b.luminance())
        val lo = minOf(a.luminance(), b.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun knownAndMissingKeepTheNormalColour() {
        val normal = Color(0xFF123456)
        assertEquals(normal, wordColor(WordState.KNOWN, false, normal))
        assertEquals(normal, wordColor(null, true, normal))
    }

    @Test fun unknownAndLearningAreReadableOnEveryAccentSurfaceAndDiffer() {
        for (dark in listOf(false, true)) for (a in Accent.entries) {
            val s = accentColorScheme(a, dark)
            val unknown = wordColor(WordState.UNKNOWN, dark, s.onSurface)
            val learning = wordColor(WordState.LEARNING, dark, s.onSurface)
            assertTrue("${a.name} dark=$dark unknown ${contrast(unknown, s.surface)}", contrast(unknown, s.surface) >= 4.5f)
            assertTrue("${a.name} dark=$dark learning ${contrast(learning, s.surface)}", contrast(learning, s.surface) >= 4.5f)
            assertNotEquals(unknown, learning)
            assertNotEquals(unknown, s.onSurface)
            assertNotEquals(learning, s.onSurface)
        }
    }

    @Test fun labelsFollowTheMode() {
        assertEquals(listOf("new or not in Anki", "young", "mature"), listOf(WordState.UNKNOWN, WordState.LEARNING, WordState.KNOWN).map { wordStateLabel(it, true) })
        assertEquals(listOf("unknown", "learning", "known"), listOf(WordState.UNKNOWN, WordState.LEARNING, WordState.KNOWN).map { wordStateLabel(it, false) })
    }

    @Test fun aSelectedWordIsReadableOnTheSelectionBackgroundForEveryAccent() {
        for (dark in listOf(false, true)) for (a in Accent.entries) {
            val s = accentColorScheme(a, dark)
            val c = contrast(s.onPrimaryContainer, s.primaryContainer)
            assertTrue("${a.name} dark=$dark onPrimaryContainer on primaryContainer $c", c >= 4.5f)
        }
    }
}
