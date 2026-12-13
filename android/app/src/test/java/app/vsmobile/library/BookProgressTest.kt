package app.vsmobile.library

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BookProgressTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ch(n: String) = Chapter(n, "content://x/$n.mp3", null, TranscriptStatus.MISSING)
    private val chapters = listOf(ch("01"), ch("02"), ch("03"))

    @Test fun progressUsesChapterDurations() {
        val p = bookProgress(1, "02", 30_000, false, chapters, listOf(60_000, 120_000, 60_000))!!
        assertEquals(90_000f / 240_000f, p.fraction, 0.0001f)
        assertEquals(90_000L, p.listenedMs)
        assertEquals(240_000L, p.totalMs)
    }

    @Test fun chapterIsFoundByNameWhenIndicesShifted() {
        val p = bookProgress(0, "03", 0, false, chapters, listOf(10_000, 10_000, 10_000))!!
        assertEquals(2f / 3f, p.fraction, 0.0001f)
    }

    @Test fun withoutDurationsChaptersCountEqually() {
        val p = bookProgress(2, "03", 5_000, false, chapters, null)!!
        assertEquals(2f / 3f, p.fraction, 0.0001f)
        assertNull(p.listenedMs)
        assertNull(p.totalMs)
    }

    @Test fun finishedIsFull() {
        assertEquals(BookProgress(1f, null, null), bookProgress(0, "01", 0, true, chapters, null))
        assertEquals(BookProgress(1f, 30L, 30L), bookProgress(0, "01", 0, true, chapters, listOf(10L, 10L, 10L)))
    }

    @Test fun durationLabels() {
        assertEquals("0m", durationLabel(30_000))
        assertEquals("56m", durationLabel(56 * 60_000L))
        assertEquals("12h 35m", durationLabel((12 * 60 + 35) * 60_000L))
        assertEquals("2h 05m", durationLabel(125 * 60_000L))
    }

    @Test fun durationsAreCachedAndOnlyNewChaptersProbed() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val probed = mutableListOf<String>()
        val reader = DurationReader { uri -> probed += uri.toString(); 1_000L }
        val book = Book("b", "B", chapters.take(2), null)
        assertEquals(listOf(1_000L, 1_000L), chapterDurations(ctx, book, tmp.root, reader))
        val grown = book.copy(chapters = chapters)
        assertEquals(listOf(1_000L, 1_000L, 1_000L), chapterDurations(ctx, grown, tmp.root, reader))
        assertEquals(listOf(chapters[0].mp3Uri, chapters[1].mp3Uri, chapters[2].mp3Uri), probed)
    }

    @Test fun unreadableChapterGivesNull() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertNull(chapterDurations(ctx, Book("b", "B", chapters, null), tmp.root) { _: Uri -> null })
    }
}
