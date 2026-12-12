package app.vsmobile.library

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EmbeddedCoverTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val uri = Uri.parse("content://x/c1.mp3")

    private class FakeReader(val bytes: ByteArray?) : CoverReader {
        var calls = 0
        override fun read(mp3Uri: Uri): ByteArray? { calls++; return bytes }
    }

    @Test fun bytesAreWrittenToTheCacheFileAndReusedWithoutReading() = runBlocking {
        val reader = FakeReader(byteArrayOf(1, 2, 3))
        val file = embeddedCover(context, uri, tmp.root, "book-hit", reader)
        assertNotNull(file)
        assertArrayEquals(byteArrayOf(1, 2, 3), file!!.readBytes())
        assertEquals(File(tmp.root, "covers").path, file.parentFile!!.path)
        assertEquals(true, file.name.endsWith(".img"))
        assertEquals(file, embeddedCover(context, uri, tmp.root, "book-hit", reader))
        assertEquals(1, reader.calls)
    }

    @Test fun aMissReturnsNullAndIsNotReadAgain() = runBlocking {
        val reader = FakeReader(null)
        assertNull(embeddedCover(context, uri, tmp.root, "book-miss", reader))
        assertNull(embeddedCover(context, uri, tmp.root, "book-miss", reader))
        assertEquals(1, reader.calls)
    }

    @Test fun anEmptyPictureIsAMiss() = runBlocking {
        val reader = FakeReader(ByteArray(0))
        assertNull(embeddedCover(context, uri, tmp.root, "book-empty", reader))
    }

    @Test fun bookWithCoverUriKeepsItAndOtherBooksGetTheEmbeddedOne() {
        val withFile = Book("b", "T", emptyList(), null).withCover(java.io.File("/cache/covers/x.img"))
        assertEquals(true, withFile.coverUri!!.let { it.startsWith("file:") && it.endsWith("x.img") })
        val keep = Book("b", "T", emptyList(), "content://c.jpg").withCover(java.io.File("/cache/covers/x.img"))
        assertEquals("content://c.jpg", keep.coverUri)
        assertNull(Book("b", "T", emptyList(), null).withCover(null).coverUri)
    }
}
