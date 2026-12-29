package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vsmobile.lang.LemmaPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

class ProfilesTest {
    private lateinit var file: File
    private lateinit var ds: DataStore<Preferences>
    private lateinit var store: ProfileStore
    private lateinit var anki: AnkiSettings
    private lateinit var mining: MiningSettings
    private lateinit var player: PlayerSettings

    @Before fun setUp() {
        file = File.createTempFile("profiles", ".preferences_pb").also { it.delete() }
        ds = PreferenceDataStoreFactory.create(produceFile = { file })
        store = ProfileStore(ds)
        anki = AnkiSettings(ds)
        mining = MiningSettings(ds)
        player = PlayerSettings(ds)
    }

    @After fun tearDown() { file.delete() }

    /** An A4 install: every per-profile key set to a non-default value, unprefixed, plus shared keys. */
    private suspend fun seedLegacy() {
        ds.edit {
            it[booleanPreferencesKey("anki_enabled")] = false
            it[stringPreferencesKey("anki_api_url")] = "http://10.0.0.2:8765"
            it[stringPreferencesKey("anki_deck")] = "Old::Deck"
            it[stringPreferencesKey("anki_tags")] = "old tags"
            it[stringPreferencesKey("anki_note_type")] = "Old note"
            it[stringPreferencesKey("anki_field_sentence")] = "S"
            it[stringPreferencesKey("anki_field_word")] = "W"
            it[stringPreferencesKey("anki_field_definition")] = "D"
            it[stringPreferencesKey("anki_field_definition2")] = ""
            it[stringPreferencesKey("anki_field_pronunciation")] = "P"
            it[stringPreferencesKey("anki_field_image")] = "I"
            it[stringPreferencesKey("anki_field_sentence_audio")] = "A"
            it[stringPreferencesKey("mining_group1")] = "duden\nMy Dict"
            it[stringPreferencesKey("mining_group2")] = "Google Translate\nOther"
            it[booleanPreferencesKey("mining_group2_enabled")] = false
            it[stringPreferencesKey("mining_lemma_policy")] = LemmaPolicy.ORIGINAL_FIRST.name
            it[stringPreferencesKey("mining_lingva_url")] = "https://lingva.example"
            it[booleanPreferencesKey("mining_bold_word")] = false
            it[booleanPreferencesKey("mining_capitalize_first")] = true
            it[intPreferencesKey("mining_clip_padding_ms")] = 400
            it[intPreferencesKey("mining_last_n_seconds")] = 20
            it[booleanPreferencesKey("mining_headset_next_mines")] = true
            it[stringPreferencesKey("mining_web_lookup_pattern")] = "https://example.org/@@@@"
            it[booleanPreferencesKey("mining_allow_edit_definitions")] = false
            it[intPreferencesKey("mining_image_quality")] = 70
            it[stringPreferencesKey("library_roots")] = "content://a\ncontent://b"
            it[intPreferencesKey("skip_seconds")] = 30
        }
    }

    private data class All(val anki: AnkiPrefs, val mining: MiningPrefs, val player: PlayerPrefs)

    private suspend fun all() = All(anki.prefs.first(), mining.prefs.first(), player.prefs.first())

    @Test fun profileKeyIsUnprefixedInLegacyMode() {
        assertEquals("anki_deck", profileKey(null, "anki_deck"))
        assertEquals("p_3_anki_deck", profileKey("3", "anki_deck"))
    }

    @Test fun legacyModeReadsTheOldKeys() = runTest {
        seedLegacy()
        assertNull(activeId(ds.data.first()))
        assertEquals("Old::Deck", anki.prefs.first().deck)
        assertEquals(listOf("duden", "My Dict"), mining.prefs.first().group1)
        assertEquals(listOf("content://a", "content://b"), player.prefs.first().libraryRoots)
    }

