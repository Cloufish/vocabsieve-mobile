package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class PlayerPrefs(
    val libraryRoots: List<String>,
    val skipSeconds: Int = 15,
    val defaultSpeed: Float = 1.0f,
    val autoPauseOnTap: Boolean = true,
    /** Look up a cover online (folder name only is sent) when a book has no folder image or embedded picture. */
    val downloadCovers: Boolean = true,
    /** Name of the [app.vsmobile.ui.theme.ReaderFont] the transcript is drawn in. */
    val readerFont: String = "DEFAULT",
)

class PlayerSettings(private val dataStore: DataStore<Preferences>) {
    /** Per profile ([id] is the active profile of the snapshot; null in legacy mode): newline-separated tree URIs. */
    private fun rootsKey(id: String?) = stringPreferencesKey(profileKey(id, "library_roots"))
    private val skipKey = intPreferencesKey("skip_seconds")
    private val speedKey = floatPreferencesKey("default_speed")
    private val autoPauseKey = booleanPreferencesKey("auto_pause_on_tap")
    private val downloadCoversKey = booleanPreferencesKey("download_covers")
    private val readerFontKey = stringPreferencesKey("reader_font")

    val prefs: Flow<PlayerPrefs> = dataStore.data.map { p ->
        PlayerPrefs(
            libraryRoots = p[rootsKey(activeId(p))].toRoots(),
            skipSeconds = p[skipKey] ?: 15,
            defaultSpeed = p[speedKey] ?: 1.0f,
            autoPauseOnTap = p[autoPauseKey] ?: true,
            downloadCovers = p[downloadCoversKey] ?: true,
            readerFont = p[readerFontKey] ?: "DEFAULT",
        )
    }

    suspend fun addRoot(uri: String) {
        dataStore.edit { p ->
            val key = rootsKey(activeId(p))
            val roots = p[key].toRoots()
            if (uri !in roots) p[key] = (roots + uri).joinToString("\n")
        }
    }

    suspend fun removeRoot(uri: String) {
        dataStore.edit { p ->
            val key = rootsKey(activeId(p))
            p[key] = p[key].toRoots().filter { it != uri }.joinToString("\n")
        }
    }

    /** Swap [old] for [new] in place (new is dropped if already present). */
    suspend fun replaceRoot(old: String, new: String) {
        dataStore.edit { p ->
            val key = rootsKey(activeId(p))
            val roots = p[key].toRoots()
            val swapped = if (old in roots) roots.map { if (it == old) new else it } else roots + new
            p[key] = swapped.distinct().joinToString("\n")
        }
    }

    suspend fun setSkipSeconds(s: Int) { dataStore.edit { it[skipKey] = s.coerceIn(5, 60) } }
    suspend fun setDefaultSpeed(x: Float) { dataStore.edit { it[speedKey] = x.coerceIn(0.5f, 3.0f) } }
    suspend fun setAutoPause(b: Boolean) { dataStore.edit { it[autoPauseKey] = b } }
    suspend fun setDownloadCovers(b: Boolean) { dataStore.edit { it[downloadCoversKey] = b } }
    suspend fun setReaderFont(name: String) { dataStore.edit { it[readerFontKey] = name } }

    private fun String?.toRoots(): List<String> = this?.split("\n")?.filter { it.isNotEmpty() } ?: emptyList()
}
