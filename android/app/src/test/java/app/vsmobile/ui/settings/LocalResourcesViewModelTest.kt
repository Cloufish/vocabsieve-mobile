package app.vsmobile.ui.settings

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.dict.local.DictEntry
import app.vsmobile.dict.local.DictionaryImporter
import app.vsmobile.dict.local.FakeParser
import app.vsmobile.dict.local.GatedParser
import app.vsmobile.dict.local.ImportManager
import app.vsmobile.dict.local.ImportPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
class LocalResourcesViewModelTest {
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vm: LocalResourcesViewModel

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        scope = CoroutineScope(Dispatchers.Default)
        val manager = ImportManager(scope, DictionaryImporter(db, db.dictDao()))
        vm = LocalResourcesViewModel(manager, db.dictDao(), BUILT_IN_NAMES)
    }

    @After fun tearDown() { scope.cancel(); db.close() }

    private fun plan(name: String, entries: List<DictEntry> = listOf(DictEntry("a", "<p>x</p>")), failAt: Int = -1) =
        ImportPlan("fake", { FakeParser(entries, failAt) }, listOf("$name.txt"), name)

    private fun picked(name: String) = PickedFile("$name.txt") { ByteArrayInputStream(ByteArray(0)) }

    private fun open(name: String, entries: List<DictEntry> = listOf(DictEntry("a", "<p>x</p>")), failAt: Int = -1) {
        vm.showDialog(listOf(plan(name, entries, failAt)), listOf(picked(name)), skipped = emptyList())
    }

    private fun waitFor(what: String, cond: suspend () -> Boolean) = runBlocking {
        try { withTimeout(10_000) { while (!cond()) delay(20) } } catch (e: Exception) { throw AssertionError("timeout: $what") }
    }

    @Test fun builtInNameIsRefused() {
        open("Google Translate")
        runBlocking { vm.confirm() }
        assertEquals("That name is used by a built-in source", vm.dialog.value!!.rows.single().error)
        assertTrue(vm.manager.jobs.value.isEmpty())
    }

    @Test fun existingNameAsksToReplaceThenReplaces() {
        open("D")
        runBlocking { vm.confirm() }
        waitFor("first import") { db.dictDao().getByName("D") != null && vm.manager.message.value != null }
        vm.manager.clearMessage(vm.manager.message.value!!)
        open("D")
        runBlocking { vm.confirm() }
        assertEquals("Replace \"D\"?", vm.dialog.value!!.replacePrompt)
        assertEquals(1, runBlocking { db.dictDao().getByName("D")!!.entryCount })
        runBlocking { vm.confirmReplace() }
        assertNull(vm.dialog.value)
        waitFor("replace done") { vm.manager.message.value != null && vm.manager.jobs.value.isEmpty() }
        assertEquals("Imported \"D\" (1 entries)", vm.manager.message.value)
    }

    @Test fun failedImportShowsTheMessage() {
        open("Bad", entries = listOf(DictEntry("a", "x"), DictEntry("b", "y")), failAt = 1)
        runBlocking { vm.confirm() }
        waitFor("failure message") { vm.manager.message.value != null }
        assertEquals("Import failed: boom at 1", vm.manager.message.value)
        assertNull(runBlocking { db.dictDao().getByName("Bad") })
        assertNotNull(vm.manager)
    }

    @Test fun deleteRemovesTheDictionaryWithItsEntries() {
        open("D")
        runBlocking { vm.confirm() }
        waitFor("import") { db.dictDao().getByName("D") != null }
        val d = runBlocking { db.dictDao().getByName("D")!! }
        vm.requestDelete(d)
        assertEquals("Delete \"D\"?", vm.deletePrompt.value!!.let { "Delete \"${it.name}\"?" })
        runBlocking { vm.confirmDelete() }
        waitFor("delete") { db.dictDao().getByName("D") == null }
        assertEquals(0, runBlocking { db.dictDao().entries(d.id, "a").size })
    }

    @Test fun duplicateDisplayNamesAreSkippedNotDropped() {
        runBlocking { vm.onPicked(listOf(picked("a"), picked("A"))) }
        val d = vm.dialog.value!!
        assertEquals(1, d.rows.size)
        assertEquals(listOf("A.txt (duplicate name)"), d.skipped)
    }

    @Test fun dialogNamesComeFromThePeekedHeader() {
        val ifo = "StarDict's dict ifo file\nversion=2.4.2\nbookname=Peeked\n".toByteArray()
        runBlocking { vm.onPicked(listOf(PickedFile("x.ifo") { ByteArrayInputStream(ifo) })) }
        assertEquals("Peeked", vm.dialog.value!!.rows.single().name)
    }

    @Test fun doubleTapOnImportQueuesOnce() {
        val p = GatedParser("A")
        vm.showDialog(listOf(ImportPlan("gated", { p }, listOf("A.txt"), "A")), listOf(picked("A")), emptyList())
        runBlocking {
            val a = async(Dispatchers.Default) { vm.confirm() }
            val b = async(Dispatchers.Default) { vm.confirm() }
            a.await(); b.await()
        }
        assertEquals(1, vm.manager.jobs.value.size)
        p.gate.complete(Unit)
    }
}
