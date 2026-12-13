package app.vsmobile.ui.theme

import androidx.compose.ui.graphics.Color
import app.vsmobile.settings.Accent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    @Test fun lightSchemeUsesAccentSeedAsPrimary() {
        assertEquals(Color(Accent.TEAL.seed), accentColorScheme(Accent.TEAL, dark = false).primary)
    }

    @Test fun darkSchemeUsesAccentSeedAsPrimary() {
        Accent.entries.forEach { assertEquals(Color(it.seed), accentColorScheme(it, dark = true).primary) }
    }
}
