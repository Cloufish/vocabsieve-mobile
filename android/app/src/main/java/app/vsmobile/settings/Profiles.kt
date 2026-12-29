package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.vsmobile.anki.DefaultNoteType
import app.vsmobile.dict.LingvaSource
import app.vsmobile.dict.WiktionarySource
import app.vsmobile.lang.languageInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** A language profile; its settings live under `p_<id>_<key>`. [translateTo] is the Lingva target language. */
data class Profile(val id: String, val name: String, val lang: String, val translateTo: String = "en")

/** The profile an A4 install is migrated into; also what legacy mode (no profile list yet) stands for. */
internal val GERMAN = Profile("1", "German", "de")

private val profilesKey = stringPreferencesKey("profiles_json")
private val activeKey = stringPreferencesKey("active_profile")

/** The next id [ProfileStore.create] hands out; it only grows, so a deleted profile's id is never reused. */
private val nextIdKey = intPreferencesKey("next_profile_id")

/** Set once [ProfileStore] has written down which profiles use Google Translate; see `keepGoogleTranslate`. */
internal const val GOOGLE_TRANSLATE_KEPT_KEY = "google_translate_kept"
private val googleTranslateKeptKey = booleanPreferencesKey(GOOGLE_TRANSLATE_KEPT_KEY)

/** The storage name of per-profile setting [name] for profile [id]; the plain name in legacy mode (`id == null`). */
internal fun profileKey(id: String?, name: String): String = if (id == null) name else "p_${id}_$name"

internal fun defaultWebPattern(lang: String) = WebPreset.ENGLISH_WIKTIONARY.pattern(languageInfo(lang))!!

private fun prefix(id: String) = "p_${id}_"

/** The active profile's id in [p], or null in legacy mode (no profile list stored yet). */
fun activeId(p: Preferences): String? {
    val list = parseProfiles(p[profilesKey] ?: return null)
    return p[activeKey]?.takeIf { a -> list.any { it.id == a } } ?: list.firstOrNull()?.id ?: GERMAN.id
}

/**
 * The id whose per-profile settings are read for profile [id] in [p]: [id] when it is a stored profile, else the
 * active one (null in legacy mode, where only the active profile's unprefixed keys exist).
 */
internal fun existingOrActiveId(p: Preferences, id: String?): String? {
    val active = activeId(p) ?: return null
    return id?.takeIf { i -> profilesIn(p).any { it.id == i } } ?: active
}

/** The stored profile list; "German" alone in legacy mode (or if the stored list were ever unreadable). */
internal fun profilesIn(p: Preferences): List<Profile> =
    p[profilesKey]?.let(::parseProfiles)?.takeIf { it.isNotEmpty() } ?: listOf(GERMAN)

/** True for the unprefixed names of settings that each profile keeps separately. */
internal fun isPerProfileKey(name: String): Boolean =
    name in PER_PROFILE_ANKI || name.startsWith("anki_field_") || (name.startsWith("mining_") && name !in SHARED_MINING) || name == "library_roots" || name == "goal_webhook_url"

private val PER_PROFILE_ANKI = setOf("anki_deck", "anki_tags", "anki_note_type")

/** The player screen's mining settings: shared by all profiles, kept under their plain names. */
private val SHARED_MINING = setOf("mining_last_n_seconds", "mining_headset_next_mines")

private fun parseProfiles(json: String): List<Profile> = try {
    Json.parseToJsonElement(json).jsonArray.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull
        val id = s("id") ?: return@mapNotNull null
        Profile(id, s("name") ?: id, s("lang") ?: "", s("translateTo") ?: "en")
    }
} catch (e: Exception) {
    emptyList()
}

private fun encodeProfiles(list: List<Profile>): String = buildJsonArray {
    for (p in list) add(buildJsonObject {
        put("id", JsonPrimitive(p.id))
        put("name", JsonPrimitive(p.name))
        put("lang", JsonPrimitive(p.lang))
        put("translateTo", JsonPrimitive(p.translateTo))
    })
}.toString()

/** The profile list and the active profile, kept in the settings DataStore next to the settings themselves. */
class ProfileStore(private val dataStore: DataStore<Preferences>) {
    /** In legacy mode (before [migrateIfNeeded]) this is the implied "German" profile alone. */
    val profiles: Flow<List<Profile>> = dataStore.data.map { profilesIn(it) }

    val active: Flow<Profile> = dataStore.data.map { p ->
        val list = profilesIn(p)
        val id = activeId(p)
        list.firstOrNull { it.id == id } ?: list.first()
    }

    /** Adds a profile with the new-profile defaults and returns it; the active profile stays as it is. */
    suspend fun create(name: String, lang: String, translateTo: String = "en", switchTo: Boolean = false): Profile {
        lateinit var created: Profile
        dataStore.edit { p ->
            val list = migrateIn(p)
            val next = maxOf(p[nextIdKey] ?: 0, maxId(list) + 1)
            val id = next.toString()
            p[nextIdKey] = next + 1
            created = Profile(id, name, lang, translateTo)
            writeNewProfileDefaults(p, id, lang)
            p[profilesKey] = encodeProfiles(list + created)
            if (switchTo) p[activeKey] = id
        }
        return created
    }

