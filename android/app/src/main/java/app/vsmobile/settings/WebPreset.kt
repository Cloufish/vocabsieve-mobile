package app.vsmobile.settings

import app.vsmobile.lang.LanguageInfo

/** Web-lookup URL patterns; `@@@@` stands for the word. */
enum class WebPreset(val label: String) {
    ENGLISH_WIKTIONARY("English Wiktionary"),
    NATIVE_WIKTIONARY("Wiktionary in the language itself"),
    GOOGLE("Google"),
    GOOGLE_IMAGES("Google Images"),
    CUSTOM("Custom");

    /** The pattern for [lang]; null for [CUSTOM]. */
    fun pattern(lang: LanguageInfo): String? = when (this) {
        ENGLISH_WIKTIONARY -> "https://en.wiktionary.org/wiki/@@@@#${lang.englishName}"
        NATIVE_WIKTIONARY -> "https://${lang.code}.wiktionary.org/wiki/@@@@"
        GOOGLE -> "https://www.google.com/search?q=@@@@"
        GOOGLE_IMAGES -> "https://www.google.com/search?tbm=isch&q=@@@@"
        CUSTOM -> null
    }
}

/** The preset whose pattern for [lang] equals [pattern]; [WebPreset.CUSTOM] when none does. */
fun presetOf(pattern: String, lang: LanguageInfo): WebPreset =
    WebPreset.entries.firstOrNull { it.pattern(lang) == pattern } ?: WebPreset.CUSTOM
