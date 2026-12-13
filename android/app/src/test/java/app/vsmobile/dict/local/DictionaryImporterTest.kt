package app.vsmobile.dict.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.DictDao
import app.vsmobile.data.DictEntryEntity
import app.vsmobile.data.DictionaryEntity
import app.vsmobile.data.cleanupIncomplete
import app.vsmobile.dict.LookupLang
import app.vsmobile.dict.LookupResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DictionaryImporterTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: DictDao
    private lateinit var importer: DictionaryImporter

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        dao = db.dictDao()
        importer = DictionaryImporter(db, dao)
    }

    @After fun tearDown() { db.close() }

    private fun entries(n: Int) = List(n) { DictEntry(if (it == 0) "Haus" else "w$it", "<p>def $it</p>") }
    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    @Test fun successImportsAllEntries() = runBlocking {
        val progress = mutableListOf<Int>()
        val r = importer.import("D", FakeParser(entries(1200)), noFiles, replace = false, progress = { progress += it })
        assertTrue(r is ImportResult.Success)
        val d = dao.getByName("D")!!
        assertEquals(1200, d.entryCount)
        assertTrue(d.complete)
        assertEquals("fake", d.format)
        assertEquals(1200, count("dict_entries"))
        assertEquals(listOf(500, 1000, 1200), progress)
        val found = LocalDictionarySource("D", d.id, dao).lookup("haus", LookupLang("de", "en"))
        assertEquals("Haus", (found as LookupResult.Found).definitions.single().headword)
    }

    @Test fun failureLeavesNothing() = runBlocking {
        val r = importer.import("D", FakeParser(entries(1200), failAt = 600), noFiles, false) {}
        assertEquals(ImportResult.Failed("boom at 600"), r)
        assertEquals(0, count("dictionaries"))
        assertEquals(0, count("dict_entries"))
    }

    @Test fun unexpectedExceptionIsFailedToo() = runBlocking {
        val p = object : DictionaryParser {
            override val format = "x"
            override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo =
                throw IllegalStateException("bad")
        }
        assertEquals(ImportResult.Failed("bad"), importer.import("D", p, noFiles, false) {})
        assertEquals(0, count("dictionaries"))
    }

    @Test fun existingNameWithoutReplaceFails() = runBlocking {
        importer.import("D", FakeParser(entries(3)), noFiles, false) {}
        val r = importer.import("D", FakeParser(entries(5)), noFiles, false) {}
        assertTrue(r is ImportResult.Failed)
        assertEquals(3, dao.getByName("D")!!.entryCount)
        assertEquals(1, count("dictionaries"))
    }

    @Test fun replaceKeepsOldUntilNewCompletes() = runBlocking {
        importer.import("D", FakeParser(listOf(DictEntry("alt", "old"))), noFiles, false) {}
        val oldId = dao.getByName("D")!!.id
        // Failing replace leaves the old one intact.
        val bad = importer.import("D", FakeParser(entries(700), failAt = 650), noFiles, true) {}
        assertTrue(bad is ImportResult.Failed)
        assertEquals(oldId, dao.getByName("D")!!.id)
        assertEquals(1, count("dict_entries"))
        // Mid-import the old one is still visible.
        var midOldVisible = false
        val spy = object : DictionaryParser {
            override val format = "fake"
            override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
                for (i in 0 until 600) emit(DictEntry("n$i", "new"))
                midOldVisible = dao.getByName("D")?.id == oldId && dao.observeComplete().first().single().id == oldId
                return ParsedInfo(null)
            }
        }
        assertTrue(importer.import("D", spy, noFiles, true) {} is ImportResult.Success)
        assertTrue(midOldVisible)
        val all = dao.observeComplete().first()
        assertEquals(1, all.size)
        assertEquals("D", all.single().name)
        assertEquals(600, all.single().entryCount)
        assertTrue(all.single().id != oldId)
        assertEquals(600, count("dict_entries"))
        assertEquals(1, count("dictionaries"))
    }

    @Test fun cancellationDeletesRow() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val p = object : DictionaryParser {
            override val format = "fake"
            override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
                for (i in 0 until 600) emit(DictEntry("n$i", "x"))
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        val job = launch { importer.import("D", p, noFiles, false) {} }
        started.await()
        job.cancelAndJoin()
        assertEquals(0, count("dictionaries"))
        assertEquals(0, count("dict_entries"))
    }

    @Test fun importsRunOneAtATime() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var concurrent = 0
        var maxConcurrent = 0
        fun parser() = object : DictionaryParser {
            override val format = "fake"
            override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
                concurrent++; maxConcurrent = maxOf(maxConcurrent, concurrent)
                gate.await()
                concurrent--
                return ParsedInfo(null)
            }
        }
        val a = async { importer.import("A", parser(), noFiles, false) {} }
        val b = async(start = CoroutineStart.UNDISPATCHED) { importer.import("B", parser(), noFiles, false) {} }
        kotlinx.coroutines.yield()
        gate.complete(Unit)
        a.await(); b.await()
        assertEquals(1, maxConcurrent)
    }

    @Test fun cleanupDeletesIncompleteAndTheirEntries() = runBlocking {
        val bad = dao.insertDictionary(DictionaryEntity(name = "x\u0000importing-1", format = "f", entryCount = 0, importedAt = 1, complete = false))
        dao.insertEntries(listOf(DictEntryEntity(dictId = bad, key = "a", headword = "a", html = "h")))
        val ok = dao.insertDictionary(DictionaryEntity(name = "ok", format = "f", entryCount = 1, importedAt = 1, complete = true))
        dao.insertEntries(listOf(DictEntryEntity(dictId = ok, key = "a", headword = "a", html = "h")))
        dao.cleanupIncomplete()
        assertEquals(1, count("dictionaries"))
        assertEquals(1, count("dict_entries"))
    }

    @Test fun cancelAfterCommitKeepsFinishedDictionaryAndOldOneIsGone() = runBlocking {
        importer.import("D", FakeParser(listOf(DictEntry("alt", "old"))), noFiles, false) {}
        val oldId = dao.getByName("D")!!.id
        lateinit var job: kotlinx.coroutines.Job
        val cancelling = DictionaryImporter(db, dao, afterCommit = {
            job.cancel()
            kotlinx.coroutines.yield()
        })
        job = launch { cancelling.import("D", FakeParser(entries(3)), noFiles, true) {} }
        job.join()
        val d = dao.getByName("D")!!
        assertTrue(d.complete)
        assertEquals(3, d.entryCount)
        assertTrue(d.id != oldId)
        assertEquals(1, count("dictionaries"))
        assertEquals(3, count("dict_entries"))
    }

    @Test fun outOfMemoryLeavesNoRowAndReportsAMessage() = runBlocking {
        val p = object : DictionaryParser {
            override val format = "x"
            override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
                for (i in 0 until 600) emit(DictEntry("n$i", "x"))
                throw OutOfMemoryError("heap")
            }
        }
        assertEquals(ImportResult.Failed("Not enough memory to import this dictionary"), importer.import("D", p, noFiles, false) {})
        assertEquals(0, count("dictionaries"))
        assertEquals(0, count("dict_entries"))
    }

    @Test fun zeroEntriesFailsAndLeavesNothing() = runBlocking {
        val r = importer.import("D", FakeParser(emptyList()), noFiles, false) {}
        assertEquals(ImportResult.Failed("No entries found \u2014 check the file format"), r)
        assertEquals(0, count("dictionaries"))
        // A replace of zero entries must keep the installed one.
        importer.import("E", FakeParser(entries(2)), noFiles, false) {}
        assertTrue(importer.import("E", FakeParser(listOf(DictEntry("  ", "x"))), noFiles, true) {} is ImportResult.Failed)
        assertEquals(2, dao.getByName("E")!!.entryCount)
    }

    @Test fun blankHtmlEntriesAreSkippedAndHugeOnesTruncated() = runBlocking {
        val huge = "y".repeat((1 shl 20) + 500)
        val r = importer.import("D", FakeParser(listOf(DictEntry("a", "  "), DictEntry("b", "ok"), DictEntry("c", huge))), noFiles, false) {}
        assertEquals(2, (r as ImportResult.Success).entryCount)
        val id = dao.getByName("D")!!.id
        assertEquals(0, dao.entries(id, "a").size)
        val c = dao.entries(id, "c").single().html
        assertEquals((1 shl 20) + 1, c.length)
        assertTrue(c.endsWith("\u2026"))
    }

    @Test fun cleanupReturnsHowManyWereRemoved() = runBlocking {
        dao.insertDictionary(DictionaryEntity(name = "x\u00001", format = "f", entryCount = 0, importedAt = 1, complete = false))
        dao.insertDictionary(DictionaryEntity(name = "x\u00002", format = "f", entryCount = 0, importedAt = 1, complete = false))
        assertEquals(2, dao.cleanupIncomplete())
        assertEquals(0, dao.cleanupIncomplete())
    }

    @Test fun vacuumIsIssuedAfterReplaceCommits() = runBlocking {
        val seen = mutableListOf<String>()
        val spy = DictionaryImporter(db, dao, compactor = DbCompactor { seen += it })
        spy.import("D", FakeParser(entries(3)), noFiles, false) {}
        assertEquals(emptyList<String>(), seen)
        spy.import("D", FakeParser(entries(4)), noFiles, true) {}
        assertEquals(listOf("VACUUM"), seen)
    }

    /** Robolectric's SQLite reclaims pages by itself, so page counts can't show it; this checks the real statement runs and leaves a sound file. */
    @Test fun realVacuumRunsOnAFileDatabaseAfterDelete() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val fileDb = Room.databaseBuilder(ctx, AppDatabase::class.java, "vacuum-test.db").allowMainThreadQueries().build()
        try {
            val d = fileDb.dictDao()
            val imp = DictionaryImporter(fileDb, d)
            imp.import("D", FakeParser(List(2000) { DictEntry("w$it", "z".repeat(2000)) }), noFiles, false) {}
            d.deleteDictionary(d.getByName("D")!!.id)
            imp.compactor.vacuum()
            assertEquals(false, imp.compactor.busy.value)
            fileDb.openHelper.writableDatabase.query("PRAGMA integrity_check").use { it.moveToFirst(); assertEquals("ok", it.getString(0)) }
            assertTrue(imp.import("E", FakeParser(entries(3)), noFiles, false) {} is ImportResult.Success)
        } finally { fileDb.close(); ctx.deleteDatabase("vacuum-test.db") }
    }
}
