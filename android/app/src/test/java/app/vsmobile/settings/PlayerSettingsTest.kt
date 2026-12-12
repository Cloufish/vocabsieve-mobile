package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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
class PlayerSettingsTest {
    private lateinit var file: File
    private lateinit var settings: PlayerSettings

    @Before fun setUp() {
        file = File.createTempFile("prefs", ".preferences_pb").also { it.delete() }
        settings = PlayerSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
    }

    @After fun tearDown() { file.delete() }

    @Test fun defaultsMatchSpec() = runTest {
        assertEquals(PlayerPrefs(emptyList(), 15, 1.0f, true), settings.prefs.first())
    }

    @Test fun rootsAddRemoveAndDeduplicate() = runTest {
        settings.addRoot("content://a")
        settings.addRoot("content://a")
        settings.addRoot("content://b")
        assertEquals(listOf("content://a", "content://b"), settings.prefs.first().libraryRoots)
        settings.removeRoot("content://a")
        assertEquals(listOf("content://b"), settings.prefs.first().libraryRoots)
    }

    @Test fun clamping() = runTest {
        settings.setDefaultSpeed(5f)
        settings.setSkipSeconds(1)
        assertEquals(3.0f, settings.prefs.first().defaultSpeed)
        assertEquals(5, settings.prefs.first().skipSeconds)
        settings.setDefaultSpeed(0.1f)
        settings.setSkipSeconds(500)
        assertEquals(0.5f, settings.prefs.first().defaultSpeed)
        assertEquals(60, settings.prefs.first().skipSeconds)
    }

    @Test fun autoPauseRoundTrips() = runTest {
        settings.setAutoPause(false)
        assertEquals(false, settings.prefs.first().autoPauseOnTap)
    }

    @Test fun replaceRootSwapsInPlaceAndDeduplicates() = runTest {
        settings.addRoot("content://a")
        settings.addRoot("content://b")
        settings.replaceRoot("content://a", "content://c")
        assertEquals(listOf("content://c", "content://b"), settings.prefs.first().libraryRoots)
        settings.replaceRoot("content://c", "content://b")
        assertEquals(listOf("content://b"), settings.prefs.first().libraryRoots)
    }
}
