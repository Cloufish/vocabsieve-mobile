package app.vsmobile.tracking

import app.vsmobile.lang.LanguageInfo
import app.vsmobile.lang.Lemmatizer
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.elisionRest
import app.vsmobile.lang.normalizeWord
import app.vsmobile.transcript.tokenize
import java.util.Locale

/** The one place that turns a text word into the lemma it is counted under; every writer and the colouring use it. */
open class WordKeys(val language: LanguageInfo, private val lemmatizer: Lemmatizer?) {
    /**
     * The lowercased lemma [word] is counted under; null when it is not a countable word. The lemma is, in order:
     * the word itself when the table lists it as a lemma ("Haus"); its lowercase form when the word is capitalised and
     * that is a lemma; else the first lemma of the word's forms; else the word. In German a past participle that the
     * table lists as a lemma ("gemacht") is counted under its verb ("machen"), see [germanParticipleKey];
     * so are its other forms ("verbrachte"). So is a French one ("écrit" under "écrire", see [frenchParticipleKey]).
     */
    open suspend fun key(word: String): String? {
        var w = normalizeWord(word)
        elisionRest(w, language)?.let { w = normalizeWord(it) }
        if (w.isEmpty()) return null
        val lower = w.lowercase(Locale.ROOT)
        val lemma = when {
            lemmatizer == null -> w
            lemmatizer.isLemma(w) -> if (lower == w) participle(w, lemmatizer) else w
            lower != w && lemmatizer.isLemma(lower) -> participle(lower, lemmatizer)
            else -> {
                val all = lemmatizer.lemmas(w)
                val first = all.firstOrNull() ?: w
                // "Abgeordneten" is the noun "Abgeordnete", not a form of "abordnen".
                val noun = lower != w && all.any { it.first().isUpperCase() }
                if (noun) first else participle(first, lemmatizer)
            }
        }
        val key = lemma.lowercase(Locale.ROOT)
        return key.takeIf { k -> k.any { it.isLetter() } && k.none { it.isWhitespace() } }
    }

    private suspend fun participle(c: String, l: Lemmatizer): String = when (language.code) {
        "de" -> germanParticipleKey(c, l::lemmas)
        "fr" -> frenchParticipleKey(c, l::lemmas)
        else -> c
    }

    /** Keys of every word in [text], repeats included. */
    suspend fun keys(text: String): List<String> =
        tokenize(text, TokenizerMode.SPACED).filter { it.isWord }.mapNotNull { key(it.text) }
}
