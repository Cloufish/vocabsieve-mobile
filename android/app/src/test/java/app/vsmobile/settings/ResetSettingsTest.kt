package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ResetSettingsTest {
    @Test fun keepsProfilesLibraryRootsAndForvoKeyOnly() = runTest {
        val file = File.createTempFile("prefs", ".preferences_pb").also { it.delete() }
        try {
            val ds = PreferenceDataStoreFactory.create(produceFile = { file })
            ds.edit {
                it[booleanPreferencesKey("mining_bold_word")] = false
                it[stringPreferencesKey("p_1_mining_group1")] = "x"
                it[stringPreferencesKey("p_2_library_roots")] = "content://r"
                it[stringPreferencesKey("profiles_json")] = "[]"
                it[stringPreferencesKey("ui_theme")] = "DARK"
                it[stringPreferencesKey("pron_forvo_key")] = "k"
            }
            resetSettings(ds)
            assertEquals(
                setOf("p_2_library_roots", "profiles_json", "pron_forvo_key"),
                ds.data.first().asMap().keys.map { it.name }.toSet(),
            )
        } finally {
            file.delete()
        }
    }

    @Test fun reseedsAFirstProfileThatIsNoLongerGerman() = runTest {
        val file = File.createTempFile("prefs", ".preferences_pb").also { it.delete() }
        try {
            val ds = PreferenceDataStoreFactory.create(produceFile = { file })
            ds.edit {
                it[stringPreferencesKey("profiles_json")] = """[{"id":"1","name":"Fran\u00e7ais","lang":"fr"}]"""
                it[stringPreferencesKey("p_1_mining_web_lookup_pattern")] = "https://x/@@@@"
                it[stringPreferencesKey("p_1_library_roots")] = "content://r"
            }
            resetSettings(ds)
            val p = ds.data.first()
            assertEquals(defaultWebPattern("fr"), p[stringPreferencesKey("p_1_mining_web_lookup_pattern")])
            assertEquals("vocabsieve-notes", p[stringPreferencesKey("p_1_anki_note_type")])
            assertEquals("content://r", p[stringPreferencesKey("p_1_library_roots")])
        } finally {
            file.delete()
        }
    }

    @Test fun reseedsNewProfileDefaultsForOtherProfilesOnly() = runTest {
        val file = File.createTempFile("prefs", ".preferences_pb").also { it.delete() }
        try {
            val ds = PreferenceDataStoreFactory.create(produceFile = { file })
            ds.edit {
                it[stringPreferencesKey("profiles_json")] =
                    """[{"id":"1","name":"German","lang":"de","translateTo":"en"},{"id":"2","name":"French","lang":"fr","translateTo":"en"}]"""
                it[stringPreferencesKey("p_1_mining_web_lookup_pattern")] = "https://x/@@@@"
                it[stringPreferencesKey("p_2_mining_web_lookup_pattern")] = "https://custom/@@@@"
                it[stringPreferencesKey("p_2_library_roots")] = "content://r"
            }
            resetSettings(ds)
            val p = ds.data.first()
            assertEquals("https://en.wiktionary.org/wiki/@@@@#French", p[stringPreferencesKey("p_2_mining_web_lookup_pattern")])
            assertEquals("vocabsieve-notes", p[stringPreferencesKey("p_2_anki_note_type")])
            assertEquals("content://r", p[stringPreferencesKey("p_2_library_roots")])
            assertNull(p[stringPreferencesKey("p_1_mining_web_lookup_pattern")])
        } finally {
            file.delete()
        }
    }
}
