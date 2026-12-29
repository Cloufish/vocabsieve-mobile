package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.pron.PRON_SOURCE_NAMES
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map

data class MiningPrefs(
    val group1: List<String> = listOf("duden", "Vicon_Ger_to_Eng_Dictionary", "Duden German Dictionary", "German - English"),
    /** Empty until the user adds a source, so nothing is sent to Google Translate unasked. */
    val group2: List<String> = emptyList(),
    val group2Enabled: Boolean = false,
    val lemmaPolicy: LemmaPolicy = LemmaPolicy.LEMMA_FIRST,
    /** A Lingva server for Google Translate lookups; "" asks Google directly, where the build can (see [app.vsmobile.dict.LingvaSource]). */
    val lingvaUrl: String = "",
    val boldWord: Boolean = true,
    val capitalizeFirst: Boolean = false,
    val clipPaddingMs: Int = 100,
    val lastNSeconds: Int = 10,
    val headsetNextMines: Boolean = false,
    val webLookupPattern: String = "https://en.wiktionary.org/wiki/@@@@#German",
    val allowEditDefinitions: Boolean = true,
    /** Name of the chosen frequency list (see [app.vsmobile.freq.FrequencyLists]); null for none. */
    val freqList: String? = null,
    val lemmatizeFreq: Boolean = true,
    /** Enabled pronunciation sources ([app.vsmobile.pron.PRON_SOURCE_NAMES]), in that order. */
    val pronSources: List<String> = emptyList(),
    val pronPolicy: LemmaPolicy = LemmaPolicy.LEMMA_FIRST,
    /** `ogg` or `mp3`. */
    val forvoFormat: String = "ogg",
    /** The user's Forvo API key; shared by all profiles. */
    val forvoKey: String = "",
)

val FORVO_FORMATS = listOf("ogg", "mp3")

class MiningSettings(private val dataStore: DataStore<Preferences>) {
    private val cachedLingva = MutableStateFlow(MiningPrefs().lingvaUrl)
    private val cachedForvo = MutableStateFlow(MiningPrefs().let { it.forvoKey to it.forvoFormat })

    // Every mining setting but the player-screen ones (last-N seconds, headset) is per profile: [id] is the active profile of the snapshot (null in legacy mode).
    private fun group1Key(id: String?) = stringPreferencesKey(profileKey(id, "mining_group1"))
    private fun group2Key(id: String?) = stringPreferencesKey(profileKey(id, "mining_group2"))
    private fun group2EnabledKey(id: String?) = booleanPreferencesKey(profileKey(id, "mining_group2_enabled"))
    private fun lemmaPolicyKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_lemma_policy"))
    private fun lingvaUrlKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_lingva_url"))
    private fun boldWordKey(id: String?) = booleanPreferencesKey(profileKey(id, "mining_bold_word"))
    private fun capitalizeFirstKey(id: String?) = booleanPreferencesKey(profileKey(id, "mining_capitalize_first"))
    private fun clipPaddingKey(id: String?) = intPreferencesKey(profileKey(id, "mining_clip_padding_ms"))
    private fun lastNKey(@Suppress("UNUSED_PARAMETER") id: String?) = intPreferencesKey("mining_last_n_seconds")
    private fun headsetKey(@Suppress("UNUSED_PARAMETER") id: String?) = booleanPreferencesKey("mining_headset_next_mines")
    private fun webPatternKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_web_lookup_pattern"))
    private fun allowEditKey(id: String?) = booleanPreferencesKey(profileKey(id, "mining_allow_edit_definitions"))
    private fun freqListKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_freq_list"))
    private fun lemmatizeFreqKey(id: String?) = booleanPreferencesKey(profileKey(id, "mining_lemmatize_freq"))
    private fun pronSourcesKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_pron_sources"))
    private fun pronPolicyKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_pron_policy"))
    private fun forvoFormatKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_forvo_format"))
    private val forvoKeyKey = stringPreferencesKey("pron_forvo_key")

