package app.vsmobile.lang

import java.util.Locale

enum class TokenizerMode { SPACED, CJK }

sealed class LemmaSource {
    /** A gz lemma table shipped in the APK assets. */
    data class Bundled(val asset: String) : LemmaSource()
    object None : LemmaSource()
}

data class LanguageInfo(
    val code: String,
    val englishName: String,
    val hasSeparableVerbs: Boolean,
    val tokenizer: TokenizerMode,
    val lemmaSource: LemmaSource,
    /** Clitic prefixes before an apostrophe (fr "l'", it "dell'"); the part after is looked up on its own. */
    val elisionPrefixes: Set<String> = emptySet(),
)

fun languageInfo(code: String): LanguageInfo {
    val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
    return when (code) {
        "de" -> LanguageInfo(code, name, true, TokenizerMode.SPACED, LemmaSource.Bundled("lemmas-de.bin"))
        "fr", "es", "it", "ru" -> LanguageInfo(code, name, false, TokenizerMode.SPACED, LemmaSource.Bundled("lemmas-$code.bin"), ELISIONS[code].orEmpty())
        "ja", "zh" -> LanguageInfo(code, name, false, TokenizerMode.CJK, LemmaSource.None)
        else -> LanguageInfo(code, name, false, TokenizerMode.SPACED, LemmaSource.None)
    }
}

private val ELISIONS = mapOf(
    "fr" to setOf("l", "d", "j", "qu", "n", "s", "c", "m", "t", "jusqu", "lorsqu", "puisqu"),
    "it" to setOf("l", "d", "dell", "all", "dall", "nell", "sull", "un"),
)

/** ISO 639-1 codes for the language picker: the main learning languages first, then the rest Lingva (Google Translate) offers. */
val SUPPORTED_LANGUAGES: List<String> = listOf(
    "de", "fr", "es", "it", "ru", "ja", "zh",
    "af", "sq", "am", "ar", "hy", "az", "eu", "be", "bn", "bs", "bg", "ca", "ny", "co", "hr", "cs", "da", "nl",
    "en", "eo", "et", "tl", "fi", "fy", "gl", "ka", "el", "gu", "ht", "ha", "he", "hi", "hu", "is", "ig", "id",
    "ga", "jv", "kn", "kk", "km", "rw", "ko", "ku", "ky", "lo", "la", "lv", "lt", "lb", "mk", "mg", "ms", "ml",
    "mt", "mi", "mr", "mn", "my", "ne", "no", "or", "ps", "fa", "pl", "pt", "pa", "ro", "sm", "gd", "sr", "st",
    "sn", "sd", "si", "sk", "sl", "so", "su", "sw", "sv", "tg", "ta", "tt", "te", "th", "tr", "tk", "uk", "ur",
    "ug", "uz", "vi", "cy", "xh", "yi", "yo", "zu",
)

/** Lemmatizers per language code, read from the gz tables in the APK assets. */
class LemmatizerRegistry(private val openAsset: (name: String) -> java.io.InputStream) {
    private val cache = HashMap<String, Lemmatizer>()

    /** Null when the language has no lemma source. */
    @Synchronized
    fun forLanguage(code: String): Lemmatizer? {
        cache[code]?.let { return it }
        val made = when (val src = languageInfo(code).lemmaSource) {
            is LemmaSource.Bundled -> if (code == "de") Lemmatizer(::germanLemmaOrder) { openAsset(src.asset) } else Lemmatizer { openAsset(src.asset) }
            LemmaSource.None -> null
        } ?: return null
        cache[code] = made
        return made
    }
}
