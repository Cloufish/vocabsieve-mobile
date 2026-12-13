package app.vsmobile.dict.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.DictDao
import app.vsmobile.data.DictEntryEntity
import app.vsmobile.data.DictionaryEntity
import app.vsmobile.data.cleanupIncomplete
import app.vsmobile.dict.Definition
import app.vsmobile.dict.DictionarySource
import app.vsmobile.dict.LookupLang
import app.vsmobile.dict.LookupResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocalDictionarySourceTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: DictDao

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        dao = db.dictDao()
    }

    @After fun tearDown() { db.close() }

    private suspend fun dict(name: String, complete: Boolean = true, vararg e: Pair<String, String>): Long {
        val id = dao.insertDictionary(DictionaryEntity(name = name, format = "f", entryCount = e.size, importedAt = 1, complete = complete))
        dao.insertEntries(e.map { DictEntryEntity(dictId = id, key = it.first.trim().lowercase(), headword = it.first, html = it.second) })
        return id
    }

    @Test fun combinesSameKeyInInsertionOrder() = runBlocking {
        val id = dict("D", true, "Bank" to "<p>bench</p>", "bank" to "<p>bank</p>", "Tisch" to "t")
        val r = LocalDictionarySource("D", id, dao).lookup("bank", LookupLang("de", "en"))
        assertEquals(LookupResult.Found("D", listOf(Definition("Bank", "<div><p>bench</p></div><hr><div><p>bank</p></div>"))), r)
    }

    @Test fun notFound() = runBlocking {
        val id = dict("D", true, "Bank" to "x")
        assertEquals(LookupResult.NotFound("D"), LocalDictionarySource("D", id, dao).lookup("zzz", LookupLang("de", "en")))
    }

    @Test fun onlyOwnDictionary() = runBlocking {
        val a = dict("A", true, "bank" to "a")
        dict("B", true, "bank" to "b")
        val r = LocalDictionarySource("A", a, dao).lookup("Bank", LookupLang("de", "en")) as LookupResult.Found
        assertEquals("a", r.definitions.single().html)
    }

    @Test fun cascadeDeleteWorksWithForeignKeysOn() = runBlocking {
        val id = dict("D", true, "bank" to "a")
        dao.deleteDictionary(id)
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM dict_entries").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.openHelper.readableDatabase.query("PRAGMA foreign_keys").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    private class Fake(override val name: String) : DictionarySource {
        override suspend fun lookup(term: String, lang: LookupLang): LookupResult = LookupResult.NotFound(name)
    }

    @Test fun registryReflectsCompletenessAndDeletes() = runBlocking {
        val reg = DictionaryRegistry(listOf(Fake("Wiktionary (English)")), dao)
        assertEquals(setOf("Wiktionary (English)"), reg.sources().keys)
        dict("Inc", false, "bank" to "x")
        assertTrue("Inc" !in reg.sources())
        val id = dict("Duden", true, "bank" to "x")
        val s = reg.sources()
        assertTrue(s["Duden"] is LocalDictionarySource)
        assertTrue(s["Duden"]!!.lookup("bank", LookupLang("de", "en")) is LookupResult.Found)
        dao.deleteDictionary(id)
        assertTrue("Duden" !in reg.sources())
        assertEquals(emptyList<String>(), reg.installed.first().map { it.name })
    }

    @Test fun builtInsWinNameClashes() = runBlocking {
        dict("Wiktionary (English)", true, "bank" to "x")
        val reg = DictionaryRegistry(listOf(Fake("Wiktionary (English)")), dao)
        assertTrue(reg.sources().getValue("Wiktionary (English)") is Fake)
    }

    @Test fun hasKeyLooksOnlyInTheGivenDictionaries() = runBlocking {
        val a = dict("A", true, "学习" to "x", "Bank" to "y")
        val b = dict("B", true, "中文" to "z")
        assertTrue(dao.hasKey(listOf(a), "学习"))
        assertTrue(dao.hasKey(listOf(a), "bank"))
        assertTrue(!dao.hasKey(listOf(a), "中文"))
        assertTrue(dao.hasKey(listOf(a, b), "中文"))
        assertTrue(!dao.hasKey(emptyList(), "学习"))
    }

    @Test fun localIdsResolveOnlyCompleteImportedDictionariesByName() = runBlocking {
        val reg = DictionaryRegistry(listOf(Fake("Wiktionary (English)")), dao)
        val duden = dict("Duden", true, "bank" to "x")
        dict("Inc", false, "bank" to "x")
        dict("Wiktionary (English)", true, "bank" to "x") // shadowed by the built-in
        val cedict = dict("CEDICT", true, "中文" to "x")
        assertEquals(listOf(duden, cedict), reg.localIds(listOf("Duden", "Inc", "Wiktionary (English)", "Google Translate", "CEDICT", "Duden")))
    }

    @Test fun combinedPartsStaySeparateInPlainText() = runBlocking {
        val id = dict("D", true, "bank" to "bench", "bank" to "money")
        val r = LocalDictionarySource("D", id, dao).lookup("bank", LookupLang("de", "en")) as LookupResult.Found
        assertEquals("bench\nmoney", app.vsmobile.dict.htmlToPlain(r.definitions.single().html))
    }

    @Test fun readFailureIsUnavailableNotACrash() = runBlocking {
        val broken = object : DictDao by dao {
            override suspend fun entries(dictId: Long, key: String): List<DictEntryEntity> = throw android.database.sqlite.SQLiteException("disk")
        }
        assertEquals(LookupResult.Unavailable("D", "Dictionary read failed"), LocalDictionarySource("D", 1, broken).lookup("bank", LookupLang("de", "en")))
    }
}
