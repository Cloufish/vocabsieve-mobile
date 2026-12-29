package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.hardcover.HcBook
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import androidx.datastore.preferences.core.edit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File

class HardcoverSettingsTest {
    private lateinit var file: File
    private lateinit var ds: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>
    private lateinit var settings: HardcoverSettings

    @Before fun setUp() {
        file = File.createTempFile("hardcover", ".preferences_pb").also { it.delete() }
        ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = HardcoverSettings(ds)
    }

    @After fun tearDown() { file.delete() }

    @Test fun theTokenIsKeptWithoutItsBearerPrefix() = runTest {
        assertEquals("", settings.token.first())
        settings.setToken("  Bearer eyJabc \n")
        assertEquals("eyJabc", settings.token.first())
        assertEquals("eyJabc", settings.tokenNow())
    }

    @Test fun aChosenBookIsKeptPerLibraryBook() = runTest {
        val prozess = HcBook(77, "Der Prozess", "der-prozess", listOf("Franz Kafka"), 1925, 3.9, 10)
        val momo = HcBook(5, "Momo")
        settings.choose("a", prozess)
        settings.choose("b", momo)
        settings.choose("b", momo.copy(title = "Momo (Neuausgabe)"))
        assertEquals(prozess, HardcoverSettings(ds).chosen("a"))
        assertEquals("Momo (Neuausgabe)", settings.chosen("b")?.title)
        assertNull(settings.chosen("c"))
    }

    @Test fun aFinishedBooksPromptIsShownUntilHandled() = runTest {
        assertEquals(emptySet<String>(), settings.promptsDone.first())
        settings.setPromptDone("a")
        assertEquals(setOf("a"), settings.promptsDone.first())
    }

    @Test fun aStartedBookIsPutOnCurrentlyReadingAgainAfterAnotherBookIsChosen() = runTest {
        settings.setReadingSynced("a")
        settings.setReadingSynced("b")
        assertEquals(setOf("a", "b"), settings.readingSynced.first())
        settings.choose("a", HcBook(5, "Momo"))
        assertEquals(setOf("b"), settings.readingSynced.first())
    }

    @Test fun theUsersRatingIsKeptPerLibraryBook() = runTest {
        settings.setRated("a", 4.5)
        settings.setRated("b", 3.0)
        assertEquals(4.5, settings.rated("a"))
        assertNull(settings.rated("c"))
        assertEquals(mapOf("a" to 4.5, "b" to 3.0), settings.ratings.first())
    }

    @Test fun theProgressSentToHardcoverIsKeptPerLibraryBookUntilAnotherBookIsChosen() = runTest {
        settings.setProgressSent("a", 25)
        settings.setProgressSent("b", 40)
        settings.setProgressSent("a", 26)
        assertEquals(mapOf("a" to 26, "b" to 40), settings.progressSent())
        settings.choose("a", HcBook(5, "Momo"))
        assertEquals(mapOf("b" to 40), settings.progressSent())
    }

    @Test fun theShelfEachBookWasPutOnIsKeptAndBooksPutOnCurrentlyReadingBeforeCountAsThere() = runTest {
        settings.setReadingSynced("old")
        settings.setShelfSynced("a", 3)
        assertEquals(mapOf("old" to 2, "a" to 3), settings.shelvesSynced())
        settings.setShelfSynced("old", 4)
        assertEquals(mapOf("old" to 4, "a" to 3), settings.shelvesSynced())
        settings.choose("a", HcBook(5, "Momo"))
        settings.choose("old", HcBook(6, "Krabat"))
        assertEquals(emptyMap<String, Int>(), settings.shelvesSynced())
    }

    @Test fun wantToReadIsOffAndPausingOnUntilChanged() = runTest {
        assertEquals(false, settings.wantToRead.first())
        assertEquals(true, settings.pause.first())
        settings.setWantToRead(true)
        settings.setPause(false)
        assertEquals(true, settings.wantToRead.first())
        assertEquals(false, settings.pause.first())
    }

    @Test fun theDayEachBookWasFirstSeenStartedIsKeptOnce() = runTest {
        settings.noteStarted(mapOf("a" to 100L, "b" to null))
        settings.noteStarted(mapOf("a" to 200L, "c" to 300L))
        assertEquals(mapOf("a" to 100L, "b" to null, "c" to 300L), settings.startedOn())
    }

    @Test fun whatWas0142SyncedIsForgottenToo() = runTest {
        ds.edit { it[androidx.datastore.preferences.core.booleanPreferencesKey("hardcover_strict_matching")] = true }
        ds.edit { it[androidx.datastore.preferences.core.booleanPreferencesKey("hardcover_strict_matching_3")] = true }
        settings.setShelfSynced("a", 3)
        assertEquals(true, settings.forgetLooseMatchSyncs())
        assertEquals(emptyMap<String, Int>(), settings.shelvesSynced())
    }

    @Test fun whatWasSyncedWithLooseMatchesIsForgottenOnce() = runTest {
        settings.setReadingSynced("old")
        settings.setShelfSynced("a", 3)
        settings.setProgressSent("c", 12)
        assertEquals(true, settings.forgetLooseMatchSyncs())
        assertEquals(emptyMap<String, Int>(), settings.shelvesSynced())
        assertEquals(emptyMap<String, Int>(), settings.progressSent())
        settings.setShelfSynced("a", 3)
        assertEquals(false, settings.forgetLooseMatchSyncs())
        assertEquals(mapOf("a" to 3), settings.shelvesSynced())
    }

    @Test fun resettingTheSettingsKeepsTheTokenAndTheChosenBooks() = runTest {
        settings.forgetLooseMatchSyncs()
        settings.setShelfSynced("s", 4)
        settings.noteStarted(mapOf("s" to 5L))
        settings.setWantToRead(true)
        settings.setProgressSent("c", 12)
        settings.setRated("a", 4.5)
        settings.setToken("eyJabc")
        settings.choose("a", HcBook(5, "Momo"))
        settings.setReadingSynced("b")
        settings.setPromptDone("a")
        resetSettings(ds)
        assertEquals("eyJabc", settings.tokenNow())
        assertEquals(5L, settings.chosen("a")?.id)
        assertEquals(setOf("a"), settings.promptsDone.first())
        assertEquals(setOf("b"), settings.readingSynced.first())
        assertEquals(4.5, settings.rated("a"))
        assertEquals(mapOf("c" to 12), settings.progressSent())
        assertEquals(4, settings.shelvesSynced()["s"])
        assertEquals(mapOf("s" to 5L), settings.startedOn())
        assertEquals(true, settings.wantToRead.first())
        assertEquals(false, settings.forgetLooseMatchSyncs())
    }
}