    @Test fun migrationCopiesEverythingIntoGermanAndKeepsTheOriginals() = runTest {
        seedLegacy()
        val before = all()
        store.migrateIfNeeded()
        assertEquals(listOf(Profile("1", "German", "de")), store.profiles.first())
        assertEquals(Profile("1", "German", "de"), store.active.first())
        val p = ds.data.first()
        assertEquals("1", activeId(p))
        for (name in listOf(
            "anki_deck", "anki_tags", "anki_note_type", "anki_field_sentence", "anki_field_word",
            "anki_field_definition", "anki_field_definition2", "anki_field_pronunciation", "anki_field_image",
            "anki_field_sentence_audio", "mining_group1", "mining_group2", "mining_lemma_policy", "mining_lingva_url",
            "mining_web_lookup_pattern", "library_roots",
        )) {
            val k = stringPreferencesKey(name)
            assertEquals(name, p[k], p[stringPreferencesKey("p_1_$name")])
            assertTrue("original $name kept", p[k] != null)
        }
        for (name in listOf("mining_group2_enabled", "mining_bold_word", "mining_capitalize_first",
            "mining_allow_edit_definitions")) {
            assertEquals(name, p[booleanPreferencesKey(name)], p[booleanPreferencesKey("p_1_$name")])
        }
        for (name in listOf("mining_clip_padding_ms", "mining_image_quality")) {
            assertEquals(name, p[intPreferencesKey(name)], p[intPreferencesKey("p_1_$name")])
        }
        // Shared keys are not copied.
        assertNull(p[booleanPreferencesKey("p_1_anki_enabled")])
        assertNull(p[stringPreferencesKey("p_1_anki_api_url")])
        assertNull(p[intPreferencesKey("p_1_skip_seconds")])
        assertEquals(before, all())
    }

    @Test fun migrationOfAFreshInstallKeepsTheDefaults() = runTest {
        val before = all()
        store.migrateIfNeeded()
        assertEquals(before, all())
    }

