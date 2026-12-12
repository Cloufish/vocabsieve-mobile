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
class AnkiSettingsTest {
    private lateinit var file: File
    private lateinit var settings: AnkiSettings

    @Before fun setUp() {
        file = File.createTempFile("anki", ".preferences_pb").also { it.delete() }
        settings = AnkiSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
    }

    @After fun tearDown() { file.delete() }

    @Test fun defaultsMatchDesktop() = runTest {
        val p = settings.prefs.first()
        assertEquals(AnkiPrefs(), p)
        assertEquals("http://127.0.0.1:8765", p.apiUrl)
        assertEquals("Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer", p.deck)
        assertEquals("vocabsieve", p.tags)
        assertEquals("vocabsieve-notes", p.noteType)
        assertEquals(listOf("Sentence" to "Sentence", "Word" to "Word", "Definition" to "Definition",
            "Definition#2" to "Definition#2"), p.fields.mapped())
        assertEquals("http://127.0.0.1:8765", settings.apiUrlNow())

        settings.setApiUrl("10.0.0.2:8765/")
        assertEquals("http://10.0.0.2:8765", settings.prefs.first().apiUrl)
        settings.setFields(FieldMap(sentenceAudio = "Audio"))
        assertEquals(FieldMap(sentenceAudio = "Audio"), settings.prefs.first().fields)
        assertEquals("Sentence audio" to "Audio", settings.prefs.first().fields.mapped().last())
    }

    @Test fun disabledFieldPersistsAsEmpty() = runTest {
        settings.setFields(FieldMap(definition2 = ""))
        assertEquals("", settings.prefs.first().fields.definition2)
    }

    @Test fun normalizeApiUrlCases() {
        assertEquals("http://127.0.0.1:8765", normalizeApiUrl(" 127.0.0.1:8765/ "))
        assertEquals("http://192.168.1.5:8765", normalizeApiUrl("http://192.168.1.5:8765"))
        assertEquals("https://x:1", normalizeApiUrl("https://x:1/"))
        assertEquals("http://127.0.0.1:8765", normalizeApiUrl(""))
        assertEquals("http://127.0.0.1:8765", normalizeApiUrl("   "))
        assertEquals("http://127.0.0.1:8765", normalizeApiUrl("http://"))
        assertEquals("http://127.0.0.1:8765", normalizeApiUrl("///"))
        assertEquals("http://127.0.0.1:8765", normalizeApiUrl("https:///"))
    }
}
