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
    entities = [BookState::class, Bookmark::class, NoteEntity::class, BookPrefs::class, DictionaryEntity::class, DictEntryEntity::class,
        SeenWord::class, SeenCue::class, LookupRow::class, AnkiWord::class, AnkiRefresh::class, Favourite::class,
    ],
    version = 10,
    exportSchema = true,
)
@TypeConverters(NoteStatusConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookStateDao(): BookStateDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun noteDao(): NoteDao
    abstract fun bookPrefsDao(): BookPrefsDao
    abstract fun dictDao(): DictDao
    abstract fun trackingDao(): TrackingDao
    abstract fun favouriteDao(): FavouriteDao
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

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `dictionaries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `format` TEXT NOT NULL, `entryCount` INTEGER NOT NULL, " +
                "`importedAt` INTEGER NOT NULL, `complete` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_dictionaries_name` ON `dictionaries` (`name`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `dict_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`dictId` INTEGER NOT NULL, `key` TEXT NOT NULL, `headword` TEXT NOT NULL, `html` TEXT NOT NULL, " +
                "FOREIGN KEY(`dictId`) REFERENCES `dictionaries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_dict_entries_dictId_key` ON `dict_entries` (`dictId`, `key`)")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `profileId` TEXT")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `pronPath` TEXT")
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `pronFilename` TEXT")
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `pronFieldsJson` TEXT NOT NULL DEFAULT '[]'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `freq_lists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `lang` TEXT NOT NULL, `words` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_freq_lists_name` ON `freq_lists` (`name`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `freq_words` (`listId` INTEGER NOT NULL, `word` TEXT NOT NULL, " +
                "`rank` INTEGER NOT NULL, PRIMARY KEY(`listId`, `word`), " +
                "FOREIGN KEY(`listId`) REFERENCES `freq_lists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `seen_words` (`lang` TEXT NOT NULL, `lemma` TEXT NOT NULL, `count` INTEGER NOT NULL, PRIMARY KEY(`lang`, `lemma`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `seen_cues` (`lang` TEXT NOT NULL, `bookId` TEXT NOT NULL, `chapter` TEXT NOT NULL, `startMs` INTEGER NOT NULL, PRIMARY KEY(`lang`, `bookId`, `chapter`, `startMs`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `lookups` (`lang` TEXT NOT NULL, `lemma` TEXT NOT NULL, `day` INTEGER NOT NULL, PRIMARY KEY(`lang`, `lemma`, `day`))")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `anki_words` (`profileId` TEXT NOT NULL, `lemma` TEXT NOT NULL, `matureTgt` INTEGER NOT NULL, " +
                "`matureCtx` INTEGER NOT NULL, `youngTgt` INTEGER NOT NULL, `youngCtx` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `lemma`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `anki_refresh` (`profileId` TEXT NOT NULL, `refreshedAt` INTEGER NOT NULL, `matureNotes` INTEGER NOT NULL, " +
                "`youngNotes` INTEGER NOT NULL, `source` TEXT NOT NULL, PRIMARY KEY(`profileId`))",
        )
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `favourites` (`bookId` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`bookId`))")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `anki_words` ADD COLUMN `newTgt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `anki_words` ADD COLUMN `newCtx` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `anki_refresh` ADD COLUMN `newNotes` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Dictionaries remember the language they were imported for (null: unknown, from before). */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `dictionaries` ADD COLUMN `lang` TEXT")
    }
}

/** Frequency lists were removed in 0.16.0. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `freq_words`")
        db.execSQL("DROP TABLE IF EXISTS `freq_lists`")
    }
}
