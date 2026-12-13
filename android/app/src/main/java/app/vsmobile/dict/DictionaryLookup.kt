package app.vsmobile.dict

import app.vsmobile.lang.LanguageInfo
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.lang.Lemmatizer
import app.vsmobile.lang.SeparableVerbs
import app.vsmobile.lang.elisionRest
import app.vsmobile.lang.lookupForms
import app.vsmobile.lang.normalizeWord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

class DictionaryLookup(
    private val sources: suspend () -> Map<String, DictionarySource>,
) {
    /**
     * One result per name, in group order; the sources run concurrently. [language] and [translateTo] are the active
     * profile's; [lemmatizer] is null when the language has none (or its pack is not installed), so the only form is
     * the word. Separable-verb candidates are only built when the language has them.
     */
    suspend fun lookupGroup(
        names: List<String>,
        word: String,
        sentenceTokens: List<String>,
        policy: LemmaPolicy,
        language: LanguageInfo,
        translateTo: String,
        lemmatizer: Lemmatizer?,
        useLemma: Boolean = true,
    ): List<LookupResult> = coroutineScope {
        val available = sources()
        val lang = LookupLang(language.code, translateTo)
        val lemmasOf: suspend (String) -> List<String> = { w -> lemmasOf(lemmatizer, w) }
        val normalized = normalizeWord(word)
        val useLemmas = useLemma && lemmatizer != null
        val rest = elisionRest(normalized, language)?.let(::normalizeWord)?.takeIf { it.isNotEmpty() }
        // An elided token ("l'homme") is rarely an entry itself: its remainder goes first, the whole token stays as fallback.
        val forms = if (normalized.isEmpty()) emptyList()
        else (rest?.let { formTerms(it, policy, useLemmas, lemmasOf) }.orEmpty() + formTerms(normalized, policy, useLemmas, lemmasOf)).distinct()
        val separable =
            if (normalized.isEmpty() || !useLemma || policy == LemmaPolicy.ORIGINAL_ONLY || !language.hasSeparableVerbs) emptyList()
            else SeparableVerbs.candidates(normalized, sentenceTokens, lemmasOf)
        val allTerms = (separable + forms).distinct()
        names.map { name ->
            async {
                val source = available[name] ?: return@async LookupResult.NotInstalled(name)
                lookupFirst(source, if (source.usesSeparableCandidates) allTerms else forms, lang)
            }
        }.awaitAll()
    }

    private suspend fun lemmasOf(lemmatizer: Lemmatizer?, w: String): List<String> =
        if (lemmatizer == null) emptyList() else try {
            lemmatizer.lemmas(w)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }

    /** Without lemmas ([useLemma] false, or no lemmatizer) the word itself is the only form, whatever the policy. */
    private suspend fun formTerms(
        word: String,
        policy: LemmaPolicy,
        useLemma: Boolean,
        lemmasOf: suspend (String) -> List<String>,
    ): List<String> = if (!useLemma) listOf(word) else lookupForms(word, lemmasOf(word), policy)

    private suspend fun lookupFirst(source: DictionarySource, terms: List<String>, lang: LookupLang): LookupResult {
        var unavailable: LookupResult.Unavailable? = null
        for (t in terms) {
            when (val r = source.lookup(t, lang)) {
                is LookupResult.Found -> return r
                is LookupResult.Unavailable -> {
                    unavailable = r
                    if (r.network) return r
                }
                else -> {}
            }
        }
        return unavailable ?: LookupResult.NotFound(source.name)
    }
}

/** Index the sheet's paging starts from: the first Found result, else 0. */
fun firstFoundIndex(results: List<LookupResult>): Int =
    results.indexOfFirst { it is LookupResult.Found }.coerceAtLeast(0)
