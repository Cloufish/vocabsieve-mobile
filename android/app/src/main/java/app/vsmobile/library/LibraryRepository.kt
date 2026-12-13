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
    suspend fun rescan() = scanLock.withLock { scan() }

    /** Scans once on first access (e.g. after process death restores straight to the player); later calls are no-ops. */
    suspend fun ensureLoaded() = scanLock.withLock { if (!_loaded.value) scan() }

    private suspend fun scan() {
        awaitReady()
        withContext(Dispatchers.IO) {
            val roots = settings.prefs.first().libraryRoots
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
            _books.value = scanLibrary(nodes)
            _missingRoots.value = lost
            _loaded.value = true
        }
    }

    /** [book] with its first chapter's embedded picture as cover when it has no cover file; resolved lazily, off the scan. */
    suspend fun withEmbeddedCover(book: Book): Book {
        if (book.coverUri != null) return book
        val first = book.chapters.firstOrNull()?.mp3Uri ?: return book
        return book.withCover(embeddedCover(context, Uri.parse(first), context.cacheDir, book.id))
    }
}
