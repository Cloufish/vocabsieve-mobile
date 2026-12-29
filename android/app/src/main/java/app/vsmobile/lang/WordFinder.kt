package app.vsmobile.lang

import app.vsmobile.transcript.Token
import app.vsmobile.transcript.tokenize

/** A word found in running text; [word] is what it is looked up and counted as. */
data class FoundWord(val start: Int, val end: Int, val word: String)

/** Most syllables a Vietnamese word of the table has. */
private const val MAX_SYLLABLES = 4

/** The word of [text] at one character: from [start] to [end], and its dictionary form when that is another one. */
data class WordMatch(val start: Int, val end: Int, val dictionaryForm: String?)

/**
 * The Vietnamese word around the syllable [tokens]`[at]`: the longest run of up to four syllables with it for which [exists]
 * holds ("viên" in "sinh viên đại học" gives "sinh viên"), the one starting furthest back first; the syllable alone when none does.
 */
suspend fun syllablesAt(text: String, tokens: List<Token>, at: Int, exists: suspend (String) -> Boolean): WordMatch {
    fun gap(i: Int) = tokens.getOrNull(i)?.let { !it.isWord && it.text == " " } == true
    // Words and single spaces alternate, so a neighbouring syllable is two tokens away.
    var before = 0
    while (before < MAX_SYLLABLES - 1 && gap(at - 2 * before - 1) && tokens.getOrNull(at - 2 * before - 2)?.isWord == true) before++
    var after = 0
    while (after < MAX_SYLLABLES - 1 && gap(at + 2 * after + 1) && tokens.getOrNull(at + 2 * after + 2)?.isWord == true) after++
    for (n in minOf(MAX_SYLLABLES, before + after + 1) downTo 2) {
        for (back in minOf(before, n - 1) downTo maxOf(0, n - 1 - after)) {
            val from = tokens[at - 2 * back].start
            val to = tokens[at - 2 * back + 2 * (n - 1)].end
            if (exists(text.substring(from, to))) return WordMatch(from, to, null)
        }
    }
    return WordMatch(tokens[at].start, tokens[at].end, null)
}

/** Where Android's own word breaker puts word boundaries in [text] of [lang]: it knows the commonest Chinese and Japanese words. */
fun systemBreaks(lang: String, text: String): BooleanArray {
    val out = BooleanArray(text.length + 1)
    val b = android.icu.text.BreakIterator.getWordInstance(android.icu.util.ULocale(lang))
    b.setText(text)
    var i = b.first()
    while (i != android.icu.text.BreakIterator.DONE) { out[i] = true; i = b.next() }
    return out
}

/**
 * Finds the words in text that has no space between them (Chinese, Japanese) or one between syllables (Vietnamese), for
 * colouring and counting. [words] is the language's word table and [breaks] where words may end.
 */
class WordFinder(
    private val language: LanguageInfo,
    private val words: Lemmatizer,
    private val breaks: (String) -> BooleanArray = { systemBreaks(language.code, it) },
) {
    private val deinflect = deinflectorFor(language.code)

    suspend fun knows(word: String): Boolean = words.lemmas(word).isNotEmpty()

    suspend fun find(text: String): List<FoundWord> =
        if (language.tokenizer == TokenizerMode.SYLLABLES) syllables(text) else unspaced(text)

    private suspend fun syllables(text: String): List<FoundWord> {
        val tokens = tokenize(text, TokenizerMode.SYLLABLES)
        val out = ArrayList<FoundWord>()
        var i = 0
        while (i < tokens.size) {
            if (!tokens[i].isWord) { i++; continue }
            // From left to right, so only syllables not used yet: the ones before are cut off.
            val m = syllablesAt(text, tokens.subList(i, tokens.size), 0) { knows(it) }
            out += FoundWord(m.start, m.end, text.substring(m.start, m.end))
            while (i < tokens.size && tokens[i].start < m.end) i++
        }
        return out
    }

    private suspend fun unspaced(text: String): List<FoundWord> {
        val tokens = tokenize(text, TokenizerMode.CJK)
        if (tokens.none { it.isWord }) return emptyList()
        val breakAt = breaks(text)
        val out = ArrayList<FoundWord>()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (!t.isWord) { i++; continue }
            var end = t.end
            var word = t.text
            if (isCjkChar(text.codePointAt(t.start))) {
                // The run of characters this word can reach into, its boundaries longest first.
                var last = i
                while (last + 1 < tokens.size && last - i < MAX_CHARS - 1 && isCjkChar(text.codePointAt(tokens[last + 1].start))) last++
                val ends = (last downTo i).map { tokens[it].end }.filter { breakAt[it] }
                var match: Pair<Int, String>? = null
                for (e in ends) {
                    val candidate = text.substring(t.start, e)
                    val form = deinflect(candidate).firstOrNull { knows(it) } ?: continue
                    match = e to form
                    break
                }
                // An unknown word: as far as the word breaker takes it.
                val (e, w) = match ?: ends.lastOrNull()?.let { it to text.substring(t.start, it) } ?: (t.end to t.text)
                end = e
                word = w
            }
            out += FoundWord(t.start, end, word)
            while (i < tokens.size && tokens[i].start < end) i++
        }
        return out
    }

    private companion object {
        /** As the tap's longest match. */
        const val MAX_CHARS = 12
    }
}
