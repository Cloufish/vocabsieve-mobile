package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

const val DEFAULT_API_URL = "http://127.0.0.1:8765"

/** How the app reaches Anki. */
enum class AnkiConnection { ANKIDROID, ANKICONNECT }

/** The connection and, for AnkiConnect, its URL: together they name one Anki collection. */
data class AnkiTarget(val connection: AnkiConnection, val apiUrl: String)

/** Field mapping per role; an empty string means the role is disabled. */
data class FieldMap(
    val sentence: String = "Sentence",
    val word: String = "Word",
    val definition: String = "Definition",
    val definition2: String = "Definition#2",
    val pronunciation: String = "",
    val image: String = "",
    val sentenceAudio: String = "",
) {
    /** (role label, field name) for the enabled (non-empty) mappings. */
    fun mapped(): List<Pair<String, String>> = listOf(
        "Sentence" to sentence,
        "Word" to word,
        "Definition" to definition,
        "Definition#2" to definition2,
        "Pronunciation" to pronunciation,
        "Sentence audio" to sentenceAudio,
    ).filter { it.second.isNotEmpty() }
}

data class AnkiPrefs(
    val enabled: Boolean = true,
    val connection: AnkiConnection = AnkiConnection.ANKIDROID,
    val apiUrl: String = DEFAULT_API_URL,
    val deck: String = "Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer",
    val tags: String = "vocabsieve",
    val noteType: String = "vocabsieve-notes",
    val fields: FieldMap = FieldMap(),
) {
    val target get() = AnkiTarget(connection, apiUrl)
}

/**
 * The connection of an install that never chose one. Up to 0.8 AnkiConnect was the only one; on the phone itself it only
 * passed everything on to AnkiDroid, so AnkiDroid takes over. A URL of another computer stays with AnkiConnect.
 */
internal fun defaultConnection(apiUrl: String): AnkiConnection {
    val host = runCatching { java.net.URI(apiUrl).host }.getOrNull()?.lowercase()?.trim('[', ']')
    val onPhone = host == null || host == "localhost" || host == "::1" || host.startsWith("127.")
    return if (onPhone) AnkiConnection.ANKIDROID else AnkiConnection.ANKICONNECT
}

/** Trim, add `http://` when there is no scheme, drop trailing slashes; blank gives the default. */
fun normalizeApiUrl(raw: String): String {
    val t = raw.trim()
    val hasScheme = "://" in t
    val rest = t.substringAfter("://").trim('/')
    if (rest.isEmpty()) return DEFAULT_API_URL
    return (if (hasScheme) t else "http://$t").trimEnd('/')
}

class AnkiSettings(private val dataStore: DataStore<Preferences>) {
    // Shared by all profiles.
    private val enabledKey = booleanPreferencesKey("anki_enabled")
    private val apiUrlKey = stringPreferencesKey("anki_api_url")
    private val connectionKey = stringPreferencesKey("anki_connection")
    private val accessAskedKey = booleanPreferencesKey("anki_access_asked")

    // Per profile: [id] is the active profile of the snapshot being read or edited (null in legacy mode).
    private fun deckKey(id: String?) = stringPreferencesKey(profileKey(id, "anki_deck"))
    private fun tagsKey(id: String?) = stringPreferencesKey(profileKey(id, "anki_tags"))
    private fun noteTypeKey(id: String?) = stringPreferencesKey(profileKey(id, "anki_note_type"))
    private fun fieldKey(id: String?, role: String) = stringPreferencesKey(profileKey(id, "anki_field_$role"))

    private val cachedTarget = MutableStateFlow<AnkiTarget?>(null)
    @Volatile private var cachedEnabled: Boolean? = null

