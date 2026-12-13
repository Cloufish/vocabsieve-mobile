package app.vsmobile.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.DictDao
import app.vsmobile.data.DictionaryEntity
import app.vsmobile.dict.local.FormatDetect
import app.vsmobile.dict.local.ImportFiles
import app.vsmobile.dict.local.ImportManager
import app.vsmobile.dict.local.ImportPlan
import app.vsmobile.dict.local.NamePeek
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.InputStream

/** Names of the built-in sources; imported dictionaries may not use them. */
val BUILT_IN_NAMES = listOf("Wiktionary (English)", "Google Translate")

const val BUILT_IN_NAME_ERROR = "That name is used by a built-in source"

private val WHITESPACE = Regex("\\s+")

/** A file the user picked; [open] returns a fresh stream each call. */
class PickedFile(val name: String, val open: () -> InputStream)

data class DialogRow(val plan: ImportPlan, val name: String, val error: String? = null, val hint: String? = null)

data class ImportDialogState(
    val rows: List<DialogRow>,
    val skipped: List<String>,
    /** Set while asking whether to overwrite the installed dictionary of this name. */
    val replaceName: String? = null,
    val confirmedReplace: Set<String> = emptySet(),
) {
    val replacePrompt: String? get() = replaceName?.let { "Replace \"$it\"?" }
}

class LocalResourcesViewModel(
    val manager: ImportManager,
    private val dao: DictDao,
    private val builtInNames: List<String> = BUILT_IN_NAMES,
    private val groupNames: suspend () -> Pair<List<String>, List<String>> = { emptyList<String>() to emptyList() },
) : ViewModel() {
    val installed = dao.observeComplete()

    /** True while freed space is being given back to the file system. */
    val freeingSpace: StateFlow<Boolean> get() = manager.compactor.busy

    private val _dialog = MutableStateFlow<ImportDialogState?>(null)
    val dialog: StateFlow<ImportDialogState?> = _dialog.asStateFlow()

    private val _deletePrompt = MutableStateFlow<DictionaryEntity?>(null)
    val deletePrompt: StateFlow<DictionaryEntity?> = _deletePrompt.asStateFlow()

    private var picked: Map<String, PickedFile> = emptyMap()
    private val confirmLock = Mutex()

    /** Detects dictionaries among [files], peeks each one's own name off the main thread, and opens the dialog. */
    suspend fun onPicked(files: List<PickedFile>) {
        val seen = HashSet<String>()
        val unique = files.filter { seen.add(it.name.lowercase()) }
        val duplicates = files.filter { it !in unique }.map { "${it.name} (duplicate name)" }
        val d = FormatDetect.detect(unique.map { it.name })
        val byName = unique.associateBy { it.name }
        val names = withContext(Dispatchers.IO) { d.plans.map { p -> NamePeek.peek(p) { n -> byName.getValue(n).open() } } }
        val (g1, g2) = try { groupNames() } catch (e: Exception) { emptyList<String>() to emptyList() }
        val installedNames = installed.first().map { it.name }.toSet()
        fun missing(l: List<String>) = l.filter { n -> n !in installedNames && builtInNames.none { it.equals(n, ignoreCase = true) } }.distinct()
        val m1 = missing(g1)
        val m2 = missing(g2)
        // A dictionary the groups are waiting for is named exactly like the group entry, so the lookup finds it.
        val prefilled = d.plans.mapIndexed { i, p ->
            (m1 + m2).firstOrNull { g -> g.equals(p.suggestedName, ignoreCase = true) || g.equals(names[i], ignoreCase = true) } ?: names[i]
        }
        val hint = m1.takeIf { it.isNotEmpty() }?.let { "Group 1 expects: ${it.joinToString(", ")}" }
        showDialog(d.plans, unique, d.skipped + duplicates, prefilled, hint)
    }

    fun showDialog(plans: List<ImportPlan>, files: List<PickedFile>, skipped: List<String>, names: List<String>? = null, hint: String? = null) {
        picked = files.associateBy { it.name }
        _dialog.value = ImportDialogState(plans.mapIndexed { i, p -> DialogRow(p, names?.get(i) ?: p.suggestedName, hint = hint) }, skipped)
    }

    fun setName(index: Int, name: String) {
        _dialog.update { s -> s?.copy(rows = s.rows.mapIndexed { i, r -> if (i == index) r.copy(name = name, error = null) else r }) }
    }

    fun cancelDialog() { _dialog.value = null }

    fun declineReplace() { _dialog.update { it?.copy(replaceName = null) } }

    suspend fun confirmReplace() {
        _dialog.update { s -> s?.replaceName?.let { s.copy(confirmedReplace = s.confirmedReplace + it, replaceName = null) } ?: s }
        confirm()
    }

    /** Validates names, asks about replacing existing dictionaries, then queues every row. */
    suspend fun confirm() {
        // A double tap would otherwise queue every row twice before the first call clears the dialog.
        if (!confirmLock.tryLock()) return
        try { confirmLocked() } finally { confirmLock.unlock() }
    }

    private suspend fun confirmLocked() {
        val state = _dialog.value ?: return
        val trimmed = state.rows.map { it.copy(name = it.name.trim().replace(WHITESPACE, " ")) }
        val validated = trimmed.map { r ->
            r.copy(
                error = when {
                    r.name.isEmpty() -> "Name can't be empty"
                    builtInNames.any { it.equals(r.name, ignoreCase = true) } -> BUILT_IN_NAME_ERROR
                    trimmed.count { it.name == r.name } > 1 -> "Two dictionaries share this name"
                    else -> null
                },
            )
        }
        if (validated.any { it.error != null }) {
            _dialog.value = state.copy(rows = validated)
            return
        }
        val existing = installed.first().map { it.name }.toSet()
        val toAsk = validated.map { it.name }.firstOrNull { it in existing && it !in state.confirmedReplace }
        if (toAsk != null) {
            _dialog.value = state.copy(rows = validated, replaceName = toAsk)
            return
        }
        for (r in validated) {
            val files: ImportFiles = r.plan.files.mapNotNull { n -> picked[n]?.let { n.lowercase() to it.open } }.toMap()
            manager.enqueue(r.name, r.plan.newParser(), files, replace = r.name in existing)
        }
        _dialog.value = null
    }

    fun requestDelete(d: DictionaryEntity) { _deletePrompt.value = d }

    fun cancelDelete() { _deletePrompt.value = null }

    suspend fun confirmDelete() {
        val d = _deletePrompt.value ?: return
        _deletePrompt.value = null
        dao.deleteDictionary(d.id)
        manager.compactor.vacuum()
    }

    fun launchConfirm() { viewModelScope.launch { confirm() } }
    fun launchConfirmReplace() { viewModelScope.launch { confirmReplace() } }
    fun launchConfirmDelete() { viewModelScope.launch { confirmDelete() } }

    class Factory(private val manager: ImportManager, private val dao: DictDao, private val groupNames: suspend () -> Pair<List<String>, List<String>>) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LocalResourcesViewModel(manager, dao, groupNames = groupNames) as T
    }
}
