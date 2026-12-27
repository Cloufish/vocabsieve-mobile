package app.vsmobile.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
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
    private lateinit var profiles: ProfileStore
    private lateinit var ds: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>

    @Before fun setUp() {
        file = File.createTempFile("prefs", ".preferences_pb").also { it.delete() }
        ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = PlayerSettings(ds)
        profiles = ProfileStore(ds)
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

    @Test fun goalReminderHourIsOffByDefaultAndValidated() = runTest {
        assertEquals(-1, settings.prefs.first().goalReminderHour)
        settings.setGoalReminderHour(20)
        assertEquals(20, settings.prefs.first().goalReminderHour)
        settings.setGoalReminderHour(25)
        assertEquals(-1, settings.prefs.first().goalReminderHour)
    }

    @Test fun skipSilenceIsOffUntilTurnedOn() = runTest {
        assertEquals(false, settings.prefs.first().skipSilence)
        settings.setSkipSilence(true)
        assertEquals(true, settings.prefs.first().skipSilence)
    }

    @Test fun cueOffsetIsPerBookAndLimited() = runTest {
        settings.setCueOffsetMs("book-a", 400)
        settings.setCueOffsetMs("book-b", -60_000)
        assertEquals(400L, settings.cueOffsetMs("book-a").first())
        assertEquals(-10_000L, settings.cueOffsetMs("book-b").first())
        assertEquals(0L, settings.cueOffsetMs("book-c").first())
        settings.setCueOffsetMs("book-a", 0)
        assertEquals(0L, settings.cueOffsetMs("book-a").first())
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

    @Test fun rootsArePerProfileAndPlayerSettingsShared() = runTest {
        settings.addRoot("content://de")
        settings.setSkipSeconds(30)
        profiles.migrateIfNeeded()
        assertEquals(listOf("content://de"), settings.prefs.first().libraryRoots)
        val fr = profiles.create("French", "fr")
        profiles.switchTo(fr.id)
        assertEquals(emptyList<String>(), settings.prefs.first().libraryRoots)
        assertEquals(30, settings.prefs.first().skipSeconds)
        settings.addRoot("content://fr")
        settings.replaceRoot("content://fr", "content://fr2")
        assertEquals(listOf("content://fr2"), settings.prefs.first().libraryRoots)
        profiles.switchTo("1")
        assertEquals(listOf("content://de"), settings.prefs.first().libraryRoots)
        settings.removeRoot("content://de")
        profiles.switchTo(fr.id)
        assertEquals(listOf("content://fr2"), settings.prefs.first().libraryRoots)
    }

    @Test fun lookupRewindFollowAndTranscriptSettingsRoundTrip() = runTest {
        val d = settings.prefs.first()
        assertEquals(true, d.rewindAfterLookup)
        assertEquals(5, d.followAfterSeconds)
        assertEquals(true, d.showTranscript)
        settings.setRewindAfterLookup(false)
        settings.setFollowAfterSeconds(99)
        settings.setShowTranscript(false)
        val p = settings.prefs.first()
        assertEquals(false, p.rewindAfterLookup)
        assertEquals(60, p.followAfterSeconds)
        assertEquals(false, p.showTranscript)
    }

    @Test fun theDailyGoalIsPerProfileAndTheOldSharedOneIsKept() = runTest {
        profiles.migrateIfNeeded()
        // An older version's shared goal: every profile that never set its own still has it.
        ds.edit { it[androidx.datastore.preferences.core.intPreferencesKey("daily_goal_minutes")] = 60 }
        assertEquals(60, settings.prefs.first().dailyGoalMinutes)
        settings.setDailyGoalMinutes(45)
        assertEquals(45, settings.prefs.first().dailyGoalMinutes)
        profiles.create("French", "fr", switchTo = true)
        assertEquals(60, settings.prefs.first().dailyGoalMinutes)
        settings.setDailyGoalMinutes(20)
        assertEquals(20, settings.prefs.first().dailyGoalMinutes)
        profiles.switchTo("1")
        assertEquals(45, settings.prefs.first().dailyGoalMinutes)
    }
}
