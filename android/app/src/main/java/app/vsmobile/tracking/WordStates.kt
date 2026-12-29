package app.vsmobile.tracking

import android.util.Log
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.ColourBy
import app.vsmobile.settings.Profile
import app.vsmobile.settings.ProfileStore
import app.vsmobile.settings.TrackingPrefs
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.tokenize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

/** The state of a word in Anki cards mode: a mature note is known, a young or new one is learning; own notes before context. Unknown: not in Anki. */
fun ankiState(r: WordRecord?): WordState = when {
    r == null -> WordState.UNKNOWN
    r.matureTgt > 0 -> WordState.KNOWN
    r.youngTgt > 0 || r.newTgt > 0 -> WordState.LEARNING
    r.matureCtx > 0 -> WordState.KNOWN
    r.youngCtx > 0 || r.newCtx > 0 -> WordState.LEARNING
    else -> WordState.UNKNOWN
}

/** Word → state, with the mode the states were made in ([anki]: by Anki cards, else by score), so labels can't disagree. */
data class WordColours(val states: Map<String, WordState>, val anki: Boolean)

/** Everything one colouring needs, read from one moment of the settings: the profile, its language and its prefs belong together. */
private data class Inputs(val profile: Profile, val prefs: TrackingPrefs, val ankiEnabled: Boolean)

/** Colours for a transcript's words, from the stored word data and the Tracking settings. */
class WordStates(
    private val store: TrackingStore,
    private val settings: TrackingSettings,
    private val ankiSettings: AnkiSettings,
    private val profiles: ProfileStore,
    private val keysFor: suspend (lang: String) -> WordKeys,
    private val cognates: Cognates,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val log: (String, Throwable) -> Unit = { m, e -> Log.e("WordStates", m, e) },
    private val retryAfterMs: Long = 60_000,
) {
    /** Profile, language and prefs of one moment; a pair that disagrees (a profile switch half done) is skipped. */
    private fun inputs(): Flow<Inputs> = combine(
        profiles.active.distinctUntilChanged(),
        settings.active.distinctUntilChanged(),
        ankiSettings.prefs.map { it.enabled }.distinctUntilChanged(),
    ) { p, t, e -> if (t.profileId == null || t.profileId == p.id) Inputs(p, t.prefs, e) else null }
        .filterNotNull()

    /** The words' lemmas for one language; filled as the words are asked, once per transcript. */
    private class KeyCache(val lang: String, val keys: WordKeys) {
        val byWord = HashMap<String, String?>()
    }

    /**
     * Word as it appears in the transcript (the token text) → state; words that have no key are absent. Null means
     * don't colour: colours are off, the language is Japanese or Chinese, there is no Anki data for the profile's
     * language yet, or computing failed. Emits again when the word data, the Tracking settings or the profile
     * change, never because a sentence was heard. A failure while computing (a database read, say) emits null and is not
     * retried: the next change of the word data or settings computes again. A failing settings or profile flow emits null and
     * is collected again after a delay.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun forCues(cues: List<Cue>): Flow<WordColours?> = flow {
        val words = withContext(dispatcher) {
            cues.flatMapTo(LinkedHashSet()) { c -> tokenize(c.text, TokenizerMode.SPACED).filter { it.isWord }.map { it.text } }
        }
        var cache: KeyCache? = null
        emitAll(
            combine(inputs(), store.version, cognates.version) { i, _, _ -> i }.transformLatest { i ->
                val result = try {
                    withContext(dispatcher) {
                        val c = cache?.takeIf { it.lang == i.profile.lang } ?: KeyCache(i.profile.lang, keysFor(i.profile.lang)).also { cache = it }
                        compute(i, words, c)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Computing word colours failed", e)
                    null
                }
                emit(result)
            },
        )
    }.retryWhen { e, _ ->
        if (e is CancellationException) {
            false
        } else {
            log("Word colours failed", e)
            emit(null)
            delay(retryAfterMs)
            true
        }
    }

    private suspend fun compute(i: Inputs, words: Set<String>, cache: KeyCache): WordColours? {
        val lang = i.profile.lang
        if (!i.prefs.colours || lang == "ja" || lang == "zh") return null
        val anki = i.prefs.colourBy == ColourBy.ANKI
        // Anki rows belong to a profile, and a profile's language can be edited: counts made for another language don't count.
        val refresh = store.refresh(i.profile.id)
        val ankiFresh = refresh != null && sourceLanguage(refresh.source) == lang
        // Before the first refresh every word would look unknown; with Anki off the score has local evidence only.
        if ((anki || i.ankiEnabled) && !ankiFresh) return null
        val records = store.records(lang, i.profile.id.takeIf { ankiFresh })
        val weights = i.prefs.weights
        val out = HashMap<String, WordState>(words.size * 2)
        for (word in words) {
            val key = if (cache.byWord.containsKey(word)) cache.byWord[word] else cache.keys.key(word).also { cache.byWord[word] = it }
            if (key == null) continue
            val r = records[key]
            out[word] = if (anki) ankiState(r) else {
                var s = wordState(r, weights, i.prefs.threshold)
                // A cognate of a known language needs less to count as known.
                if (s != WordState.KNOWN && r != null && wordScore(r, weights) >= i.prefs.cognateThreshold &&
                    cognates.isCognate(lang, key, i.prefs.knownLangs)
                ) s = WordState.KNOWN
                s
            }
        }
        return WordColours(out, anki)
    }
}
