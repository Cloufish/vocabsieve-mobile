package app.vsmobile.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * MigrationTestHelper does not work under Robolectric here, so the v1 database is built by hand from the
 * exported 1.json (exact v1 DDL and identity hash), then opened with Room v2 + [MIGRATION_1_2]. Room validates
 * the migrated schema against the v2 entities on open, so any DDL mismatch fails the test.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun createV1(name: String, version: Int = 1) {
        val schema = JSONObject(File("schemas/app.vsmobile.data.AppDatabase/$version.json").readText()).getJSONObject("database")
        val path = ctx.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(path, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", e.getString("tableName")))
            val indices = e.optJSONArray("indices")
            for (j in 0 until (indices?.length() ?: 0)) {
                db.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", e.getString("tableName")))
            }
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, '${schema.getString("identityHash")}')")
        if (version == 1) db.execSQL("INSERT INTO BookState VALUES ('b', 1, '02 Kapitel', 12345, 1.2, 0, 1)")
        if (version == 1) db.execSQL("INSERT INTO Bookmark (bookId, chapterIndex, chapterName, positionMs, cueText, createdAt) VALUES ('b', 1, '02 Kapitel', 500, 'Hallo', 9)")
        db.version = version
        db.close()
    }

    @Test fun v1DataSurvives() {
        createV1("mig.db")
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase // opens, migrates and validates
            assertEquals(10, sdb.version)
            sdb.query("SELECT bookId, chapterIndex, chapterName, positionMs, speed, finished, updatedAt FROM BookState").use { c ->
                assertEquals(1, c.count); c.moveToFirst()
                assertEquals("b", c.getString(0)); assertEquals(1, c.getInt(1)); assertEquals("02 Kapitel", c.getString(2))
                assertEquals(12345L, c.getLong(3)); assertEquals(1.2f, c.getFloat(4), 0.0001f)
                assertEquals(0, c.getInt(5)); assertEquals(1L, c.getLong(6))
            }
            sdb.query("SELECT bookId, positionMs, cueText FROM Bookmark").use { c ->
                assertEquals(1, c.count); c.moveToFirst()
                assertEquals("b", c.getString(0)); assertEquals(500L, c.getLong(1)); assertEquals("Hallo", c.getString(2))
            }
            for (t in listOf("notes", "book_prefs")) {
                sdb.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 0, c.getInt(0)) }
            }
        } finally {
            db.close()
        }
    }

    @Test fun v2DataSurvivesAndDictionaryTablesExist() {
        createV1("mig2.db", version = 2)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig2.db"), null)
        raw.execSQL("INSERT INTO notes (createdAt, bookId, word, sentence, deck, model, fieldsJson, tagsJson, audioFieldsJson, imageFieldsJson, allowDuplicate, status, attempts, updatedAt) VALUES (1, 'b', 'Haus', 's', 'd', 'm', '{}', '[]', '[]', '[]', 0, 'PENDING', 0, 2)")
        raw.execSQL("INSERT INTO book_prefs (bookId, deckOverride) VALUES ('b', 'Deck')")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig2.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase
            assertEquals(10, sdb.version)
            sdb.query("SELECT word FROM notes").use { c -> assertEquals(1, c.count); c.moveToFirst(); assertEquals("Haus", c.getString(0)) }
            sdb.query("SELECT deckOverride FROM book_prefs").use { c -> assertEquals(1, c.count); c.moveToFirst(); assertEquals("Deck", c.getString(0)) }
            for (t in listOf("dictionaries", "dict_entries")) {
                sdb.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 0, c.getInt(0)) }
            }
        } finally {
            db.close()
        }
    }

    @Test fun v3NotesSurviveWithoutAProfile() {
        createV1("mig3.db", version = 3)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig3.db"), null)
        raw.execSQL("INSERT INTO notes (createdAt, bookId, word, sentence, deck, model, fieldsJson, tagsJson, audioFieldsJson, imageFieldsJson, allowDuplicate, status, attempts, updatedAt) VALUES (1, 'b', 'Haus', 's', 'Old::Deck', 'm', '{}', '[]', '[]', '[]', 0, 'PENDING', 0, 2)")
        raw.execSQL("INSERT INTO dictionaries (name, format, entryCount, importedAt, complete) VALUES ('d', 'TSV', 1, 1, 1)")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig3.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase
            assertEquals(10, sdb.version)
            sdb.query("SELECT word, deck, status, profileId FROM notes").use { c ->
                assertEquals(1, c.count); c.moveToFirst()
                assertEquals("Haus", c.getString(0)); assertEquals("Old::Deck", c.getString(1)); assertEquals("PENDING", c.getString(2))
                assertTrue(c.isNull(3))
            }
            sdb.query("SELECT name FROM dictionaries").use { c -> assertEquals(1, c.count) }
            val row = kotlinx.coroutines.runBlocking { db.noteDao().get(1) }!!
            assertEquals("Haus", row.word)
            assertNull(row.profileId)
        } finally {
            db.close()
        }
    }

    @Test fun v4NotesGetThePronunciationColumns() {
        createV1("mig4p.db", version = 4)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig4p.db"), null)
        raw.execSQL("INSERT INTO notes (createdAt, bookId, word, sentence, deck, model, fieldsJson, tagsJson, audioFieldsJson, imageFieldsJson, allowDuplicate, status, attempts, updatedAt) VALUES (1, 'b', 'Haus', 's', 'd', 'm', '{}', '[]', '[]', '[]', 0, 'PENDING', 0, 2)")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig4p.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val row = kotlinx.coroutines.runBlocking { db.noteDao().get(1) }!!
            assertNull(row.pronPath); assertNull(row.pronFilename)
            assertEquals("[]", row.pronFieldsJson)
        } finally {
            db.close()
        }
    }

    @Test fun v4NotesSurvive() {
        createV1("mig4.db", version = 4)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig4.db"), null)
        raw.execSQL("INSERT INTO notes (createdAt, bookId, word, sentence, deck, model, fieldsJson, tagsJson, audioFieldsJson, imageFieldsJson, allowDuplicate, status, attempts, updatedAt, profileId) VALUES (1, 'b', 'Haus', 's', 'Old::Deck', 'm', '{}', '[]', '[]', '[]', 0, 'PENDING', 0, 2, 'p1')")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig4.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase
            assertEquals(10, sdb.version)
            sdb.query("SELECT word, profileId FROM notes").use { c ->
                assertEquals(1, c.count); c.moveToFirst()
                assertEquals("Haus", c.getString(0)); assertEquals("p1", c.getString(1))
            }
        } finally {
            db.close()
        }
    }

    @Test fun v5NotesSurviveFrequencyListsGoAndTrackingTablesExist() {
        createV1("mig5.db", version = 5)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig5.db"), null)
        raw.execSQL("INSERT INTO notes (createdAt, bookId, word, sentence, deck, model, fieldsJson, tagsJson, audioFieldsJson, imageFieldsJson, allowDuplicate, status, attempts, updatedAt, profileId, pronFieldsJson) VALUES (1, 'b', 'Haus', 's', 'd', 'm', '{}', '[]', '[]', '[]', 0, 'PENDING', 0, 2, 'p1', '[]')")
        raw.execSQL("INSERT INTO freq_lists (name, lang, words) VALUES ('de50k', 'de', 1)")
        raw.execSQL("INSERT INTO freq_words (listId, word, rank) VALUES (1, 'haus', 7)")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig5.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase
            assertEquals(10, sdb.version)
            sdb.query("SELECT word, profileId FROM notes").use { c ->
                assertEquals(1, c.count); c.moveToFirst()
                assertEquals("Haus", c.getString(0)); assertEquals("p1", c.getString(1))
            }
            sdb.query("SELECT name FROM sqlite_master WHERE name LIKE '%freq%'").use { c -> assertEquals(0, c.count) }
            for (t in listOf("seen_words", "seen_cues", "lookups", "anki_words", "anki_refresh")) {
                sdb.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 0, c.getInt(0)) }
            }
        } finally {
            db.close()
        }
    }

    @Test fun v6DataSurvivesAndFavouritesTableExists() {
        createV1("mig6.db", version = 6)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig6.db"), null)
        raw.execSQL("INSERT INTO BookState VALUES ('b', 1, '02 Kapitel', 12345, 1.2, 1, 1)")
        raw.execSQL("INSERT INTO seen_words (lang, lemma, count) VALUES ('de', 'haus', 3)")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig6.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase
            assertEquals(10, sdb.version)
            sdb.query("SELECT bookId, positionMs FROM BookState").use { c -> assertEquals(1, c.count); c.moveToFirst(); assertEquals("b", c.getString(0)); assertEquals(12345L, c.getLong(1)) }
            sdb.query("SELECT lemma, count FROM seen_words").use { c -> assertEquals(1, c.count); c.moveToFirst(); assertEquals("haus", c.getString(0)); assertEquals(3, c.getInt(1)) }
            sdb.query("SELECT COUNT(*) FROM favourites").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        } finally {
            db.close()
        }
    }

    @Test fun v7AnkiWordsSurviveWithoutNewNotes() {
        createV1("mig7.db", version = 7)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig7.db"), null)
        raw.execSQL("INSERT INTO anki_words VALUES ('p1', 'haus', 1, 2, 3, 4)")
        raw.execSQL("INSERT INTO anki_refresh VALUES ('p1', 5, 6, 7, 's')")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig7.db").addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            runBlocking {
                assertEquals(listOf(AnkiWord("p1", "haus", 1, 2, 3, 4, 0, 0)), db.trackingDao().ankiWords("p1"))
                assertEquals(AnkiRefresh("p1", 5, 6, 7, "s", 0), db.trackingDao().refresh("p1"))
            }
        } finally {
            db.close()
        }
    }

    /** What someone updating from 0.15.3 has: everything but the frequency lists stays. */
    @Test fun v9DataSurvivesWithoutTheFrequencyLists() {
        createV1("mig9.db", version = 9)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig9.db"), null)
        raw.execSQL("INSERT INTO BookState VALUES ('b', 1, '02 Kapitel', 12345, 1.2, 1, 1)")
        raw.execSQL("INSERT INTO dictionaries (id, name, format, entryCount, importedAt, complete, lang) VALUES (1, 'Wty', 'Wty', 1, 9, 1, 'de')")
        raw.execSQL("INSERT INTO dict_entries (dictId, `key`, headword, html) VALUES (1, 'haus', 'Haus', 'house')")
        raw.execSQL("INSERT INTO favourites VALUES ('b', 5)")
        raw.execSQL("INSERT INTO seen_words (lang, lemma, count) VALUES ('de', 'haus', 3)")
        raw.execSQL("INSERT INTO freq_lists (name, lang, words) VALUES ('de50k', 'de', 1)")
        raw.execSQL("INSERT INTO freq_words (listId, word, rank) VALUES (1, 'haus', 7)")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig9.db").addMigrations(MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase
            assertEquals(10, sdb.version)
            for (t in listOf("BookState", "dictionaries", "dict_entries", "favourites", "seen_words")) {
                sdb.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 1, c.getInt(0)) }
            }
            sdb.query("SELECT name FROM sqlite_master WHERE name LIKE '%freq%'").use { c -> assertEquals(0, c.count) }
        } finally {
            db.close()
        }
    }

    @Test fun v8DictionariesSurviveWithoutALanguage() {
        createV1("mig8.db", version = 8)
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath("mig8.db"), null)
        raw.execSQL("INSERT INTO dictionaries (id, name, format, entryCount, importedAt, complete) VALUES (1, 'Wty', 'Wty', 3, 9, 1)")
        raw.close()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig8.db").addMigrations(MIGRATION_8_9, MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            runBlocking {
                assertEquals(DictionaryEntity(1, "Wty", "Wty", 3, 9, true, lang = null), db.dictDao().getByName("Wty"))
                db.dictDao().setLang(1, "fr")
                assertEquals("fr", db.dictDao().getByName("Wty")?.lang)
            }
        } finally {
            db.close()
        }
    }
}
