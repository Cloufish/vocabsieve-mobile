package app.vsmobile.lang

import app.vsmobile.transcript.tokenize
import app.vsmobile.ui.player.TapDictionary
import app.vsmobile.ui.player.TappedWord
import app.vsmobile.ui.player.resolveTap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CjkTest {
    private val zh = setOf("喜欢", "学习", "中文", "学")
    private val zhExists: suspend (String) -> Boolean = { it in zh }
    private val text = "我喜欢学习中文"

    @Test fun tapSelectsTheLongestDictionaryMatch() = runBlocking {
        assertEquals("学习", text.substring(3, longestMatch(text, 3, zhExists)))
        assertEquals("中文", text.substring(5, longestMatch(text, 5, zhExists)))
        assertEquals("喜欢", text.substring(1, longestMatch(text, 1, zhExists)))
    }

    @Test fun noMatchSelectsOneCharacter() = runBlocking {
        assertEquals(1, longestMatch(text, 0, zhExists))
        assertEquals(1, longestMatch(text, 0, { false }))
    }

    @Test fun matchStopsAtMaxLenAndAtTheEndOfTheText() = runBlocking {
        val asked = mutableListOf<String>()
        longestMatch("中文", 1, { asked += it; false })
        assertEquals(listOf("文"), asked)
        asked.clear()
        longestMatch("一二三四五", 0, { asked += it; false }, maxLen = 2)
        assertEquals(listOf("一二", "一"), asked)
    }

    @Test fun matchDoesNotRunIntoPunctuation() = runBlocking {
        val asked = mutableListOf<String>()
        assertEquals(1, longestMatch("学。习", 0, { asked += it; false }))
        assertEquals(listOf("学"), asked)
    }

    @Test fun japaneseTapSelectsTheInflectedSpanAndPrefillsTheDictionaryForm() = runBlocking {
        val keys = setOf("食べる", "りんご")
        val s = "昨日りんごを食べました"
        val m = matchAt(s, s.indexOf('食'), { it in keys }, ::deinflectJapanese)
        assertEquals("食べました", s.substring(s.indexOf('食'), m.end))
        assertEquals("食べる", m.dictionaryForm)
        val r = matchAt(s, s.indexOf('り'), { it in keys }, ::deinflectJapanese)
        assertEquals("りんご", s.substring(s.indexOf('り'), r.end))
        assertNull(r.dictionaryForm)
        assertEquals(s.indexOf('食') + 5, longestMatch(s, s.indexOf('食'), { it in keys }, ::deinflectJapanese))
    }

    @Test fun cjkTokenizerSplitsHanKanaAndHangulPerCharacterButKeepsLatinRuns() {
        val toks = tokenize("日本語abc", TokenizerMode.CJK)
        assertEquals(listOf("日", "本", "語", "abc"), toks.filter { it.isWord }.map { it.text })
        val mixed = "これは「テスト」です。한국어 3D"
        val all = tokenize(mixed, TokenizerMode.CJK)
        assertEquals(mixed, all.joinToString("") { it.text })
        assertEquals(
            listOf("こ", "れ", "は", "テ", "ス", "ト", "で", "す", "한", "국", "어", "3D"),
            all.filter { it.isWord }.map { it.text },
        )
        assertEquals(listOf("「", "」", "。", " "), all.filter { !it.isWord }.map { it.text })
    }

    @Test fun prolongedSoundMarkIsItsOwnKanaToken() {
        assertEquals(listOf("ラ", "ー", "メ", "ン"), tokenize("ラーメン", TokenizerMode.CJK).map { it.text })
    }

    @Test fun spacedModeKeepsTodaysBehaviour() {
        val s = "»Er fängt's an, z.B. 3-mal…«"
        assertEquals(tokenize(s), tokenize(s, TokenizerMode.SPACED))
        assertEquals(listOf("日本語abc"), tokenize("日本語abc", TokenizerMode.SPACED).map { it.text })
    }

    // ---- the player's tap ----

    private fun dict(lang: String, keys: Set<String>) = TapDictionary(lang) { it in keys }

    @Test fun cjkTapOnAHanCharacterSelectsTheMatchedSpan() = runBlocking {
        val tokens = tokenize(text, TokenizerMode.CJK)
        val t = tokens.indexOfFirst { it.text == "学" }
        assertEquals(TappedWord(t, "学习"), resolveTap(text, tokens, t, "学", dict("zh", zh)))
        val none = tokens.indexOfFirst { it.text == "我" }
        assertEquals(TappedWord(none, "我"), resolveTap(text, tokens, none, "我", dict("zh", zh)))
    }

    @Test fun aTapInsideAWordSelectsAllOfIt() = runBlocking {
        val finder = WordFinder(languageInfo("zh"), Lemmatizer(ranked = true) { gz("中文\t\n喜欢\t喜歡\n学习\t學習\n").inputStream() }) { BooleanArray(it.length + 1) { true } }
        val dict = TapDictionary("zh", words = finder::find) { it in zh }
        val tokens = tokenize(text, TokenizerMode.CJK)
        assertEquals(TappedWord(1, "喜欢"), resolveTap(text, tokens, 2, "欢", dict))
        assertEquals(TappedWord(1, "喜欢"), resolveTap(text, tokens, 1, "喜", dict))
        assertEquals(TappedWord(5, "中文"), resolveTap(text, tokens, 6, "文", dict))
    }

    private fun gz(text: String) = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(text.toByteArray()) } }.toByteArray()

    @Test fun cjkTapInJapanesePrefillsTheDeinflectedWord() = runBlocking {
        val s = "昨日りんごを食べました"
        val tokens = tokenize(s, TokenizerMode.CJK)
        val t = tokens.indexOfFirst { it.text == "食" }
        assertEquals(TappedWord(t, "食べました", "食べる"), resolveTap(s, tokens, t, "食", dict("ja", setOf("食べる", "りんご"))))
    }

    @Test fun chineseIsNotDeinflected() = runBlocking {
        val s = "食べました"
        val tokens = tokenize(s, TokenizerMode.CJK)
        assertEquals(TappedWord(0, "食"), resolveTap(s, tokens, 0, "食", dict("zh", setOf("食べる"))))
    }

    @Test fun cjkTapOnALatinRunKeepsTheToken() = runBlocking {
        val s = "日本語abc"
        val tokens = tokenize(s, TokenizerMode.CJK)
        val t = tokens.indexOfFirst { it.text == "abc" }
        assertEquals(TappedWord(t, "abc"), resolveTap(s, tokens, t, "abc", dict("ja", setOf("abc日"))))
    }
}
