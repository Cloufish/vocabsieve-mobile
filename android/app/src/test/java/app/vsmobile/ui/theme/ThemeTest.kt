package app.vsmobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.vsmobile.settings.Accent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = a.luminance().let { x -> b.luminance().let { y -> maxOf(x, y) to minOf(x, y) } }
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun lightSchemeUsesAccentSeedAsPrimary() {
        Accent.entries.forEach { assertEquals(Color(it.seed), accentColorScheme(it, dark = false).primary) }
    }

    /** The app's messages take their colours from the scheme, not Material's purple, and can be read. */
    @Test fun messagesHaveTheSchemesOwnColours() {
        val material = setOf(androidx.compose.material3.lightColorScheme().inversePrimary, androidx.compose.material3.darkColorScheme().inversePrimary)
        for (a in Accent.entries) for (dark in listOf(false, true)) {
            val s = accentColorScheme(a, dark)
            assertTrue("${a.name} dark=$dark is Material's own", s.inversePrimary !in material)
            assertTrue("${a.name} dark=$dark button ${contrast(s.inversePrimary, s.inverseSurface)}", contrast(s.inversePrimary, s.inverseSurface) >= 4.5f)
            assertTrue("${a.name} dark=$dark text", contrast(s.inverseOnSurface, s.inverseSurface) >= 7f)
        }
    }

    @Test fun darkPrimaryHasContrastOnDarkSurface() {
        Accent.entries.forEach {
            val s = accentColorScheme(it, dark = true)
            assertTrue("${it.name} primary vs surface", contrast(s.primary, s.surface) >= 3.0f)
            assertTrue("${it.name} onPrimary vs primary", contrast(s.onPrimary, s.primary) >= 4.5f)
        }
    }
}
