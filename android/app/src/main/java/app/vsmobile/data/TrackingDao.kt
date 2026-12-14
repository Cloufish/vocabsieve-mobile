package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class LemmaCount(val lemma: String, val n: Int)

@Dao
interface TrackingDao {
    /** The new row id, or -1 when the cue was already counted. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCue(cue: SeenCue): Long

    // INSERT OR IGNORE then UPDATE: SQLite on Android 10 (minSdk 29) predates upsert.
    @Query("INSERT OR IGNORE INTO seen_words (lang, lemma, count) VALUES (:lang, :lemma, 0)")
    suspend fun ensureSeen(lang: String, lemma: String)

    @Query("UPDATE seen_words SET count = count + :n WHERE lang = :lang AND lemma = :lemma")
    suspend fun addSeen(lang: String, lemma: String, n: Int)

    /** The new row id, or -1 when the lemma was already looked up on [LookupRow.day]. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertLookup(row: LookupRow): Long

    @Query("SELECT lemma, count AS n FROM seen_words WHERE lang = :lang")
    suspend fun seen(lang: String): List<LemmaCount>

    @Query("SELECT lemma, COUNT(*) AS n FROM lookups WHERE lang = :lang GROUP BY lemma")
    suspend fun lookups(lang: String): List<LemmaCount>

    @Query("SELECT * FROM anki_words WHERE profileId = :profileId")
    suspend fun ankiWords(profileId: String): List<AnkiWord>

    @Query("DELETE FROM anki_words WHERE profileId = :profileId")
    suspend fun deleteAnkiWords(profileId: String)

    @Insert suspend fun insertAnkiWords(words: List<AnkiWord>)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAnkiWords(words: List<AnkiWord>)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRefresh(refresh: AnkiRefresh)

    @Query("SELECT * FROM anki_refresh WHERE profileId = :profileId")
    suspend fun refresh(profileId: String): AnkiRefresh?

    @Query("SELECT * FROM anki_refresh WHERE profileId = :profileId")
    fun observeRefresh(profileId: String): Flow<AnkiRefresh?>

    @Query("DELETE FROM anki_words WHERE profileId NOT IN (:keep)")
    suspend fun deleteAnkiWordsExcept(keep: Set<String>)

    @Query("DELETE FROM anki_refresh WHERE profileId NOT IN (:keep)")
    suspend fun deleteRefreshesExcept(keep: Set<String>)
}
