package app.vsmobile.transcript

import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.isCjkChar
import app.vsmobile.lang.isCombining

data class Token(val text: String, val start: Int, val end: Int, val isWord: Boolean)

data class WordTap(val chapterIndex: Int, val cueIndex: Int, val cue: Cue, val tokenIndex: Int, val word: String)

// Combining marks too: Arabic vowel signs, or an accent stored apart from its letter, don't end a word.
private fun isWordChar(c: Char) = Character.isLetterOrDigit(c) || c == '-' || c == '\'' || c == '’' || isCombining(c)

/**
 * Splits text into word and non-word tokens that together cover the whole string. In [TokenizerMode.CJK] every
 * Han, Kana or Hangul character is a word of its own; other runs split as in [TokenizerMode.SPACED].
 */
fun tokenize(text: String, mode: TokenizerMode = TokenizerMode.SPACED): List<Token> {
    val cjk = mode == TokenizerMode.CJK
    fun cjkAt(i: Int) = cjk && isCjkChar(text.codePointAt(i))
    val out = ArrayList<Token>()
    var i = 0
    while (i < text.length) {
        if (cjkAt(i)) {
            val j = i + Character.charCount(text.codePointAt(i))
            out.add(Token(text.substring(i, j), i, j, true))
            i = j
            continue
        }
        val runIsWordChar = isWordChar(text[i])
        var j = i + 1
        while (j < text.length && isWordChar(text[j]) == runIsWordChar && !cjkAt(j)) j++
        val run = text.substring(i, j)
        val isWord = runIsWordChar && run.any { Character.isLetterOrDigit(it) }
        out.add(Token(run, i, j, isWord))
        i = j
    }
    return out
}
