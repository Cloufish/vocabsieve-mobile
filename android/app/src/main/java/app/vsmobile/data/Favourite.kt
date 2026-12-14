package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** A starred book. The row outlives its folder: a missing book keeps its mark until it comes back. */
@Entity(tableName = "favourites")
data class Favourite(@PrimaryKey val bookId: String, val addedAt: Long)

@Dao
interface FavouriteDao {
    @Query("SELECT bookId FROM favourites")
    fun observeIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<Favourite>)

    @Query("DELETE FROM favourites WHERE bookId IN (:ids)")
    suspend fun deleteAll(ids: List<String>)

    @Transaction
    suspend fun set(ids: Collection<String>, favourite: Boolean, now: Long) {
        // SQLite caps bound variables, so a large selection goes in chunks inside the one transaction.
        for (chunk in ids.distinct().chunked(500)) {
            if (favourite) insertAll(chunk.map { Favourite(it, now) }) else deleteAll(chunk)
        }
    }
}
