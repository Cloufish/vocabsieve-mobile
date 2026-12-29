package app.vsmobile.lang

import java.util.Locale

enum class LemmaPolicy { LEMMA_FIRST, ORIGINAL_FIRST, LEMMA_ONLY, ORIGINAL_ONLY }

/**
 * Strips leading/trailing non-letter-or-digit characters (quotes, punctuation, dashes); inner hyphens stay. Arabic also
 * loses its vowel marks, which no dictionary headword has.
 */
fun normalizeWord(raw: String): String {
    val s = withoutArabicMarks(raw)
    var start = 0
    var end = s.length
    while (start < end && !s[start].isLetterOrDigit()) start++
    while (end > start && !s[end - 1].isLetterOrDigit() && !isCombining(s[end - 1])) end--
    return s.substring(start, end)
}

/** An accent or vowel sign stored apart from its letter: it belongs to the word. */
fun isCombining(c: Char): Boolean = when (Character.getType(c).toByte()) {
    Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK -> true
    else -> false
}

/** The key a dictionary entry is stored and asked under. */
fun dictionaryKey(headword: String): String = withoutArabicMarks(headword.trim().lowercase(Locale.ROOT))

/** Ordered, de-duplicated lookup candidates for [word] according to [policy]. */
fun lookupForms(word: String, lemmas: List<String>, policy: LemmaPolicy): List<String> {
    val lower = word.lowercase(Locale.ROOT)
    // Dictionaries write "aujourd'hui" and "don't" with the straight apostrophe, books with the curly one.
    val originals = listOf(word, lower, lower.replace('’', '\''))
    val out = when (policy) {
        LemmaPolicy.LEMMA_FIRST -> lemmas + originals
        LemmaPolicy.ORIGINAL_FIRST -> originals + lemmas
        LemmaPolicy.LEMMA_ONLY -> lemmas
        LemmaPolicy.ORIGINAL_ONLY -> originals
    }
    return out.distinct()
}

/** The part of [token] after an elision apostrophe when the part before it is one of [language]'s prefixes, else null. */
fun elisionRest(token: String, language: LanguageInfo): String? {
    if (language.elisionPrefixes.isEmpty()) return null
    val at = token.indexOfFirst { it == '\'' || it == '’' }
    if (at <= 0 || at == token.length - 1) return null
    if (token.substring(0, at).lowercase(Locale.ROOT) !in language.elisionPrefixes) return null
    return token.substring(at + 1)
}
