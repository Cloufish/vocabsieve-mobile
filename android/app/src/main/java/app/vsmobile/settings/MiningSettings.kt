package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vsmobile.lang.LemmaPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map

data class MiningPrefs(
    val group1: List<String> = listOf("duden", "Vicon_Ger_to_Eng_Dictionary", "Duden German Dictionary", "German - English"),
    val group2: List<String> = listOf("Google Translate"),
    val group2Enabled: Boolean = true,
    val lemmaPolicy: LemmaPolicy = LemmaPolicy.LEMMA_FIRST,
    val lingvaUrl: String = "https://lingva.lunar.icu",
    val boldWord: Boolean = true,
    val capitalizeFirst: Boolean = false,
    val clipPaddingMs: Int = 250,
    val lastNSeconds: Int = 10,
    val headsetNextMines: Boolean = false,
    val webLookupPattern: String = "https://en.wiktionary.org/wiki/@@@@#German",
    val allowEditDefinitions: Boolean = true,
    val imageQuality: Int = -1,
)

class MiningSettings(private val dataStore: DataStore<Preferences>) {
    private val cachedLingva = MutableStateFlow(MiningPrefs().lingvaUrl)
    private val group1Key = stringPreferencesKey("mining_group1")
    private val group2Key = stringPreferencesKey("mining_group2")
    private val group2EnabledKey = booleanPreferencesKey("mining_group2_enabled")
    private val lemmaPolicyKey = stringPreferencesKey("mining_lemma_policy")
    private val lingvaUrlKey = stringPreferencesKey("mining_lingva_url")
    private val boldWordKey = booleanPreferencesKey("mining_bold_word")
    private val capitalizeFirstKey = booleanPreferencesKey("mining_capitalize_first")
    private val clipPaddingKey = intPreferencesKey("mining_clip_padding_ms")
    private val lastNKey = intPreferencesKey("mining_last_n_seconds")
    private val headsetKey = booleanPreferencesKey("mining_headset_next_mines")
    private val webPatternKey = stringPreferencesKey("mining_web_lookup_pattern")
    private val allowEditKey = booleanPreferencesKey("mining_allow_edit_definitions")
    private val imageQualityKey = intPreferencesKey("mining_image_quality")

    val prefs: Flow<MiningPrefs> = dataStore.data.map { p ->
        val d = MiningPrefs()
        MiningPrefs(
            group1 = p[group1Key]?.let(::splitList) ?: d.group1,
            group2 = p[group2Key]?.let(::splitList) ?: d.group2,
            group2Enabled = p[group2EnabledKey] ?: d.group2Enabled,
            lemmaPolicy = p[lemmaPolicyKey]?.let { n -> LemmaPolicy.entries.firstOrNull { it.name == n } } ?: d.lemmaPolicy,
            lingvaUrl = p[lingvaUrlKey] ?: d.lingvaUrl,
            boldWord = p[boldWordKey] ?: d.boldWord,
            capitalizeFirst = p[capitalizeFirstKey] ?: d.capitalizeFirst,
            clipPaddingMs = p[clipPaddingKey] ?: d.clipPaddingMs,
            lastNSeconds = p[lastNKey] ?: d.lastNSeconds,
            headsetNextMines = p[headsetKey] ?: d.headsetNextMines,
            webLookupPattern = p[webPatternKey] ?: d.webLookupPattern,
            allowEditDefinitions = p[allowEditKey] ?: d.allowEditDefinitions,
            imageQuality = p[imageQualityKey] ?: d.imageQuality,
        )
    }

    /** Latest Lingva URL seen by [track]; the default until the first emission. */
    fun lingvaUrlNow(): String = cachedLingva.value

    fun track(scope: CoroutineScope) {
        scope.launch {
            try {
                prefs.collect { cachedLingva.value = it.lingvaUrl }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the last value.
            }
        }
    }

    suspend fun setGroup1(l: List<String>) { dataStore.edit { it[group1Key] = l.joinToString("\n") } }
    suspend fun setGroup2(l: List<String>) { dataStore.edit { it[group2Key] = l.joinToString("\n") } }
    /** Reads both groups and writes the result inside one edit, so concurrent changes cannot interleave. */
    suspend fun updateGroups(f: (List<String>, List<String>) -> Pair<List<String>, List<String>>) {
        dataStore.edit { p ->
            val d = MiningPrefs()
            val g1 = p[group1Key]?.let(::splitList) ?: d.group1
            val g2 = p[group2Key]?.let(::splitList) ?: d.group2
            val (n1, n2) = f(g1, g2)
            if (n1 != g1) p[group1Key] = n1.joinToString("\n")
            if (n2 != g2) p[group2Key] = n2.joinToString("\n")
        }
    }
    suspend fun setGroup2Enabled(b: Boolean) { dataStore.edit { it[group2EnabledKey] = b } }
    suspend fun setLemmaPolicy(p: LemmaPolicy) { dataStore.edit { it[lemmaPolicyKey] = p.name } }
    suspend fun setLingvaUrl(s: String) { dataStore.edit { it[lingvaUrlKey] = s.trim().trimEnd('/').ifEmpty { MiningPrefs().lingvaUrl } } }
    suspend fun setBoldWord(b: Boolean) { dataStore.edit { it[boldWordKey] = b } }
    suspend fun setCapitalizeFirst(b: Boolean) { dataStore.edit { it[capitalizeFirstKey] = b } }
    suspend fun setClipPaddingMs(n: Int) { dataStore.edit { it[clipPaddingKey] = n } }
    suspend fun setLastNSeconds(n: Int) { dataStore.edit { it[lastNKey] = n } }
    suspend fun setHeadsetNextMines(b: Boolean) { dataStore.edit { it[headsetKey] = b } }
    suspend fun setWebLookupPattern(s: String) { dataStore.edit { it[webPatternKey] = s } }
    suspend fun setAllowEditDefinitions(b: Boolean) { dataStore.edit { it[allowEditKey] = b } }
    suspend fun setImageQuality(n: Int) { dataStore.edit { it[imageQualityKey] = n } }

    private fun splitList(s: String): List<String> = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}
