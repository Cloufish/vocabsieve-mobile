package app.vsmobile.epub

import app.vsmobile.lang.TokenizerMode
import app.vsmobile.library.Book
import app.vsmobile.transcript.Token
import app.vsmobile.transcript.tokenize
import app.vsmobile.ui.mining.MiningRequest

private val SENTENCE_END = setOf('.', '!', '?', '…', '。', '！', '？')

/**
 * Where a sentence ends inside punctuation token [t], or null if it ends none: just past its last ". ! ? …" and the
 * quotes or brackets glued to it ("?“" and ".)" end there; ". „" ends after the dot). A comma or colon after it
 * ("„Wer bist du?“, fragte er") continues the sentence.
 */
private fun endIn(t: Token): Int? {
    if (t.isWord) return null
    val k = t.text.indexOfLast { it in SENTENCE_END }
    if (k < 0) return null
    var e = k + 1
    while (e < t.text.length && !t.text[e].isWhitespace()) {
        if (t.text[e] in ",;:") return null
        e++
    }
    return t.start + e
}

/**
 * Where the sentence holding tokens [from]..[to] (token indices, as [tokenize] gives them) lies in [text]: from just after
 * the previous sentence's end to the end of its own, closing quotes included, without surrounding spaces.
 */
fun sentenceRange(text: String, tokens: List<Token>, from: Int, to: Int): IntRange {
    if (tokens.isEmpty()) return text.indices
    val a = minOf(from, to).coerceIn(0, tokens.lastIndex)
    val b = maxOf(from, to).coerceIn(0, tokens.lastIndex)
    var start = 0
    for (i in a - 1 downTo 0) { val e = endIn(tokens[i]); if (e != null) { start = e; break } }
    var end = text.length
    for (i in b + 1 until tokens.size) { val e = endIn(tokens[i]); if (e != null) { end = e; break } }
    while (start < end && text[start].isWhitespace()) start++
    while (end > start && text[end - 1].isWhitespace()) end--
    return start until end
}

/**
 * The mining sheet's request for words [fromWord]..[toWord] (word numbers, as the transcript view counts them) of an
 * e-book paragraph: the sentence holding them, the selection bolded in it, no audio. [match] is a CJK tap's dictionary
 * match starting at the first word (it may span several characters) and [prefilledWord] its dictionary form.
 */
fun readerRequest(
    book: Book,
    chapterIndex: Int,
    paragraph: String,
    fromWord: Int,
    toWord: Int,
    mode: TokenizerMode,
    match: String? = null,
    prefilledWord: String? = null,
): MiningRequest? {
    val tokens = tokenize(paragraph, mode)
    val words = tokens.withIndex().filter { it.value.isWord }
    if (words.isEmpty()) return null
    val first = words[minOf(fromWord, toWord).coerceIn(0, words.lastIndex)]
    var lastIndex = words[maxOf(fromWord, toWord).coerceIn(0, words.lastIndex)].index
    var selectionEnd = tokens[lastIndex].end
    if (!match.isNullOrEmpty() && paragraph.startsWith(match, first.value.start)) {
        selectionEnd = first.value.start + match.length
        lastIndex = tokens.indexOfLast { it.start < selectionEnd }
    }
    val range = sentenceRange(paragraph, tokens, first.index, lastIndex)
    val sentence = paragraph.substring(range)
    val selection = paragraph.substring(first.value.start, selectionEnd)
    return MiningRequest(
        book = book,
        chapterIndex = chapterIndex,
        sentence = sentence,
        cueStartMs = 0,
        cueEndMs = 0,
        selection = selection,
        sentenceTokens = tokenize(sentence, mode).map { it.text },
        maybePartial = false,
        prefilledWord = prefilledWord,
        selectionStart = first.value.start - range.first,
        textOnly = true,
    )
}
