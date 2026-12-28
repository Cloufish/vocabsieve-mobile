package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.vsmobile.hardcover.HardcoverStore
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.hcBookOf
import app.vsmobile.hardcover.normalizeToken
import app.vsmobile.hardcover.toJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal const val HARDCOVER_TOKEN_KEY = "hardcover_token"
internal const val HARDCOVER_CHOSEN_KEY = "hardcover_chosen"
internal const val HARDCOVER_PROMPTS_KEY = "hardcover_prompts_done"
internal const val HARDCOVER_READING_KEY = "hardcover_reading_synced"
internal const val HARDCOVER_RATINGS_KEY = "hardcover_ratings"
internal const val HARDCOVER_PROGRESS_KEY = "hardcover_progress_sent"

/** Hardcover: the user's API token (shared by all profiles), the books they picked, and the finished-book prompts handled. */
class HardcoverSettings(private val dataStore: DataStore<Preferences>) : HardcoverStore {
    private val tokenKey = stringPreferencesKey(HARDCOVER_TOKEN_KEY)
    private val chosenKey = stringPreferencesKey(HARDCOVER_CHOSEN_KEY)
    private val promptsKey = stringSetPreferencesKey(HARDCOVER_PROMPTS_KEY)
    private val readingKey = stringSetPreferencesKey(HARDCOVER_READING_KEY)
    private val ratingsKey = stringPreferencesKey(HARDCOVER_RATINGS_KEY)
    private val progressKey = stringPreferencesKey(HARDCOVER_PROGRESS_KEY)

    /** Empty when none is set. */
    val token: Flow<String> = dataStore.data.map { it[tokenKey].orEmpty() }.distinctUntilChanged()

    suspend fun tokenNow(): String = token.first()

    suspend fun setToken(raw: String) {
        dataStore.edit { it[tokenKey] = normalizeToken(raw) }
    }

    override suspend fun chosen(bookId: String): HcBook? =
        (chosenMap(dataStore.data.first()[chosenKey])[bookId] as? JsonObject)?.let(::hcBookOf)

    override suspend fun choose(bookId: String, book: HcBook) {
        dataStore.edit { p ->
            p[chosenKey] = JsonObject(chosenMap(p[chosenKey]) + (bookId to book.toJson())).toString()
            // The book on Currently Reading may have been the wrong one: put the chosen one there next time.
            p[readingKey] = p[readingKey].orEmpty() - bookId
            p[progressKey] = JsonObject(chosenMap(p[progressKey]) - bookId).toString()
        }
    }

    /** The whole percent last sent to Hardcover for each started library book. */
    suspend fun progressSent(): Map<String, Int> =
        chosenMap(dataStore.data.first()[progressKey]).mapNotNull { (k, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()?.let { k to it } }.toMap()

    suspend fun setProgressSent(bookId: String, percent: Int) {
        dataStore.edit { p -> p[progressKey] = JsonObject(chosenMap(p[progressKey]) + (bookId to kotlinx.serialization.json.JsonPrimitive(percent))).toString() }
    }

    /** Library books whose "rate it" prompt was answered or dismissed. */
    val promptsDone: Flow<Set<String>> = dataStore.data.map { it[promptsKey].orEmpty() }.distinctUntilChanged()

    suspend fun setPromptDone(bookId: String) {
        dataStore.edit { it[promptsKey] = it[promptsKey].orEmpty() + bookId }
    }

    /** Library books already put on Hardcover's Currently Reading shelf. */
    val readingSynced: Flow<Set<String>> = dataStore.data.map { it[readingKey].orEmpty() }.distinctUntilChanged()

    suspend fun setReadingSynced(bookId: String) {
        dataStore.edit { it[readingKey] = it[readingKey].orEmpty() + bookId }
    }

    /** The user's rating of each library book they rated, here or on Hardcover. */
    val ratings: Flow<Map<String, Double>> = dataStore.data.map { p ->
        chosenMap(p[ratingsKey]).mapNotNull { (k, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.let { k to it } }.toMap()
    }.distinctUntilChanged()

    override suspend fun rated(bookId: String): Double? = ratings.first()[bookId]

    override suspend fun setRated(bookId: String, rating: Double) {
        dataStore.edit { p -> p[ratingsKey] = JsonObject(chosenMap(p[ratingsKey]) + (bookId to kotlinx.serialization.json.JsonPrimitive(rating))).toString() }
    }

    private fun chosenMap(json: String?): Map<String, kotlinx.serialization.json.JsonElement> =
        json?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: emptyMap()
}
