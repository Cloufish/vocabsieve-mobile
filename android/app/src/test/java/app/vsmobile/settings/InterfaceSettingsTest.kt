package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class InterfaceSettingsTest {
    private lateinit var file: File
    private lateinit var ds: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>
    private lateinit var settings: InterfaceSettings

    @Before fun setUp() {
        file = File.createTempFile("prefs", ".preferences_pb").also { it.delete() }
        ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = InterfaceSettings(ds)
    }

    @After fun tearDown() { file.delete() }

    @Test fun defaultsMatchSpec() = runTest {
        assertEquals(
            InterfacePrefs(ThemeMode.AUTO, false, Accent.DEFAULT, 1.0f, FreqDisplay.STARS),
            settings.prefs.first(),
        )
    }

    @Test fun textScaleIsClamped() = runTest {
        settings.setTextScale(3f)
        assertEquals(1.6f, settings.prefs.first().textScale)
        settings.setTextScale(0.1f)
        assertEquals(0.8f, settings.prefs.first().textScale)
    }

    @Test fun settersRoundTrip() = runTest {
        settings.setTheme(ThemeMode.DARK)
        settings.setDynamicColor(false)
        settings.setAccent(Accent.TEAL)
        settings.setFreqDisplay(FreqDisplay.RANK)
        assertEquals(InterfacePrefs(ThemeMode.DARK, false, Accent.TEAL, 1.0f, FreqDisplay.RANK), settings.prefs.first())
    }

    @Test fun unknownEnumNameReadsAsDefault() = runTest {
        ds.edit {
            it[stringPreferencesKey("ui_theme")] = "SEPIA"
            it[stringPreferencesKey("ui_accent")] = "PINK"
            it[stringPreferencesKey("ui_freq_display")] = "???"
        }
        val p = settings.prefs.first()
        assertEquals(ThemeMode.AUTO, p.theme)
        assertEquals(Accent.DEFAULT, p.accent)
        assertEquals(FreqDisplay.STARS, p.freqDisplay)
    }
}
