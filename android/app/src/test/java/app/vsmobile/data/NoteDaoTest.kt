package app.vsmobile.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoteDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: NoteDao

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        dao = db.noteDao()
    }

    @After fun tearDown() { db.close() }

    private fun note(status: NoteStatus = NoteStatus.PENDING, word: String = "Haus") = NoteEntity(
        createdAt = 100, bookId = "b", word = word, sentence = "Das Haus ist alt.", deck = "German", model = "Basic",
        fieldsJson = """{"Front":"Haus"}""", tagsJson = """["vocabsieve","Buch"]""",
        audioPath = "/a.mp3", audioFilename = "a.mp3", audioFieldsJson = """["Audio"]""",
        imagePath = "/i.jpg", imageFilename = "i.jpg", imageFieldsJson = """["Image"]""",
        allowDuplicate = true, status = status, ankiNoteId = 7, lastError = "e", attempts = 2, updatedAt = 200,
    )

    @Test fun insertAndGetRoundTrip() = runTest {
        val n = note(NoteStatus.LOCAL_ONLY)
        val id = dao.insert(n)
        assertEquals(n.copy(id = id), dao.get(id))
        assertNull(dao.get(id + 1))
    }

    @Test fun nullablesRoundTrip() = runTest {
        val n = note().copy(bookId = null, audioPath = null, audioFilename = null, imagePath = null, imageFilename = null, ankiNoteId = null, lastError = null)
        val id = dao.insert(n)
        assertEquals(n.copy(id = id), dao.get(id))
    }

    @Test fun claimIsExclusive() = runTest {
        val id = dao.insert(note())
        assertEquals(1, dao.claim(id, 300))
        assertEquals(0, dao.claim(id, 301))
        assertEquals(NoteStatus.SENDING, dao.get(id)!!.status)
    }

    @Test fun claimWorksOnFailedButNotSent() = runTest {
        val failed = dao.insert(note(NoteStatus.FAILED))
        val sent = dao.insert(note(NoteStatus.SENT))
        assertEquals(1, dao.claim(failed, 1))
        assertEquals(0, dao.claim(sent, 1))
    }

    @Test fun resetSendingReturnsToPending() = runTest {
        val id = dao.insert(note())
        dao.claim(id, 1)
        dao.resetSending(5)
        assertEquals(NoteStatus.PENDING, dao.get(id)!!.status)
        assertEquals(1, dao.claim(id, 6))
    }

    @Test fun pendingIdsExcludesSentAndLocalOnly() = runTest {
        val a = dao.insert(note(NoteStatus.PENDING))
        dao.insert(note(NoteStatus.SENT))
        dao.insert(note(NoteStatus.LOCAL_ONLY))
        dao.insert(note(NoteStatus.SENDING))
        val d = dao.insert(note(NoteStatus.FAILED))
        assertEquals(listOf(a, d), dao.pendingIds())
    }

    @Test fun countsFlow() = runTest {
        dao.insert(note(NoteStatus.PENDING))
        dao.insert(note(NoteStatus.FAILED))
        assertEquals(mapOf(NoteStatus.PENDING to 1, NoteStatus.FAILED to 1), dao.observeCounts().first())
    }

    @Test fun markSentAndFailed() = runTest {
        val id = dao.insert(note(NoteStatus.PENDING).copy(ankiNoteId = null, lastError = null))
        dao.claim(id, 1)
        dao.markFailed(id, "boom", 2)
        assertEquals("boom", dao.observeLatestError().first())
        assertNull(dao.observeLastSent().first())
        dao.claim(id, 3)
        dao.markSent(id, 99, 4)
        val sent = dao.get(id)!!
        assertEquals(NoteStatus.SENT, sent.status); assertEquals(99L, sent.ankiNoteId); assertNull(sent.lastError)
        assertEquals(id, dao.observeLastSent().first()!!.id)
        assertNull(dao.observeLatestError().first())
    }

    @Test fun lateResultsCannotOverwriteAResetOrReclaimedRow() = runTest {
        val id = dao.insert(note(NoteStatus.PENDING).copy(ankiNoteId = null, lastError = null))
        dao.claim(id, 1)
        dao.resetSending(2)
        assertEquals(0, dao.markSent(id, 5, 3))
        assertEquals(0, dao.markFailed(id, "late", 3))
        assertEquals(NoteStatus.PENDING, dao.get(id)!!.status)
        assertEquals(1, dao.claim(id, 4))
        assertEquals(1, dao.markSent(id, 5, 5))
        assertEquals(0, dao.markFailed(id, "late", 6))
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
    }

    @Test fun releaseOnlyAffectsSending() = runTest {
        val sending = dao.insert(note(NoteStatus.SENDING))
        val sent = dao.insert(note(NoteStatus.SENT))
        val failed = dao.insert(note(NoteStatus.FAILED))
        assertEquals(1, dao.release(sending, 9))
        assertEquals(0, dao.release(sent, 9))
        assertEquals(0, dao.release(failed, 9))
        assertEquals(NoteStatus.PENDING, dao.get(sending)!!.status)
        assertEquals(NoteStatus.SENT, dao.get(sent)!!.status)
        assertEquals(NoteStatus.FAILED, dao.get(failed)!!.status)
    }

    @Test fun bookPrefsUpsert() = runTest {
        val p = db.bookPrefsDao()
        assertNull(p.get("b"))
        p.upsert(BookPrefs("b", "Deck A"))
        p.upsert(BookPrefs("b", null))
        assertNull(p.observe("b").first()!!.deckOverride)
    }
}
