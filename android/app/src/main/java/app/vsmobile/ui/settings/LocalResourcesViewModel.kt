package app.vsmobile.ui.settings

import app.vsmobile.dict.download.DictionaryCatalog
import app.vsmobile.dict.download.DictionaryDownloader
import app.vsmobile.dict.download.DownloadableDict
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.vsmobile.data.DictDao
import app.vsmobile.data.DictionaryEntity
import app.vsmobile.data.FreqList
import app.vsmobile.lang.Conjugations
import app.vsmobile.freq.FrequencyLists
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import app.vsmobile.dict.local.FormatDetect
import app.vsmobile.dict.local.ImportFiles
import app.vsmobile.dict.local.ImportManager
import app.vsmobile.dict.local.ImportPlan
import app.vsmobile.dict.local.NamePeek
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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

/** The "Download dictionaries" section: what is offered, and the download running, if any. */
data class DownloadsState(
    val searching: Boolean = false,
    val offered: List<DownloadableDict>? = null,
    val downloading: DownloadableDict? = null,
    val progress: Float? = null,
    val message: String? = null,
)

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
    private val frequencyLists: FrequencyLists? = null,
    /** Language code of the active profile (lists are imported and downloaded for it). */
    private val activeLang: suspend () -> String = { "de" },
    /** Called with the name of a list just deleted, so a profile that had chosen it can let go of it. */
    private val onFreqDeleted: suspend (String) -> Unit = {},
    /** Frequency imports and downloads run here (like dictionary imports) so leaving the screen does not cancel them. */
    private val conjugations: Conjugations? = null,
    private val appScope: kotlinx.coroutines.CoroutineScope? = null,
    private val catalog: DictionaryCatalog? = null,
    private val downloader: DictionaryDownloader? = null,
    /** The active profile's "translate to" language; dictionaries are offered for that pair. */
    private val translateTo: suspend () -> String = { "en" },
) : ViewModel() {
    private val _downloads = MutableStateFlow(DownloadsState())
    val downloads: StateFlow<DownloadsState> = _downloads.asStateFlow()

    /** Looks up the dictionaries offered for the active language pair. */
    suspend fun findDownloads() {
        val c = catalog ?: return
        if (_downloads.value.searching) return
        _downloads.update { it.copy(searching = true, message = null) }
        val r = c.find(activeLang(), translateTo())
        _downloads.update {
            it.copy(
                searching = false,
                offered = r.dicts,
                message = (r.errors + listOfNotNull("No dictionaries to download for this language".takeIf { r.dicts.isEmpty() && r.errors.isEmpty() })).joinToString("\n").ifEmpty { null },
            )
        }
    }

    /** Downloads [d] and opens the usual import dialog for what it holds. One download at a time. */
    suspend fun download(d: DownloadableDict) {
        val dl = downloader ?: return
        if (_downloads.value.downloading != null) return
        _downloads.update { it.copy(downloading = d, progress = 0f, message = null) }
        val r = dl.fetch(d) { done, total -> if (total != null && total > 0) _downloads.update { s -> s.copy(progress = (done.toFloat() / total).coerceIn(0f, 1f)) } }
        _downloads.update { it.copy(downloading = null, progress = null) }
        r.fold(
            { files -> onPicked(files.map { f -> PickedFile(f.name) { f.inputStream() } }) },
            { e -> _downloads.update { s -> s.copy(message = "${d.title}: ${e.message ?: e.javaClass.simpleName}") } },
        )
    }

    fun launchFindDownloads() { viewModelScope.launch { findDownloads() } }
    fun launchDownload(d: DownloadableDict) { (appScope ?: viewModelScope).launch { download(d) } }

    val installed = dao.observeComplete()

    /** What the screen lists: the dictionaries of the active profile's language, and those whose language is unknown. */
    val shownDictionaries: Flow<List<DictionaryEntity>> = installed.map { all -> val l = activeLang(); all.filter { it.lang == null || it.lang == l } }

    /** How many dictionaries belong to other languages (hidden here). */
    val otherLanguageDictionaries: Flow<Int> = installed.map { all -> val l = activeLang(); all.count { it.lang != null && it.lang != l } }

    /** Files a dictionary of unknown language under the active profile's language. */
    /** [only]: show [d] only in profiles of the active language; otherwise in every profile. */
    fun launchSetLanguage(d: DictionaryEntity, only: Boolean) { viewModelScope.launch { dao.setLang(d.id, if (only) activeLang() else null) } }

    /** True while freed space is being given back to the file system. */
    val freeingSpace: StateFlow<Boolean> get() = manager.compactor.busy

    private val _dialog = MutableStateFlow<ImportDialogState?>(null)
    val dialog: StateFlow<ImportDialogState?> = _dialog.asStateFlow()

    private val _deletePrompt = MutableStateFlow<DictionaryEntity?>(null)
    val deletePrompt: StateFlow<DictionaryEntity?> = _deletePrompt.asStateFlow()

    /** The frequency lists of the active profile's language. */
    val freqLists: Flow<List<FreqList>> = (frequencyLists?.lists() ?: emptyFlow()).map { l -> val a = activeLang(); l.filter { it.lang == a } }

    private val _freqMessage = MutableStateFlow<String?>(null)
    /** Result of the last frequency list import, download or delete; null when none to show. */
    val freqMessage: StateFlow<String?> = _freqMessage.asStateFlow()

    private val _freqBusy = MutableStateFlow(false)
    val freqBusy: StateFlow<Boolean> = _freqBusy.asStateFlow()

    /** The active profile's language and the number of its imported conjugation rules, null for none. */
    val conjugationRules: Flow<Int?> = conjugations?.let { c -> c.version.map { c.rules(activeLang())?.rules?.size } } ?: emptyFlow()

    private val _conjugationMessage = MutableStateFlow<String?>(null)
    val conjugationMessage: StateFlow<String?> = _conjugationMessage.asStateFlow()

    suspend fun importConjugations(file: PickedFile) {
        val c = conjugations ?: return
        _conjugationMessage.value = c.import(activeLang(), file.open).fold({ n -> if (n == 1) "Imported 1 rule" else "Imported $n rules" }, { "${file.name}: ${it.message ?: "couldn't read the file"}" })
    }

    fun launchDeleteConjugations() {
        viewModelScope.launch { conjugations?.delete(activeLang()); _conjugationMessage.value = null }
    }

    private var picked: Map<String, PickedFile> = emptyMap()
    private val confirmLock = Mutex()

    /** Detects dictionaries among the files, peeks each one's own name off the main thread, and opens the dialog. */
    suspend fun onPicked(all: List<PickedFile>) {
        // Picked among the dictionaries, it still is no dictionary.
        val rules = all.firstOrNull { conjugations != null && it.name.equals("conjugations.json", ignoreCase = true) }
        if (rules != null) importConjugations(rules)
        val files = all.filter { it !== rules }
        if (files.isEmpty()) return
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
            manager.enqueue(r.name, r.plan.newParser(), files, replace = r.name in existing, lang = activeLang())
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

    /** Imports [file] as a frequency list named after the file; shows the outcome in [freqMessage]. */
    suspend fun importFreq(file: PickedFile) = runFreq { fl, lang -> fl.import(file.name.substringBeforeLast('.').ifBlank { file.name }.trim(), lang, file.open) }

    suspend fun downloadFreq() = runFreq { fl, lang -> fl.download(lang) }

    private suspend fun runFreq(job: suspend (FrequencyLists, String) -> Result<Int>) {
        val fl = frequencyLists ?: return
        if (!_freqBusy.compareAndSet(false, true)) return
        _freqMessage.value = null
        try {
            val r = job(fl, activeLang())
            _freqMessage.value = r.fold({ "Imported $it words" }, { it.message ?: "Couldn't read the list" })
        } finally {
            _freqBusy.value = false
        }
    }

    suspend fun deleteFreq(list: FreqList) {
        frequencyLists?.delete(list.id)
        onFreqDeleted(list.name)
    }

    fun clearFreqMessage() { _freqMessage.value = null }

    fun launchConfirm() { viewModelScope.launch { confirm() } }
    fun launchImportFreq(file: PickedFile) { (appScope ?: viewModelScope).launch { importFreq(file) } }
    fun launchDownloadFreq() { (appScope ?: viewModelScope).launch { downloadFreq() } }
    fun launchDeleteFreq(list: FreqList) { viewModelScope.launch { deleteFreq(list) } }
    fun launchConfirmReplace() { viewModelScope.launch { confirmReplace() } }
    fun launchConfirmDelete() { viewModelScope.launch { confirmDelete() } }

    class Factory(
        private val manager: ImportManager,
        private val dao: DictDao,
        private val frequencyLists: FrequencyLists? = null,
        private val activeLang: suspend () -> String = { "de" },
        private val onFreqDeleted: suspend (String) -> Unit = {},
        private val appScope: kotlinx.coroutines.CoroutineScope? = null,
        private val conjugations: Conjugations? = null,
        private val catalog: DictionaryCatalog? = null,
        private val downloader: DictionaryDownloader? = null,
        private val translateTo: suspend () -> String = { "en" },
        private val groupNames: suspend () -> Pair<List<String>, List<String>>,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LocalResourcesViewModel(manager, dao, groupNames = groupNames, frequencyLists = frequencyLists, activeLang = activeLang, onFreqDeleted = onFreqDeleted, conjugations = conjugations, appScope = appScope, catalog = catalog, downloader = downloader, translateTo = translateTo) as T
    }
}
