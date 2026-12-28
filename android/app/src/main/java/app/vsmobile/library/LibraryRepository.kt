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
    /** Opens a root folder; null when it's unusable. Defaults to the system's document tree for granted roots. */
    private val openRoot: ((String) -> FileNode?)? = null,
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
        var mine = -1
        if (clear) {
            // The roots changed (a profile switch): the shown books belong to the previous roots. A scan that began
            // before this point holds stale roots: it stops early and never publishes.
            mine = synchronized(publishing) {
                _books.value = emptyList()
                _missingRoots.value = emptyList()
                _loaded.value = false
                generation.incrementAndGet()
            }
            // The new roots' last scan shows at once, even while an older scan still holds the lock.
            awaitReady()
            withContext(Dispatchers.IO) {
                val cached = cache?.read(settings.prefs.first().libraryRoots) ?: return@withContext
                publishIf(mine) { _books.value = cached; _loaded.value = true }
            }
        }
        scanLock.withLock {
            // A newer switch came while this one waited: its own rescan scans the newest roots.
            if (clear && generation.get() != mine) return@withLock
            scan()
        }
    }

    private val generation = java.util.concurrent.atomic.AtomicInteger()

    /** Guards publishing against a switch in between: a superseded scan's check and write can't straddle one. */
    private val publishing = Any()

    /** Runs [write] only if no clearing rescan came after [started]. */
    private inline fun publishIf(started: Int, write: () -> Unit): Boolean = synchronized(publishing) {
        if (generation.get() != started) false else { write(); true }
    }

    /** Scans once on first access (e.g. after process death restores straight to the player); later calls are no-ops. */
    suspend fun ensureLoaded() = scanLock.withLock { if (!_loaded.value) scan() }

    private suspend fun scan() {
        awaitReady()
        val started = generation.get()
        withContext(Dispatchers.IO) {
            val roots = settings.prefs.first().libraryRoots
            // Before the first scan of these roots, show what the last one found while this one runs.
            if (!_loaded.value) cache?.read(roots)?.let { cached ->
                if (!publishIf(started) { _books.value = cached; _loaded.value = true }) return@withContext
            }
            val granted by lazy {
                context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
            }
            val nodes = ArrayList<FileNode>()
            val lost = ArrayList<String>()
            for (root in roots) {
                val node = if (openRoot != null) openRoot.invoke(root) else if (root in granted) {
                    try { SafFileNode.root(context, Uri.parse(root)) } catch (e: Exception) { null }
                } else null
                if (node != null) nodes += node else lost += root
            }
            val found = try {
                // A switch makes this scan pointless: stop at the next folder instead of listing the old library to the end.
                scanLibrary(nodes, keepGoing = { generation.get() == started })
            } catch (e: Exception) {
                // Never leave the library on its spinner: show what there is (or the empty state) and let the error out.
                publishIf(started) { _loaded.value = true }
                throw e
            }
            // Superseded by a clearing rescan, which scans next.
            if (!publishIf(started) { _books.value = found; _missingRoots.value = lost; _loaded.value = true }) return@withContext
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