    val prefs: Flow<MiningPrefs> = dataStore.data.map { p ->
        val d = MiningPrefs()
        val id = activeId(p)
        MiningPrefs(
            group1 = p[group1Key(id)]?.let(::splitList) ?: d.group1,
            group2 = p[group2Key(id)]?.let(::splitList) ?: d.group2,
            group2Enabled = p[group2EnabledKey(id)] ?: d.group2Enabled,
            lemmaPolicy = p[lemmaPolicyKey(id)]?.let { n -> LemmaPolicy.entries.firstOrNull { it.name == n } } ?: d.lemmaPolicy,
            // The old default server is gone: an install that still has it stored asks Google directly.
            lingvaUrl = p[lingvaUrlKey(id)]?.takeUnless { it == DEAD_LINGVA_URL } ?: d.lingvaUrl,
            boldWord = p[boldWordKey(id)] ?: d.boldWord,
            capitalizeFirst = p[capitalizeFirstKey(id)] ?: d.capitalizeFirst,
            clipPaddingMs = p[clipPaddingKey(id)] ?: d.clipPaddingMs,
            lastNSeconds = p[lastNKey(id)] ?: d.lastNSeconds,
            headsetNextMines = p[headsetKey(id)] ?: d.headsetNextMines,
            webLookupPattern = p[webPatternKey(id)] ?: d.webLookupPattern,
            allowEditDefinitions = p[allowEditKey(id)] ?: d.allowEditDefinitions,
            freqList = p[freqListKey(id)]?.takeIf { it.isNotEmpty() } ?: d.freqList,
            lemmatizeFreq = p[lemmatizeFreqKey(id)] ?: d.lemmatizeFreq,
            pronSources = p[pronSourcesKey(id)]?.let(::splitList)?.filter { it in PRON_SOURCE_NAMES } ?: d.pronSources,
            pronPolicy = p[pronPolicyKey(id)]?.let { n -> LemmaPolicy.entries.firstOrNull { it.name == n } } ?: d.pronPolicy,
            forvoFormat = p[forvoFormatKey(id)]?.takeIf { it in FORVO_FORMATS } ?: d.forvoFormat,
            forvoKey = p[forvoKeyKey] ?: d.forvoKey,
        )
    }

    /** Latest Lingva URL (of the active profile) seen by [track]; the default until the first emission. */
    fun lingvaUrlNow(): String = cachedLingva.value

    /** The Forvo key and audio format (of the active profile) last seen by [track]. */
    fun forvoKeyNow(): String = cachedForvo.value.first
    fun forvoFormatNow(): String = cachedForvo.value.second

    fun track(scope: CoroutineScope) {
        scope.launch {
            try {
                prefs.collect {
                    cachedLingva.value = it.lingvaUrl
                    cachedForvo.value = it.forvoKey to it.forvoFormat
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the last value.
            }
        }
    }

    /** Writes [value] under the active profile's [key], resolving the profile inside the same edit. */
    private suspend fun <T> set(key: (String?) -> Preferences.Key<T>, value: T) {
        dataStore.edit { it[key(activeId(it))] = value }
    }

    suspend fun setGroup1(l: List<String>) = set(::group1Key, l.joinToString("\n"))
    suspend fun setGroup2(l: List<String>) = set(::group2Key, l.joinToString("\n"))
    /**
     * Reads both groups and writes the result inside one edit, so concurrent changes cannot interleave. The first source
     * put in an empty group 2 switches the group on.
     */
    suspend fun updateGroups(f: (List<String>, List<String>) -> Pair<List<String>, List<String>>) {
        dataStore.edit { p ->
            val d = MiningPrefs()
            val id = activeId(p)
            val g1 = p[group1Key(id)]?.let(::splitList) ?: d.group1
            val g2 = p[group2Key(id)]?.let(::splitList) ?: d.group2
            val (n1, n2) = f(g1, g2)
            if (n1 != g1) p[group1Key(id)] = n1.joinToString("\n")
            if (n2 != g2) p[group2Key(id)] = n2.joinToString("\n")
            if (g2.isEmpty() && n2.isNotEmpty()) p[group2EnabledKey(id)] = true
        }
    }
    suspend fun setGroup2Enabled(b: Boolean) = set(::group2EnabledKey, b)
    suspend fun setLemmaPolicy(p: LemmaPolicy) = set(::lemmaPolicyKey, p.name)
    suspend fun setLingvaUrl(s: String) = set(::lingvaUrlKey, s.trim().trimEnd('/'))
    suspend fun setBoldWord(b: Boolean) = set(::boldWordKey, b)
    suspend fun setCapitalizeFirst(b: Boolean) = set(::capitalizeFirstKey, b)
    suspend fun setClipPaddingMs(n: Int) = set(::clipPaddingKey, n)
    suspend fun setLastNSeconds(n: Int) = set(::lastNKey, n)
    suspend fun setHeadsetNextMines(b: Boolean) = set(::headsetKey, b)
    suspend fun setWebLookupPattern(s: String) = set(::webPatternKey, s)
    suspend fun setAllowEditDefinitions(b: Boolean) = set(::allowEditKey, b)
    suspend fun setFreqList(name: String?) = set(::freqListKey, name.orEmpty())
    suspend fun setLemmatizeFreq(b: Boolean) = set(::lemmatizeFreqKey, b)
    suspend fun setPronSources(names: List<String>) = set(::pronSourcesKey, PRON_SOURCE_NAMES.filter { it in names }.joinToString("\n"))
    suspend fun setPronPolicy(p: LemmaPolicy) = set(::pronPolicyKey, p.name)
    suspend fun setForvoFormat(f: String) = set(::forvoFormatKey, f.takeIf { it in FORVO_FORMATS } ?: MiningPrefs().forvoFormat)
    suspend fun setForvoKey(key: String) { dataStore.edit { it[forvoKeyKey] = key.trim() } }

    private fun splitList(s: String): List<String> = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}

/** The default Lingva server until 0.9.9; it no longer answers. */
internal const val DEAD_LINGVA_URL = "https://lingva.lunar.icu"