    val prefs: Flow<AnkiPrefs> = dataStore.data.map { p ->
        val d = AnkiPrefs()
        val id = activeId(p)
        val apiUrl = p[apiUrlKey] ?: d.apiUrl
        fun field(role: String, default: String) = p[fieldKey(id, role)] ?: default
        AnkiPrefs(
            enabled = p[enabledKey] ?: d.enabled,
            connection = AnkiConnection.entries.firstOrNull { it.name == p[connectionKey] } ?: defaultConnection(apiUrl),
            apiUrl = apiUrl,
            deck = p[deckKey(id)] ?: d.deck,
            tags = p[tagsKey(id)] ?: d.tags,
            noteType = p[noteTypeKey(id)] ?: d.noteType,
            fields = FieldMap(
                sentence = field("sentence", d.fields.sentence),
                word = field("word", d.fields.word),
                definition = field("definition", d.fields.definition),
                definition2 = field("definition2", d.fields.definition2),
                pronunciation = field("pronunciation", d.fields.pronunciation),
                image = field("image", d.fields.image),
                sentenceAudio = field("sentence_audio", d.fields.sentenceAudio),
            ),
        )
    }

    /**
     * The deck of profile [profileId], read without switching to it; a note without a profile predates profiles and is
     * German, and the active profile's deck stands in when [profileId] is
     * no longer a profile (deleted).
     */
    suspend fun deckFor(profileId: String?): String {
        val p = dataStore.data.first()
        return p[deckKey(existingOrActiveId(p, profileId ?: GERMAN.id))] ?: AnkiPrefs().deck
    }

    /** Latest API URL seen by [track]; the default until the first emission. */
    fun apiUrlNow(): String = cachedTarget.value?.apiUrl ?: DEFAULT_API_URL

    /** Latest enabled flag seen by [track]; true (the default) until the first emission. */
    fun enabledNow(): Boolean = cachedEnabled ?: AnkiPrefs().enabled

    /** Suspends until the [track] cache holds exactly [expected]; callers cancel it if a newer target supersedes. */
    suspend fun awaitTarget(expected: AnkiTarget) { cachedTarget.first { it == expected } }

    /** Suspends until [track] has seen the stored prefs, then returns the latest target. */
    suspend fun awaitTarget(): AnkiTarget = cachedTarget.filterNotNull().first()

    /** Whether the app has asked once, on its own, for access to AnkiDroid. */
    val accessAsked: Flow<Boolean> = dataStore.data.map { it[accessAskedKey] ?: false }
    suspend fun setAccessAsked() { dataStore.edit { it[accessAskedKey] = true } }

    fun track(scope: CoroutineScope) {
        scope.launch {
            try {
                prefs.collect {
                    cachedEnabled = it.enabled
                    cachedTarget.value = it.target
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the last value; never leave awaitTarget() waiting forever.
                if (cachedTarget.value == null) cachedTarget.value = AnkiPrefs().target
            }
        }
    }

    suspend fun setEnabled(b: Boolean) { dataStore.edit { it[enabledKey] = b } }
    suspend fun setConnection(c: AnkiConnection) { dataStore.edit { it[connectionKey] = c.name } }
    suspend fun setApiUrl(raw: String) {
        dataStore.edit {
            // Until the user chooses, the connection follows from the URL. Keep it: clearing the URL to type a new one
            // must not send the notes to another Anki.
            if (it[connectionKey] == null) it[connectionKey] = defaultConnection(it[apiUrlKey] ?: DEFAULT_API_URL).name
            it[apiUrlKey] = normalizeApiUrl(raw)
        }
    }
    suspend fun setDeck(s: String) { dataStore.edit { it[deckKey(activeId(it))] = s } }
    suspend fun setTags(s: String) { dataStore.edit { it[tagsKey(activeId(it))] = s } }
    suspend fun setNoteType(s: String) { dataStore.edit { it[noteTypeKey(activeId(it))] = s } }
    suspend fun setFields(f: FieldMap) {
        dataStore.edit {
            val id = activeId(it)
            it[fieldKey(id, "sentence")] = f.sentence
            it[fieldKey(id, "word")] = f.word
            it[fieldKey(id, "definition")] = f.definition
            it[fieldKey(id, "definition2")] = f.definition2
            it[fieldKey(id, "pronunciation")] = f.pronunciation
            it[fieldKey(id, "image")] = f.image
            it[fieldKey(id, "sentence_audio")] = f.sentenceAudio
        }
    }
}
