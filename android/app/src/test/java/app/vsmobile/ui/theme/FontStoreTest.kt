package app.vsmobile.ui.theme

import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun recognisesFontHeaders() {
        assertTrue(FontStore.isFont(byteArrayOf(0, 1, 0, 0)))
        assertTrue(FontStore.isFont("OTTO".toByteArray()))
        assertTrue(FontStore.isFont("ttcf".toByteArray()))
        assertFalse(FontStore.isFont("PK\u0003\u0004".toByteArray()))
        assertFalse(FontStore.isFont(byteArrayOf(0, 1)))
    }

    @Test fun aNonFontIsRefusedAndNothingIsKept() = runBlocking {
        val store = FontStore(tmp.root)
        val r = store.import(ReaderFont.GLOBER) { "hello world".byteInputStream() }
        assertEquals(NOT_A_FONT_MESSAGE, r.exceptionOrNull()?.message)
        assertFalse(store.has(ReaderFont.GLOBER))
        assertEquals(FontFamily.SansSerif, store.family(ReaderFont.GLOBER))
    }

    @Test fun anAddedFileIsKeptPerFontAndCanBeRemoved() = runBlocking {
        val store = FontStore(tmp.root)
        val before = store.version.value
        assertTrue(store.import(ReaderFont.AUDELA) { (byteArrayOf(0, 1, 0, 0) + ByteArray(100)).inputStream() }.isSuccess)
        assertTrue(store.has(ReaderFont.AUDELA))
        assertFalse(store.has(ReaderFont.ALKES))
        assertTrue(store.version.value > before)
        store.delete(ReaderFont.AUDELA)
        assertFalse(store.has(ReaderFont.AUDELA))
        assertEquals(FontFamily.Serif, store.family(ReaderFont.AUDELA))
    }

    @Test fun unknownNamesFallBackToTheDefault() {
        assertEquals(ReaderFont.DEFAULT, ReaderFont.of("nope"))
        assertEquals(ReaderFont.NEXA, ReaderFont.of("NEXA"))
        assertEquals(listOf("App default", "Audela", "Alkes", "Glober", "Squad", "Nexa Pro Text"), ReaderFont.entries.map { it.label })
    }
}
