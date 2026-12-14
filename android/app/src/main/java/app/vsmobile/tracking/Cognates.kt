package app.vsmobile.tracking

import app.vsmobile.lang.Lemmatizer
import java.io.InputStream

/**
 * Words that have a cognate in a language the user knows, from CogNet (assets/cognates-<lang>.bin, built by
 * tools/BuildCognates.java in the lemma-table format: form TAB code|code). Only some languages have a table.
 */
class Cognates(private val openAsset: (String) -> InputStream) {
    private val tables = HashMap<String, Lemmatizer>()

    @Synchronized
    private fun table(lang: String): Lemmatizer? {
        if (lang !in LANGUAGES) return null
        return tables.getOrPut(lang) { Lemmatizer { openAsset("cognates-$lang.bin") } }
    }

    /** True when [key] (a lowercased lemma of [lang]) has a cognate in one of [knownLangs]; false for a language without a table. */
    suspend fun isCognate(lang: String, key: String, knownLangs: List<String>): Boolean {
        val codes = table(lang)?.lemmas(key) ?: return false
        return codes.any { it in knownLangs }
    }

    companion object {
        val LANGUAGES = setOf("de", "fr", "es", "it", "ru")
    }
}
