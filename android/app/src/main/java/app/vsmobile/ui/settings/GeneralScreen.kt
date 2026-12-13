package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import app.vsmobile.settings.FORVO_FORMATS
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.data.FreqList
import app.vsmobile.lang.languageInfo
import kotlinx.coroutines.flow.Flow
import androidx.compose.ui.platform.testTag
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.Profile
import app.vsmobile.settings.WebPreset
import app.vsmobile.settings.presetOf
import kotlinx.coroutines.launch

private const val WORD_MARK = "@@@@"

/** True for a pattern that can be saved: it must contain the word placeholder. */
internal fun isValidWebPattern(pattern: String) = pattern.contains(WORD_MARK)

@Composable
fun GeneralScreen(
    miningSettings: MiningSettings,
    profile: Profile?,
    freqListsFlow: Flow<List<FreqList>>,
    onOpenProfiles: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val freqLists by freqListsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val miningLoaded by miningSettings.prefs.collectAsStateWithLifecycle(initialValue = null)
    val mining = miningLoaded ?: MiningPrefs()
    val scope = rememberCoroutineScope()
    val lang = languageInfo(profile?.lang ?: "de")
    val translateTo = profile?.translateTo?.let { languageInfo(it).englishName } ?: "English"

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Target language", style = MaterialTheme.typography.titleMedium)
                Text("${lang.englishName} (change in Profiles)", style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onOpenProfiles) { Text("Profiles") }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Bold selected word", Modifier.weight(1f))
            Switch(checked = mining.boldWord, onCheckedChange = { scope.launch { miningSettings.setBoldWord(it) } })
        }

        Column {
            Text("Translate to", style = MaterialTheme.typography.titleMedium)
            Text("$translateTo (set in Profiles)", style = MaterialTheme.typography.bodyMedium)
        }

        Text("Web lookup", style = MaterialTheme.typography.titleMedium)
        miningLoaded?.let { WebLookupEditor(it.webLookupPattern, lang, onSave = { scope.launch { miningSettings.setWebLookupPattern(it) } }) }

        Column {
            Text("Forvo audio format", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FORVO_FORMATS.forEach { f ->
                    FilterChip(
                        selected = mining.forvoFormat == f, onClick = { scope.launch { miningSettings.setForvoFormat(f) } },
                        label = { Text(f) }, modifier = Modifier.testTag("forvo-format-$f"),
                    )
                }
            }
            Text("mp3 plays on iOS", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        FreqListPicker(mining.freqList, freqLists.filter { it.lang == lang.code }.map { it.name }) { name -> scope.launch { miningSettings.setFreqList(name) } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Lemmatize before looking up frequency", Modifier.weight(1f))
            Switch(checked = mining.lemmatizeFreq, onCheckedChange = { scope.launch { miningSettings.setLemmatizeFreq(it) } }, modifier = Modifier.testTag("lemmatize-freq"))
        }
    }
}

/** "None" plus the lists in [names]; [selected] is shown even when it is no longer in [names]. */
@Composable
private fun FreqListPicker(selected: String?, names: List<String>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text("Frequency list", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth().testTag("freq-list")) { Text(selected ?: "None") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("None") }, onClick = { open = false; onSelect(null) })
            names.forEach { n -> DropdownMenuItem(text = { Text(n) }, onClick = { open = false; onSelect(n) }) }
        }
    }
}

/**
 * The mode (preset or custom) and the custom field's text are local state set once per language: saving never writes
 * back into them, so typing can't be interrupted by the DataStore emission of an earlier save.
 */
@Composable
private fun WebLookupEditor(saved: String, lang: app.vsmobile.lang.LanguageInfo, onSave: (String) -> Unit) {
    var custom by remember(lang.code) { mutableStateOf(presetOf(saved, lang) == WebPreset.CUSTOM) }
    var text by remember(lang.code) { mutableStateOf(saved) }
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val invalid = custom && !isValidWebPattern(text)
    val commit = { if (isValidWebPattern(text)) onSave(text.trim()) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) {
                Text(if (custom) WebPreset.CUSTOM.label else presetOf(saved, lang).label)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                WebPreset.entries.forEach { preset ->
                    DropdownMenuItem(
                        text = { Text(preset.label) },
                        onClick = {
                            open = false
                            val pattern = preset.pattern(lang)
                            if (pattern == null) custom = true else { custom = false; onSave(pattern) }
                        },
                    )
                }
            }
        }
        if (custom) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("URL pattern") },
                isError = invalid,
                supportingText = { Text(if (invalid) "Must contain $WORD_MARK where the word goes (not saved)" else "$WORD_MARK stands for the word") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged {
                    if (focused && !it.isFocused) commit()
                    focused = it.isFocused
                },
            )
        }
    }
}
