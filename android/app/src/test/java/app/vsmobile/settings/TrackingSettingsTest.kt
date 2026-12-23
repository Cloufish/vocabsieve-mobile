package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vsmobile.tracking.ScoreWeights
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class TrackingSettingsTest {
    private lateinit var file: File
    private lateinit var ds: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>
    private lateinit var settings: TrackingSettings
    private lateinit var profiles: ProfileStore

    @Before fun setUp() {
        file = File.createTempFile("tracking", ".preferences_pb").also { it.delete() }
        ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = TrackingSettings(ds)
        profiles = ProfileStore(ds)
    }

    @After fun tearDown() { file.delete() }

    @Test fun defaultsMatchTheDesktop() = runTest {
        val p = settings.prefs.first()
        assertEquals(TrackingPrefs(), p)
        assertEquals(true, p.colours)
        assertEquals("prop:ivl>=14", p.matureQuery)
        assertEquals("prop:ivl<14 is:review", p.youngQuery)
        assertEquals(listOf("en"), p.knownLangs)
        assertEquals(1800, p.lifetimeSeconds)
        assertEquals(100, p.threshold)
        assertEquals(25, p.cognateThreshold)
        assertEquals(ScoreWeights(8, 15, 70, 30, 40, 20), p.weights)
        assertEquals(emptyMap<String, FieldMatch>(), p.fields)
    }

    @Test fun roundTrips() = runTest {
        val want = TrackingPrefs(
            colours = false, matureQuery = "prop:ivl>=21", youngQuery = "is:learn", knownLangs = listOf("en", "nl"), lifetimeSeconds = 60,
            threshold = 150, cognateThreshold = 40, weights = ScoreWeights(1, 2, 3, 4, 5, 6),
            fields = mapOf("Basic" to FieldMatch("Front", "Back"), "Cloze" to FieldMatch("", null), "Other" to FieldMatch(null, "")),
        )
        settings.update { want }
        assertEquals(want, settings.prefs.first())
    }

    @Test fun updateClampsToTheDesktopRanges() = runTest {
        settings.update { it.copy(threshold = 0, cognateThreshold = 5000, lifetimeSeconds = -5, weights = ScoreWeights(-1, 1001, 0, 5, 5, 5)) }
        val p = settings.prefs.first()
        assertEquals(1, p.threshold)
        assertEquals(1000, p.cognateThreshold)
        assertEquals(0, p.lifetimeSeconds)
        assertEquals(ScoreWeights(0, 1000, 0, 5, 5, 5), p.weights)
        settings.update { it.copy(lifetimeSeconds = 2_000_000) }
        assertEquals(1_000_000, settings.prefs.first().lifetimeSeconds)
    }

    @Test fun updateSeesTheCurrentValues() = runTest {
        settings.update { it.copy(threshold = 50) }
        settings.update { it.copy(cognateThreshold = 10) }
        val p = settings.prefs.first()
        assertEquals(50, p.threshold)
        assertEquals(10, p.cognateThreshold)
    }

    @Test fun blankKnownLanguagesFallBackToTheDefault() = runTest {
        settings.update { it.copy(knownLangs = emptyList()) }
        assertEquals(listOf("en"), settings.prefs.first().knownLangs)
    }

    @Test fun settingsAreIsolatedPerProfile() = runTest {
        profiles.migrateIfNeeded()
        settings.update { it.copy(threshold = 77, fields = mapOf("Basic" to FieldMatch("Front", null))) }
        val fr = profiles.create("French", "fr")
        profiles.switchTo(fr.id)
        assertEquals(TrackingPrefs(), settings.prefs.first())
        settings.update { it.copy(threshold = 5) }
        profiles.switchTo("1")
        val p = settings.prefs.first()
        assertEquals(77, p.threshold)
        assertEquals(mapOf("Basic" to FieldMatch("Front", null)), p.fields)
    }

    @Test fun colourByDefaultsToAnkiAndIsSavedPerProfile() = runTest {
        profiles.migrateIfNeeded()
        assertEquals(ColourBy.ANKI, settings.prefs.first().colourBy)
        settings.update { it.copy(colourBy = ColourBy.SCORE) }
        assertEquals(ColourBy.SCORE, settings.prefs.first().colourBy)
        val fr = profiles.create("French", "fr")
        profiles.switchTo(fr.id)
        assertEquals(ColourBy.ANKI, settings.prefs.first().colourBy)
    }

    @Test fun anUnknownStoredColourByReadsAsAnki() = runTest {
        profiles.migrateIfNeeded()
        ds.edit { it[stringPreferencesKey("p_1_mining_track_colour_by")] = "WEIRD" }
        assertEquals(ColourBy.ANKI, settings.prefs.first().colourBy)
    }

    @Test fun updateForAnotherProfileWritesNothing() = runTest {
        profiles.migrateIfNeeded()
        val fr = profiles.create("French", "fr")
        profiles.switchTo(fr.id)
        settings.update(forProfile = "1") { it.copy(threshold = 7) }
        assertEquals(100, settings.prefs.first().threshold)
        profiles.switchTo("1")
        assertEquals(100, settings.prefs.first().threshold)
        settings.update(forProfile = "1") { it.copy(threshold = 7) }
        assertEquals(7, settings.prefs.first().threshold)
    }

    @Test fun activeGivesTheProfileIdTogetherWithItsOwnPrefs() = runTest {
        profiles.migrateIfNeeded()
        settings.update { it.copy(threshold = 77) }
        val fr = profiles.create("French", "fr")
        assertEquals(ActiveTracking("1", TrackingPrefs(threshold = 77)), settings.active.first())
        profiles.switchTo(fr.id)
        assertEquals(ActiveTracking(fr.id, TrackingPrefs()), settings.active.first())
    }

    @Test fun corruptStoredFieldsGiveAnEmptyMap() = runTest {
        ds.edit { it[stringPreferencesKey("mining_track_fields")] = "{not json" }
        assertEquals(emptyMap<String, FieldMatch>(), settings.prefs.first().fields)
        ds.edit { it[stringPreferencesKey("mining_track_fields")] = "[1,2]" }
        assertEquals(emptyMap<String, FieldMatch>(), settings.prefs.first().fields)
    }

    @Test fun aDeckLimitsEveryQueryAndIsSaved() = runTest {
        settings.update { it.copy(deck = "Language Learning::French::FRENCH Sentence Mining") }
        val p = settings.prefs.first()
        assertEquals("Language Learning::French::FRENCH Sentence Mining", p.deck)
        assertEquals("\"deck:Language Learning::French::FRENCH Sentence Mining\" (prop:ivl>=14)", p.matureSearch)
        assertEquals("\"deck:Language Learning::French::FRENCH Sentence Mining\" (deck:*)", p.allSearch)
        assertEquals("prop:ivl>=14", TrackingPrefs().matureSearch)
        assertEquals("", p.inDeck(""))
    }

    @Test fun deckSearchTakesQuotesAndWildcardsLiterally() {
        assertEquals("\"deck:a\\\"b\\*c\\_d\\\\e\"", deckSearch("a\"b*c_d\\e"))
    }
}
