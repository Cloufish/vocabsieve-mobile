package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FreqDao {
    @Insert suspend fun insertList(list: FreqList): Long

    @Insert suspend fun insertWords(words: List<FreqWord>)

    @Query("UPDATE freq_lists SET words = :count WHERE id = :id")
    suspend fun setWordCount(id: Long, count: Int)

    @Query("SELECT * FROM freq_lists ORDER BY name")
    fun observeLists(): Flow<List<FreqList>>

    @Query("DELETE FROM freq_lists WHERE id = :id")
    suspend fun deleteList(id: Long)

    @Query("DELETE FROM freq_lists WHERE name = :name")
    suspend fun deleteByName(name: String)

    /** The best (lowest) rank among [words] (already lowercased) in the list called [listName]; null when none is ranked. */
    @Query("SELECT MIN(rank) FROM freq_words WHERE listId = (SELECT id FROM freq_lists WHERE name = :listName) AND word IN (:words)")
    suspend fun bestRank(listName: String, words: List<String>): Int?

    @Query("SELECT COUNT(*) FROM freq_words")
    suspend fun wordCount(): Int
}