    @Test fun secondMigrationChangesNothing() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        anki.setDeck("Changed after migration")
        val once = ds.data.first().asMap()
        store.migrateIfNeeded()
        assertEquals(once, ds.data.first().asMap())
        assertEquals("Changed after migration", anki.prefs.first().deck)
    }

    @Test fun aNewInstallAsksGoogleTranslateNothing() = runTest {
        store.migrateIfNeeded()
        val m = mining.prefs.first()
        assertEquals(emptyList<String>(), m.group2)
        assertFalse(m.group2Enabled)
    }

    /** It used to be on without being stored, so an update must not switch it off. */
    @Test fun anInstallThatHadGoogleTranslateByDefaultKeepsIt() = runTest {
        ds.edit {
            it[stringPreferencesKey("profiles_json")] = """[{"id":"1","name":"German","lang":"de"},{"id":"2","name":"French","lang":"fr"},{"id":"3","name":"Off","lang":"es"}]"""
            it[stringPreferencesKey("p_2_mining_group2")] = "My Dict"
            it[stringPreferencesKey("p_3_mining_group2")] = ""
            it[booleanPreferencesKey("p_3_mining_group2_enabled")] = false
        }
        store.migrateIfNeeded()
        mining.prefs.first().let { assertEquals(listOf("Google Translate"), it.group2); assertTrue(it.group2Enabled) }
        store.switchTo("2")
        mining.prefs.first().let { assertEquals(listOf("My Dict"), it.group2); assertTrue(it.group2Enabled) }
        store.switchTo("3")
        mining.prefs.first().let { assertEquals(emptyList<String>(), it.group2); assertFalse(it.group2Enabled) }
    }

    @Test fun afterAResetGoogleTranslateStaysOff() = runTest {
        ds.edit { it[stringPreferencesKey("profiles_json")] = """[{"id":"1","name":"German","lang":"de"}]""" }
        store.migrateIfNeeded()
        resetSettings(ds)
        store.migrateIfNeeded() // the next launch
        assertEquals(emptyList<String>(), mining.prefs.first().group2)
        assertFalse(mining.prefs.first().group2Enabled)
    }

    @Test fun newProfileGetsTheNewProfileDefaults() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        assertEquals(Profile("2", "Français", "fr", "en"), fr)
        assertEquals("1", store.active.first().id) // create does not switch
        store.switchTo(fr.id)
        assertEquals(fr, store.active.first())
        val a = anki.prefs.first()
        val m = mining.prefs.first()
        assertEquals(listOf("Wiktionary (English)"), m.group1)
        assertEquals(emptyList<String>(), m.group2) // Google Translate is the user's choice
        assertFalse(m.group2Enabled)
        assertEquals("https://en.wiktionary.org/wiki/@@@@#French", m.webLookupPattern)
        assertEquals("", a.deck)
        assertEquals("vocabsieve", a.tags)
        assertEquals("vocabsieve-notes", a.noteType)
        assertEquals(FieldMap(), a.fields)
        assertEquals(emptyList<String>(), player.prefs.first().libraryRoots)
        // Shared settings stay.
        assertEquals("http://10.0.0.2:8765", a.apiUrl)
        assertFalse(a.enabled)
        assertEquals(30, player.prefs.first().skipSeconds)
    }

    @Test fun switchingBackRestoresGermanExactly() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        val german = all()
        val fr = store.create("Français", "fr")
        store.switchTo(fr.id)
        anki.setDeck("French::Deck")
        mining.setGroup1(listOf("X"))
        player.addRoot("content://fr")
        store.switchTo("1")
        assertEquals(german, all())
    }

    @Test fun settersWriteOnlyTheActiveProfile() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        store.switchTo(fr.id)
        anki.setDeck("French::Deck")
        mining.updateGroups { g1, g2 -> (g1 + "Y") to g2 }
        mining.setLingvaUrl("https://fr.example")
        player.addRoot("content://fr")
        val p = ds.data.first()
        assertEquals("Old::Deck", p[stringPreferencesKey("p_1_anki_deck")])
        assertEquals("duden\nMy Dict", p[stringPreferencesKey("p_1_mining_group1")])
        assertEquals("https://lingva.example", p[stringPreferencesKey("p_1_mining_lingva_url")])
        assertEquals("content://a\ncontent://b", p[stringPreferencesKey("p_1_library_roots")])
        assertEquals("French::Deck", anki.prefs.first().deck)
        assertEquals(listOf("Wiktionary (English)", "Y"), mining.prefs.first().group1)
        assertEquals(listOf("content://fr"), player.prefs.first().libraryRoots)
    }

    @Test fun updateChangesTheProfileMetadata() = runTest {
        store.migrateIfNeeded()
        store.update(Profile("1", "Deutsch", "de", translateTo = "pl"))
        assertEquals(listOf(Profile("1", "Deutsch", "de", "pl")), store.profiles.first())
    }

    @Test fun deletingTheActiveProfileSwitchesAndRemovesItsKeys() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        store.switchTo(fr.id)
        anki.setDeck("French::Deck")
        store.delete(fr.id)
        assertEquals(listOf(Profile("1", "German", "de")), store.profiles.first())
        assertEquals("1", store.active.first().id)
        assertTrue(ds.data.first().asMap().keys.none { it.name.startsWith("p_2_") })
        assertEquals("Old::Deck", anki.prefs.first().deck)
        try {
            store.delete("1")
            fail("deleting the last profile must throw")
        } catch (e: IllegalStateException) {
            // expected
        }
        assertEquals(listOf(Profile("1", "German", "de")), store.profiles.first())
    }

    @Test fun idsIncrease() = runTest {
        store.migrateIfNeeded()
        assertEquals("2", store.create("Français", "fr").id)
        assertEquals("3", store.create("Español", "es").id)
    }

    @Test fun createBeforeMigrationMigratesFirst() = runTest {
        seedLegacy()
        val german = all()
        store.create("Français", "fr")
        assertEquals(listOf("1", "2"), store.profiles.first().map { it.id })
        assertEquals(german, all())
    }

    @Test fun idsAreNeverReused() = runTest {
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        store.delete(fr.id)
        assertEquals("3", store.create("Español", "es").id)
    }

    @Test fun anInstallWithoutTheCounterStartsItAfterTheHighestId() = runTest {
        // A list stored before the counter existed: ids 1 and 5; deleting 5 must not make 5 free again.
        ds.edit {
            it[stringPreferencesKey("profiles_json")] =
                """[{"id":"1","name":"German","lang":"de","translateTo":"en"},{"id":"5","name":"French","lang":"fr","translateTo":"en"}]"""
            it[stringPreferencesKey("active_profile")] = "1"
        }
        store.delete("5")
        assertEquals("6", store.create("Español", "es").id)
    }

    @Test fun createTakesTheTranslateToLanguage() = runTest {
        store.migrateIfNeeded()
        assertEquals("pl", store.create("Français", "fr", translateTo = "pl").translateTo)
        assertEquals("pl", store.profiles.first().last().translateTo)
    }

    @Test fun deckForReadsAnotherProfilesDeckWithoutSwitching() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        store.switchTo(fr.id)
        anki.setDeck("French::Deck")
        store.switchTo("1")
        assertEquals("French::Deck", anki.deckFor(fr.id))
        assertEquals("Old::Deck", anki.deckFor("1"))
        assertEquals("1", store.active.first().id)
    }

    @Test fun deckForFallsBackToTheActiveProfile() = runTest {
        seedLegacy()
        assertEquals("Old::Deck", anki.deckFor("1")) // legacy mode: the unprefixed keys
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        store.switchTo(fr.id)
        anki.setDeck("French::Deck")
        store.delete("1")
        assertEquals("French::Deck", anki.deckFor(null))
        assertEquals("French::Deck", anki.deckFor("1")) // deleted profile
        assertEquals("French::Deck", anki.deckFor("99")) // never existed
    }

    @Test fun playerSettingsOnTheMiningScreenAreSharedAcrossProfiles() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        assertEquals(20, mining.prefs.first().lastNSeconds)
        assertEquals(true, mining.prefs.first().headsetNextMines)
        store.switchTo(fr.id)
        assertEquals(20, mining.prefs.first().lastNSeconds)
        assertEquals(true, mining.prefs.first().headsetNextMines)
        mining.setLastNSeconds(15)
        mining.setHeadsetNextMines(false)
        store.switchTo("1")
        assertEquals(15, mining.prefs.first().lastNSeconds)
        assertEquals(false, mining.prefs.first().headsetNextMines)
        assertFalse(isPerProfileKey("mining_last_n_seconds"))
        assertFalse(isPerProfileKey("mining_headset_next_mines"))
    }

    @Test fun deckForANoteWithoutAProfileIsGermans() = runTest {
        seedLegacy()
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr")
        store.switchTo(fr.id)
        anki.setDeck("French::Deck")
        assertEquals("Old::Deck", anki.deckFor(null))
    }

    @Test fun defaultWebPatternUsesTheEnglishLanguageName() = runTest {
        store.migrateIfNeeded()
        val ja = store.create("J", "ja")
        store.switchTo(ja.id)
        assertEquals("https://en.wiktionary.org/wiki/@@@@#Japanese", mining.prefs.first().webLookupPattern)
    }

    @Test fun aLanguageWithItsOwnNoteTypeStartsWithIt() = runTest {
        store.migrateIfNeeded()
        val ar = store.create("Arabic", "ar", switchTo = true)
        assertEquals("vocabsieve-notes-ar", anki.prefs.first().noteType)
        // The note type follows a language change, but not once the user has picked another.
        store.update(ar.copy(lang = "pl"))
        assertEquals("vocabsieve-notes", anki.prefs.first().noteType)
        store.update(ar.copy(lang = "ko"))
        assertEquals("vocabsieve-notes-ko", anki.prefs.first().noteType)
        anki.setNoteType("Mine")
        store.update(ar.copy(lang = "ja"))
        assertEquals("Mine", anki.prefs.first().noteType)
    }

    @Test fun editingTheLanguageRewritesAnUntouchedWebPattern() = runTest {
        store.migrateIfNeeded()
        val p = store.create("X", "fr")
        store.switchTo(p.id)
        store.update(p.copy(lang = "es"))
        assertEquals("https://en.wiktionary.org/wiki/@@@@#Spanish", mining.prefs.first().webLookupPattern)
        mining.setWebLookupPattern("https://mine.example/@@@@")
        store.update(p.copy(lang = "it"))
        assertEquals("https://mine.example/@@@@", mining.prefs.first().webLookupPattern)
    }

    @Test fun createAndSwitchInOneEdit() = runTest {
        store.migrateIfNeeded()
        val fr = store.create("Français", "fr", switchTo = true)
        assertEquals(fr, store.active.first())
    }
}
