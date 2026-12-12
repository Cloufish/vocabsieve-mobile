package app.vsmobile.transcript

/** A run of adjacent words inside one cue; [fromToken]/[toToken] are inclusive indices into the cue's words. */
data class WordSpan(val cueIndex: Int, val fromToken: Int, val toToken: Int)

/**
 * The exact substring of [cueText] from the first selected word's start to the last one's end, so inner punctuation
 * and spaces are kept. Indices count words only (non-word tokens are ignored) and are clamped to the cue, in either order.
 */
fun selectionText(tokens: List<Token>, cueText: String, span: WordSpan): String {
    val words = tokens.filter { it.isWord }
    if (words.isEmpty()) return ""
    val a = span.fromToken.coerceIn(0, words.lastIndex)
    val b = span.toToken.coerceIn(0, words.lastIndex)
    return cueText.substring(words[minOf(a, b)].start, words[maxOf(a, b)].end)
}
