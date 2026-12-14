package app.vsmobile.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BookStateRepositoryTest {
    private val NOW = 1_700_000_000_000L
    private var now = NOW
    private lateinit var db: AppDatabase
    private lateinit var repo: BookStateRepository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = BookStateRepository(db) { now }
    }

    @After fun tearDown() { db.close() }

    @Test fun saveThenLoadRestoresPosition() = runTest {
        repo.savePosition("b", 3, "c3", 61_000, 1.2f)
        assertEquals(BookState("b", 3, "c3", 61_000, 1.2f, false, NOW), repo.load("b"))
    }

    @Test fun savePositionKeepsFinishedFlag() = runTest {
        repo.savePosition("b", 1, "c1", 1_000, 1.0f)
        repo.setFinished("b", true)
        repo.savePosition("b", 2, "c2", 2_000, 1.5f)
        val s = repo.load("b")!!
        assertTrue(s.finished)
        assertEquals(2, s.chapterIndex)
        assertEquals(2_000L, s.positionMs)
    }

    @Test fun unknownBookIsNull() = runTest { assertNull(repo.load("nope")) }

    @Test fun bookmarksNewestFirstAndDelete() = runTest {
        now = 1; repo.addBookmark("b", 0, "c0", 100, "first")
        now = 2; repo.addBookmark("b", 1, "c1", 200, null)
        repo.addBookmark("other", 0, "c0", 5, "x")
        val list = repo.bookmarks("b").first()
        assertEquals(listOf(2L, 1L), list.map { it.createdAt })
        repo.deleteBookmark(list[0].id)
        assertEquals(listOf(1L), repo.bookmarks("b").first().map { it.createdAt })
    }

    @Test fun setFinishedOnUnknownBookDoesNothing() = runTest {
        repo.setFinished("nope", true)
        assertNull(repo.load("nope"))
    }

    @Test fun setFinishedFalseAfterTrueWorks() = runTest {
        repo.savePosition("b", 1, "c1", 1_000, 1.0f)
        repo.setFinished("b", true)
        repo.setFinished("b", false)
        assertEquals(false, repo.load("b")!!.finished)
    }

    @Test fun savePositionAfterFinishedKeepsFlagAndUpdatesSpeed() = runTest {
        repo.savePosition("b", 1, "c1", 1_000, 1.0f)
        repo.setFinished("b", true)
        repo.savePosition("b", 4, "c4", 9_000, 2.0f)
        assertEquals(BookState("b", 4, "c4", 9_000, 2.0f, true, NOW), repo.load("b"))
    }

    @Test fun markFinishedCreatesStateForAnUnopenedBook() = runTest {
        repo.markFinished("new", true, firstChapterName = "01 Kapitel")
        assertEquals(BookState("new", 0, "01 Kapitel", 0, 1.0f, true, NOW), repo.load("new"))
    }

    @Test fun markFinishedKeepsPositionOfAStartedBook() = runTest {
        repo.savePosition("b", 2, "c2", 5_000, 1.5f)
        repo.markFinished("b", true, firstChapterName = "c0")
        repo.markFinished("b", false, firstChapterName = "c0")
        assertEquals(BookState("b", 2, "c2", 5_000, 1.5f, false, NOW), repo.load("b"))
    }

    @Test fun finishedIdsFollowsTheFlag() = runTest {
        repo.markFinished("a", true, "x")
        repo.markFinished("b", true, "x")
        repo.markFinished("a", false, "x")
        assertEquals(setOf("b"), repo.finishedIds().first())
    }

    @Test fun unmarkingANeverListenedBookMakesItNewAgain() = runTest {
        repo.markFinished("n", true, "c0")
        repo.markFinished("n", false, "c0")
        assertNull(repo.load("n"))
        repo.markFinished("never", false, "c0")
        assertNull(repo.load("never"))
    }

    @Test fun favouritesAddTwiceRemoveTwiceAndSeveralAtOnce() = runTest {
        assertEquals(emptySet<String>(), repo.favouriteIds().first())
        repo.setFavourite(listOf("a"), true)
        repo.setFavourite(listOf("a"), true)
        assertEquals(setOf("a"), repo.favouriteIds().first())
        repo.setFavourite(listOf("b", "c", "a"), true)
        assertEquals(setOf("a", "b", "c"), repo.favouriteIds().first())
        repo.setFavourite(listOf("a"), false)
        repo.setFavourite(listOf("a", "zzz"), false)
        assertEquals(setOf("b", "c"), repo.favouriteIds().first())
        repo.setFavourite(emptyList(), true)
        assertEquals(setOf("b", "c"), repo.favouriteIds().first())
    }
}
