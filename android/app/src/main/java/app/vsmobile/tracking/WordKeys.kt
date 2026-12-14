package app.vsmobile.tracking

import app.vsmobile.lang.LanguageInfo
import app.vsmobile.lang.Lemmatizer
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.elisionRest
import app.vsmobile.lang.normalizeWord
import app.vsmobile.transcript.tokenize
import java.util.Locale

/** The one place that turns a text word into the lemma it is counted under; every writer and the colouring use it. */
class WordKeys(val language: LanguageInfo, private val lemmatizer: Lemmatizer?) {
    /** The lowercased lemma [word] is counted under; null when it is not a countable word. */
    suspend fun key(word: String): String? {
        var w = normalizeWord(word)
        elisionRest(w, language)?.let { w = normalizeWord(it) }
        if (w.isEmpty()) return null
        val key = (lemmatizer?.lemmas(w)?.firstOrNull() ?: w).lowercase(Locale.ROOT)
        return key.takeIf { k -> k.any { it.isLetter() } && k.none { it.isWhitespace() } }
    }

    /** Keys of every word in [text], repeats included. */
    suspend fun keys(text: String): List<String> =
        tokenize(text, TokenizerMode.SPACED).filter { it.isWord }.mapNotNull { key(it.text) }
}
