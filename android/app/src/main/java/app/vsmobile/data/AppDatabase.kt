package app.vsmobile.data

import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase

@Entity
data class BookState(
    @PrimaryKey val bookId: String,
    val chapterIndex: Int,
    val positionMs: Long,
    val speed: Float,
    val finished: Boolean,
    val updatedAt: Long,
)

@Entity
data class Bookmark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val chapterIndex: Int,
    val positionMs: Long,
    val cueText: String?,
    val createdAt: Long,
)

@Database(entities = [BookState::class, Bookmark::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookStateDao(): BookStateDao
    abstract fun bookmarkDao(): BookmarkDao
}
