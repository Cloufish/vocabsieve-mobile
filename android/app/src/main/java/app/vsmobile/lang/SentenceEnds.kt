package app.vsmobile.lang

private val ENDS = setOf('.', '!', '?', '…', '。', '！', '？', '؟', '۔', '।')
private val CLOSERS = setOf('"', '”', '“', '»', '«', '’', '\'', ')', ']', '」', '』', '）', '】', '》', '〉')
private val OPENERS = setOf('「', '『', '（', '【', '《', '〈')

private fun isGreek(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.GREEK

/** Whether the character at [i] of [text] ends a sentence. Greek asks with a semicolon. */
fun endsSentenceAt(text: String, i: Int): Boolean =
    text[i] in ENDS || (text[i] == ';' || text[i] == '\u037E') && text.substring(0, i).lastOrNull { it.isLetter() }?.let(::isGreek) == true

/** Whether [text] ends where a sentence does, whatever quotes and brackets close after it. */
fun endsWithSentence(text: String): Boolean {
    val i = text.indexOfLast { it !in CLOSERS }
    return i >= 0 && endsSentenceAt(text, i)
}

/** A bracket that opens the next sentence where no space comes before it: 。「. */
fun opensQuote(c: Char): Boolean = c in OPENERS
