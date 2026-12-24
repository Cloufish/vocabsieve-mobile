package app.vsmobile.ui.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.dict.local.ImportException

private fun displayName(context: Context, uri: Uri): String =
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

private fun pickedFile(context: Context, uri: Uri): PickedFile {
    val name = displayName(context, uri)
    return PickedFile(name) {
        context.contentResolver.openInputStream(uri)?.buffered() ?: throw ImportException("Couldn't open $name")
    }
}

@Composable
fun LocalResourcesScreen(vm: LocalResourcesViewModel, languageName: String, modifier: Modifier = Modifier) {
    // Openers outlive the screen (imports run in the app scope), so they must not hold the Activity.
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val installed by vm.shownDictionaries.collectAsStateWithLifecycle(initialValue = emptyList())
    val hiddenCount by vm.otherLanguageDictionaries.collectAsStateWithLifecycle(initialValue = 0)
    var freqToDelete by remember { mutableStateOf<app.vsmobile.data.FreqList?>(null) }
    val jobs by vm.manager.jobs.collectAsStateWithLifecycle()
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val deletePrompt by vm.deletePrompt.collectAsStateWithLifecycle()
    val freeing by vm.freeingSpace.collectAsStateWithLifecycle()
    val freqLists by vm.freqLists.collectAsStateWithLifecycle(initialValue = emptyList())
    val freqMessage by vm.freqMessage.collectAsStateWithLifecycle()
    val freqBusy by vm.freqBusy.collectAsStateWithLifecycle()


    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { vm.onPicked(uris.map { pickedFile(context, it) }) }
    }

    val freqPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { vm.importFreq(pickedFile(context, uri)) }
    }

    val conjugationRules by vm.conjugationRules.collectAsStateWithLifecycle(initialValue = null)
    val conjugationMessage by vm.conjugationMessage.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val conjugationPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { vm.importConjugations(pickedFile(context, uri)) }
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.testTag("import-button")) { Text("Import dictionary…") }

        jobs.forEachIndexed { i, job ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (job.running) "Importing ${job.name}… ${job.count} entries" else "${job.name}: Waiting…",
                    Modifier.weight(1f),
                )
                TextButton(onClick = { vm.manager.cancel(job.id) }) { Text("Cancel") }
            }
        }

        DownloadSection(downloads, languageName, vm::launchFindDownloads, vm::launchDownload)

        HorizontalDivider()
        Text("Installed dictionaries", style = MaterialTheme.typography.titleMedium)
        if (freeing) Text("Freeing space\u2026", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("freeing-space"))
        if (installed.isEmpty()) Text("None yet", style = MaterialTheme.typography.bodySmall)
        if (hiddenCount > 0) Text(
            if (hiddenCount == 1) "1 dictionary for another language is hidden" else "$hiddenCount dictionaries for other languages are hidden",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("hidden-dicts"))
        installed.forEach { d ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.name)
                    Text("${d.format} · ${d.entryCount} entries", style = MaterialTheme.typography.bodySmall)
                    Row(
                        Modifier.toggleable(value = d.lang != null, role = Role.Checkbox, onValueChange = { vm.launchSetLanguage(d, only = it) }).testTag("only-lang-${d.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = d.lang != null, onCheckedChange = null)
                        Text("Only $languageName", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                TextButton(onClick = { vm.requestDelete(d) }, modifier = Modifier.testTag("delete-${d.name}")) { Text("Delete") }
            }
        }

        HorizontalDivider()
        Text("Conjugations for $languageName", style = MaterialTheme.typography.titleMedium)
        Text(
            "A Migaku conjugations.json. Used when a word isn't found in your imported dictionaries: its possible base forms are looked up too.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(conjugationRules?.let { "$it rules" } ?: "None yet", Modifier.weight(1f).testTag("conjugation-count"), style = MaterialTheme.typography.bodySmall)
            if (conjugationRules != null) TextButton(onClick = vm::launchDeleteConjugations, modifier = Modifier.testTag("conjugation-delete")) { Text("Delete") }
            OutlinedButton(onClick = { conjugationPicker.launch(arrayOf("*/*")) }, modifier = Modifier.testTag("conjugation-import")) { Text("Import…") }
        }
        conjugationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        HorizontalDivider()
        Text("Frequency lists", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { freqPicker.launch(arrayOf("*/*")) }, enabled = !freqBusy, modifier = Modifier.testTag("freq-import")) { Text("Import…") }
            OutlinedButton(onClick = vm::launchDownloadFreq, enabled = !freqBusy, modifier = Modifier.testTag("freq-download")) { Text("Download for $languageName") }
        }
        if (freqBusy) Text("Working…", style = MaterialTheme.typography.bodySmall)
        freqMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("freq-message")) }
        if (freqLists.isEmpty()) Text("None yet", style = MaterialTheme.typography.bodySmall)
        freqLists.forEach { l ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.name)
                    Text("${l.words} words", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { freqToDelete = l }, modifier = Modifier.testTag("freq-delete-${l.name}")) { Text("Delete") }
            }
        }
        Text(
            "Lists from FrequencyWords by Hermit Dave (CC BY-SA 4.0)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    dialog?.let { state ->
        if (state.replaceName != null) {
            AlertDialog(
                onDismissRequest = vm::declineReplace,
                title = { Text(state.replacePrompt.orEmpty()) },
                text = { Text("The installed dictionary is replaced once the new import finishes.") },
                confirmButton = { TextButton(onClick = vm::launchConfirmReplace) { Text("Replace") } },
                dismissButton = { TextButton(onClick = vm::declineReplace) { Text("Cancel") } },
            )
        } else {
            AlertDialog(
                onDismissRequest = vm::cancelDialog,
                title = { Text("Import dictionary") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.rows.forEachIndexed { i, row ->
                            OutlinedTextField(
                                value = row.name,
                                onValueChange = { vm.setName(i, it) },
                                label = { Text(row.plan.format) },
                                singleLine = true,
                                isError = row.error != null,
                                supportingText = (row.error ?: row.hint)?.let { e -> { Text(e) } },
                                modifier = Modifier.fillMaxWidth().testTag("import-name-$i"),
                            )
                        }
                        state.skipped.forEach { Text("Skipped: $it", style = MaterialTheme.typography.bodySmall) }
                        if (state.rows.isEmpty()) Text("No supported dictionary files were picked.")
                    }
                },
                confirmButton = {
                    if (state.rows.isNotEmpty()) TextButton(onClick = vm::launchConfirm, modifier = Modifier.testTag("import-confirm")) { Text("Import") }
                },
                dismissButton = { TextButton(onClick = vm::cancelDialog) { Text(if (state.rows.isEmpty()) "OK" else "Cancel") } },
            )
        }
    }

    freqToDelete?.let { l ->
        AlertDialog(
            onDismissRequest = { freqToDelete = null },
            title = { Text("Delete \"${l.name}\"?") },
            text = { Text("Words will no longer show a frequency from this list. You can import or download it again later.") },
            confirmButton = { TextButton(onClick = { vm.launchDeleteFreq(l); freqToDelete = null }, modifier = Modifier.testTag("freq-delete-confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { freqToDelete = null }) { Text("Cancel") } },
        )
    }
    deletePrompt?.let { d ->
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text("Delete \"${d.name}\"?") },
            confirmButton = { TextButton(onClick = vm::launchConfirmDelete) { Text("Delete") } },
            dismissButton = { TextButton(onClick = vm::cancelDelete) { Text("Cancel") } },
        )
    }
}

