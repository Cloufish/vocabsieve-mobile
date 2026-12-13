package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import app.vsmobile.settings.MiningPrefs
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
) {
    val prefs by settings.prefs.collectAsStateWithLifecycle(initialValue = MiningPrefs())
    val installedNames by installed.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val known = builtIns.toSet() + installedNames
    val g1 = prefs.group1
    val g2 = prefs.group2
    val available = (builtIns + installedNames).distinct().filter { it !in g1 && it !in g2 }

    fun save(new1: List<String>, new2: List<String>) {
        scope.launch {
            if (new1 != g1) settings.setGroup1(new1)
            if (new2 != g2) settings.setGroup2(new2)
        }
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Group 1", style = MaterialTheme.typography.titleMedium)
        if (g1.isEmpty()) Text("No sources", style = MaterialTheme.typography.bodySmall)
        g1.forEachIndexed { i, name ->
            SourceRow("g1", i, name, name in known, g1.size, moveLabel = "Move to Group 2",
                onUp = { save(moved(g1, i, -1), g2) },
                onDown = { save(moved(g1, i, 1), g2) },
                onMove = { save(g1 - name, g2 + name) },
                onRemove = { save(g1 - name, g2) })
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
                onUp = { save(g1, moved(g2, i, -1)) },
                onDown = { save(g1, moved(g2, i, 1)) },
                onMove = { save(g1 + name, g2 - name) },
                onRemove = { save(g1, g2 - name) })
        }
        HorizontalDivider()
        Text("Available", style = MaterialTheme.typography.titleMedium)
        if (available.isEmpty()) Text("Every source is in a group", style = MaterialTheme.typography.bodySmall)
        available.forEach { name ->
            Column {
                Text(name)
                Row {
                    TextButton(onClick = { save(g1 + name, g2) }, modifier = Modifier.testTag("avail-add1-$name")) { Text("Add to Group 1") }
                    TextButton(onClick = { save(g1, g2 + name) }, modifier = Modifier.testTag("avail-add2-$name")) { Text("Add to Group 2") }
                }
            }
        }
        HorizontalDivider()
        Text(
            "Pronunciation sources: Forvo (coming in a later update)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    Column(Modifier.fillMaxWidth().testTag("$group-row-$index")) {
        Text(if (isKnown) name else "$name (not installed)", color = if (isKnown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onUp, enabled = index > 0, modifier = Modifier.testTag("$group-up-$index")) { Text("↑") }
            TextButton(onClick = onDown, enabled = index < size - 1, modifier = Modifier.testTag("$group-down-$index")) { Text("↓") }
            TextButton(onClick = onMove, modifier = Modifier.testTag("$group-move-$index")) { Text(moveLabel) }
            TextButton(onClick = onRemove, modifier = Modifier.testTag("$group-remove-$index")) { Text("Remove") }
        }
    }
}
