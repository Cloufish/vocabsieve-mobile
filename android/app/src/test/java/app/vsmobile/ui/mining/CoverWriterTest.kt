package app.vsmobile.ui.mining

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Native graphics: the legacy shadows return a bitmap even for a bounds-only decode, which hid a real bug. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverWriterTest {
    @get:Rule val tmp = TemporaryFolder()
    private val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
    private lateinit var cover: File

    @Before fun setUp() {
        cover = tmp.newFile("cover.png")
        cover.outputStream().use { Bitmap.createBitmap(1200, 2400, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun aCoverIsShrunkAndConverted() {
        val out = writeCover(resolver, Uri.fromFile(cover).toString(), "jpg", 90, tmp.newFolder("out"))
        assertNotNull(out)
        assertEquals("cover.jpg", out!!.name)
        val bitmap = BitmapFactory.decodeFile(out.path)
        assertEquals(2, bitmap.height / bitmap.width)
        assertEquals(true, bitmap.height < 2400)
    }

    @Test fun aFileThatIsNoPictureGivesNothing() {
        cover.writeText("no picture")
        assertNull(writeCover(resolver, Uri.fromFile(cover).toString(), "jpg", 90, tmp.newFolder("out")))
    }
}
