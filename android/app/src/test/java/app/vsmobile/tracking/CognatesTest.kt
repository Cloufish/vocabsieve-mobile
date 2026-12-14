package app.vsmobile.tracking

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CognatesTest {
    private val c = Cognates { ApplicationProvider.getApplicationContext<Context>().assets.open(it) }

    @Test fun realTables() = runBlocking {
        assertTrue(c.isCognate("de", "tragisch", listOf("en")))
        assertFalse(c.isCognate("de", "tragisch", listOf("ja")))
        assertTrue(c.isCognate("de", "haus", listOf("en")))
        assertTrue(c.isCognate("de", "haus", listOf("ja", "nl")))
        assertTrue(c.isCognate("fr", "tragique", listOf("en")))
        assertFalse(c.isCognate("de", "haus", emptyList()))
        assertFalse(c.isCognate("de", "xyzzyqq", listOf("en")))
    }

    @Test fun languageWithoutATableIsNeverACognate() = runBlocking {
        assertFalse(c.isCognate("pl", "dom", listOf("en")))
        assertFalse(c.isCognate("ja", "犬", listOf("en")))
    }
}
