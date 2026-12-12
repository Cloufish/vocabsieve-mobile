package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookPrefsDao {
    @Query("SELECT * FROM book_prefs WHERE bookId = :bookId")
    suspend fun get(bookId: String): BookPrefs?

    @Query("SELECT * FROM book_prefs WHERE bookId = :bookId")
    fun observe(bookId: String): Flow<BookPrefs?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(prefs: BookPrefs)
}
