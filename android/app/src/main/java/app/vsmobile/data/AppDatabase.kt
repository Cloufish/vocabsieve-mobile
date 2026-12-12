package app.vsmobile.data

import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity
data class BookState(
    @PrimaryKey val bookId: String,
    val chapterIndex: Int,
    /** mp3 base name; identifies the chapter when indices shift (files added or removed). */
    val chapterName: String,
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
    /** mp3 base name; identifies the chapter when indices shift (files added or removed). */
    val chapterName: String,
    val positionMs: Long,
    val cueText: String?,
    val createdAt: Long,
)

@Database(
    entities = [BookState::class, Bookmark::class, NoteEntity::class, BookPrefs::class],
    version = 2,
    exportSchema = true,
)
@TypeConverters(NoteStatusConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookStateDao(): BookStateDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun noteDao(): NoteDao
    abstract fun bookPrefsDao(): BookPrefsDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, `bookId` TEXT, `word` TEXT NOT NULL, `sentence` TEXT NOT NULL, " +
                "`deck` TEXT NOT NULL, `model` TEXT NOT NULL, `fieldsJson` TEXT NOT NULL, `tagsJson` TEXT NOT NULL, " +
                "`audioPath` TEXT, `audioFilename` TEXT, `audioFieldsJson` TEXT NOT NULL, `imagePath` TEXT, " +
                "`imageFilename` TEXT, `imageFieldsJson` TEXT NOT NULL, `allowDuplicate` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, `ankiNoteId` INTEGER, `lastError` TEXT, `attempts` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `book_prefs` (`bookId` TEXT NOT NULL, `deckOverride` TEXT, PRIMARY KEY(`bookId`))",
        )
    }
}
