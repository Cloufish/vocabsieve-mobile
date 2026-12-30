package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import app.vsmobile.R
import app.vsmobile.dict.LingvaSource
import app.vsmobile.ui.theme.textAligned
import app.vsmobile.lang.LemmaPolicy
import app.vsmobile.pron.PRON_SOURCE_NAMES
import app.vsmobile.settings.MiningPrefs
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.settings.MiningSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** [list] with the item at [i] swapped with its neighbour [delta] away; unchanged at the ends. */
internal fun <T> moved(list: List<T>, i: Int, delta: Int): List<T> {
    val j = i + delta
    if (i !in list.indices || j !in list.indices) return list
    return list.toMutableList().also { it[i] = list[j]; it[j] = list[i] }
}

@Composable
fun SourcesScreen(
    settings: MiningSettings,
    installed: Flow<List<String>>,
    builtIns: List<String>,
    modifier: Modifier = Modifier,
    /** The profile whose groups are shown (the active one); null shows no profile line. */
    profileName: String? = null,
    /** This build may ask Google Translate itself; the Google Play build may not. */
    googleDirect: Boolean = true,
) {
    val loadedPrefs by settings.prefs.collectAsStateWithLifecycle(initialValue = null)
    val loadedInstalled by installed.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val prefs = loadedPrefs
    val installedNames = loadedInstalled
    // Until both have loaded, the lists would be defaults and every edit would be made against them.
    if (prefs == null || installedNames == null) {
        Box(modifier.fillMaxSize().testTag("sources-loading"), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val known = builtIns.toSet() + installedNames
    val g1 = prefs.group1
    val g2 = prefs.group2
    val available = (builtIns + installedNames).distinct().filter { it !in g1 && it !in g2 }

    /** Edits are made against the stored lists inside one DataStore edit, never against what was last drawn. */
    fun edit(f: (List<String>, List<String>) -> Pair<List<String>, List<String>>) {
        scope.launch { settings.updateGroups(f) }
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (profileName != null) {
            Text(
                "Profile: $profileName",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("Group 1", style = MaterialTheme.typography.titleMedium)
        Text("The first one that knows the word gives the definition.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (g1.isEmpty()) Text("No sources", style = MaterialTheme.typography.bodySmall)
        g1.forEachIndexed { i, name ->
            SourceRow("g1", i, name, name in known, g1.size, moveLabel = "Move to Group 2",
                onUp = { edit { a, b -> moved(a, a.indexOf(name), -1) to b } },
                onDown = { edit { a, b -> moved(a, a.indexOf(name), 1) to b } },
                onMove = { edit { a, b -> (a - name) to (if (name in b) b else b + name) } },
                onRemove = { edit { a, b -> (a - name) to b } })
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Group 2", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = prefs.group2Enabled,
                onCheckedChange = { b -> scope.launch { settings.setGroup2Enabled(b) } },
                modifier = Modifier.testTag("group2-enabled"),
            )
        }
        if (g2.isEmpty()) Text("No sources", style = MaterialTheme.typography.bodySmall)
        g2.forEachIndexed { i, name ->
            SourceRow("g2", i, name, name in known, g2.size, moveLabel = "Move to Group 1",
                onUp = { edit { a, b -> a to moved(b, b.indexOf(name), -1) } },
                onDown = { edit { a, b -> a to moved(b, b.indexOf(name), 1) } },
                onMove = { edit { a, b -> (if (name in a) a else a + name) to (b - name) } },
                onRemove = { edit { a, b -> a to (b - name) } })
        }
        HorizontalDivider()
        Text("Available", style = MaterialTheme.typography.titleMedium)
        if (available.isEmpty()) Text("Every source is in a group", style = MaterialTheme.typography.bodySmall)
        available.forEach { name ->
            Column {
                Text(name)
                if (name == LingvaSource.NAME) Text(
                    googleTranslateNote(googleDirect, prefs.lingvaUrl),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.textAligned()) {
                    TextButton(onClick = { edit { a, b -> (if (name in a || name in b) a else a + name) to b } }, modifier = Modifier.testTag("avail-add1-$name")) { Text("Add to Group 1") }
                    TextButton(onClick = { edit { a, b -> a to (if (name in a || name in b) b else b + name) } }, modifier = Modifier.testTag("avail-add2-$name")) { Text("Add to Group 2") }
                }
            }
        }
        HorizontalDivider()
        PronunciationSection(prefs, settings, scope)
    }
}

@Composable
private fun SourceRow(
    group: String,
    index: Int,
    name: String,
    isKnown: Boolean,
    size: Int,
    moveLabel: String,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().testTag("$group-row-$index"), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (isKnown) name else "$name (not installed)",
            color = if (isKnown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        // A single source has no order.
        if (size > 1) {
            IconButton(onClick = onUp, enabled = index > 0, modifier = Modifier.testTag("$group-up-$index")) {
                Icon(painterResource(R.drawable.ic_arrow_upward), contentDescription = "Ask $name earlier", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onDown, enabled = index < size - 1, modifier = Modifier.testTag("$group-down-$index")) {
                Icon(painterResource(R.drawable.ic_arrow_downward), contentDescription = "Ask $name later", modifier = Modifier.size(20.dp))
            }
        }
        Box {
            IconButton(onClick = { open = true }, modifier = Modifier.testTag("$group-more-$index")) {
                Icon(painterResource(R.drawable.ic_more), contentDescription = "More for $name", modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text(moveLabel) }, onClick = { open = false; onMove() }, modifier = Modifier.testTag("$group-move-$index"))
                DropdownMenuItem(text = { Text("Remove") }, onClick = { open = false; onRemove() }, modifier = Modifier.testTag("$group-remove-$index"))
            }
        }
    }
}

@Composable
private fun PronunciationSection(prefs: MiningPrefs, settings: MiningSettings, scope: kotlinx.coroutines.CoroutineScope) {
    var key by remember { mutableStateOf(prefs.forvoKey) }
    var show by remember { mutableStateOf(false) }
    var policyOpen by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Pronunciation", style = MaterialTheme.typography.titleMedium)
        PRON_SOURCE_NAMES.forEach { name ->
            Row(
                Modifier.fillMaxWidth().testTag("pron-source-$name").toggleable(
                    value = name in prefs.pronSources, role = Role.Checkbox,
                    onValueChange = { on -> scope.launch { settings.setPronSources(if (on) prefs.pronSources + name else prefs.pronSources - name) } },
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = name in prefs.pronSources, onCheckedChange = null)
                Text(name, Modifier.padding(start = 8.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Lemmatization", Modifier.weight(1f))
            Box {
                OutlinedButton(onClick = { policyOpen = true }, modifier = Modifier.testTag("pron-policy")) { Text(policyLabel(prefs.pronPolicy)) }
                DropdownMenu(expanded = policyOpen, onDismissRequest = { policyOpen = false }) {
                    LemmaPolicy.entries.forEach { p ->
                        DropdownMenuItem(text = { Text(policyLabel(p)) }, onClick = { policyOpen = false; scope.launch { settings.setPronPolicy(p) } })
                    }
                }
            }
        }
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; scope.launch { settings.setForvoKey(it) } },
            label = { Text("Forvo API key") },
            supportingText = { Text("Get a key at api.forvo.com") },
            singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { TextButton(onClick = { show = !show }, modifier = Modifier.testTag("forvo-key-toggle")) { Text(if (show) "Hide" else "Show") } },
            modifier = Modifier.fillMaxWidth().testTag("forvo-key"),
        )
    }
}
