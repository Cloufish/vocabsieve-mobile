package app.vsmobile.library

import android.content.Context
import android.net.Uri
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LibraryRepository(
    private val context: Context,
    private val settings: PlayerSettings,
    /** Suspends until the startup profile migration is done; scans wait for it (see AppContainer.ready). */
    private val awaitReady: suspend () -> Unit = {},
    /** The last scan, shown at once on start while a fresh scan runs; null keeps nothing. */
    private val cache: LibraryCache? = null,
) {
    private val scanLock = Mutex()

    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books

    /** False until the first scan has completed. */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    /** Configured roots that are unusable: permission gone, or the folder can't be queried. */
    private val _missingRoots = MutableStateFlow<List<String>>(emptyList())
    val missingRoots: StateFlow<List<String>> = _missingRoots

    /** Scans are serialised so a slow older scan can't overwrite a newer result. */
    suspend fun rescan(clear: Boolean = false) {
        if (clear) {
            // The roots changed (a profile switch): the shown books belong to the previous roots. A scan that began
            // before this point holds stale roots, so it must not publish.
            generation.incrementAndGet()
            _books.value = emptyList()
            _missingRoots.value = emptyList()
            _loaded.value = false
        }
        scanLock.withLock { scan() }
    }

    private val generation = java.util.concurrent.atomic.AtomicInteger()

    /** Scans once on first access (e.g. after process death restores straight to the player); later calls are no-ops. */
    suspend fun ensureLoaded() = scanLock.withLock { if (!_loaded.value) scan() }

    private suspend fun scan() {
        awaitReady()
        val started = generation.get()
        withContext(Dispatchers.IO) {
            val roots = settings.prefs.first().libraryRoots
            // Before the first scan of these roots, show what the last one found while this one runs.
            if (!_loaded.value) cache?.read(roots)?.let { cached ->
                if (generation.get() != started) return@withContext
                _books.value = cached
                _loaded.value = true
            }
            val granted = context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
            val nodes = ArrayList<FileNode>()
            val lost = ArrayList<String>()
            for (root in roots) {
                val node = if (root in granted) {
                    try { SafFileNode.root(context, Uri.parse(root)) } catch (e: Exception) { null }
                } else null
                if (node != null) nodes += node else lost += root
            }
            val found = try {
                scanLibrary(nodes)
            } catch (e: Exception) {
                // Never leave the library on its spinner: show what there is (or the empty state) and let the error out.
                if (generation.get() == started) _loaded.value = true
                throw e
            }
            if (generation.get() != started) return@withContext // superseded by a clearing rescan, which scans next
            _books.value = found
            _missingRoots.value = lost
            _loaded.value = true
            if (lost.isEmpty()) cache?.write(roots, found)
        }
    }

    /** Replaces the book list without scanning; for tests that need a known library. */
    internal fun publish(found: List<Book>) {
        _books.value = found
        _loaded.value = true
    }

    /** [book] with its first chapter's embedded picture as cover when it has no cover file; resolved lazily, off the scan. */
    suspend fun withEmbeddedCover(book: Book): Book {
        if (book.coverUri != null) return book
        book.epubUri?.let { return book.withCover(epubCover(context, Uri.parse(it), context.cacheDir, book.id)) }
        val first = book.chapters.firstOrNull()?.mp3Uri ?: return book
        return book.withCover(embeddedCover(context, Uri.parse(first), context.cacheDir, book.id))
    }
}
