package app.vsmobile.ui.settings

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.dict.local.DbCompactor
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

    @Test fun importFreqNamesTheListAfterTheFileAndDeleteNotifies() = runBlocking {
        val fl = app.vsmobile.freq.FrequencyLists(db, object : app.vsmobile.freq.HttpStream {
            override suspend fun open(url: String, timeoutMs: Int) = throw java.io.IOException("offline")
        })
        val deleted = mutableListOf<String>()
        val v = LocalResourcesViewModel(vm.manager, db.dictDao(), BUILT_IN_NAMES, frequencyLists = fl, activeLang = { "fr" }, onFreqDeleted = { deleted += it })
        v.importFreq(PickedFile("my.words.txt") { ByteArrayInputStream("le 5\nla 4\n".toByteArray()) })
        val row = v.freqLists.first().single()
        assertEquals("my.words", row.name); assertEquals("fr", row.lang); assertEquals(2, row.words)
        assertEquals("Imported 2 words", v.freqMessage.value)
        v.importFreq(PickedFile("empty.txt") { ByteArrayInputStream(ByteArray(0)) })
        assertEquals("Not a frequency list", v.freqMessage.value)
        assertEquals(1, v.freqLists.first().size)
        v.deleteFreq(row)
        assertEquals(listOf("my.words"), deleted)
        assertTrue(v.freqLists.first().isEmpty())
    }

    @Test fun conjugationsPickedAmongDictionariesAreImportedAsRules() = runBlocking<Unit> {
        val dir = java.nio.file.Files.createTempDirectory("conj").toFile()
        val c = app.vsmobile.lang.Conjugations(dir)
        val v = LocalResourcesViewModel(vm.manager, db.dictDao(), BUILT_IN_NAMES, activeLang = { "de" }, conjugations = c)
        assertEquals(null, v.conjugationRules.first())
        val file = PickedFile("conjugations.json") { ByteArrayInputStream("[{\"inflected\": \"te\", \"dict\": [\"en\"]}]".toByteArray()) }
        v.onPicked(listOf(file))
        assertEquals(null, v.dialog.value)
        assertEquals("Imported 1 rule", v.conjugationMessage.value)
        assertEquals(1, v.conjugationRules.first())
        v.onPicked(listOf(file, PickedFile("my.csv") { ByteArrayInputStream("a,b\n".toByteArray()) }))
        assertEquals(listOf("my.csv"), v.dialog.value!!.rows.flatMap { it.plan.files })
        dir.deleteRecursively()
    }

    private fun plan(name: String, entries: List<DictEntry> = listOf(DictEntry("a", "<p>x</p>")), failAt: Int = -1) =
        ImportPlan("fake", { FakeParser(entries, failAt) }, listOf("$name.txt"), name)

    private fun picked(name: String) = PickedFile("$name.txt") { ByteArrayInputStream(ByteArray(0)) }

    private fun open(name: String, entries: List<DictEntry> = listOf(DictEntry("a", "<p>x</p>")), failAt: Int = -1) {
        vm.showDialog(listOf(plan(name, entries, failAt)), listOf(picked(name)), skipped = emptyList())
    }

    private fun waitFor(what: String, cond: suspend () -> Boolean) = runBlocking {
        try { withTimeout(10_000) { while (!cond()) delay(20) } } catch (e: Exception) { throw AssertionError("timeout: $what") }
    }

    @Test fun aDownloadedDictionaryOpensTheImportDialog() = runBlocking<Unit> {
        val d = app.vsmobile.dict.download.DownloadableDict("W", "wty", "https://x/wty-de-en.zip", "wty-de-en.zip", 4)
        val http = object : app.vsmobile.freq.HttpStream {
            override suspend fun open(url: String, timeoutMs: Int) = app.vsmobile.freq.StreamResponse(200, java.io.ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)))
        }
        val dir = java.nio.file.Files.createTempDirectory("dl").toFile()
        val v = LocalResourcesViewModel(vm.manager, db.dictDao(), BUILT_IN_NAMES, downloader = app.vsmobile.dict.download.DictionaryDownloader(http, dir))
        v.download(d)
        assertEquals("yomitan", v.dialog.value!!.rows.single().plan.format)
        assertEquals(null, v.downloads.value.downloading)
        dir.deleteRecursively()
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

