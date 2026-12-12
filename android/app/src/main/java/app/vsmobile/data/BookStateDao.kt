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
}