/** Free dictionaries for the active language: found on request, downloaded one at a time, then imported as usual. */
@Composable
private fun DownloadSection(
    state: DownloadsState,
    languageName: String,
    onFind: () -> Unit,
    onDownload: (app.vsmobile.dict.download.DownloadableDict) -> Unit,
) {
    HorizontalDivider()
    Text("Download dictionaries", style = MaterialTheme.typography.titleMedium)
    Text("Free dictionaries from Wiktionary and FreeDict. A download opens the import dialog when it is done.", style = MaterialTheme.typography.bodySmall)
    if (state.offered == null || state.searching) {
        OutlinedButton(onClick = onFind, enabled = !state.searching, modifier = Modifier.testTag("find-downloads")) {
            Text(if (state.searching) "Looking…" else "Find dictionaries for $languageName")
        }
    }
    state.downloading?.let { d ->
        Text("Downloading ${d.title}…", style = MaterialTheme.typography.bodySmall)
        val p = state.progress
        if (p != null && p > 0f) androidx.compose.material3.LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
        else androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    state.offered?.forEach { d ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(d.title)
                Text(listOfNotNull(d.sizeBytes?.let { formatSize(it) }, d.note.ifEmpty { null }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { onDownload(d) }, enabled = state.downloading == null, modifier = Modifier.testTag("download-${d.fileName}")) { Text("Download") }
        }
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(java.util.Locale.ROOT, bytes / (1024.0 * 1024))
    else -> "${(bytes + 1023) / 1024} KB"
}
