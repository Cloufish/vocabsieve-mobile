package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.lang.LemmaPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class MiningSettingsTest {
    private lateinit var file: File
    private lateinit var settings: MiningSettings
    private lateinit var profiles: ProfileStore

    @Before fun setUp() {
        file = File.createTempFile("mining", ".preferences_pb").also { it.delete() }
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = MiningSettings(ds)
        profiles = ProfileStore(ds)
    }

    @After fun tearDown() { file.delete() }

    @Test fun defaultsAreTheSpecDefaults() = runTest {
        val p = settings.prefs.first()
        assertEquals(MiningPrefs(), p)
        assertEquals(listOf("duden", "Vicon_Ger_to_Eng_Dictionary", "Duden German Dictionary", "German - English"), p.group1)
        assertEquals(listOf("Google Translate"), p.group2)
        assertEquals(LemmaPolicy.LEMMA_FIRST, p.lemmaPolicy)
        assertEquals(250, p.clipPaddingMs)
        assertEquals(-1, p.imageQuality)
    }

    @Test fun frequencySettingsDefaultAndRoundTripPerProfile() = runTest {
        assertEquals(null, settings.prefs.first().freqList)
        assertEquals(true, settings.prefs.first().lemmatizeFreq)
        settings.setFreqList("German (FrequencyWords)")
        settings.setLemmatizeFreq(false)
        assertEquals("German (FrequencyWords)", settings.prefs.first().freqList)
        assertEquals(false, settings.prefs.first().lemmatizeFreq)
        profiles.migrateIfNeeded()
        val fr = profiles.create("French", "fr")
        profiles.switchTo(fr.id)
        assertEquals(null, settings.prefs.first().freqList)
        settings.setFreqList("X")
        settings.setFreqList(null)
        assertEquals(null, settings.prefs.first().freqList)
    }

    @Test fun changesRoundTrip() = runTest {
        settings.setGroup1(listOf("A b", "C"))
        settings.setGroup2(emptyList())
        settings.setLemmaPolicy(LemmaPolicy.ORIGINAL_FIRST)
        settings.setLingvaUrl("https://x.example/")
        settings.setClipPaddingMs(400)
        settings.setBoldWord(false)
        val p = settings.prefs.first()
        assertEquals(listOf("A b", "C"), p.group1)
        assertEquals(emptyList<String>(), p.group2)
        assertEquals(LemmaPolicy.ORIGINAL_FIRST, p.lemmaPolicy)
        assertEquals("https://x.example", p.lingvaUrl)
        assertEquals(400, p.clipPaddingMs)
        assertEquals(false, p.boldWord)
    }

    @Test fun blankLingvaUrlStoresDefault() = runTest {
        settings.setLingvaUrl("https://x.example")
        settings.setLingvaUrl("  /")
        assertEquals("https://lingva.lunar.icu", settings.prefs.first().lingvaUrl)
    }

    @Test fun updateGroupsIsAtomic() = runTest {
        settings.setGroup1(listOf("A", "B"))
        settings.setGroup2(listOf("C"))
        settings.updateGroups { g1, g2 -> (g1 - "A") to (g2 + "A") }
        val p = settings.prefs.first()
        assertEquals(listOf("B"), p.group1)
        assertEquals(listOf("C", "A"), p.group2)
    }

    @Test fun roundTripsInProfileMode() = runTest {
        settings.setLingvaUrl("https://de.example")
        profiles.migrateIfNeeded()
        assertEquals("https://de.example", settings.prefs.first().lingvaUrl)
        val fr = profiles.create("French", "fr")
        profiles.switchTo(fr.id)
        assertEquals("https://lingva.lunar.icu", settings.prefs.first().lingvaUrl)
        settings.setClipPaddingMs(100)
        settings.updateGroups { g1, g2 -> g2 to g1 }
        assertEquals(listOf("Google Translate"), settings.prefs.first().group1)
        profiles.switchTo("1")
        val p = settings.prefs.first()
        assertEquals(250, p.clipPaddingMs)
        assertEquals(MiningPrefs().group1, p.group1)
        assertEquals("https://de.example", p.lingvaUrl)
    }
}
