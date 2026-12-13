package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface BookStateDao {
    @Query("SELECT * FROM BookState WHERE bookId = :bookId")
    suspend fun get(bookId: String): BookState?

    @Query("UPDATE BookState SET chapterIndex = :chapterIndex, chapterName = :chapterName, positionMs = :positionMs, speed = :speed, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun updatePosition(bookId: String, chapterIndex: Int, chapterName: String, positionMs: Long, speed: Float, updatedAt: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(state: BookState)

    /** Upsert that never touches `finished` of an existing row. */
    @Transaction
    suspend fun savePosition(bookId: String, chapterIndex: Int, chapterName: String, positionMs: Long, speed: Float, updatedAt: Long) {
        if (updatePosition(bookId, chapterIndex, chapterName, positionMs, speed, updatedAt) == 0) {
            insertIfAbsent(BookState(bookId, chapterIndex, chapterName, positionMs, speed, false, updatedAt))
        }
    }

    /** No-op for an unknown book. */
    @Query("UPDATE BookState SET finished = :finished, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun setFinished(bookId: String, finished: Boolean, updatedAt: Long)

    /** User's explicit mark. Finishing a never-opened book creates its state; unfinishing keeps any saved position. */
    @Transaction
    suspend fun markFinished(bookId: String, finished: Boolean, firstChapterName: String, updatedAt: Long) {
        if (finished) insertIfAbsent(BookState(bookId, 0, firstChapterName, 0, 1.0f, true, updatedAt))
        setFinished(bookId, finished, updatedAt)
        // Unmarking a book that was never listened to makes it "new" again.
        if (!finished) deleteIfUnstarted(bookId)
    }

    @Query("DELETE FROM BookState WHERE bookId = :bookId AND chapterIndex = 0 AND positionMs = 0 AND finished = 0")
    suspend fun deleteIfUnstarted(bookId: String)

    @Query("SELECT * FROM BookState")
    fun observeAll(): kotlinx.coroutines.flow.Flow<List<BookState>>

    @Query("SELECT bookId FROM BookState WHERE finished = 1")
    fun observeFinishedIds(): kotlinx.coroutines.flow.Flow<List<String>>
}
