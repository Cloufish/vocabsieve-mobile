package app.vsmobile.ui.library

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.settings.ProfileStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LibraryViewModelProfileTest {
    private lateinit var file: File
    private lateinit var db: AppDatabase
    /** Cancelled before the database closes, so their flows don't read a closed database and fail a later test. */
    private val vms = mutableListOf<LibraryViewModel>()

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        file = File.createTempFile("library", ".preferences_pb").also { it.delete() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() {
        vms.forEach { it.viewModelScope.cancel() }
        db.close()
        file.delete()
        Dispatchers.resetMain()
    }

    private suspend fun waitUntil(cond: () -> Boolean) = withTimeout(10_000) { while (!cond()) delay(5) }

    @Test fun switchingProfilesRescansTheirRootsAndClearsSearchAndSelection() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        val store = ProfileStore(ds)
        val player = PlayerSettings(ds)
        store.migrateIfNeeded()
        val fr = store.create("French", "fr")
        store.switchTo(fr.id)
        player.addRoot("content://french-books")
        store.switchTo("1")
        val vm = LibraryViewModel(LibraryRepository(ctx, player), player, BookStateRepository(db), store.active.map { it.id }).also { vms += it }
        waitUntil { vm.loaded.value }
        assertEquals(emptyList<String>(), vm.missingRoots.value)
        vm.setQuery("haus")
        vm.toggleSelection("book")

        store.switchTo(fr.id)

        // The French root isn't granted here, so the rescan reports it missing.
        waitUntil { vm.missingRoots.value == listOf("content://french-books") }
        waitUntil { vm.query.value == null }
        assertNull(vm.query.value)
        assertEquals(emptySet<String>(), vm.selection.value)
    }

    @Test fun aSwitchClearsTheOldLibraryUntilTheNewScanCompletes() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        val store = ProfileStore(ds)
        val player = PlayerSettings(ds)
        store.migrateIfNeeded()
        player.addRoot("content://german-books")
        val fr = store.create("French", "fr")
        store.switchTo(fr.id)
        player.addRoot("content://french-books")
        store.switchTo("1")
        var gate = kotlinx.coroutines.CompletableDeferred<Unit>().also { it.complete(Unit) }
        val vm = LibraryViewModel(LibraryRepository(ctx, player, awaitReady = { gate.await() }), player, BookStateRepository(db), store.active.map { it.id }).also { vms += it }
        waitUntil { vm.loaded.value }
        assertEquals(listOf("content://german-books"), vm.missingRoots.value)

        gate = kotlinx.coroutines.CompletableDeferred()
        store.switchTo(fr.id)
        waitUntil { !vm.loaded.value }
        assertEquals(emptyList<Any>(), vm.books.value)
        assertEquals(emptyList<String>(), vm.missingRoots.value)

        gate.complete(Unit)
        waitUntil { vm.loaded.value }
        assertEquals(listOf("content://french-books"), vm.missingRoots.value)
    }
}
