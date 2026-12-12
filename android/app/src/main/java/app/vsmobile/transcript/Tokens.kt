package app.vsmobile.transcript

data class Token(val text: String, val start: Int, val end: Int, val isWord: Boolean)

data class WordTap(val chapterIndex: Int, val cueIndex: Int, val cue: Cue, val tokenIndex: Int, val word: String)

private fun isWordChar(c: Char) = Character.isLetterOrDigit(c) || c == '-' || c == '\'' || c == '’'

/** Splits text into word and non-word tokens that together cover the whole string. */
fun tokenize(text: String): List<Token> {
    val out = ArrayList<Token>()
    var i = 0
    while (i < text.length) {
        val runIsWordChar = isWordChar(text[i])
        var j = i + 1
        while (j < text.length && isWordChar(text[j]) == runIsWordChar) j++
        val run = text.substring(i, j)
        val isWord = runIsWordChar && run.any { Character.isLetterOrDigit(it) }
        out.add(Token(run, i, j, isWord))
        i = j
    }
    return out
}
