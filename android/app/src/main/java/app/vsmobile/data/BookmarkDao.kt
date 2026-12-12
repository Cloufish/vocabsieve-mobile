package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM Bookmark WHERE bookId = :bookId ORDER BY createdAt DESC, id DESC")
    fun observe(bookId: String): Flow<List<Bookmark>>

    @Insert
    suspend fun insert(bookmark: Bookmark): Long

    @Query("DELETE FROM Bookmark WHERE id = :id")
    suspend fun delete(id: Long)
}
