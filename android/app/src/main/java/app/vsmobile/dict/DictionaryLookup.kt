package app.vsmobile.dict

import app.vsmobile.lang.ConjugationRules
import app.vsmobile.lang.LanguageInfo
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.lang.Lemmatizer
import app.vsmobile.lang.capitalisedLemma
import app.vsmobile.lang.SeparableVerbs
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.elisionRest
import app.vsmobile.lang.lookupForms
import app.vsmobile.lang.normalizeWord
import app.vsmobile.lang.withoutClitics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

class DictionaryLookup(
    private val sources: suspend () -> Map<String, DictionarySource>,
    /** The user's conjugation rules for a language. */
    private val conjugations: suspend (lang: String) -> ConjugationRules? = { null },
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
        /** The lemma policy of each source (by name); the Sources tab's [policy] unless a source overrides it. */
        policyFor: (String) -> LemmaPolicy = { policy },
    ): List<LookupResult> = coroutineScope {
        val available = sources()
        val lang = LookupLang(language.code, translateTo)
        val lemmasOf: suspend (String) -> List<String> = { w -> lemmasOf(lemmatizer, w) }
        val normalized = normalizeWord(word)
        val useLemmas = useLemma && lemmatizer != null
        val rest = elisionRest(normalized, language)?.let(::normalizeWord)?.takeIf { it.isNotEmpty() }
        // "don't" has an entry, "John's" and "fazê-lo" have none: the word without its ending comes after the whole one.
        val bare = withoutClitics(normalized, language.code)
        val separable = SeparableVerbs.of(language.code)
        // A capitalised word that is a lemma itself ("Haus") goes before its verb-like forms ("hausen").
        val own = lemmatizer?.takeIf { useLemma }?.let { selfLemma(it, normalized) }
        // Forms depend on the policy, so they are built once per distinct policy, before the sources run concurrently.
        val formsByPolicy = HashMap<LemmaPolicy, List<String>>()
        val separableByPolicy = HashMap<LemmaPolicy, List<String>>()
        for (p in names.map(policyFor).distinct()) {
            // An elided token ("l'homme") is rarely an entry itself: its remainder goes first, the whole token stays as fallback.
            formsByPolicy[p] = when {
                normalized.isEmpty() -> emptyList()
                // The tap already found the word; its other spelling (买卖, 買賣) is only there for a dictionary that lacks this one.
                language.tokenizer != TokenizerMode.SPACED && !useLemma -> (listOf(normalized) + lemmasOf(normalized)).distinct()
                else -> (listOfNotNull(own) + rest?.let { formTerms(it, p, useLemmas, lemmasOf) }.orEmpty() +
                    formTerms(normalized, p, useLemmas, lemmasOf) + bare?.let { formTerms(it, p, useLemmas, lemmasOf) }.orEmpty()).distinct()
            }
            separableByPolicy[p] =
                if (normalized.isEmpty() || !useLemma || p == LemmaPolicy.ORIGINAL_ONLY || separable == null) emptyList()
                else separable.candidates(normalized, sentenceTokens, lemmasOf)
        }
        val results = names.map { name ->
            val p = policyFor(name)
            async {
                val source = available[name] ?: return@async LookupResult.NotInstalled(name)
                val forms = formsByPolicy.getValue(p)
                lookupFirst(source, if (source.usesSeparableCandidates) (listOfNotNull(own) + separableByPolicy.getValue(p) + forms).distinct() else forms, lang)
            }
        }.awaitAll()
        // Last resort: no imported dictionary knows the word. The rules' guesses are tried in them, where a guess counts only
        // as a headword; the other policies asked for one certain form. Wiktionary doesn't count: it lists inflected forms too.
        val known = results.indices.any { results[it] is LookupResult.Found && available[names[it]]?.isLocal == true }
        val guesses = if (known || !useLemma || normalized.isEmpty()) emptyList() else conjugations(language.code)?.candidates(normalized).orEmpty()
        if (guesses.isEmpty()) return@coroutineScope results
        names.mapIndexed { i, name ->
            val source = available[name]
            val guessing = policyFor(name) == LemmaPolicy.LEMMA_FIRST || policyFor(name) == LemmaPolicy.ORIGINAL_FIRST
            async { if (source?.isLocal == true && guessing && results[i] is LookupResult.NotFound) lookupFirst(source, guesses, lang) else results[i] }
        }.awaitAll()
    }

    private suspend fun selfLemma(lemmatizer: Lemmatizer, w: String): String? = try {
        lemmatizer.capitalisedLemma(w)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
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
