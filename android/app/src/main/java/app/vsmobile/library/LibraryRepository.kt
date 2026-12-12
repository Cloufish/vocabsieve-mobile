package app.vsmobile.library

import android.content.Context
import android.net.Uri
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class LibraryRepository(private val context: Context, private val settings: PlayerSettings) {
    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books

    /** Configured roots whose persisted read permission is gone (user must re-add them). */
    private val _missingRoots = MutableStateFlow<List<String>>(emptyList())
    val missingRoots: StateFlow<List<String>> = _missingRoots

    suspend fun rescan() = withContext(Dispatchers.IO) {
        val roots = settings.prefs.first().libraryRoots
        val granted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
        val (ok, lost) = roots.partition { it in granted }
        val nodes = ok.mapNotNull { runCatching { SafFileNode.root(context, Uri.parse(it)) }.getOrNull() }
        _books.value = scanLibrary(nodes)
        _missingRoots.value = lost
    }
}
