package app.vsmobile.settings

import app.vsmobile.lang.languageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebLookupPresetTest {
    private val de = languageInfo("de")

    @Test fun presetsRoundTrip() {
        for (p in WebPreset.entries.filter { it != WebPreset.CUSTOM }) {
            assertEquals(p, presetOf(p.pattern(de)!!, de))
        }
    }

    @Test fun patternsMatchSpec() {
        assertEquals("https://en.wiktionary.org/wiki/@@@@#German", WebPreset.ENGLISH_WIKTIONARY.pattern(de))
        assertEquals("https://de.wiktionary.org/wiki/@@@@", WebPreset.NATIVE_WIKTIONARY.pattern(de))
        assertEquals("https://www.google.com/search?tbm=isch&q=@@@@", WebPreset.GOOGLE_IMAGES.pattern(de))
        assertNull(WebPreset.CUSTOM.pattern(de))
    }

    @Test fun unknownPatternIsCustom() {
        assertEquals(WebPreset.CUSTOM, presetOf("https://x/@@@@", de))
    }
}
