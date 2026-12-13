package app.vsmobile.dict.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ImportManagerTest {
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var manager: ImportManager

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        scope = CoroutineScope(Dispatchers.Default)
        manager = ImportManager(scope, DictionaryImporter(db, db.dictDao()))
    }

    @After fun tearDown() { scope.cancel(); db.close() }

    private fun await(what: String, cond: () -> Boolean) = runBlocking {
        try { withTimeout(10_000) { while (!cond()) delay(10) } } catch (e: Exception) { throw AssertionError("timeout: $what") }
    }

    private fun rows(): Int = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM dictionaries").use { it.moveToFirst(); it.getInt(0) }

    @Test fun secondImportWaitsWhileTheFirstRuns() {
        val a = GatedParser("A"); val b = GatedParser("B")
        manager.enqueue("A", a, noFiles, false)
        manager.enqueue("B", b, noFiles, false)
        runBlocking { a.started.await() }
        val jobs = manager.jobs.value
        assertEquals(listOf("A", "B"), jobs.map { it.name })
        assertEquals(listOf(true, false), jobs.map { it.running })
        assertFalse(b.started.isCompleted)
        a.gate.complete(Unit); b.gate.complete(Unit)
        await("both done") { manager.jobs.value.isEmpty() }
        assertEquals(2, rows())
    }

    @Test fun importsRunInEnqueueOrder() {
        val order = mutableListOf<String>()
        val parsers = List(4) { GatedParser("P$it", order).also { p -> p.gate.complete(Unit) } }
        parsers.forEachIndexed { i, p -> manager.enqueue("D$i", p, noFiles, false) }
        await("all done") { manager.jobs.value.isEmpty() && rows() == 4 }
        assertEquals(listOf("P0", "P1", "P2", "P3"), order)
    }

    @Test fun cancellingAQueuedJobRemovesItWithoutRunningIt() {
        val a = GatedParser("A"); val b = GatedParser("B").also { it.gate.complete(Unit) }
        manager.enqueue("A", a, noFiles, false)
        manager.enqueue("B", b, noFiles, false)
        runBlocking { a.started.await() }
        manager.cancel(manager.jobs.value.single { it.name == "B" }.id)
        assertEquals(listOf("A"), manager.jobs.value.map { it.name })
        a.gate.complete(Unit)
        await("A done") { manager.jobs.value.isEmpty() }
        assertFalse(b.started.isCompleted)
        assertNotNull(runBlocking { db.dictDao().getByName("A") })
        assertNull(runBlocking { db.dictDao().getByName("B") })
        assertEquals(1, rows())
    }

    @Test fun cancellingTheRunningJobLeavesNoRowAndTheNextOneRuns() {
        val a = GatedParser("A"); val b = GatedParser("B").also { it.gate.complete(Unit) }
        manager.enqueue("A", a, noFiles, false)
        manager.enqueue("B", b, noFiles, false)
        runBlocking { a.started.await() }
        manager.cancel(manager.jobs.value.first().id)
        await("B done") { manager.jobs.value.isEmpty() && rows() == 1 }
        assertNull(runBlocking { db.dictDao().getByName("A") })
        assertNotNull(runBlocking { db.dictDao().getByName("B") })
        assertNull(manager.message.value?.takeIf { "\"A\"" in it })
    }

    @Test fun successNotesAreAppendedToTheMessage() {
        val p = GatedParser("A", notes = listOf("The .mdd was not imported.")).also { it.gate.complete(Unit) }
        manager.enqueue("A", p, noFiles, false)
        await("message") { manager.message.value != null }
        assertEquals("Imported \"A\" (1 entries) The .mdd was not imported.", manager.message.value)
    }

    @Test fun clearMessageOnlyClearsWhatWasShown() {
        val p = GatedParser("A").also { it.gate.complete(Unit) }
        manager.enqueue("A", p, noFiles, false)
        await("message") { manager.message.value != null }
        manager.clearMessage("something older")
        assertTrue(manager.message.value != null)
        manager.clearMessage(manager.message.value!!)
        assertNull(manager.message.value)
    }

    @Test fun anyThrowableIsPostedNotSwallowed() {
        val p = object : DictionaryParser {
            override val format = "x"
            override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo = throw StackOverflowError()
        }
        manager.enqueue("S", p, noFiles, false)
        await("message") { manager.message.value != null }
        assertTrue(manager.message.value!!.startsWith("Import failed"))
        await("queue drained") { manager.jobs.value.isEmpty() }
        assertEquals(0, rows())
    }

    @Test fun postMessageIsSharedWithImportOutcomes() {
        manager.postMessage("An import was interrupted \u2014 please import it again")
        assertEquals("An import was interrupted \u2014 please import it again", manager.message.value)
    }
}
