package app.vsmobile.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.Book
import app.vsmobile.library.BookCollection
import app.vsmobile.library.collectionsOf
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

    /** The tab picked since the app started; null until one is, so every launch opens on the default. Kept here, not in saved state, so it survives going into a book and back but not the app being closed. */
    private val _tab = MutableStateFlow<LibraryTab?>(null)
    val chosenTab: StateFlow<LibraryTab?> = _tab
    fun chooseTab(tab: LibraryTab) { _tab.value = tab }

    /** Ids of starred books. A mark outlives its book, so this can name books that are not in the library right now. */
    val favourites: StateFlow<Set<String>> =
        bookStates.favouriteIds().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val openId = MutableStateFlow<String?>(null)
    /** The collection shown in place of the list; derived from the books, so a rescan updates or closes it. */
    val openCollection: StateFlow<BookCollection?> =
        combine(books, openId) { all, id -> id?.let { wanted -> collectionsOf(all).firstOrNull { it.id == wanted } } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Star writes run one after the other, in the order tapped, so a fast double tap ends in the last state asked for. */
    private val favouriteLock = Mutex()

    init {
        // A collection that a rescan no longer has is left for good, even if it comes back later.
        viewModelScope.launch {
            books.collect { all ->
                val id = openId.value
                if (id != null && all.none { it.collection?.id == id }) openId.value = null
                // Selected books that are gone must not be changed by a later action.
                val present = all.mapTo(HashSet()) { it.id }
                val sel = _selection.value
                if (sel.any { it !in present }) _selection.value = sel.filterTo(HashSet()) { it in present }
            }
        }
        // Initial scan, and a rescan whenever the set of roots changes. The roots are the active profile's, so a
        // profile switch rescans whenever the new profile's roots differ.
        viewModelScope.launch {
            var first = true
            // After the first emission the roots changed (a switch, or an add/remove): drop the old books at once. Each
            // rescan runs on its own, so a switch takes effect while the previous profile's scan is still running.
            settings.prefs.map { it.libraryRoots }.distinctUntilChanged().collect {
                val clear = !first
                first = false
                launch { repo.rescan(clear = clear) }
            }
        }
        // Search text and selected books belong to the previous profile's library.
        viewModelScope.launch {
            profileIds.distinctUntilChanged().drop(1).collect {
                _query.value = null
                _selection.value = emptySet()
                openId.value = null
            }
        }
    }

    /** Opens a collection in place; also closes the search, which may be where it was tapped. */
    fun openCollection(id: String) {
        _query.value = null
        openId.value = id
    }

    fun closeCollection() { openId.value = null }

    fun setFavourite(bookId: String, favourite: Boolean) = writeFavourites(listOf(bookId), favourite)

    /** Stars or un-stars every selected book, then leaves selection mode. */
    fun favouriteSelected(favourite: Boolean) {
        val ids = _selection.value
        _selection.value = emptySet()
        writeFavourites(ids, favourite)
    }

    private fun writeFavourites(ids: Collection<String>, favourite: Boolean) {
        if (ids.isEmpty()) return
        viewModelScope.launch { favouriteLock.withLock { bookStates.setFavourite(ids, favourite) } }
    }

    /** Taps on a collection while selecting: selects all its books, or clears them when all are already selected. */
    fun toggleCollection(c: BookCollection) {
        val ids = c.books.map { it.id }
        val current = _selection.value
        _selection.value = if (ids.all { it in current }) current - ids.toSet() else current + ids
    }

    fun toggleSelection(bookId: String) { _selection.value = toggled(_selection.value, bookId) }

    fun selectAll(ids: List<String>) { _selection.value = ids.toSet() }

    /** Download covers for books that have none (folder image and embedded picture both missing). */
    val downloadCovers: StateFlow<Boolean> =
        settings.prefs.map { it.downloadCovers }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Opening the search (null to text) closes an open collection; typing in it does not. */
    fun setQuery(q: String?) {
        if (q != null && _query.value == null) openId.value = null
        // The selection was made on the list as it looked; a changed search shows other books.
        if (q != _query.value) _selection.value = emptySet()
        _query.value = q
    }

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
/** The library's tabs, in the order they are shown. */
enum class LibraryTab(val label: String) { NEW("New"), STARTED("Started"), FINISHED("Finished"), ALL("All") }

/**
 * NEW: never opened (no saved state), in library order. STARTED: has a state and isn't finished, most recently listened
 * first. FINISHED: marked finished, most recently finished first. ALL keeps the library order.
 */
internal fun filterBooks(books: List<Book>, states: Map<String, app.vsmobile.data.BookState>, tab: LibraryTab): List<Book> =
    when (tab) {
        LibraryTab.ALL -> books
        LibraryTab.NEW -> books.filter { it.id !in states }
        LibraryTab.STARTED -> books.filter { states[it.id]?.finished == false }.sortedByDescending { states[it.id]?.updatedAt ?: 0L }
        LibraryTab.FINISHED -> books.filter { states[it.id]?.finished == true }.sortedByDescending { states[it.id]?.updatedAt ?: 0L }
    }

/** Tabs whose books are listed by when they were last listened to. */
internal val LibraryTab.byRecency: Boolean get() = this == LibraryTab.STARTED || this == LibraryTab.FINISHED

private fun searchWords(query: String?): List<String> =
    query?.let(::fold)?.split(' ')?.filter { it.isNotBlank() }.orEmpty()

/**
 * Books whose title and collection name together contain every word of [query], ignoring case and accents
 * ("konige" finds "Könige"; "panem 2" finds "Band 2" of "Die Tribute von Panem").
 */
internal fun searchBooks(books: List<Book>, query: String?): List<Book> {
    val words = searchWords(query)
    if (words.isEmpty()) return books
    return books.filter { b -> val t = fold(b.title + " " + b.collection?.name.orEmpty()); words.all { it in t } }
}

/** Collections whose name contains every word of [query]; none for a blank query. */
internal fun searchCollections(collections: List<BookCollection>, query: String?): List<BookCollection> {
    val words = searchWords(query)
    if (words.isEmpty()) return emptyList()
    return collections.filter { c -> val t = fold(c.name); words.all { it in t } }
}

private val combiningMarks = Regex("\\p{M}+")

private fun fold(s: String): String =
    java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(combiningMarks, "").replace('ß'.toString(), "ss").replace('_', ' ')
