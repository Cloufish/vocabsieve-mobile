package app.vsmobile.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.vsmobile.settings.PlayerPrefs
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun PlayerSettingsScreen(settings: PlayerSettings, modifier: Modifier = Modifier) {
    val prefs by settings.prefs.collectAsState(initial = PlayerPrefs(emptyList()))
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            scope.launch { settings.addRoot(uri.toString()) }
        }
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Library folders", style = MaterialTheme.typography.titleMedium)
        prefs.libraryRoots.forEach { root ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(Uri.decode(root).substringAfterLast(':'), Modifier.weight(1f))
                TextButton(onClick = {
                    scope.launch {
                        settings.removeRoot(root)
                        // Read-only grant we took ourselves; release it so it doesn't pile up.
                        runCatching {
                            context.contentResolver.releasePersistableUriPermission(
                                Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        }
                    }
                }) { Text("Remove") }
            }
        }
        Button(onClick = { picker.launch(null) }) { Text("Add library folder") }

        Text("Skip interval: ${prefs.skipSeconds} s")
        Slider(
            value = prefs.skipSeconds.toFloat(),
            onValueChange = { v -> scope.launch { settings.setSkipSeconds(v.roundToInt()) } },
            valueRange = 5f..60f,
            steps = 54,
        )

        Text("Default speed: ${"%.1f".format(prefs.defaultSpeed)}x")
        Slider(
            value = prefs.defaultSpeed,
            onValueChange = { v -> scope.launch { settings.setDefaultSpeed((v * 10).roundToInt() / 10f) } },
            valueRange = 0.5f..3.0f,
            steps = 24,
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Pause after tapping a word", Modifier.weight(1f))
            Switch(checked = prefs.autoPauseOnTap, onCheckedChange = { b -> scope.launch { settings.setAutoPause(b) } })
        }
    }
}
