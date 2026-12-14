package app.vsmobile.data

import androidx.room.ColumnInfo
import androidx.room.Entity

/** How often a lemma of [lang] was heard in finished transcript sentences. */
@Entity(tableName = "seen_words", primaryKeys = ["lang", "lemma"])
data class SeenWord(val lang: String, val lemma: String, val count: Int)

/** A transcript sentence that has been counted (once, ever). */
@Entity(tableName = "seen_cues", primaryKeys = ["lang", "bookId", "chapter", "startMs"])
data class SeenCue(val lang: String, val bookId: String, val chapter: String, val startMs: Long)

/** A lookup of a lemma on a local epoch [day]; at most one per lemma and day. */
@Entity(tableName = "lookups", primaryKeys = ["lang", "lemma", "day"])
data class LookupRow(val lang: String, val lemma: String, val day: Long)

/** How many Anki notes, by maturity, of a profile have [lemma] as their target word or in their context. */
@Entity(tableName = "anki_words", primaryKeys = ["profileId", "lemma"])
data class AnkiWord(val profileId: String, val lemma: String, val matureTgt: Int, val matureCtx: Int, val youngTgt: Int, val youngCtx: Int,
    /** Notes that are neither mature nor young: new cards, mostly. */
    @ColumnInfo(defaultValue = "0") val newTgt: Int = 0, @ColumnInfo(defaultValue = "0") val newCtx: Int = 0,
)

/** The last successful Anki refresh of a profile; [source] is the settings fingerprint it was made with. */
@Entity(tableName = "anki_refresh")
data class AnkiRefresh(
    @androidx.room.PrimaryKey val profileId: String,
    val refreshedAt: Long,
    val matureNotes: Int,
    val youngNotes: Int,
    val source: String,
    @ColumnInfo(defaultValue = "0") val newNotes: Int = 0,
)
