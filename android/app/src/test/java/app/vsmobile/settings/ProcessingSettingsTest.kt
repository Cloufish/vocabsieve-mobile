package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.dict.DictProcessing
import app.vsmobile.dict.DisplayMode
import app.vsmobile.dict.PreprocessRule
import app.vsmobile.lang.LemmaPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class ProcessingSettingsTest {
    private lateinit var file: File
    private lateinit var settings: ProcessingSettings
    private lateinit var profiles: ProfileStore

    @Before fun setUp() {
        file = File.createTempFile("processing", ".preferences_pb").also { it.delete() }
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = ProcessingSettings(ds)
        profiles = ProfileStore(ds)
    }

    @After fun tearDown() { file.delete() }

    @Test fun emptyByDefault() = runTest {
        assertEquals(emptyMap<String, DictProcessing>(), settings.processing.first())
        assertEquals(emptyList<PreprocessRule>(), settings.rules.first())
    }

    @Test fun processingRoundTrips() = runTest {
        val a = DictProcessing(LemmaPolicy.ORIGINAL_ONLY, DisplayMode.PLAINTEXT, 2, 1, true)
        settings.set("Duden", a)
        settings.set("Other", DictProcessing())
        assertEquals(mapOf("Duden" to a, "Other" to DictProcessing()), settings.processing.first())
        settings.set("Duden", DictProcessing(policy = null))
        assertEquals(DictProcessing(), settings.processing.first()["Duden"])
    }

    @Test fun rulesAreRoundTrippedPerProfile() = runTest {
        val first = profiles.create("One", "de", switchTo = true)
        settings.setRules(listOf(PreprocessRule("[!?]$", ""), PreprocessRule("ß", "ss")))
        val second = profiles.create("Two", "fr")
        profiles.switchTo(second.id)
        assertEquals(emptyList<PreprocessRule>(), settings.rules.first())
        settings.setRules(listOf(PreprocessRule("a", "b")))
        profiles.switchTo(first.id)
        assertEquals(listOf(PreprocessRule("[!?]$", ""), PreprocessRule("ß", "ss")), settings.rules.first())
    }

    @Test fun processingIsSharedAcrossProfiles() = runTest {
        profiles.create("One", "de", switchTo = true)
        settings.set("Duden", DictProcessing(skipTop = 3))
        val second = profiles.create("Two", "fr")
        profiles.switchTo(second.id)
        assertEquals(3, settings.processing.first()["Duden"]?.skipTop)
    }
}
