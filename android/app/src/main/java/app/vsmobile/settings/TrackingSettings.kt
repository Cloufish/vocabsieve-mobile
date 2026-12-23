package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vsmobile.tracking.ScoreWeights
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** null = not chosen (use the default for the note type's fields); "" = ignore. */
data class FieldMatch(val word: String? = null, val context: String? = null)

/** What the transcript colours are based on. */
enum class ColourBy { ANKI, SCORE }

/** Word tracking and transcript colouring, per profile; defaults and ranges are the desktop's. */
data class TrackingPrefs(
    val colours: Boolean = true,
    val matureQuery: String = "prop:ivl>=14",
    val youngQuery: String = "prop:ivl<14 is:review",
    /** Every note that counts as "in Anki"; those neither mature nor young are the new ones. */
    val allQuery: String = "deck:*",
    val knownLangs: List<String> = listOf("en"),
    val lifetimeSeconds: Int = 1800,
    val threshold: Int = 100,
    val cognateThreshold: Int = 25,
    val weights: ScoreWeights = ScoreWeights(),
    /** Anki note type name -> which of its fields hold the word and the context. */
    val fields: Map<String, FieldMatch> = emptyMap(),
    val colourBy: ColourBy = ColourBy.ANKI,
    /** Only notes in this deck and its subdecks count; "" = every deck. */
    val deck: String = "",
) {
    /** The queries as sent to Anki: each limited to [deck] when one is chosen. */
    val matureSearch: String get() = inDeck(matureQuery)
    val youngSearch: String get() = inDeck(youngQuery)
    val allSearch: String get() = inDeck(allQuery)

    /** [query] limited to [deck]; a blank query stays blank (it matches nothing here). */
    fun inDeck(query: String): String =
        if (deck.isBlank() || query.isBlank()) query else "${deckSearch(deck)} ($query)"
}

/** An Anki search for [deck] and its subdecks, with quotes and wildcards in the name taken literally. */
fun deckSearch(deck: String): String {
    val esc = deck.replace("\\", "\\\\").replace("\"", "\\\"").replace("*", "\\*").replace("_", "\\_")
    return "\"deck:$esc\""
}

/** The active profile's id (null before the profile migration) and its settings, read from one DataStore snapshot. */
data class ActiveTracking(val profileId: String?, val prefs: TrackingPrefs)

class TrackingSettings(private val dataStore: DataStore<Preferences>) {
    private fun s(id: String?, n: String) = stringPreferencesKey(profileKey(id, n))
    private fun i(id: String?, n: String) = intPreferencesKey(profileKey(id, n))

    val active: Flow<ActiveTracking> = dataStore.data.map { p -> activeId(p).let { id -> ActiveTracking(id, read(p, id)) } }

    val prefs: Flow<TrackingPrefs> = active.map { it.prefs }

    /**
     * Applies [change] to the active profile's settings and stores the result clamped to the ranges, in one edit.
     * With [forProfile], does nothing unless that profile is still the active one.
     */
    suspend fun update(forProfile: String? = null, change: (TrackingPrefs) -> TrackingPrefs) {
        dataStore.edit { p ->
            val id = activeId(p)
            if (forProfile != null && (id ?: GERMAN.id) != forProfile) return@edit
            write(p, id, clamp(change(read(p, id))))
        }
    }

    private fun read(p: Preferences, id: String?): TrackingPrefs {
        val d = TrackingPrefs()
        val w = d.weights
        return TrackingPrefs(
            colours = p[booleanPreferencesKey(profileKey(id, "mining_track_colours"))] ?: d.colours,
            matureQuery = p[s(id, "mining_track_mature_query")]?.takeIf { it.isNotBlank() } ?: d.matureQuery,
            youngQuery = p[s(id, "mining_track_young_query")]?.takeIf { it.isNotBlank() } ?: d.youngQuery,
            allQuery = p[s(id, "mining_track_all_query")]?.takeIf { it.isNotBlank() } ?: d.allQuery,
            knownLangs = p[s(id, "mining_track_known_langs")]?.let(::splitLangs)?.takeIf { it.isNotEmpty() } ?: d.knownLangs,
            lifetimeSeconds = p[i(id, "mining_track_lifetime")] ?: d.lifetimeSeconds,
            threshold = p[i(id, "mining_track_threshold")] ?: d.threshold,
            cognateThreshold = p[i(id, "mining_track_cognate_threshold")] ?: d.cognateThreshold,
            weights = ScoreWeights(
                seen = p[i(id, "mining_track_w_seen")] ?: w.seen,
                lookup = p[i(id, "mining_track_w_lookup")] ?: w.lookup,
                matureTgt = p[i(id, "mining_track_w_mature_tgt")] ?: w.matureTgt,
                matureCtx = p[i(id, "mining_track_w_mature_ctx")] ?: w.matureCtx,
                youngTgt = p[i(id, "mining_track_w_young_tgt")] ?: w.youngTgt,
                youngCtx = p[i(id, "mining_track_w_young_ctx")] ?: w.youngCtx,
            ),
            fields = decodeFields(p[s(id, "mining_track_fields")]),
            colourBy = p[s(id, "mining_track_colour_by")]?.let { n -> ColourBy.entries.firstOrNull { it.name == n } } ?: d.colourBy,
            deck = p[s(id, "mining_track_deck")] ?: d.deck,
        ).let(::clamp)
    }

    private fun write(p: MutablePreferences, id: String?, v: TrackingPrefs) {
        p[booleanPreferencesKey(profileKey(id, "mining_track_colours"))] = v.colours
        p[s(id, "mining_track_mature_query")] = v.matureQuery
        p[s(id, "mining_track_young_query")] = v.youngQuery
        p[s(id, "mining_track_all_query")] = v.allQuery
        p[s(id, "mining_track_known_langs")] = v.knownLangs.joinToString(",")
        p[i(id, "mining_track_lifetime")] = v.lifetimeSeconds
        p[i(id, "mining_track_threshold")] = v.threshold
        p[i(id, "mining_track_cognate_threshold")] = v.cognateThreshold
        p[i(id, "mining_track_w_seen")] = v.weights.seen
        p[i(id, "mining_track_w_lookup")] = v.weights.lookup
        p[i(id, "mining_track_w_mature_tgt")] = v.weights.matureTgt
        p[i(id, "mining_track_w_mature_ctx")] = v.weights.matureCtx
        p[i(id, "mining_track_w_young_tgt")] = v.weights.youngTgt
        p[i(id, "mining_track_w_young_ctx")] = v.weights.youngCtx
        p[s(id, "mining_track_fields")] = encodeFields(v.fields)
        p[s(id, "mining_track_colour_by")] = v.colourBy.name
        p[s(id, "mining_track_deck")] = v.deck.trim()
    }

    private fun clamp(v: TrackingPrefs): TrackingPrefs {
        fun score(n: Int) = n.coerceIn(0, 1000)
        val w = v.weights
        return v.copy(
            knownLangs = v.knownLangs.map { it.trim() }.filter { it.isNotEmpty() }.distinct().ifEmpty { TrackingPrefs().knownLangs },
            lifetimeSeconds = v.lifetimeSeconds.coerceIn(0, 1_000_000),
            threshold = v.threshold.coerceIn(1, 1000),
            cognateThreshold = v.cognateThreshold.coerceIn(1, 1000),
            weights = ScoreWeights(score(w.seen), score(w.lookup), score(w.matureTgt), score(w.matureCtx), score(w.youngTgt), score(w.youngCtx)),
        )
    }

    private fun splitLangs(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun encodeFields(m: Map<String, FieldMatch>): String = JsonObject(
        m.mapValues { (_, f) ->
            JsonObject(
                mapOf(
                    "word" to (f.word?.let { JsonPrimitive(it) } ?: JsonNull),
                    "context" to (f.context?.let { JsonPrimitive(it) } ?: JsonNull),
                ),
            )
        },
    ).toString()

    private fun decodeFields(s: String?): Map<String, FieldMatch> = try {
        if (s == null) emptyMap() else Json.parseToJsonElement(s).jsonObject.mapValues { (_, e) ->
            val o = e.jsonObject
            FieldMatch(o["word"]?.jsonPrimitive?.contentOrNull, o["context"]?.jsonPrimitive?.contentOrNull)
        }
    } catch (e: Exception) {
        emptyMap()
    }
}
