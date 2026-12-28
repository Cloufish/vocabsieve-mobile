package app.vsmobile.ui.library

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.Book
import app.vsmobile.library.FileNode
import app.vsmobile.library.LibraryCache
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.settings.ProfileStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LibraryViewModelProfileTest {
    private lateinit var file: File
    private lateinit var db: AppDatabase
    /** Cancelled before the database closes, so their flows don't read a closed database and fail a later test. */
    private val vms = mutableListOf<LibraryViewModel>()

    private lateinit var cacheDir: File

    @Before fun setUp() {
        cacheDir = kotlin.io.path.createTempDirectory("library-cache").toFile()
        Dispatchers.setMain(Dispatchers.Unconfined)
        file = File.createTempFile("library", ".preferences_pb").also { it.delete() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() {
        vms.forEach { it.viewModelScope.cancel() }
        db.close()
        file.delete()
        cacheDir.deleteRecursively()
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

    /** A folder for [openRoot]: one book folder holding one mp3. [hold] runs before its contents are listed. */
    private class Root(val id: String, val book: String, val hold: () -> Unit = {}) : FileNode {
        override val name = id
        override val uri = "content://$id"
        override val isDirectory = true
        override val lastModified = 0L
        override fun children(): List<FileNode> {
            hold()
            return listOf(Leaf(book, "$uri/$book", true) { listOf(Leaf("01.mp3", "$uri/$book/01.mp3", false)) })
        }
    }

    private class Leaf(override val name: String, override val uri: String, override val isDirectory: Boolean, val kids: () -> List<FileNode> = { emptyList() }) : FileNode {
        override val lastModified = 0L
        override fun children() = kids()
    }

    @Test fun aSwitchWhileTheOldProfilesScanStillRunsShowsTheNewProfilesBooksAtOnce() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        val store = ProfileStore(ds)
        val player = PlayerSettings(ds)
        store.migrateIfNeeded()
        player.addRoot("content://german")
        val fr = store.create("French", "fr")
        store.switchTo(fr.id)
        player.addRoot("content://french")
        store.switchTo("1")
        val cache = LibraryCache(cacheDir)
        cache.write(listOf("content://german"), listOf(Book("content://german/Buch", "Buch", emptyList(), null)))
        cache.write(listOf("content://french"), listOf(Book("content://french/Livre", "Livre", emptyList(), null)))
        val scanning = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val roots = mapOf(
            "content://german" to Root("german", "Buch") { scanning.complete(Unit); release.await(10, TimeUnit.SECONDS) },
            "content://french" to Root("french", "Livre"),
        )
        val repo = LibraryRepository(ctx, player, cache = cache, openRoot = { roots[it] })
        val vm = LibraryViewModel(repo, player, BookStateRepository(db), store.active.map { it.id }).also { vms += it }
        try {
            // German's startup scan shows its cached books, then stays busy in its folder.
            withTimeout(10_000) { scanning.await() }
            assertEquals(listOf("Buch"), vm.books.value.map { it.title })

            store.switchTo(fr.id)

            // French's last scan shows while German's scan is still running.
            waitUntil { vm.books.value.map { it.title } == listOf("Livre") }
        } finally {
            release.countDown()
        }
        // German's scan ends without showing its books in the French profile, and French's own scan follows.
        waitUntil { vm.books.value.firstOrNull()?.chapters?.isNotEmpty() == true }
        assertEquals(listOf("Livre"), vm.books.value.map { it.title })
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
