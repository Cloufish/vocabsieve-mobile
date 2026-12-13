package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vsmobile.dict.DictProcessing
import app.vsmobile.dict.DisplayMode
import app.vsmobile.dict.PreprocessRule
import app.vsmobile.lang.LemmaPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Per-dictionary display processing (shared across profiles, key `dict_proc_json`) and word preprocessing rules (per profile). */
class ProcessingSettings(private val dataStore: DataStore<Preferences>) {
    private val procKey = stringPreferencesKey("dict_proc_json")
    private fun rulesKey(id: String?) = stringPreferencesKey(profileKey(id, "mining_preprocess_rules"))

    val processing: Flow<Map<String, DictProcessing>> = dataStore.data.map { decodeProcessing(it[procKey]) }
    val rules: Flow<List<PreprocessRule>> = dataStore.data.map { p -> decodeRules(p[rulesKey(activeId(p))]) }

    suspend fun set(name: String, value: DictProcessing) {
        dataStore.edit { p ->
            val all = decodeProcessing(p[procKey]).toMutableMap()
            all[name] = value
            p[procKey] = JsonObject(all.mapValues { (_, v) -> encode(v) }).toString()
        }
    }

    suspend fun setRules(list: List<PreprocessRule>) {
        dataStore.edit { p ->
            p[rulesKey(activeId(p))] = JsonArray(
                list.map { JsonObject(mapOf("pattern" to JsonPrimitive(it.pattern), "replacement" to JsonPrimitive(it.replacement))) },
            ).toString()
        }
    }

    private fun encode(v: DictProcessing) = JsonObject(
        mapOf(
            "policy" to (v.policy?.let { JsonPrimitive(it.name) } ?: JsonNull),
            "mode" to JsonPrimitive(v.mode.name),
            "skipTop" to JsonPrimitive(v.skipTop),
            "collapseNewlines" to JsonPrimitive(v.collapseNewlines),
            "cleanHtml" to JsonPrimitive(v.cleanHtml),
        ),
    )

    private fun decodeProcessing(s: String?): Map<String, DictProcessing> = try {
        if (s == null) emptyMap() else Json.parseToJsonElement(s).jsonObject.mapValues { (_, e) ->
            val o = e.jsonObject
            val d = DictProcessing()
            DictProcessing(
                policy = o["policy"]?.jsonPrimitive?.contentOrNull?.let { n -> LemmaPolicy.entries.firstOrNull { it.name == n } },
                mode = o["mode"]?.jsonPrimitive?.contentOrNull?.let { n -> DisplayMode.entries.firstOrNull { it.name == n } } ?: d.mode,
                skipTop = o["skipTop"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: d.skipTop,
                collapseNewlines = o["collapseNewlines"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: d.collapseNewlines,
                cleanHtml = o["cleanHtml"]?.jsonPrimitive?.booleanOrNull ?: d.cleanHtml,
            )
        }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun decodeRules(s: String?): List<PreprocessRule> = try {
        if (s == null) emptyList() else (Json.parseToJsonElement(s) as JsonArray).map {
            val o = it.jsonObject
            PreprocessRule(o["pattern"]?.jsonPrimitive?.contentOrNull ?: "", o["replacement"]?.jsonPrimitive?.contentOrNull ?: "")
        }
    } catch (e: Exception) {
        emptyList()
    }
}
