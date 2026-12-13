package app.vsmobile.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.PlayerPrefs
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun PlayerSettingsScreen(settings: PlayerSettings, miningSettings: MiningSettings, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val prefs by settings.prefs.collectAsStateWithLifecycle(initialValue = PlayerPrefs(emptyList()))
    val mining by miningSettings.prefs.collectAsStateWithLifecycle(initialValue = MiningPrefs())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val picker = rememberRootPicker(
        onPicked = { uri -> scope.launch { settings.addRoot(uri) } },
        onError = onMessage,
    )
    // Local slider state so dragging is smooth; persisted when the drag finishes.
    var skip by remember(prefs.skipSeconds) { mutableFloatStateOf(prefs.skipSeconds.toFloat()) }
    var speed by remember(prefs.defaultSpeed) { mutableFloatStateOf(prefs.defaultSpeed) }
    var lastN by remember(mining.lastNSeconds) { mutableFloatStateOf(mining.lastNSeconds.toFloat()) }
    var clipPadding by remember(mining.clipPaddingMs) { mutableFloatStateOf(mining.clipPaddingMs.toFloat()) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Library folders", style = MaterialTheme.typography.titleMedium)
        prefs.libraryRoots.forEach { root ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(rootLabel(root), Modifier.weight(1f))
                TextButton(onClick = {
                    scope.launch {
                        settings.removeRoot(root)
                        // Release the read grant we took, so grants don't pile up.
                        try {
                            context.contentResolver.releasePersistableUriPermission(
                                Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        } catch (e: SecurityException) {
                            // grant was already gone
                        }
                    }
                }) { Text("Remove") }
            }
        }
        Button(onClick = picker) { Text("Add library folder") }

        Text("Skip interval: ${skip.roundToInt()} s")
        Slider(
            value = skip,
            onValueChange = { skip = it },
            onValueChangeFinished = { scope.launch { settings.setSkipSeconds(skip.roundToInt()) } },
            valueRange = 5f..60f,
            steps = 54,
        )

        Text("Default speed: ${"%.1f".format((speed * 10).roundToInt() / 10f)}x")
        Slider(
            value = speed,
            onValueChange = { speed = it },
            onValueChangeFinished = { scope.launch { settings.setDefaultSpeed((speed * 10).roundToInt() / 10f) } },
            valueRange = 0.5f..3.0f,
            steps = 24,
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Pause after tapping a word", Modifier.weight(1f))
            Switch(checked = prefs.autoPauseOnTap, onCheckedChange = { b -> scope.launch { settings.setAutoPause(b) } })
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Download missing covers")
                Text(
                    "For books with no cover image, search Apple Books and Open Library by the folder name",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = prefs.downloadCovers, onCheckedChange = { b -> scope.launch { settings.setDownloadCovers(b) } })
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Headset \"next\" button mines the current sentence", Modifier.weight(1f))
            Switch(checked = mining.headsetNextMines, onCheckedChange = { b -> scope.launch { miningSettings.setHeadsetNextMines(b) } })
        }

        Text("\"Mine this moment\" length: ${lastN.roundToInt()} s")
        Slider(
            value = lastN,
            onValueChange = { lastN = it },
            onValueChangeFinished = { scope.launch { miningSettings.setLastNSeconds(lastN.roundToInt()) } },
            valueRange = 5f..60f,
            steps = 54,
        )

        Text("Clip padding: ${clipPadding.roundToInt()} ms")
        Slider(
            value = clipPadding,
            onValueChange = { clipPadding = (it / 50).roundToInt() * 50f },
            onValueChangeFinished = { scope.launch { miningSettings.setClipPaddingMs(clipPadding.roundToInt()) } },
            valueRange = 0f..1000f,
            steps = 19,
        )
        Text("Extra audio kept before and after a mined sentence.", style = MaterialTheme.typography.bodySmall)
    }
}
