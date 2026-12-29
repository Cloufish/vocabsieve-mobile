package app.vsmobile.lang

/** Han, Hiragana, Katakana and Hangul code points, plus the prolonged sound marks ー/ｰ that belong to Kana words. */
fun isCjkChar(codePoint: Int): Boolean {
    if (codePoint == 0x30FC || codePoint == 0xFF70) return true
    return when (Character.UnicodeScript.of(codePoint)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL -> true
        else -> false
    }
}

private fun isUnspaced(c: Char) = isCjkChar(c.code) && Character.UnicodeScript.of(c.code) != Character.UnicodeScript.HANGUL ||
    c in '\u3001'..'\u301F' || c in '\uFF01'..'\uFF0F' || c in '\uFF1A'..'\uFF20'

/** [lines] of one text as one line: with a space between them, but none where Chinese or Japanese runs on. */
fun joinLines(lines: List<String>): String = buildString {
    for (line in lines) {
        val l = line.trim()
        if (l.isEmpty()) continue
        if (isNotEmpty() && !(isUnspaced(last()) && isUnspaced(l.first()))) append(' ')
        append(l)
    }
}

/** A dictionary match from a tap: it ends at [end]; [dictionaryForm] is set when only a deinflected form matched. */
data class CjkMatch(val end: Int, val dictionaryForm: String?)

/**
 * The longest `text[start, end)` (at most [maxLen] chars, never past a non-letter such as punctuation or a space)
 * for which [exists] holds for the substring itself or one of its [deinflect]ed forms. Longer spans are asked first.
 * With no match it is the one character at [start] (a surrogate pair counts as one character).
 */
suspend fun matchAt(
    text: String,
    start: Int,
    exists: suspend (String) -> Boolean,
    deinflect: (String) -> List<String> = { listOf(it) },
    maxLen: Int = 12,
): CjkMatch {
    val single = start + Character.charCount(text.codePointAt(start))
    var limit = start
    while (limit < text.length && limit - start < maxLen && Character.isLetterOrDigit(text.codePointAt(limit))) {
        limit += Character.charCount(text.codePointAt(limit))
    }
    limit = minOf(limit, start + maxLen)
    var end = limit
    while (end > start) {
        if (end < text.length && Character.isLowSurrogate(text[end])) { end--; continue } // never split a pair
        val candidate = text.substring(start, end)
        for (form in deinflect(candidate).ifEmpty { listOf(candidate) }) {
            if (exists(form)) return CjkMatch(end, form.takeIf { it != candidate })
        }
        end--
    }
    return CjkMatch(single, null)
}

/** The end index of the longest dictionary match from [start]; `start + 1` when nothing matches. See [matchAt]. */
suspend fun longestMatch(
    text: String,
    start: Int,
    exists: suspend (String) -> Boolean,
    deinflect: (String) -> List<String> = { listOf(it) },
    maxLen: Int = 12,
): Int = matchAt(text, start, exists, deinflect, maxLen).end

/** The dictionary-form candidates a tap tries for [lang]: Japanese deinflection, else the word alone. */
fun deinflectorFor(lang: String): (String) -> List<String> =
    if (lang == "ja") ::deinflectJapanese else { w -> listOf(w) }
