package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface BookStateDao {
    @Query("SELECT * FROM BookState WHERE bookId = :bookId")
    suspend fun get(bookId: String): BookState?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: BookState)
}
