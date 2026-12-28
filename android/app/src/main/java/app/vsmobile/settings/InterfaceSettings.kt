package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { AUTO, LIGHT, DARK }

enum class FreqDisplay { STARS, RANK }

/** Accent colours used when Material You is off; [seed] is the ARGB primary of both schemes. */
enum class Accent(val label: String, val seed: Long) {
    DEFAULT("Ink", 0xFF1F4E5F),
    PAPER("Paper", 0xFF7A4A28),
    TEAL("Teal", 0xFF00796B),
    GREEN("Green", 0xFF2E7D32),
    ORANGE("Orange", 0xFFD84315),
    RED("Red", 0xFFC62828),
    PURPLE("Purple", 0xFF6A1B9A),
}

data class InterfacePrefs(
    val theme: ThemeMode = ThemeMode.AUTO,
    val dynamicColor: Boolean = false,
    val accent: Accent = Accent.DEFAULT,
    /** Applies to the transcript list, the e-book reader and the mining sheet only. */
    val textScale: Float = 1.0f,
    val freqDisplay: FreqDisplay = FreqDisplay.STARS,
)

const val MIN_TEXT_SCALE = 0.8f
const val MAX_TEXT_SCALE = 1.6f

/** App-wide (not per profile) appearance settings. */
class InterfaceSettings(private val dataStore: DataStore<Preferences>) {
    private val themeKey = stringPreferencesKey("ui_theme")
    private val dynamicKey = booleanPreferencesKey("ui_dynamic_color")
    private val accentKey = stringPreferencesKey("ui_accent")
    private val scaleKey = floatPreferencesKey("ui_text_scale")
    private val freqKey = stringPreferencesKey("ui_freq_display")

    val prefs: Flow<InterfacePrefs> = dataStore.data.map { p ->
        val d = InterfacePrefs()
        InterfacePrefs(
            theme = p[themeKey].toEnum(d.theme),
            dynamicColor = p[dynamicKey] ?: d.dynamicColor,
            accent = p[accentKey].toEnum(d.accent),
            textScale = (p[scaleKey] ?: d.textScale).coerceIn(MIN_TEXT_SCALE, MAX_TEXT_SCALE),
            freqDisplay = p[freqKey].toEnum(d.freqDisplay),
        )
    }

    suspend fun setTheme(t: ThemeMode) { dataStore.edit { it[themeKey] = t.name } }
    suspend fun setDynamicColor(b: Boolean) { dataStore.edit { it[dynamicKey] = b } }
    suspend fun setAccent(a: Accent) { dataStore.edit { it[accentKey] = a.name } }
    suspend fun setTextScale(x: Float) { dataStore.edit { it[scaleKey] = x.coerceIn(MIN_TEXT_SCALE, MAX_TEXT_SCALE) } }
    suspend fun setFreqDisplay(f: FreqDisplay) { dataStore.edit { it[freqKey] = f.name } }

    private inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
        enumValues<E>().firstOrNull { it.name == this } ?: default
}