    /**
     * Replaces the stored profile with [profile]'s id by [profile] (name, language, translate-to). A web-lookup
     * pattern and a note type still at the old language's default follow the language change.
     */
    suspend fun update(profile: Profile) {
        dataStore.edit { p ->
            val list = migrateIn(p)
            val old = list.firstOrNull { it.id == profile.id }
            require(old != null) { "No profile ${profile.id}" }
            if (old.lang != profile.lang) {
                val key = stringPreferencesKey(profileKey(profile.id, "mining_web_lookup_pattern"))
                if (p[key] == defaultWebPattern(old.lang)) p[key] = defaultWebPattern(profile.lang)
                val noteType = stringPreferencesKey(profileKey(profile.id, "anki_note_type"))
                if (p[noteType] == DefaultNoteType.nameFor(old.lang)) p[noteType] = DefaultNoteType.nameFor(profile.lang)
            }
            p[profilesKey] = encodeProfiles(list.map { if (it.id == profile.id) profile else it })
        }
    }

    suspend fun switchTo(id: String) {
        dataStore.edit { p ->
            val list = migrateIn(p)
            require(list.any { it.id == id }) { "No profile $id" }
            p[activeKey] = id
        }
    }

    /**
     * Removes the profile and all its `p_<id>_` keys; when it was active, the first remaining profile becomes active.
     * @throws IllegalStateException when it is the last profile.
     */
    suspend fun delete(id: String) {
        dataStore.edit { p ->
            val list = migrateIn(p)
            require(list.any { it.id == id }) { "No profile $id" }
            check(list.size > 1) { "The last profile can't be deleted" }
            val rest = list.filter { it.id != id }
            if (activeId(p) == id) p[activeKey] = rest.first().id
            p[profilesKey] = encodeProfiles(rest)
            val pre = prefix(id)
            for (k in p.asMap().keys.filter { it.name.startsWith(pre) }) {
                @Suppress("UNCHECKED_CAST")
                p.remove(k as Preferences.Key<Any>)
            }
        }
    }

    /** Turns an A4 install into profile "German" (copying, never removing, the old keys). Idempotent. */
    suspend fun migrateIfNeeded() {
        dataStore.edit { p -> migrateIn(p) }
    }

    /**
     * Migrates [p] when it holds no profile list yet and returns the profile list. Runs inside the caller's edit,
     * so every profile operation sees a migrated store.
     */
    private fun migrateIn(p: MutablePreferences): List<Profile> {
        val used = p.asMap().keys.any { it == profilesKey || isPerProfileKey(it.name) }
        return migrateProfiles(p).also { keepGoogleTranslate(p, it, used) }
    }

    /**
     * Until 0.15.3 Google Translate was in group 2 unless the user took it out, without that being stored. Now it is only
     * there when the user adds it, so an install that was [used] before gets the old default written down, once.
     */
    private fun keepGoogleTranslate(p: MutablePreferences, profiles: List<Profile>, used: Boolean) {
        if (p[googleTranslateKeptKey] == true) return
        p[googleTranslateKeptKey] = true
        if (!used) return
        for (profile in profiles) {
            val group2 = stringPreferencesKey(profileKey(profile.id, "mining_group2"))
            val enabled = booleanPreferencesKey(profileKey(profile.id, "mining_group2_enabled"))
            if (p[group2] == null) p[group2] = LingvaSource.NAME
            if (p[enabled] == null) p[enabled] = true
        }
    }

    private fun migrateProfiles(p: MutablePreferences): List<Profile> {
        // Only an absent list means "not migrated": re-copying the old keys later would overwrite p_1_ values.
        if (p[profilesKey] != null) {
            val list = profilesIn(p)
            // Lists stored before the counter existed: start it after the highest id, before anything can be deleted.
            if (p[nextIdKey] == null) p[nextIdKey] = maxId(list) + 1
            return list
        }
        for ((key, value) in p.asMap().entries.toList()) { // a snapshot: the loop adds keys
            if (isPerProfileKey(key.name)) copyValue(p, profileKey(GERMAN.id, key.name), value)
        }
        p[profilesKey] = encodeProfiles(listOf(GERMAN))
        p[activeKey] = GERMAN.id
        p[nextIdKey] = maxId(listOf(GERMAN)) + 1
        return listOf(GERMAN)
    }

    private fun maxId(list: List<Profile>) = list.mapNotNull { it.id.toIntOrNull() }.maxOrNull() ?: 0

    private fun copyValue(p: MutablePreferences, name: String, value: Any) {
        when (value) {
            is String -> p[stringPreferencesKey(name)] = value
            is Boolean -> p[booleanPreferencesKey(name)] = value
            is Int -> p[intPreferencesKey(name)] = value
            is Long -> p[longPreferencesKey(name)] = value
            is Float -> p[floatPreferencesKey(name)] = value
            is Double -> p[doublePreferencesKey(name)] = value
            is Set<*> -> p[stringSetPreferencesKey(name)] = value.filterIsInstance<String>().toSet()
        }
    }

}

/** The constraints' new-profile defaults; keys left unset fall back to the [MiningPrefs] defaults. */
internal fun writeNewProfileDefaults(p: MutablePreferences, id: String, lang: String) {
    fun s(name: String, v: String) { p[stringPreferencesKey(profileKey(id, name))] = v }
    val fields = FieldMap()
    s("anki_deck", "")
    s("anki_tags", "vocabsieve")
    s("anki_note_type", DefaultNoteType.nameFor(lang))
    s("anki_field_sentence", fields.sentence)
    s("anki_field_word", fields.word)
    s("anki_field_definition", fields.definition)
    s("anki_field_definition2", fields.definition2)
    s("anki_field_pronunciation", fields.pronunciation)
    s("anki_field_image", fields.image)
    s("anki_field_sentence_audio", fields.sentenceAudio)
    s("mining_group1", WiktionarySource.NAME)
    s("mining_group2", "")
    p[booleanPreferencesKey(profileKey(id, "mining_group2_enabled"))] = false
    s("mining_web_lookup_pattern", defaultWebPattern(lang))
    s("library_roots", "")
}
