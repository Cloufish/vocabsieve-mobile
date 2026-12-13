package app.vsmobile.ui.mining

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ImageFormatTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun source(): String {
        val f = File.createTempFile("src", ".png")
        val bmp = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3366CC.toInt()) }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(f).toString()
    }

    private fun dir() = File.createTempFile("clips", "").let { it.delete(); it.mkdirs(); it }

    @Test fun pngIsWrittenAndDecodable() {
        val out = writeCover(context.contentResolver, source(), "png", 90, dir())!!
        assertEquals("png", out.extension)
        val bmp = BitmapFactory.decodeFile(out.path)
        assertNotNull(bmp)
        assertEquals(40, bmp.width)
    }

    @Test fun jpgAndWebpGetMatchingExtensions() {
        assertEquals("jpg", writeCover(context.contentResolver, source(), "jpg", 80, dir())!!.extension)
        assertEquals("webp", writeCover(context.contentResolver, source(), "webp", 80, dir())!!.extension)
    }

    @Test fun unknownFormatFallsBackToJpg() {
        assertEquals("jpg", writeCover(context.contentResolver, source(), "bmp", 80, dir())!!.extension)
    }

    @Test fun formatChangeRemovesStaleCover() {
        val d = dir()
        writeCover(context.contentResolver, source(), "png", 80, d)
        writeCover(context.contentResolver, source(), "jpg", 80, d)
        assertEquals(listOf("cover.jpg"), d.list()!!.toList())
    }
}
