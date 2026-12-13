package app.vsmobile.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.Book
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val repo: LibraryRepository,
    private val settings: PlayerSettings,
    private val bookStates: BookStateRepository,
    /** The active profile's id; a switch clears the search and the selection. */
    profileIds: Flow<String> = emptyFlow(),
) : ViewModel() {
    val books: StateFlow<List<Book>> = repo.books
    val loaded: StateFlow<Boolean> = repo.loaded
    val missingRoots: StateFlow<List<String>> = repo.missingRoots
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    /** Ids of books marked finished (automatically at the end of the last chapter, or by the user). */
    val finishedIds: StateFlow<Set<String>> =
        bookStates.finishedIds().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Saved listening state per book id (books never opened have none). */
    val states: StateFlow<Map<String, app.vsmobile.data.BookState>> =
        bookStates.allStates().stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    /** Selected book ids; non-empty means the library is in selection mode. */
    val selection: StateFlow<Set<String>> = _selection

    private val _query = MutableStateFlow<String?>(null)
    /** Search text; null when the search field is closed. */
    val query: StateFlow<String?> = _query

    init {
        // Initial scan, and a rescan whenever the set of roots changes. The roots are the active profile's, so a
        // profile switch rescans whenever the new profile's roots differ.
        viewModelScope.launch {
            var first = true
            // After the first emission the roots changed (a switch, or an add/remove): drop the old books at once.
            settings.prefs.map { it.libraryRoots }.distinctUntilChanged().collect {
                repo.rescan(clear = !first)
                first = false
            }
        }
        // Search text and selected books belong to the previous profile's library.
        viewModelScope.launch {
            profileIds.distinctUntilChanged().drop(1).collect {
                _query.value = null
                _selection.value = emptySet()
            }
        }
    }

    fun toggleSelection(bookId: String) { _selection.value = toggled(_selection.value, bookId) }

    fun selectAll(ids: List<String>) { _selection.value = ids.toSet() }

    /** Download covers for books that have none (folder image and embedded picture both missing). */
    val downloadCovers: StateFlow<Boolean> =
        settings.prefs.map { it.downloadCovers }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setQuery(q: String?) { _query.value = q }

    fun clearSelection() { _selection.value = emptySet() }

    /** Marks every selected book finished or unfinished, then leaves selection mode. */
    fun markSelected(finished: Boolean) {
        val ids = _selection.value
        val byId = books.value.associateBy { it.id }
        _selection.value = emptySet()
        viewModelScope.launch {
            for (id in ids) {
                bookStates.markFinished(id, finished, byId[id]?.chapters?.firstOrNull()?.name.orEmpty())
            }
        }
    }

    /** Rescans the library folders; [onDone] gets how many books appeared that weren't there before. */
    fun refresh(onDone: (newBooks: Int) -> Unit = {}) {
        viewModelScope.launch {
            _refreshing.value = true
            val before = books.value.map { it.id }.toSet()
            try { repo.rescan() } finally { _refreshing.value = false }
            onDone(books.value.count { it.id !in before })
        }
    }

    /** Add a folder, or replace [replacing] (a lost root) with it. Always rescans, even if the URI was already listed. */
    fun onRootPicked(uri: String, replacing: String? = null) {
        viewModelScope.launch {
            if (replacing != null) settings.replaceRoot(replacing, uri) else settings.addRoot(uri)
            repo.rescan()
        }
    }

    fun removeRoot(uri: String) { viewModelScope.launch { settings.removeRoot(uri) } }

    class Factory(
        private val repo: LibraryRepository,
        private val settings: PlayerSettings,
        private val bookStates: BookStateRepository,
        private val profileIds: Flow<String> = emptyFlow(),
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(repo, settings, bookStates, profileIds) as T
    }
}

internal fun toggled(selection: Set<String>, id: String): Set<String> =
    if (id in selection) selection - id else selection + id

/** The library tabs: like a shelf of new, in-progress and finished books. */
enum class LibraryTab(val label: String) { ALL("All"), NEW("New"), STARTED("Started"), FINISHED("Finished") }

/** NEW: never opened (no saved state). STARTED: has a state and isn't finished. FINISHED: marked finished. Order is kept. */
internal fun filterBooks(books: List<Book>, states: Map<String, app.vsmobile.data.BookState>, tab: LibraryTab): List<Book> =
    when (tab) {
        LibraryTab.ALL -> books
        LibraryTab.NEW -> books.filter { it.id !in states }
        LibraryTab.STARTED -> books.filter { states[it.id]?.finished == false }
        LibraryTab.FINISHED -> books.filter { states[it.id]?.finished == true }
    }

/** Books whose title contains every word of [query], ignoring case and accents ("konige" finds "Könige"). */
internal fun searchBooks(books: List<Book>, query: String?): List<Book> {
    val words = query?.let(::fold)?.split(' ')?.filter { it.isNotBlank() }.orEmpty()
    if (words.isEmpty()) return books
    return books.filter { b -> val t = fold(b.title); words.all { it in t } }
}

private fun fold(s: String): String =
    java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('ß'.toString(), "ss").replace('_', ' ')
