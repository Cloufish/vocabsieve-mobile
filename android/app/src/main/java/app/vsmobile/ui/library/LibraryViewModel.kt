package app.vsmobile.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.library.Book
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val repo: LibraryRepository,
    private val settings: PlayerSettings,
) : ViewModel() {
    val books: StateFlow<List<Book>> = repo.books
    val loaded: StateFlow<Boolean> = repo.loaded
    val missingRoots: StateFlow<List<String>> = repo.missingRoots
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    init {
        // Initial scan, and a rescan whenever the set of roots changes.
        viewModelScope.launch {
            settings.prefs.map { it.libraryRoots }.distinctUntilChanged().collect { repo.rescan() }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _refreshing.value = true
            try { repo.rescan() } finally { _refreshing.value = false }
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

    class Factory(private val repo: LibraryRepository, private val settings: PlayerSettings) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(repo, settings) as T
    }
}
