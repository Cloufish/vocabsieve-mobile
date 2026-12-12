package app.vsmobile.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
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

    private fun createV1(name: String) {
        val schema = JSONObject(File("schemas/app.vsmobile.data.AppDatabase/1.json").readText()).getJSONObject("database")
        val path = ctx.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(path, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", e.getString("tableName")))
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, '${schema.getString("identityHash")}')")
        db.execSQL("INSERT INTO BookState VALUES ('b', 1, '02 Kapitel', 12345, 1.2, 0, 1)")
        db.execSQL("INSERT INTO Bookmark (bookId, chapterIndex, chapterName, positionMs, cueText, createdAt) VALUES ('b', 1, '02 Kapitel', 500, 'Hallo', 9)")
        db.version = 1
        db.close()
    }

    @Test fun v1DataSurvives() {
        createV1("mig.db")
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig.db").addMigrations(MIGRATION_1_2).allowMainThreadQueries().build()
        try {
            val sdb = db.openHelper.writableDatabase // opens, migrates and validates
            assertEquals(2, sdb.version)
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
}
