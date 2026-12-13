package app.vsmobile.lang

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class LanguageTest {
    @Test fun germanHasSeparableVerbsAndBundledLemmas() {
        val de = languageInfo("de")
        assertTrue(de.hasSeparableVerbs)
        assertEquals(TokenizerMode.SPACED, de.tokenizer)
        assertEquals(LemmaSource.Bundled("lemmas-de.bin"), de.lemmaSource)
    }

    @Test fun frenchIsBundledWithoutSeparableVerbs() {
        val fr = languageInfo("fr")
        assertFalse(fr.hasSeparableVerbs)
        assertEquals(LemmaSource.Bundled("lemmas-fr.bin"), fr.lemmaSource)
        for (c in listOf("es", "it", "ru")) assertEquals(LemmaSource.Bundled("lemmas-$c.bin"), languageInfo(c).lemmaSource)
    }

    @Test fun japaneseAndChineseAreCjkWithoutLemmas() {
        for (c in listOf("ja", "zh")) {
            assertEquals(TokenizerMode.CJK, languageInfo(c).tokenizer)
            assertEquals(LemmaSource.None, languageInfo(c).lemmaSource)
            assertFalse(languageInfo(c).hasSeparableVerbs)
        }
    }

    @Test fun otherLanguagesAreSpacedWithoutLemmas() {
        val pt = languageInfo("pt")
        assertEquals("Portuguese", pt.englishName)
        assertEquals(TokenizerMode.SPACED, pt.tokenizer)
        assertEquals(LemmaSource.None, pt.lemmaSource)
    }

    @Test fun supportedLanguagesStartWithTheMainSevenAndAreUniqueWithNames() {
        assertEquals(listOf("de", "fr", "es", "it", "ru", "ja", "zh"), SUPPORTED_LANGUAGES.take(7))
        assertEquals(SUPPORTED_LANGUAGES.size, SUPPORTED_LANGUAGES.toSet().size)
        assertTrue(SUPPORTED_LANGUAGES.size >= 90)
        assertTrue("en" in SUPPORTED_LANGUAGES)
        for (c in SUPPORTED_LANGUAGES) assertTrue(c, languageInfo(c).englishName != c)
    }

    private fun gz(text: String): ByteArray {
        val o = ByteArrayOutputStream()
        GZIPOutputStream(o).use { it.write(text.toByteArray()) }
        return o.toByteArray()
    }

    @Test fun registryServesGermanFromTheAssetAndCachesIt() = runBlocking {
        var opened = 0
        val reg = LemmatizerRegistry(openAsset = { opened++; ByteArrayInputStream(gz("läuft\tlaufen\n")) })
        val de = reg.forLanguage("de")!!
        assertEquals(listOf("laufen"), de.lemmas("läuft"))
        assertSame(de, reg.forLanguage("de"))
        assertEquals(1, opened)
    }

    @Test fun registryServesFrenchFromItsAsset() = runBlocking {
        val names = mutableListOf<String>()
        val reg = LemmatizerRegistry(openAsset = { names += it; ByteArrayInputStream(gz("maisons\tmaison\n")) })
        assertEquals(listOf("maison"), reg.forLanguage("fr")!!.lemmas("maisons"))
        assertEquals(listOf("lemmas-fr.bin"), names)
    }

    @Test fun registryReturnsNullForLanguagesWithoutLemmas() = runBlocking {
        val reg = LemmatizerRegistry(openAsset = { error("no asset") })
        assertNull(reg.forLanguage("ja"))
        assertNull(reg.forLanguage("pt"))
    }
}
