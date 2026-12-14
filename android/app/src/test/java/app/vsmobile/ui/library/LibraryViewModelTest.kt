package app.vsmobile.ui.library

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.Book
import app.vsmobile.library.CollectionRef
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LibraryViewModelTest {
    private lateinit var file: File
    private lateinit var db: AppDatabase
    private lateinit var repo: LibraryRepository
    private lateinit var vm: LibraryViewModel
    private val profile = MutableStateFlow("1")

    private val ref = CollectionRef("root/Panem", "Die Tribute von Panem", null)
    private val panem = (1..3).map { Book("root/Panem/Band $it", "Band $it", emptyList(), null, ref) }
    private val solo = Book("root/Solo", "Solo", emptyList(), null)

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        file = File.createTempFile("library-vm", ".preferences_pb").also { it.delete() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() {
        if (this::vm.isInitialized) vm.viewModelScope.cancel()
        db.close()
        file.delete()
        Dispatchers.resetMain()
    }

    private suspend fun waitUntil(cond: () -> Boolean) = withTimeout(10_000) { while (!cond()) delay(5) }

    private suspend fun makeVm(books: List<Book> = panem + solo): LibraryViewModel {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        val player = PlayerSettings(ds)
        repo = LibraryRepository(ctx, player)
        vm = LibraryViewModel(repo, player, BookStateRepository(db), profile)
        waitUntil { vm.loaded.value }
        repo.publish(books)
        return vm
    }

    @Test fun anOpenCollectionClosesForGoodWhenARescanLeavesOneBook() = runBlocking {
        val vm = makeVm()
        vm.openCollection(ref.id)
        waitUntil { vm.openCollection.value != null }
        assertEquals(listOf("Band 1", "Band 2", "Band 3"), vm.openCollection.value!!.books.map { it.title })
        repo.publish(listOf(panem[0].copy(collection = null), solo))
        waitUntil { vm.openCollection.value == null }
        repo.publish(panem + solo) // the collection is back, but the user has left it
        delay(100)
        assertNull(vm.openCollection.value)
    }

    @Test fun aProfileSwitchClosesTheCollection() = runBlocking {
        val vm = makeVm()
        vm.openCollection(ref.id)
        waitUntil { vm.openCollection.value != null }
        profile.value = "2"
        waitUntil { vm.openCollection.value == null }
    }

    @Test fun openingTheSearchClosesTheCollectionAndOpeningACollectionClosesTheSearch() = runBlocking {
        val vm = makeVm()
        vm.openCollection(ref.id)
        waitUntil { vm.openCollection.value != null }
        vm.setQuery("")
        waitUntil { vm.openCollection.value == null }
        vm.setQuery("panem")
        vm.openCollection(ref.id)
        waitUntil { vm.openCollection.value != null }
        assertNull(vm.query.value)
        vm.closeCollection()
        waitUntil { vm.openCollection.value == null }
    }

    @Test fun selectedBooksThatLeaveTheLibraryLeaveTheSelection() = runBlocking {
        val vm = makeVm()
        vm.toggleSelection(panem[0].id); vm.toggleSelection(solo.id)
        repo.publish(panem)
        waitUntil { vm.selection.value == setOf(panem[0].id) }
    }

    @Test fun theSelectionIsClearedWhenTheSearchOpensChangesOrCloses() = runBlocking {
        val vm = makeVm()
        vm.toggleSelection(solo.id)
        vm.setQuery("")
        assertEquals(emptySet<String>(), vm.selection.value)
        vm.toggleSelection(solo.id)
        vm.setQuery("so")
        assertEquals(emptySet<String>(), vm.selection.value)
        vm.toggleSelection(solo.id)
        vm.setQuery("so")
        assertEquals(setOf(solo.id), vm.selection.value)
        vm.setQuery(null)
        assertEquals(emptySet<String>(), vm.selection.value)
    }

    @Test fun anOpenCollectionUpdatesWhenARescanLeavesTwoOrMoreOfItsBooks() = runBlocking {
        val vm = makeVm()
        vm.openCollection(ref.id)
        waitUntil { vm.openCollection.value != null }
        repo.publish(panem.take(2) + solo)
        waitUntil { vm.openCollection.value?.books?.size == 2 }
        assertEquals(ref.id, vm.openCollection.value!!.id)
    }

    @Test fun toggleCollectionAddsAllThenRemovesAllAndCompletesAPartialSelection() = runBlocking {
        val vm = makeVm()
        val c = app.vsmobile.library.collectionsOf(panem).single()
        val ids = panem.map { it.id }.toSet()
        vm.toggleCollection(c)
        assertEquals(ids, vm.selection.value)
        vm.toggleCollection(c)
        assertEquals(emptySet<String>(), vm.selection.value)
        vm.toggleSelection(panem[1].id)
        vm.toggleSelection(solo.id)
        vm.toggleCollection(c)
        assertEquals(ids + solo.id, vm.selection.value)
    }

    @Test fun favouriteSelectedWritesAndLeavesSelectionMode() = runBlocking {
        val vm = makeVm()
        vm.toggleSelection(panem[0].id)
        vm.toggleSelection(solo.id)
        vm.favouriteSelected(true)
        assertEquals(emptySet<String>(), vm.selection.value)
        waitUntil { vm.favourites.value == setOf(panem[0].id, solo.id) }
        vm.toggleSelection(solo.id)
        vm.favouriteSelected(false)
        waitUntil { vm.favourites.value == setOf(panem[0].id) }
    }

    @Test fun aFastDoubleTapOfTheStarEndsInTheLastStateAsked() = runBlocking {
        val vm = makeVm()
        vm.setFavourite(solo.id, true)
        vm.setFavourite(solo.id, false)
        vm.setFavourite(solo.id, true)
        vm.setFavourite(solo.id, true)
        waitUntil { vm.favourites.value == setOf(solo.id) }
        vm.setFavourite(solo.id, false)
        vm.setFavourite(solo.id, true)
        vm.setFavourite(solo.id, false)
        waitUntil { vm.favourites.value.isEmpty() }
        delay(100)
        assertEquals(emptySet<String>(), vm.favourites.value)
    }
}
