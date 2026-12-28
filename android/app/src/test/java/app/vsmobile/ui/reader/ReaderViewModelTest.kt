package app.vsmobile.ui.reader

import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.BookStateRepository
import app.vsmobile.epub.CONTAINER
import app.vsmobile.epub.parseEpub
import app.vsmobile.epub.sampleEpub
import app.vsmobile.epub.zipOf
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.library.Book
import app.vsmobile.transcript.WordSpan
import app.vsmobile.transcript.tokenize
import app.vsmobile.ui.player.TapDictionary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReaderViewModelTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: BookStateRepository
    private val vms = mutableListOf<ReaderViewModel>()
    private val book = Book("root/Prinz.epub", "Prinz", emptyList(), null, epubUri = "content://x/Prinz.epub")
    private var bytes = sampleEpub()
    private val forvoKey = MutableStateFlow("")
    private var opens = 0
    private var colouredCues: List<app.vsmobile.transcript.Cue>? = null

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = BookStateRepository(db)
        ReaderViewModel.bannerDismissed.value = false
        ReaderViewModel.forgetLastDoc()
    }

    @After fun tearDown() {
        vms.forEach { it.viewModelScope.cancel() }
        db.close()
        Dispatchers.resetMain()
        ReaderViewModel.bannerDismissed.value = false
        ReaderViewModel.forgetLastDoc()
    }

    private suspend fun waitUntil(cond: suspend () -> Boolean) = withTimeout(10_000) { while (!cond()) delay(5) }

    private suspend fun vm(dict: TapDictionary = TapDictionary("de") { false }): ReaderViewModel {
        val vm = ReaderViewModel(
            book.id,
            ReaderDeps(
                books = MutableStateFlow(listOf(book)),
                loaded = MutableStateFlow(true),
                ensureLoaded = {},
                open = { opens++; bytes.inputStream() },
                withCover = { it },
                bookStates = repo,
                forvoKey = forvoKey,
                wordColours = { colouredCues = it; flowOf(null) },
                tapDictionary = { dict },
                io = Dispatchers.Unconfined,
            ),
        )
        vms += vm
        waitUntil { vm.doc.value != ReaderUi.Loading }
        return vm
    }

    @Test fun opensAtTheStartAndSavesTheScrolledPositionWithTheShareRead() = runBlocking {
        val vm = vm()
        assertTrue(vm.doc.value is ReaderUi.Ready)
        assertEquals(ReaderPosition(0, 0, 1), vm.position.value)
        vm.onScrolled(0, 2)
        waitUntil { repo.load(book.id)?.positionMs == 2L }
        val s = repo.load(book.id)!!
        assertEquals(0, s.chapterIndex)
        assertEquals("Erstes Kapitel", s.chapterName)
        // Four paragraphs in chapter 1, one in chapter 2: two of five lie before.
        assertEquals(0.4f, s.speed, 0.001f)
        assertFalse(s.finished)
    }

    @Test fun openingTheSameBookAgainReadsTheFileOnce() = runBlocking {
        vm()
        val first = opens
        val again = vm()
        assertTrue(again.doc.value is ReaderUi.Ready)
        assertEquals(first, opens)
    }

    @Test fun reopeningReturnsToTheSavedChapterAndParagraphFindingTheChapterByTitle() = runBlocking {
        repo.savePosition(book.id, 7, "Erstes Kapitel", 3, 0.6f)
        assertEquals(ReaderPosition(0, 3, 1), vm().position.value)
        repo.savePosition(book.id, 1, "Gone", 99, 0.9f)
        // An unknown title falls back to the index; the paragraph is clamped to the chapter.
        assertEquals(ReaderPosition(1, 0, 1), vm().position.value)
    }

    @Test fun aProtectedOrBrokenFileShowsAMessage() = runBlocking {
        bytes = zipOf(
            "META-INF/container.xml" to CONTAINER,
            "META-INF/encryption.xml" to """<encryption><CipherReference URI="OEBPS/a.html"/></encryption>""",
            "OEBPS/content.opf" to """<package><manifest><item id="a" href="a.html"/></manifest><spine><itemref idref="a"/></spine></package>""",
            "OEBPS/a.html" to "garbage",
        )
        assertEquals(ReaderUi.Failed("This book is protected (DRM) and can't be opened"), vm().doc.value)
        bytes = "plain text".toByteArray()
        val failed = vm().doc.value as ReaderUi.Failed
        assertTrue(failed.message, failed.message.startsWith("This file isn't a readable EPUB"))
    }

    @Test fun reachingTheEndOfTheBookFinishesIt() = runBlocking {
        val vm = vm()
        assertTrue(repo.load(book.id)?.finished != true)
        vm.onReachedEnd()
        waitUntil { repo.load(book.id)?.finished == true }
    }

    @Test fun tappingAWordOpensABookCardForItsSentence() = runBlocking {
        val vm = vm()
        val para = "Als ich sechs Jahre alt war, sah ich einmal ein prächtiges Bild."
        val t = tokenize(para).indexOfFirst { it.text == "sechs" }
        vm.onWordTap(0, 1, t, "sechs")
        waitUntil { vm.mining.value != null }
        val r = vm.mining.value!!.request
        assertEquals(para, r.sentence)
        assertEquals("sechs", r.selection)
        assertEquals(8, r.selectionStart)
        assertTrue(r.textOnly)
        assertEquals(book.id, r.book.id)
        vm.dismissMining()
        assertNull(vm.mining.value)
    }

    @Test fun scrollingIntoTheNextChapterMovesThePositionAndATapThereUsesThatChapter() = runBlocking {
        val vm = vm()
        vm.onScrolled(1, 0)
        assertEquals(ReaderPosition(1, 0, 1), vm.position.value)
        waitUntil { repo.load(book.id)?.chapterIndex == 1 }
        assertEquals("Zweites Kapitel", repo.load(book.id)!!.chapterName)
        vm.onScrolled(0, 3)
        vm.onWordTap(1, 0, 0, "Ich")
        waitUntil { vm.mining.value != null }
        assertEquals("Ich", vm.mining.value!!.request.selection)
        assertEquals("Ich habe also die Zeichnung gezeigt & gefragt.", vm.mining.value!!.request.sentence)
    }

    @Test fun wordColoursCoverTheWholeBook() = runBlocking {
        val vm = vm()
        val job = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined).launch { vm.wordColours.collect {} }
        try {
            waitUntil { colouredCues != null }
            val texts = colouredCues!!.map { it.text }
            assertEquals(5, texts.size)
            assertTrue(texts.toString(), "Ich habe also die Zeichnung gezeigt & gefragt." in texts)
        } finally {
            job.cancel()
        }
    }

    @Test fun aSelectionTakesItsWordsFromTheParagraph() = runBlocking {
        val vm = vm()
        vm.onSelection(0, WordSpan(2, 2, 3))
        waitUntil { vm.mining.value != null }
        assertEquals("eine Riesenschlange", vm.mining.value!!.request.selection)
        assertEquals("Es stellte eine Riesenschlange dar.", vm.mining.value!!.request.sentence)
    }

    @Test fun aCjkTapSelectsTheLongestDictionaryMatch() = runBlocking {
        bytes = zipOf(
            "META-INF/container.xml" to CONTAINER,
            "OEBPS/content.opf" to """<package><manifest><item id="a" href="a.html"/></manifest><spine><itemref idref="a"/></spine></package>""",
            "OEBPS/a.html" to "<p>私は日本語を勉強します。</p>",
        )
        val vm = vm(TapDictionary("ja") { it == "日本語" || it == "日本" })
        val tokens = tokenize("私は日本語を勉強します。", TokenizerMode.CJK)
        vm.onWordTap(0, 0, tokens.indexOfFirst { it.text == "日" }, "日", TokenizerMode.CJK)
        waitUntil { vm.mining.value != null }
        assertEquals("日本語", vm.mining.value!!.request.selection)
        assertEquals(2, vm.mining.value!!.request.selectionStart)
    }

    @Test fun bookmarksSaveTheParagraphAndOpenThere() = runBlocking {
        val vm = vm()
        vm.onScrolled(0, 2)
        vm.addBookmark()
        waitUntil { repo.bookmarks(book.id).first().isNotEmpty() }
        val b = repo.bookmarks(book.id).first().single()
        assertEquals(2L, b.positionMs)
        assertEquals("Erstes Kapitel", b.chapterName)
        assertEquals("Es stellte eine Riesenschlange dar.", b.cueText)
        vm.goTo(1)
        vm.openBookmark(b)
        assertEquals(ReaderPosition(0, 2, 3), vm.position.value)
    }

    @Test fun theForvoBannerShowsWithoutAKeyUntilDismissed(): Unit = runBlocking {
        val vm = vm()
        withTimeout(5_000) { vm.forvoBanner.first { it } }
        forvoKey.value = "key"
        withTimeout(5_000) { vm.forvoBanner.first { !it } }
        forvoKey.value = ""
        withTimeout(5_000) { vm.forvoBanner.first { it } }
        vm.dismissForvoBanner()
        withTimeout(5_000) { vm.forvoBanner.first { !it } }
    }

    @Test fun findInBookSearchesEveryChapterIgnoringCaseAndAccents() {
        val doc = parseEpub { sampleEpub().inputStream() }
        assertEquals(listOf(BookHit(0, 1, doc.chapters[0].paragraphs[1])), findInBook(doc, "PRACHTIGES"))
        assertEquals(listOf(0 to 1, 1 to 0), findInBook(doc, "ich").map { it.chapter to it.paragraph })
        assertEquals(1, findInBook(doc, "ich", limit = 1).size)
        assertTrue(findInBook(doc, "  ").isEmpty())
    }

    @Test fun readFractionCountsParagraphsBefore() {
        val doc = parseEpub { sampleEpub().inputStream() }
        assertEquals(0f, readFraction(doc, 0, 0))
        assertEquals(0.8f, readFraction(doc, 1, 0), 0.001f)
    }

    @Test fun snippetsCutLongParagraphsAroundTheMatch() {
        val long = "a".repeat(300) + " Ziel " + "b".repeat(300)
        val s = snippet(long, "ziel", radius = 10)
        assertEquals("\u2026" + "a".repeat(9) + " Ziel " + "b".repeat(9) + "\u2026", s)
        assertEquals("kurz", snippet("kurz", "x"))
    }

    @Test fun bookmarkSubtitleCountsParagraphsFromOne() {
        assertEquals("Erstes Kapitel \u00B7 paragraph 3", bookmarkSubtitle("Erstes Kapitel", 2))
    }
}
