package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.vsmobile.settings.FieldMatch
import app.vsmobile.tracking.matchFor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** How many note types have their fields loaded at the same time. */
private const val FIELD_LOADS_AT_ONCE = 4

/**
 * One row per Anki note type with the field that holds the word and the one that holds its context. A row appears
 * as soon as its fields have loaded; one note type failing to load leaves the others alone.
 */
@Composable
internal fun MatchFieldsDialog(
    chosen: Map<String, FieldMatch>,
    anki: TrackingAnki,
    onChoose: (model: String, change: (FieldMatch) -> FieldMatch) -> Unit,
    onDismiss: () -> Unit,
) {
    var names by remember { mutableStateOf<Result<List<String>>?>(null) }
    val fields = remember { mutableStateMapOf<String, Result<List<String>>>() }
    LaunchedEffect(Unit) {
        val models = anki.modelNames()
        names = models
        val list = models.getOrNull() ?: return@LaunchedEffect
        val gate = Semaphore(FIELD_LOADS_AT_ONCE)
        coroutineScope {
            for (m in list) launch { gate.withPermit { fields[m] = anki.modelFieldNames(m) } }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Match fields") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val loaded = names
                when {
                    loaded == null -> Text("Loading note types…")
                    loaded.isFailure -> Text("Couldn't load note types: ${loaded.exceptionOrNull()?.message}")
                    loaded.getOrThrow().isEmpty() -> Text("Anki has no note types")
                    else -> for (model in loaded.getOrThrow()) ModelRow(model, fields[model], chosen) { change -> onChoose(model, change) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun ModelRow(model: String, loaded: Result<List<String>>?, chosen: Map<String, FieldMatch>, onChange: ((FieldMatch) -> FieldMatch) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(model, style = MaterialTheme.typography.titleSmall)
        when {
            loaded == null -> Text("Loading fields…", style = MaterialTheme.typography.bodySmall)
            loaded.isFailure -> Text("Couldn't load the fields of this note type", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            else -> {
                val names = loaded.getOrThrow()
                val shown = matchFor(model, names.toSet(), chosen)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldPicker("Word", "word-$model", shown.word.orEmpty(), names) { pick -> onChange { it.copy(word = pick) } }
                    FieldPicker("Context", "context-$model", shown.context.orEmpty(), names) { pick -> onChange { it.copy(context = pick) } }
                }
            }
        }
    }
}

/** [current] "" shows as Ignore; choosing Ignore reports "". */
@Composable
private fun FieldPicker(label: String, tag: String, current: String, names: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, Modifier.testTag(tag)) { Text("$label: ${current.ifEmpty { "Ignore" }}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Ignore") }, onClick = { open = false; onPick("") }, modifier = Modifier.testTag("$tag-option-Ignore"))
            for (f in names) DropdownMenuItem(text = { Text(f) }, onClick = { open = false; onPick(f) }, modifier = Modifier.testTag("$tag-option-$f"))
        }
    }
}
