package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey

private val KEPT = setOf(GOOGLE_TRANSLATE_KEPT_KEY, "profiles_json", "active_profile", "next_profile_id", "library_roots", "pron_forvo_key", HARDCOVER_TOKEN_KEY, HARDCOVER_CHOSEN_KEY, HARDCOVER_PROMPTS_KEY, HARDCOVER_READING_KEY, HARDCOVER_RATINGS_KEY, HARDCOVER_PROGRESS_KEY, HARDCOVER_SHELVES_KEY, HARDCOVER_WANT_KEY, HARDCOVER_PAUSE_KEY, HARDCOVER_STARTED_KEY, HARDCOVER_STRICT_KEY)

private fun isKept(name: String) = name in KEPT || (name.startsWith("p_") && name.endsWith("_library_roots"))

/**
 * Removes every setting except the profiles, the library folders, the Forvo key and Hardcover's token and picks, then re-seeds the new-profile
 * defaults of every profile except the original German profile 1 (whose defaults are the global ones).
 */
suspend fun resetSettings(dataStore: DataStore<Preferences>) {
    dataStore.edit { p ->
        for (k in p.asMap().keys.filter { !isKept(it.name) }) {
            @Suppress("UNCHECKED_CAST")
            p.remove(k as Preferences.Key<Any>)
        }
        for (profile in profilesIn(p).filter { !(it.id == GERMAN.id && it.lang == "de") }) {
            val rootsKey = stringPreferencesKey(profileKey(profile.id, "library_roots"))
            val roots = p[rootsKey]
            writeNewProfileDefaults(p, profile.id, profile.lang)
            if (roots != null) p[rootsKey] = roots
        }
    }
}
