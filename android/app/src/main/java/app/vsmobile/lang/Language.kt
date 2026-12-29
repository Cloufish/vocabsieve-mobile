package app.vsmobile.lang

import java.util.Locale

/** How a text's words are told apart: by spaces; not at all (Chinese, Japanese); or only their syllables are (Vietnamese). */
enum class TokenizerMode { SPACED, CJK, SYLLABLES }

sealed class LemmaSource {
    /**
     * A gz lemma table shipped in the APK assets. [ranked]: made by tools/BuildWords.java, where a form that is a word of
     * its own is among its lemmas and the likeliest lemma comes first.
     */
    data class Bundled(val asset: String, val ranked: Boolean = false) : LemmaSource()
    object None : LemmaSource()
}

data class LanguageInfo(
    val code: String,
    val englishName: String,
    val tokenizer: TokenizerMode,
    val lemmaSource: LemmaSource,
    /** Clitic prefixes before an apostrophe (fr "l'", it "dell'"); the part after is looked up on its own. */
    val elisionPrefixes: Set<String> = emptySet(),
) {
    val hasSeparableVerbs: Boolean get() = SeparableVerbs.of(code) != null
}

fun languageInfo(code: String): LanguageInfo {
    val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
    return when (code) {
        "de", "fr", "es", "it", "ru" -> LanguageInfo(code, name, TokenizerMode.SPACED, LemmaSource.Bundled("lemmas-$code.bin"), ELISIONS[code].orEmpty())
        "en", "pt", "el", "nl", "pl", "ko", "ar" -> LanguageInfo(code, name, TokenizerMode.SPACED, ranked(code), ELISIONS[code].orEmpty())
        "ja", "zh" -> LanguageInfo(code, name, TokenizerMode.CJK, ranked(code))
        "vi" -> LanguageInfo(code, name, TokenizerMode.SYLLABLES, ranked(code))
        else -> LanguageInfo(code, name, TokenizerMode.SPACED, LemmaSource.None)
    }
}

private fun ranked(code: String) = LemmaSource.Bundled("lemmas-$code.bin", ranked = true)

/** Languages written from right to left. */
private val RIGHT_TO_LEFT = setOf("ar", "fa", "he", "ur", "ps", "sd", "ug", "yi")

fun isRightToLeft(lang: String): Boolean = lang in RIGHT_TO_LEFT

/**
 * Whether a line of [text] is laid out from right to left: over a third of its letters are written that way. An Arabic
 * sentence with a long English name in it is still Arabic, and a German one that quotes an Arabic word still German.
 */
fun runsRightToLeft(text: String): Boolean {
    var right = 0
    var left = 0
    for (c in text) when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> right++
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> left++
        else -> {}
    }
    return 2 * right > left
}

/** The direction [word] is written in, by its first letter; null for a number, which takes the direction of what is before it. */
fun writtenLeftToRight(word: String): Boolean? {
    for (c in word) when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return false
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return true
        else -> {}
    }
    return null
}

/**
 * The language tag for showing text of [lang]. Chinese, Japanese and Korean share characters that each draws its own way, and
 * the tag is what picks the shapes; plain "zh" doesn't say which of the two Chinese ways.
 */
fun textLocale(lang: String): String = if (lang == "zh") "zh-Hans" else lang

private val ELISIONS = mapOf(
    "fr" to setOf("l", "d", "j", "qu", "n", "s", "c", "m", "t", "jusqu", "lorsqu", "puisqu"),
    "it" to setOf(
        "l", "d", "dell", "all", "dall", "nell", "sull", "un", "c", "s", "m", "t", "v", "n", "com", "dov", "cos", "quell", "quest",
        "bell", "sant", "senz", "mezz", "tutt", "nient", "anch", "nessun", "ciascun",
    ),
    "pt" to setOf("d"),
    "el" to setOf("σ", "τ", "μ", "θ", "κ", "κι", "γι", "ν", "απ", "αφ", "παρ", "κατ", "μετ", "μεθ"),
)

/** ISO 639-1 codes for the language picker: the ones with a word table first, then the rest Lingva (Google Translate) offers. */
val SUPPORTED_LANGUAGES: List<String> = listOf(
    "de", "fr", "en", "es", "it", "pt", "nl", "pl", "el", "ru", "zh", "ja", "ko", "vi", "ar",
    "af", "sq", "am", "hy", "az", "eu", "be", "bn", "bs", "bg", "ca", "ny", "co", "hr", "cs", "da",
    "eo", "et", "tl", "fi", "fy", "gl", "ka", "gu", "ht", "ha", "he", "hi", "hu", "is", "ig", "id",
    "ga", "jv", "kn", "kk", "km", "rw", "ku", "ky", "lo", "la", "lv", "lt", "lb", "mk", "mg", "ms", "ml",
    "mt", "mi", "mr", "mn", "my", "ne", "no", "or", "ps", "fa", "pa", "ro", "sm", "gd", "sr", "st",
    "sn", "sd", "si", "sk", "sl", "so", "su", "sw", "sv", "tg", "ta", "tt", "te", "th", "tr", "tk", "uk", "ur",
    "ug", "uz", "cy", "xh", "yi", "yo", "zu",
)

/** Lemmatizers per language code, read from the gz tables in the APK assets. */
class LemmatizerRegistry(private val openAsset: (name: String) -> java.io.InputStream) {
    private val cache = HashMap<String, Lemmatizer>()

    /** Null when the language has no lemma source. */
    @Synchronized
    fun forLanguage(code: String): Lemmatizer? {
        cache[code]?.let { return it }
        val made = when (val src = languageInfo(code).lemmaSource) {
            is LemmaSource.Bundled ->
                if (code == "de") Lemmatizer(::germanLemmaOrder) { openAsset(src.asset) }
                else Lemmatizer(ranked = src.ranked, guesses = guessesFor(code)) { openAsset(src.asset) }
            LemmaSource.None -> null
        } ?: return null
        cache[code] = made
        return made
    }
}
