package app.vsmobile.epub

import app.vsmobile.lang.TokenizerMode
import app.vsmobile.library.Book
import app.vsmobile.transcript.tokenize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentencesTest {
    private val book = Book("e", "Momo", emptyList(), null, epubUri = "content://x/momo.epub")
    private val para = "Momo saß allein. „Wer bist du?“, fragte er leise! Dann ging sie nach Hause"

    private fun wordIndex(text: String, word: String) =
        tokenize(text).filter { it.isWord }.indexOfFirst { it.text == word }

    @Test fun theSentenceOfAWordInTheMiddle() {
        val r = readerRequest(book, 2, para, wordIndex(para, "fragte"), wordIndex(para, "fragte"), TokenizerMode.SPACED)!!
        assertEquals("„Wer bist du?“, fragte er leise!", r.sentence)
        assertEquals("fragte", r.selection)
        assertEquals(r.sentence.indexOf("fragte"), r.selectionStart)
        assertEquals(2, r.chapterIndex)
        assertTrue(r.textOnly)
        assertEquals(0L, r.cueStartMs)
        assertEquals(tokenize(r.sentence).map { it.text }, r.sentenceTokens)
    }

    @Test fun theFirstAndTheLastSentence() {
        assertEquals("Momo saß allein.", readerRequest(book, 0, para, 0, 0, TokenizerMode.SPACED)!!.sentence)
        val last = wordIndex(para, "Hause")
        assertEquals("Dann ging sie nach Hause", readerRequest(book, 0, para, last, last, TokenizerMode.SPACED)!!.sentence)
    }

    @Test fun aSelectionAcrossTwoSentencesKeepsBoth() {
        val r = readerRequest(book, 0, para, wordIndex(para, "allein"), wordIndex(para, "Wer"), TokenizerMode.SPACED)!!
        assertEquals("Momo saß allein. „Wer bist du?“, fragte er leise!", r.sentence)
        assertEquals("allein. „Wer", r.selection)
        assertEquals(9, r.selectionStart)
    }

    @Test fun reversedEndsAreTheSameSelection() {
        val a = readerRequest(book, 0, para, 1, 2, TokenizerMode.SPACED)
        val b = readerRequest(book, 0, para, 2, 1, TokenizerMode.SPACED)
        assertEquals(a, b)
        assertEquals("saß allein", a!!.selection)
    }

    @Test fun cjkSentencesEndAtTheIdeographicStop() {
        val text = "猫が好き。犬も好きです。"
        val tokens = tokenize(text, TokenizerMode.CJK)
        val dog = tokens.filter { it.isWord }.indexOfFirst { it.text.contains('犬') }
        val r = readerRequest(book, 0, text, dog, dog, TokenizerMode.CJK)!!
        assertEquals("犬も好きです。", r.sentence)
    }

    @Test fun aQuoteThatOpensRightAfterAStopBeginsTheNextSentence() {
        val text = "彼は笑った。「行こう！」と言った。"
        val tokens = tokenize(text, TokenizerMode.CJK).filter { it.isWord }
        val at = tokens.indexOfFirst { it.text == "行" }
        assertEquals("「行こう！」と言った。", readerRequest(book, 0, text, at, at, TokenizerMode.CJK)!!.sentence)
    }

    @Test fun arabicAndGreekQuestionsEndASentence() {
        val ar = "أين الكتاب؟ هو هنا."
        assertEquals("أين الكتاب؟", readerRequest(book, 0, ar, 1, 1, TokenizerMode.SPACED)!!.sentence)
        val el = "Πού είναι; Εδώ είναι."
        assertEquals("Πού είναι;", readerRequest(book, 0, el, 1, 1, TokenizerMode.SPACED)!!.sentence)
    }

    @Test fun aParagraphWithoutWordsGivesNoRequest() {
        assertNull(readerRequest(book, 0, "* * *", 0, 0, TokenizerMode.SPACED))
    }
}
