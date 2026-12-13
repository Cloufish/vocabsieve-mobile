package app.vsmobile.lang

import java.util.Locale

enum class LemmaPolicy { LEMMA_FIRST, ORIGINAL_FIRST, LEMMA_ONLY, ORIGINAL_ONLY }

/** Strips leading/trailing non-letter-or-digit characters (quotes, punctuation, dashes); inner hyphens stay. */
fun normalizeWord(raw: String): String {
    var start = 0
    var end = raw.length
    while (start < end && !raw[start].isLetterOrDigit()) start++
    while (end > start && !raw[end - 1].isLetterOrDigit()) end--
    return raw.substring(start, end)
}

/** Ordered, de-duplicated lookup candidates for [word] according to [policy]. */
fun lookupForms(word: String, lemmas: List<String>, policy: LemmaPolicy): List<String> {
    val originals = listOf(word, word.lowercase(Locale.ROOT))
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