@RunWith(RobolectricTestRunner::class)
class LocalResourcesViewModelGroupsTest {
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vm: LocalResourcesViewModel
    private var g1 = listOf("duden", "Vicon_Ger_to_Eng_Dictionary", "Installed")
    private var g2 = listOf("Google Translate", "Dict Two")

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        scope = CoroutineScope(Dispatchers.Default)
        val manager = ImportManager(scope, DictionaryImporter(db, db.dictDao()))
        vm = LocalResourcesViewModel(manager, db.dictDao(), BUILT_IN_NAMES, groupNames = { g1 to g2 })
        runBlocking {
            val id = db.dictDao().insertDictionary(app.vsmobile.data.DictionaryEntity(name = "Installed", format = "f", entryCount = 0, importedAt = 1, complete = true))
            check(id > 0)
        }
    }

    @After fun tearDown() { scope.cancel(); db.close() }

    private fun pick(name: String) = PickedFile(name) { ByteArrayInputStream("{}".toByteArray()) }

    @Test fun fileNameMatchingAGroupNameIsPrefilledWithTheExactGroupName() {
        runBlocking { vm.onPicked(listOf(pick("VICON_ger_to_eng_dictionary.json"))) }
        assertEquals("Vicon_Ger_to_Eng_Dictionary", vm.dialog.value!!.rows.single().name)
        runBlocking { vm.onPicked(listOf(pick("dict two.json"))) }
        assertEquals("Dict Two", vm.dialog.value!!.rows.single().name)
    }

    @Test fun installedGroupNamesAreNotPrefilled() {
        runBlocking { vm.onPicked(listOf(pick("installed.json"))) }
        assertEquals("installed", vm.dialog.value!!.rows.single().name)
    }

    @Test fun hintListsNotInstalledGroup1Names() {
        runBlocking { vm.onPicked(listOf(pick("other.json"))) }
        assertEquals("Group 1 expects: duden, Vicon_Ger_to_Eng_Dictionary", vm.dialog.value!!.rows.single().hint)
        g1 = listOf("Installed")
        runBlocking { vm.onPicked(listOf(pick("other.json"))) }
        assertNull(vm.dialog.value!!.rows.single().hint)
    }

    @Test fun whitespaceInNamesIsCollapsed() {
        vm.showDialog(listOf(ImportPlan("fake", { FakeParser(listOf(DictEntry("a", "x"))) }, listOf("a.txt"), "n")), listOf(pick("a.txt")), emptyList())
        vm.setName(0, "  My \n\tDict   Two ")
        runBlocking { vm.confirm() }
        assertEquals("My Dict Two", runBlocking { vm.manager.jobs.value.single().name })
    }

    @Test fun deleteVacuums() {
        val seen = mutableListOf<String>()
        val dao = db.dictDao()
        val manager = ImportManager(scope, DictionaryImporter(db, dao, compactor = DbCompactor { seen += it }))
        val v = LocalResourcesViewModel(manager, dao, BUILT_IN_NAMES)
        val d = runBlocking { dao.getByName("Installed")!! }
        v.requestDelete(d)
        runBlocking { v.confirmDelete() }
        assertEquals(listOf("VACUUM"), seen)
    }

    @Test fun dictionariesOfOtherLanguagesAreHiddenAndUntaggedOnesCanBeTagged() = runBlocking<Unit> {
        val dao = db.dictDao()
        fun d(name: String, lang: String?) = app.vsmobile.data.DictionaryEntity(name = name, format = "Wty", entryCount = 1, importedAt = 1, complete = true, lang = lang)
        dao.insertDictionary(d("German", "de")); dao.insertDictionary(d("French", "fr")); val old = dao.insertDictionary(d("Old", null))
        val v = LocalResourcesViewModel(vm.manager, dao, BUILT_IN_NAMES, activeLang = { "fr" })
        assertEquals(listOf("French", "Installed", "Old"), v.shownDictionaries.first().map { it.name }.sorted())
        assertEquals(1, v.otherLanguageDictionaries.first())
        v.launchSetLanguage(v.shownDictionaries.first().single { it.id == old }, only = true)
        withTimeout(5_000) { while (dao.getByName("Old")?.lang != "fr") delay(10) }
        val german = LocalResourcesViewModel(vm.manager, dao, BUILT_IN_NAMES, activeLang = { "de" })
        assertEquals(listOf("German", "Installed"), german.shownDictionaries.first().map { it.name }.sorted())
        assertEquals(2, german.otherLanguageDictionaries.first())
        assertEquals(listOf("French", "Installed", "Old"), app.vsmobile.dict.local.dictionaryNamesFor(dao.observeComplete().first(), "fr").sorted())
        v.launchSetLanguage(dao.getByName("Old")!!, only = false)
        withTimeout(5_000) { while (dao.getByName("Old")?.lang != null) delay(10) }
        assertEquals(listOf("German", "Installed", "Old"), german.shownDictionaries.first().map { it.name }.sorted())
    }

    @Test fun freqListsOfOtherLanguagesAreHidden() = runBlocking<Unit> {
        val fl = app.vsmobile.freq.FrequencyLists(db, object : app.vsmobile.freq.HttpStream {
            override suspend fun open(url: String, timeoutMs: Int) = throw java.io.IOException("offline")
        })
        LocalResourcesViewModel(vm.manager, db.dictDao(), BUILT_IN_NAMES, frequencyLists = fl, activeLang = { "fr" })
            .importFreq(PickedFile("fr.txt") { ByteArrayInputStream("le 5\n".toByteArray()) })
        val german = LocalResourcesViewModel(vm.manager, db.dictDao(), BUILT_IN_NAMES, frequencyLists = fl, activeLang = { "de" })
        assertTrue(german.freqLists.first().isEmpty())
    }

    @Test fun importsAreTaggedWithTheProfileLanguage() = runBlocking<Unit> {
        val importer = DictionaryImporter(db, db.dictDao())
        importer.import("Tagged", FakeParser(listOf(DictEntry("a", "b"))), app.vsmobile.dict.local.noFiles, replace = false, lang = "fr") {}
        assertEquals("fr", db.dictDao().getByName("Tagged")?.lang)
    }
}
