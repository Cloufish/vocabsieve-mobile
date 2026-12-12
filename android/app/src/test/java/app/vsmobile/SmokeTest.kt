package app.vsmobile

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmokeTest {
    @Test
    fun arithmeticWorks() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun robolectricProvidesApplicationContext() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("app.vsmobile", context.packageName)
    }
}
