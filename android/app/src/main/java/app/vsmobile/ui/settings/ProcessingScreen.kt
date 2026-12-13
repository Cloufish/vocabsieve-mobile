package app.vsmobile.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.dict.DictProcessing
import app.vsmobile.dict.DisplayMode
import app.vsmobile.dict.PreprocessRule
import app.vsmobile.dict.ruleError
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.ProcessingSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal fun policyLabel(p: LemmaPolicy?): String = when (p) {
    null -> "Default"
    LemmaPolicy.LEMMA_FIRST -> "Lemma first"
    LemmaPolicy.ORIGINAL_FIRST -> "Original first"
    LemmaPolicy.LEMMA_ONLY -> "Lemma only"
    LemmaPolicy.ORIGINAL_ONLY -> "Original only"
}

/** Group 1, then group 2, then the remaining installed sources and built-ins; each name once. */
internal fun processingSourceNames(group1: List<String>, group2: List<String>, installed: List<String>, builtIns: List<String>): List<String> =
    (group1 + group2 + installed + builtIns).distinct()

@Composable
fun ProcessingScreen(
    processing: ProcessingSettings,
    miningSettings: MiningSettings,
    installed: Flow<List<String>>,
    builtIns: List<String>,
    modifier: Modifier = Modifier,
) {
    val loadedRules by processing.rules.collectAsStateWithLifecycle(initialValue = null)
    val loadedProc by processing.processing.collectAsStateWithLifecycle(initialValue = null)
    val prefs by miningSettings.prefs.collectAsStateWithLifecycle(initialValue = null)
    val installedNames by installed.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val storedRules = loadedRules
    val procMap = loadedProc
    val mining = prefs
    val inst = installedNames
    if (storedRules == null || procMap == null || mining == null || inst == null) {
        Box(modifier.fillMaxSize().testTag("processing-loading"), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // The editor works on its own copy so typing is not disturbed by the store echoing back; every change is saved at once.
    var rules by remember { mutableStateOf(storedRules) }
    var editing by remember { mutableStateOf<String?>(null) }

    fun changeRules(next: List<PreprocessRule>) {
        rules = next
        scope.launch { processing.setRules(next) }
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Word preprocessing rules", style = MaterialTheme.typography.titleMedium)
        Text(
            "Regular expressions applied in order to the tapped word before it is looked up. A rule that is invalid or would leave the word blank is skipped.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        rules.forEachIndexed { i, rule ->
            val error = ruleError(rule)
            Column(Modifier.fillMaxWidth().testTag("rule-row-$i"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rule.pattern, onValueChange = { v -> changeRules(rules.toMutableList().also { it[i] = rule.copy(pattern = v) }) },
                        label = { Text("Pattern") }, singleLine = true, isError = error != null,
                        modifier = Modifier.weight(1f).testTag("rule-pattern-$i"),
                    )
                    OutlinedTextField(
                        value = rule.replacement, onValueChange = { v -> changeRules(rules.toMutableList().also { it[i] = rule.copy(replacement = v) }) },
                        label = { Text("Replacement") }, singleLine = true,
                        modifier = Modifier.weight(1f).testTag("rule-replacement-$i"),
                    )
                    TextButton(onClick = { changeRules(rules.toMutableList().also { it.removeAt(i) }) }, modifier = Modifier.testTag("rule-delete-$i")) { Text("Delete") }
                }
                if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("rule-error-$i"))
            }
        }
        OutlinedButton(onClick = { changeRules(rules + PreprocessRule("", "")) }, modifier = Modifier.testTag("rule-add")) { Text("Add rule") }
        HorizontalDivider()
        Text("Dictionary processing", style = MaterialTheme.typography.titleMedium)
        for (name in processingSourceNames(mining.group1, mining.group2, inst, builtIns)) {
            val p = procMap[name] ?: DictProcessing()
            ListItem(
                headlineContent = { Text(name) },
                supportingContent = { Text("${policyLabel(p.policy)} · ${p.mode.label}") },
                modifier = Modifier.clickable { editing = name }.testTag("proc-row-$name"),
            )
        }
    }

    editing?.let { name ->
        ProcessingDialog(
            name = name, initial = procMap[name] ?: DictProcessing(),
            onDismiss = { editing = null },
            onSave = { v -> scope.launch { processing.set(name, v) }; editing = null },
        )
    }
}

@Composable
private fun <T> Choice(label: String, value: T, options: List<T>, text: (T) -> String, onPick: (T) -> Unit, tag: String) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag(tag)) { Text(text(value)) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o -> DropdownMenuItem(text = { Text(text(o)) }, onClick = { onPick(o); open = false }) }
            }
        }
    }
}

@Composable
private fun ProcessingDialog(name: String, initial: DictProcessing, onDismiss: () -> Unit, onSave: (DictProcessing) -> Unit) {
    var policy by remember { mutableStateOf(initial.policy) }
    var mode by remember { mutableStateOf(initial.mode) }
    var skip by remember { mutableStateOf(initial.skipTop.toString()) }
    var collapse by remember { mutableStateOf(initial.collapseNewlines.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Lemma policy", policy, listOf<LemmaPolicy?>(null) + LemmaPolicy.entries, ::policyLabel, { policy = it }, "proc-policy")
                Choice("Display mode", mode, DisplayMode.entries, { it.label }, { mode = it }, "proc-mode")
                OutlinedTextField(
                    value = skip, onValueChange = { skip = it.filter(Char::isDigit).take(3) }, label = { Text("Skip top lines") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("proc-skip"),
                )
                OutlinedTextField(
                    value = collapse, onValueChange = { collapse = it.filter(Char::isDigit).take(3) }, label = { Text("Collapse newlines (0 = off)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("proc-collapse"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Clean HTML (Not implemented)", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Switch(checked = initial.cleanHtml, onCheckedChange = null, enabled = false)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial.copy(policy = policy, mode = mode, skipTop = skip.toIntOrNull() ?: 0, collapseNewlines = collapse.toIntOrNull() ?: 0))
            }, modifier = Modifier.testTag("proc-save")) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
