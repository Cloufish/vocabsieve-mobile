package app.vsmobile.ui.library

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.BookState
import app.vsmobile.data.BookStateRepository
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.HardcoverHttp
import app.vsmobile.hardcover.HardcoverStore
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.HttpReply
import app.vsmobile.library.Book
import app.vsmobile.library.Chapter
import app.vsmobile.library.CollectionRef
import app.vsmobile.library.LibraryRepository
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.settings.PlayerSettings
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LibraryScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = org.junit.rules.TemporaryFolder()
    private lateinit var file: File
    private lateinit var db: AppDatabase
    private lateinit var repo: LibraryRepository
    private lateinit var states: BookStateRepository
    private lateinit var vm: LibraryViewModel
    private val opened = mutableListOf<String>()

    private val ref = CollectionRef("root/Panem", "Die Tribute von Panem", null)
    private val panem = (1..3).map { Book("root/Panem/Band $it", "Band $it", chapters(), null, ref) }
    private val solo = Book("root/Solo", "Solo Buch", chapters(), null)

    private fun chapters() = listOf(Chapter("c", "content://none/c.mp3", null, TranscriptStatus.READY))

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        file = File.createTempFile("library-screen", ".preferences_pb").also { it.delete() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() {
        if (this::vm.isInitialized) vm.viewModelScope.cancel()
        db.close()
        file.delete()
        Dispatchers.resetMain()
    }

    private fun show(books: List<Book> = panem + solo, finished: List<Book> = emptyList(), started: List<Book> = emptyList(), tab: LibraryTab? = LibraryTab.ALL, listened: Long? = null, hardcover: Hardcover? = null, ratings: Map<String, Double> = emptyMap()) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val player = PlayerSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
        repo = LibraryRepository(ctx, player)
        states = BookStateRepository(db)
        runBlocking {
            for (b in finished) { states.savePosition(b.id, 0, "c", 0, 1f); states.setFinished(b.id, true) }
            for (b in started) states.savePosition(b.id, 0, "c", 1000, 1f)
        }
        vm = LibraryViewModel(repo, player, states, emptyFlow())
        rule.setContent { if (tab == null) LibraryScreen(vm, onOpenBook = { opened += it.id }, onMessage = {}, listenedTodayMs = listened, hardcover = hardcover, hardcoverRatings = ratings) else LibraryScreen(vm, onOpenBook = { opened += it.id }, onMessage = {}, initialTab = tab, listenedTodayMs = listened, dailyGoalMinutes = 30, hardcover = hardcover, hardcoverRatings = ratings) }
        rule.waitUntil(10_000) { vm.loaded.value }
        repo.publish(books)
        rule.waitUntil(10_000) { vm.books.value.isNotEmpty() && vm.states.value.size == finished.size + started.size }
    }

    private val resumed = mutableListOf<String>()

    /** The library as the app shows it: on Started, where the book listened to last comes first with the line it stopped at. */
    private fun showContinue(started: List<Book> = listOf(solo), line: String? = "Zwei.", books: List<Book> = panem + solo) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val player = PlayerSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
        repo = LibraryRepository(ctx, player)
        states = BookStateRepository(db)
        runBlocking { for (b in started) states.savePosition(b.id, 0, "Kapitel 2", 1000, 1f) }
        vm = LibraryViewModel(repo, player, states, emptyFlow())
        rule.setContent {
            LibraryScreen(vm, onOpenBook = { opened += it.id }, onMessage = {}, onResume = { resumed += it.id }, lastLine = { _, _ -> line })
        }
        rule.waitUntil(10_000) { vm.loaded.value }
        repo.publish(books)
        rule.waitUntil(10_000) { vm.books.value.isNotEmpty() && vm.states.value.size == started.size }
    }

    @Test fun startedBeginsWithTheBookToContinueAndTheLineItStoppedAt() {
        showContinue()
        rule.onNodeWithTag("continue").assertIsDisplayed()
        rule.onNodeWithTag("last-line", useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(hasText("Zwei.")).assertExists()
        rule.onNode(hasText("Kapitel 2")).assertExists()
        rule.onAllNodesWithText("Solo Buch").assertCountEquals(1) // not in the list below as well
    }

    @Test fun playContinuesTheBookAndTappingItOnlyOpensIt() {
        showContinue()
        rule.onNodeWithTag("continue-play").performClick()
        assertEquals(listOf("root/Solo"), resumed)
        assertEquals(emptyList<String>(), opened)
        rule.onNodeWithText("Solo Buch").performClick()
        assertEquals(listOf("root/Solo"), opened)
    }

    @Test fun withoutATranscriptThereIsNoLine() {
        showContinue(line = null)
        rule.onNodeWithTag("continue").assertIsDisplayed()
        rule.onAllNodesWithTag("last-line", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun onlyStartedHasTheBookToContinue() {
        showContinue()
        rule.onNodeWithText("All (4)").performClick()
        rule.onAllNodesWithTag("continue").assertCountEquals(0)
        rule.onNodeWithText("Solo Buch").assertIsDisplayed()
        rule.onNodeWithText("Started (1)").performClick()
        rule.runOnIdle { vm.setQuery("solo") }
        rule.onAllNodesWithTag("continue").assertCountEquals(0)
        rule.onNodeWithText("Solo Buch").assertIsDisplayed()
    }

    @Test fun theBookToContinueCanBeSelectedLikeTheOthers() {
        showContinue()
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        assertEquals(setOf("root/Solo"), vm.selection.value)
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("Select all").performClick()
        assertEquals(setOf("root/Solo"), vm.selection.value)
    }

    @Test fun withNothingStartedTheNewBooksAreOneTapAway() {
        showContinue(started = emptyList())
        rule.onNodeWithText("See new books").performClick()
        assertEquals(LibraryTab.NEW, vm.chosenTab.value)
    }

    private fun back() { rule.waitForIdle(); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }

    @Test fun theLibraryOpensOnTheStartedTab() {
        show(started = listOf(solo), tab = null)
        rule.onNodeWithText("Started (1)").assertIsSelected()
    }

    @Test fun theTabsRunNewStartedFinishedThenAll() {
        assertEquals(listOf("New", "Started", "Finished", "All"), LibraryTab.entries.map { it.label })
    }

    @Test fun thePickedTabIsKeptByTheLibraryViewModel() {
        show(started = listOf(solo), tab = null)
        rule.onNodeWithText("All (4)").performClick()
        rule.onNodeWithText("All (4)").assertIsSelected()
        assertEquals(LibraryTab.ALL, vm.chosenTab.value)
    }

    @Test fun aCollectionWithEveryBookFinishedIsGreyedOut() {
        show(finished = panem)
        rule.onNodeWithText("3 books · ✓ All finished").assertIsDisplayed()
        rule.onAllNodesWithTag("cover-dimmed", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test fun aCollectionWithSomeBooksLeftIsNotGreyedOut() {
        show(finished = listOf(panem[0], panem[1]))
        rule.onNodeWithText("3 books · 2 finished").assertIsDisplayed()
        rule.onAllNodesWithTag("cover-dimmed", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun listenedTodayShowsInsideAnOpenCollectionToo() {
        show(listened = 12 * 60_000L)
        rule.onNodeWithTag("listened-today", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Die Tribute von Panem").performClick()
        rule.onNodeWithText("Back").assertIsDisplayed()
        rule.onNodeWithTag("listened-today", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("daily-goal-progress", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun aCollectionRowShowsItsNameAndCounts() {
        show(finished = listOf(panem[0]))
        rule.onNodeWithText("Die Tribute von Panem").assertIsDisplayed()
        rule.onNodeWithText("3 books · 1 finished").assertIsDisplayed()
        rule.onNodeWithText("Solo Buch").assertIsDisplayed()
        rule.onAllNodesWithText("Band 1").assertCountEquals(0)
    }

    @Test fun tappingACollectionShowsItsBooksUnderAHeaderAndBackReturns() {
        show()
        rule.onNodeWithText("Die Tribute von Panem").performClick()
        rule.onNodeWithText("Band 1").assertIsDisplayed()
        rule.onNodeWithText("Band 3").assertIsDisplayed()
        rule.onAllNodesWithText("Solo Buch").assertCountEquals(0)
        rule.onNodeWithText("Die Tribute von Panem").assertIsDisplayed()
        rule.onNodeWithText("Back").performClick()
        rule.onNodeWithText("3 books", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Die Tribute von Panem").performClick()
        back()
        rule.onNodeWithText("3 books", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Solo Buch").assertIsDisplayed()
    }

    @Test fun aSearchListsTheMatchingCollectionFirstAndTappingItClosesTheSearchAndOpensIt() {
        show(finished = listOf(panem[0]))
        rule.runOnUiThread { vm.setQuery("panem") }
        rule.waitForIdle()
        rule.onNodeWithText("3 books · 1 finished").assertIsDisplayed()
        rule.onNodeWithText("Band 2").assertIsDisplayed()
        rule.onAllNodesWithText("Solo Buch").assertCountEquals(0)
        rule.onNodeWithText("3 books · 1 finished").performClick()
        rule.waitForIdle()
        assertEquals(null, vm.query.value)
        rule.onNodeWithText("Back").assertIsDisplayed()
        rule.onNodeWithText("Band 3").assertIsDisplayed()
        back()
        rule.onNodeWithText("Solo Buch").assertIsDisplayed()
    }

    @Test fun tappingABookInsideACollectionOpensIt() {
        show()
        rule.onNodeWithText("Die Tribute von Panem").performClick()
        rule.onNodeWithText("Band 2").performClick()
        assertEquals(listOf(panem[1].id), opened)
    }

    @Test fun theStarSwitchesItsDescriptionAndTheBookMovesToTheTop() {
        show(books = listOf(Book("root/A", "Apfel", chapters(), null), Book("root/Z", "Zebra", chapters(), null)))
        rule.onAllNodesWithContentDescription("Add to favourites").assertCountEquals(2)
        rule.onAllNodesWithContentDescription("Add to favourites")[1].performClick()
        rule.waitUntil(10_000) { vm.favourites.value == setOf("root/Z") }
        rule.onNodeWithContentDescription("Remove from favourites").assertIsDisplayed()
        rule.onNodeWithText("Favourites").assertIsDisplayed()
        rule.onNodeWithText("Other books").assertIsDisplayed()
        val titles = rule.onAllNodes(SemanticsMatcher("title") { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Zebra" || it.text == "Apfel" } == true
        }).fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].map { it.text }.first { it == "Zebra" || it == "Apfel" } }
        assertEquals(listOf("Zebra", "Apfel"), titles)
        rule.onNodeWithContentDescription("Remove from favourites").performClick()
        rule.waitUntil(10_000) { vm.favourites.value.isEmpty() }
        rule.onAllNodesWithContentDescription("Add to favourites").assertCountEquals(2)
        rule.onAllNodesWithText("Favourites").assertCountEquals(0)
    }

    @Test fun theHeadingsAreHeadings() {
        show(books = listOf(Book("root/A", "Apfel", chapters(), null)))
        rule.onAllNodesWithContentDescription("Add to favourites").onFirst().performClick()
        rule.waitUntil(10_000) { vm.favourites.value.isNotEmpty() }
        rule.onNode(hasText("Favourites") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()
    }

    @Test fun onStartedABookFromACollectionIsListedDirectlyWithTheCollectionName() {
        show(started = listOf(panem[1]))
        rule.onNodeWithText("Started (1)").performClick()
        rule.onNodeWithText("Band 2").assertIsDisplayed()
        rule.onNodeWithText("Die Tribute von Panem").assertIsDisplayed()
        rule.onAllNodesWithText("3 books", substring = true).assertCountEquals(0)
    }

    @Test fun selectionModeOffersBothFavouriteActionsAndHidesTheStars() {
        show()
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("1 selected").assertIsDisplayed()
        rule.onNodeWithText("Add to favourites").assertIsDisplayed()
        rule.onNodeWithText("Remove from favourites").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Add to favourites").assertCountEquals(0)
        rule.onNodeWithText("Add to favourites").performClick()
        rule.waitUntil(10_000) { vm.favourites.value == setOf(solo.id) }
        rule.onAllNodesWithText("1 selected").assertCountEquals(0)
    }

    @Test fun tappingACollectionWhileSelectingSelectsItsBooksAndBackClearsSelectionFirst() {
        show()
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("Die Tribute von Panem").performClick()
        rule.onNodeWithText("4 selected").assertIsDisplayed()
        back()
        rule.onAllNodesWithText("4 selected").assertCountEquals(0)
        rule.onNodeWithText("Die Tribute von Panem").assertIsDisplayed()
    }

    private fun buecher(n: Int = 51) = (1..n).map { Book("root/Buch $it", "Buch $it", chapters(), null) }
    private fun star(id: String, on: Boolean = true) { rule.runOnUiThread { vm.setFavourite(id, on) }; rule.waitUntil(10_000) { (id in vm.favourites.value) == on }; rule.waitForIdle() }

    @Test fun starringABookFarDownStillShowsTheFavouritesSectionAtTheTop() {
        show(books = buecher())
        star("root/Buch 40")
        rule.onNode(hasText("Favourites") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()
        rule.onNodeWithText("Buch 40").assertIsDisplayed()
    }

    @Test fun starringWhileScrolledDoesNotJumpToTheTop() {
        show(books = buecher())
        rule.onNodeWithTag("library-list").performScrollToIndex(37)
        star("root/Buch 38"); star("root/Buch 39"); star("root/Buch 37")
        rule.onAllNodesWithText("Buch 1").assertCountEquals(0)
        rule.onAllNodesWithText("Buch 2").assertCountEquals(0)
    }

    @Test fun starringInsideACollectionAndGoingBackShowsTheNewFavouriteAtTheTop() {
        val anfang = CollectionRef("root/Anfang", "Anfang", null)
        show(books = buecher() + (1..3).map { Book("root/Anfang/Teil $it", "Teil $it", chapters(), null, anfang) })
        rule.onNodeWithText("Anfang").performClick()
        star("root/Anfang/Teil 3")
        back()
        rule.onNodeWithText("Teil 3").assertIsDisplayed()
        rule.onNode(hasText("Favourites") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()
    }

    @Test fun theHeadersBackClearsTheSelectionBeforeItClosesTheCollection() {
        show()
        rule.onNodeWithText("Die Tribute von Panem").performClick()
        rule.onNodeWithText(panem[0].title).performTouchInput { longClick() }
        rule.onNodeWithText("Back").performClick()
        rule.waitForIdle()
        assertEquals(emptySet<String>(), vm.selection.value)
        rule.onNodeWithText(panem[0].title).assertIsDisplayed()
        rule.onNodeWithText("Back").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Solo Buch").assertIsDisplayed()
    }

    @Test fun closingACollectionReturnsToTheSameScrollPosition() {
        show(books = buecher() + panem)
        rule.onNodeWithTag("library-list").performScrollToNode(hasText("Die Tribute von Panem"))
        rule.onNodeWithText("Die Tribute von Panem").performClick()
        back()
        rule.onNodeWithText("Die Tribute von Panem").assertIsDisplayed()
        rule.onAllNodesWithText("Buch 1").assertCountEquals(0)
    }

    @Test fun theMainScrollPositionSurvivesARotation() {
        val restoration = StateRestorationTester(rule)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val player = PlayerSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
        repo = LibraryRepository(ctx, player)
        vm = LibraryViewModel(repo, player, BookStateRepository(db), emptyFlow())
        restoration.setContent { LibraryScreen(vm, onOpenBook = {}, onMessage = {}, initialTab = LibraryTab.ALL) }
        rule.waitUntil(10_000) { vm.loaded.value }
        repo.publish(buecher())
        rule.waitUntil(10_000) { vm.books.value.isNotEmpty() }
        rule.onNodeWithTag("library-list").performScrollToIndex(30)
        rule.onNodeWithText("Buch 31").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Buch 31").assertIsDisplayed()
    }

    @Test fun theOpenCollectionAndTheScrollPositionSurviveARotation() {
        val restoration = StateRestorationTester(rule)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val player = PlayerSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
        repo = LibraryRepository(ctx, player)
        vm = LibraryViewModel(repo, player, BookStateRepository(db), emptyFlow())
        val many = (1..40).map { Book("root/S/Teil $it", "Teil $it", chapters(), null, CollectionRef("root/S", "Serie", null)) }
        restoration.setContent { LibraryScreen(vm, onOpenBook = {}, onMessage = {}, initialTab = LibraryTab.ALL) }
        rule.waitUntil(10_000) { vm.loaded.value }
        repo.publish(many + solo)
        rule.waitUntil(10_000) { vm.books.value.isNotEmpty() }
        rule.onNodeWithText("Serie").performClick()
        rule.onNodeWithText("Teil 1").assertIsDisplayed()
        rule.onNodeWithTag("library-list").performScrollToIndex(30)
        rule.onNodeWithText("Teil 31").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Teil 31").assertIsDisplayed()
        rule.onAllNodesWithText("Solo Buch").assertCountEquals(0)
    }

    @Test fun anEbookRowSaysSoAndShowsTheShareRead() {
        val ebook = Book("root/Momo.epub", "Momo", emptyList(), null, epubUri = "content://x/Momo.epub")
        show(books = listOf(ebook), started = listOf(ebook))
        runBlocking { states.savePosition(ebook.id, 2, "Kapitel 3", 12, 0.5f) }
        rule.waitUntil(10_000) { vm.states.value[ebook.id]?.speed == 0.5f }
        rule.onNodeWithText("E-book").assertIsDisplayed()
        rule.onAllNodesWithTag("ebook-icon", useUnmergedTree = true).assertCountEquals(1)
        rule.onNodeWithText("50%").assertIsDisplayed()
        rule.onNodeWithText("Momo").performClick()
        assertEquals(listOf(ebook.id), opened)
    }

    @Test fun theNewTabGroupsCollectionsAndCountsTheWholeCollection() {
        show(started = listOf(panem[0]), tab = LibraryTab.NEW)
        rule.onNodeWithText("Die Tribute von Panem").assertIsDisplayed()
        rule.onNodeWithText("3 books").assertIsDisplayed()
        rule.onAllNodesWithText("Band 2").assertCountEquals(0)
        rule.onNodeWithText("Solo Buch").assertIsDisplayed()
    }

    private val hcBodies = java.util.Collections.synchronizedList(mutableListOf<String>())

    private fun fakeHardcover(): Hardcover {
        val http = object : HardcoverHttp {
            override suspend fun post(token: String, body: String): HttpReply {
                hcBodies += body
                return HttpReply(
                    200,
                    when {
                        "search(" in body -> """{"data":{"search":{"results":{"hits":[{"document":{"id":"5","title":"Solo Buch","rating":4.24,"ratings_count":31}}]}}}}"""
                        "goals(" in body -> """{"data":{"me":[{"goals":[{"goal":12,"progress":3,"metric":"book","start_date":"2000-01-01","end_date":"2100-12-31"}]}]}}"""
                        "books(where" in body -> """{"data":{"books":[{"id":5,"title":"Solo Buch","cached_tags":{"Genre":[{"tag":"Krimi"}]}}]}}"""
                        "insert_user_book" in body -> """{"data":{"insert_user_book":{"id":1,"error":null}}}"""
                        else -> """{"data":{"me":[{"user_books":[]}]}}"""
                    },
                )
            }
        }
        val store = object : HardcoverStore {
            override suspend fun chosen(bookId: String): HcBook? = null
            override suspend fun choose(bookId: String, book: HcBook) {}
        }
        return Hardcover(http, token = { "tok" }, store = store, cacheDir = tmp.root, pause = {})
    }

    @Test fun aBookShowsItsRatingOnHardcover() {
        show(books = listOf(solo), hardcover = fakeHardcover())
        rule.waitUntil(5_000) { rule.onAllNodesWithText("\u2605 4.2").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun oneSelectedBookCanBeRatedOnHardcover() {
        show(hardcover = fakeHardcover())
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("Rate on Hardcover").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Not this book?").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theReadingGoalOnHardcoverIsShown() {
        show(listened = 0L, hardcover = fakeHardcover())
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Hardcover goal: 3 of 12 books").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun oneSelectedBookShowsWhatHardcoverKnows() {
        show(hardcover = fakeHardcover())
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("About this book").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Krimi").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aStartedBookCanBeMarkedDidNotFinishAfterAsking() {
        show(started = listOf(solo), tab = LibraryTab.STARTED, hardcover = fakeHardcover())
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("Did not finish").performClick()
        rule.onNodeWithText("Mark it Did Not Finish on Hardcover?").assertExists()
        rule.onNodeWithText("Mark").performClick()
        rule.waitUntil(5_000) { hcBodies.any { "status_id: 5" in it } }
    }

    @Test fun ratingIsOfferedForOneBookAtATime() {
        show(hardcover = fakeHardcover())
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("Rate on Hardcover").assertExists()
        rule.onNodeWithText("Select all").performClick()
        rule.onNodeWithText("Rate on Hardcover").assertDoesNotExist()
    }

    @Test fun inTheFinishedTabABookNotRatedYetIsMarked() {
        show(finished = listOf(solo), tab = LibraryTab.FINISHED, hardcover = fakeHardcover())
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Not rated yet").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Not rated yet").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Not this book?").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun inTheFinishedTabARatedBookShowsTheRating() {
        show(finished = listOf(solo), tab = LibraryTab.FINISHED, hardcover = fakeHardcover(), ratings = mapOf(solo.id to 4.5))
        rule.onNodeWithText("Your rating: 4.5 \u2605").assertExists()
        rule.onNodeWithText("Not rated yet").assertDoesNotExist()
    }

    @Test fun withoutATokenNothingOfHardcoverShows() {
        show()
        rule.onNodeWithText("Solo Buch").performTouchInput { longClick() }
        rule.onNodeWithText("Rate on Hardcover").assertDoesNotExist()
        rule.onAllNodesWithText("\u2605", substring = true).assertCountEquals(0)
    }
}
