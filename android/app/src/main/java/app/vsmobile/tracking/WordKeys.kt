package app.vsmobile.tracking

import app.vsmobile.lang.LanguageInfo
import app.vsmobile.lang.Lemmatizer
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.WordFinder
import app.vsmobile.lang.elisionRest
import app.vsmobile.lang.normalizeWord
import app.vsmobile.lang.withoutClitics
import app.vsmobile.transcript.tokenize
import java.util.Locale

/** The one place that turns a text word into the lemma it is counted under; every writer and the colouring use it. */
open class WordKeys(
    val language: LanguageInfo,
    private val lemmatizer: Lemmatizer?,
    /** Finds the words of a language that doesn't put spaces between them all. */
    private val finder: WordFinder? =
        lemmatizer?.takeIf { language.tokenizer != TokenizerMode.SPACED }?.let { WordFinder(language, it) },
) {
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
        withoutClitics(w, language.code)?.let { w = it }
        if (w.isEmpty()) return null
        if (lemmatizer?.ranked == true) {
            // Its table names a word's own lemma first, whatever the word's case.
            val lemma = (lemmatizer.lemmas(w).firstOrNull() ?: w).lowercase(Locale.ROOT)
            return lemma.takeIf { k -> k.any { it.isLetter() } && (language.tokenizer == TokenizerMode.SYLLABLES || k.none { it.isWhitespace() }) }
        }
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
        found(text)?.mapNotNull { key(it.word) }
            ?: tokenize(text, TokenizerMode.SPACED).filter { it.isWord }.mapNotNull { key(it.text) }

    /** The words of [text] where spaces don't show them; null for a language whose words are the text's tokens. */
    suspend fun found(text: String): List<app.vsmobile.lang.FoundWord>? = finder?.find(text)
}
