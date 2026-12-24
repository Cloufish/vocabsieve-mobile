package app.vsmobile.freq

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class FrequencyListsTest {
    private lateinit var db: AppDatabase
    private var response: (String) -> StreamResponse = { StreamResponse(404, ByteArrayInputStream(ByteArray(0))) }
    private val urls = mutableListOf<String>()
    private lateinit var lists: FrequencyLists

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        lists = FrequencyLists(db, object : HttpStream {
            override suspend fun open(url: String, timeoutMs: Int): StreamResponse { urls += url; return response(url) }
        })
    }

    @After fun tearDown() = db.close()

    private fun text(s: String) = { ByteArrayInputStream(s.toByteArray()) }

    // ---- parser ----

    @Test fun parsesBomCrlfAndWordCountLines() {
        val out = parseFrequencyList(sequenceOf("\uFEFFich 5\r", "", "Ich 3", "das 2")).toList()
        assertEquals(listOf("ich", "das"), out)
    }

    @Test fun rankWordFilesTakeTheWord() {
        assertEquals(listOf("der", "die"), parseFrequencyList(sequenceOf("1 der", "2\tdie")).toList())
    }

    @Test fun handlesTabCsvSemicolonCommentsAndQuotes() {
        val lines = sequenceOf("# header", "der\t100", "die,90", "\"das\";80", "   ", "und 70")
        assertEquals(listOf("der", "die", "das", "und"), parseFrequencyList(lines).toList())
    }

    @Test fun aNumericWordWithACountIsKept() {
        assertEquals(listOf("1990"), parseFrequencyList(sequenceOf("1990 345")).toList())
    }

    @Test fun lowercasesWithRootLocaleAndKeepsFirstRank() {
        assertEquals(listOf("i", "a"), parseFrequencyList(sequenceOf("I 9", "a 8", "i 7")).toList())
    }

    // ---- import ----

    @Test fun importGivesRanksFromOne() = runBlocking {
        val r = lists.import("L", "de", text("ich 5\r\ndas 4\nund 3\n"))
        assertEquals(3, r.getOrThrow())
        assertEquals(1, lists.rank("L", "ich", emptyList(), false))
        assertEquals(3, lists.rank("L", "UND", emptyList(), false))
        val row = lists.lists().first().single()
        assertEquals("L", row.name); assertEquals("de", row.lang); assertEquals(3, row.words)
    }

    @Test fun emptyImportFailsAndLeavesNothing() = runBlocking {
        val r = lists.import("L", "de", text(""))
        assertEquals("Not a frequency list", r.exceptionOrNull()?.message)
        assertTrue(lists.lists().first().isEmpty())
        assertEquals(0, db.freqDao().wordCount())
    }

    @Test fun binaryImportFailsAndLeavesNothing() = runBlocking {
        val junk = ByteArray(2000) { if (it % 3 == 0) 0 else 0xC3.toByte() } // NULs and invalid UTF-8, no newline
        val bad = "a\u0000b\nc\u0000d\ne\u0000f\ng h\n"
        assertTrue(lists.import("B", "de") { ByteArrayInputStream(bad.toByteArray()) }.isFailure)
        assertTrue(lists.import("B", "de") { ByteArrayInputStream(junk) }.isFailure)
        assertTrue(lists.lists().first().isEmpty())
        assertEquals(0, db.freqDao().wordCount())
    }

    @Test fun importsMoreThanOneBatch() = runBlocking {
        val big = (1..12_000).joinToString("\n") { "w$it ${100000 - it}" }
        assertEquals(12_000, lists.import("Big", "de", text(big)).getOrThrow())
        assertEquals(12_000, lists.rank("Big", "w12000", emptyList(), false))
    }

    @Test fun reimportingAnExistingNameReplacesIt() = runBlocking {
        lists.import("L", "de", text("a\nb\n")).getOrThrow()
        lists.import("L", "de", text("c\n")).getOrThrow()
        assertEquals(1, lists.lists().first().size)
        assertNull(lists.rank("L", "a", emptyList(), false))
        assertEquals(1, lists.rank("L", "c", emptyList(), false))
    }

    @Test fun failedReimportKeepsTheOldList() = runBlocking {
        lists.import("L", "de", text("a\nb\n")).getOrThrow()
        assertTrue(lists.import("L", "de", text("")).isFailure)
        assertEquals(1, lists.rank("L", "a", emptyList(), false))
    }

    @Test fun deleteCascadesToWords() = runBlocking {
        lists.import("L", "de", text("a\nb\n")).getOrThrow()
        lists.delete(lists.lists().first().single().id)
        assertTrue(lists.lists().first().isEmpty())
        assertEquals(0, db.freqDao().wordCount())
    }


    @Test fun apostropheWordsKeepTheirApostrophe() {
        assertEquals(listOf("l'", "l"), parseFrequencyList(sequenceOf("l' 10", "l 5")).toList())
    }

    private fun endless(byte: Int, size: Int) = object : java.io.InputStream() {
        var left = size
        override fun read(): Int = if (left-- > 0) byte else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = minOf(len, left); java.util.Arrays.fill(b, off, off + n, byte.toByte()); left -= n; return n
        }
    }

    @Test fun fiveMegabytesWithoutANewlineFailsFast() = runBlocking {
        val r = lists.import("L", "de") { endless('a'.code, 5_000_000) }
        assertEquals("Not a frequency list", r.exceptionOrNull()?.message)
        assertTrue(lists.lists().first().isEmpty())
    }

    @Test fun nulBytesFailAndLeaveNothing() = runBlocking {
        val r = lists.import("L", "de") { endless(0, 5_000_000) }
        assertEquals("Not a frequency list", r.exceptionOrNull()?.message)
        assertTrue(lists.lists().first().isEmpty())
        assertEquals(0, db.freqDao().wordCount())
    }

    @Test fun mostlyBadLinesAfterTheFirstTwoHundredFail() = runBlocking {
        val text = (1..300).joinToString("\n") { if (it > 100) "ab\uFFFDc $it" else "w$it 1" }
        assertTrue(lists.import("L", "de", text(text)).isFailure)
        assertTrue(lists.lists().first().isEmpty())
    }

    // ---- rank ----

    @Test fun rankLemmatizesFirstOrLooksAtTheWord() = runBlocking {
        lists.import("L", "de", text("das\nhaus\nhäuser\n")).getOrThrow()
        assertEquals(2, lists.rank("L", "häuser", listOf("haus"), true))
        assertEquals(3, lists.rank("L", "häuser", listOf("haus"), false))
        assertNull(lists.rank("L", "xyz", listOf("haus2"), false))
        assertEquals(3, lists.rank("L", "häuser", listOf("unbekannt"), true)) // no lemma ranked: the word itself
        assertEquals(1, lists.rank("L", "Haus", listOf("das", "haus"), true)) // best of several lemmas
        assertNull(lists.rank("Missing", "haus", emptyList(), false))
    }

    // ---- download ----

    @Test fun download404SaysThereIsNoList() = runBlocking {
        val r = lists.download("xx")
        assertEquals("No list to download for this language; import one", r.exceptionOrNull()?.message)
        assertTrue(lists.lists().first().isEmpty())
    }

    @Test fun downloadStreamsTheFileIntoANamedList() = runBlocking {
        response = { StreamResponse(200, ByteArrayInputStream("ich 5890279\r\ndu 100\n".toByteArray())) }
        assertEquals(2, lists.download("de").getOrThrow())
        assertEquals("https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/de/de_50k.txt", urls.single())
        val row = lists.lists().first().single()
        assertEquals("German (FrequencyWords)", row.name); assertEquals("de", row.lang)
    }

    @Test fun downloadMapsChineseToZhCn() = runBlocking {
        response = { StreamResponse(200, ByteArrayInputStream("你 5\n".toByteArray())) }
        lists.download("zh").getOrThrow()
        assertTrue(urls.single().endsWith("/zh_cn/zh_cn_50k.txt"))
    }

    @Test fun downloadNetworkErrorIsAFailure() = runBlocking {
        response = { throw IOException("Connection refused") }
        assertTrue(lists.download("de").isFailure)
        assertTrue(lists.lists().first().isEmpty())
    }

    @Test fun aColumnTitleLineIsNotRanked() {
        assertEquals(listOf("der", "die"), parseFrequencyList(sequenceOf("word,count", "der,100", "die,90")).toList())
        assertEquals(listOf("le", "la"), parseFrequencyList(sequenceOf("Rank\tLemma\tFrequency", "1\tle\t5", "2\tla\t4")).toList())
        // A first word that isn't a column title stays, and only the first line can be one.
        assertEquals(listOf("haus", "word"), parseFrequencyList(sequenceOf("haus 5", "word 3")).toList())
        assertEquals(listOf("wort", "zeit"), parseFrequencyList(sequenceOf("wort", "zeit")).toList())
    }
}
