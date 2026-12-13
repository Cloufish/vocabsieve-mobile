package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit

private val KEPT = setOf("profiles_json", "active_profile", "next_profile_id", "library_roots", "pron_forvo_key")

private fun isKept(name: String) = name in KEPT || (name.startsWith("p_") && name.endsWith("_library_roots"))

/** Removes every setting except the profiles, the library folders and the Forvo key. */
suspend fun resetSettings(dataStore: DataStore<Preferences>) {
    dataStore.edit { p ->
        for (k in p.asMap().keys.filter { !isKept(it.name) }) {
            @Suppress("UNCHECKED_CAST")
            p.remove(k as Preferences.Key<Any>)
        }
    }
}
