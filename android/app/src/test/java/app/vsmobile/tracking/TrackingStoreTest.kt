package app.vsmobile.tracking

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.AnkiRefresh
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TrackingStoreTest {
    private lateinit var db: AppDatabase
    private var day = 100L
    private lateinit var store: TrackingStore

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        store = TrackingStore(db) { day }
    }

    @After fun tearDown() { db.close() }

    private fun refresh(p: String, at: Long = 1) = AnkiRefresh(p, at, 3, 2, "src")

    @Test fun wordsHeardInAnOlderVersionNoLongerCount() = runBlocking {
        db.trackingDao().ensureSeen("de", "und")
        db.trackingDao().addSeen("de", "und", 40)
        assertTrue(store.records("de", "p").isEmpty())
    }

    @Test fun aLookupCountsOncePerDay() = runBlocking {
        store.recordLookup("de", "haus")
        store.recordLookup("de", "haus")
        assertEquals(1, store.records("de", "p").getValue("haus").lookups)
        day++
        store.recordLookup("de", "haus")
        assertEquals(2, store.records("de", "p").getValue("haus").lookups)
    }

    @Test fun onlyANewLookupBumpsTheVersion() = runBlocking {
        val v0 = store.version.value
        store.recordLookup("de", "haus")
        val v1 = store.version.value
        assertEquals(v0 + 1, v1)
        store.recordLookup("de", "haus")
        assertEquals(v1, store.version.value)
    }

    @Test fun replaceAnkiReplacesOnlyThatProfile() = runBlocking {
        store.replaceAnki(refresh("p"), mapOf("haus" to WordRecord(matureTgt = 1), "alt" to WordRecord(youngCtx = 2)))
        store.replaceAnki(refresh("q"), mapOf("haus" to WordRecord(youngTgt = 5)))
        val v = store.version.value
        store.replaceAnki(refresh("p", at = 9), mapOf("haus" to WordRecord(matureCtx = 4)))
        assertEquals(v + 1, store.version.value)
        val p = store.records("de", "p")
        assertEquals(WordRecord(matureCtx = 4), p.getValue("haus"))
        assertNull(p["alt"])
        assertEquals(WordRecord(youngTgt = 5), store.records("de", "q").getValue("haus"))
        assertEquals(9L, store.refresh("p")!!.refreshedAt)
        assertEquals(1L, store.refresh("q")!!.refreshedAt)
        assertEquals(refresh("p", 9), store.observeRefresh("p").first())
        assertNull(store.refresh("zz"))
    }

    @Test fun recordsMergeLocalEvidenceWithTheProfilesAnkiCounts() = runBlocking {

        store.recordLookup("de", "haus")
        store.recordLookup("fr", "haus")
        store.replaceAnki(refresh("p"), mapOf("haus" to WordRecord(matureTgt = 2), "katze" to WordRecord(youngTgt = 1)))
        val r = store.records("de", "p")
        assertEquals(WordRecord(lookups = 1, matureTgt = 2), r.getValue("haus"))

        assertEquals(WordRecord(youngTgt = 1), r.getValue("katze"))
        assertEquals(2, r.size)
    }

    @Test fun deleteOtherProfilesKeepsOnlyTheGivenOnes() = runBlocking {
        store.replaceAnki(refresh("p"), mapOf("haus" to WordRecord(matureTgt = 1)))
        store.replaceAnki(refresh("q"), mapOf("haus" to WordRecord(matureTgt = 1)))
        store.deleteOtherProfiles(setOf("p"))
        assertNull(store.refresh("q"))
        assertTrue(store.records("de", "q").isEmpty())
        assertEquals(1, store.records("de", "p").size)
    }
}
