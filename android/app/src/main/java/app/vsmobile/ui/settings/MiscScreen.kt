package app.vsmobile.ui.settings

import android.app.ActivityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.settings.IMAGE_FORMATS
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.settings.MiningSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun MiscScreen(
    miningSettings: MiningSettings,
    onReset: suspend () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mining by miningSettings.prefs.collectAsStateWithLifecycle(initialValue = MiningPrefs())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // 0 stands for "Default" (the stored -1).
    var quality by remember(mining.imageQuality) { mutableFloatStateOf(mining.imageQuality.coerceAtLeast(0).toFloat()) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Capitalize first letter", Modifier.weight(1f))
            Switch(checked = mining.capitalizeFirst, onCheckedChange = { scope.launch { miningSettings.setCapitalizeFirst(it) } })
        }

        Text("Image format", style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            IMAGE_FORMATS.forEachIndexed { i, f ->
                SegmentedButton(
                    selected = mining.imageFormat == f,
                    onClick = { scope.launch { miningSettings.setImageFormat(f) } },
                    shape = SegmentedButtonDefaults.itemShape(i, IMAGE_FORMATS.size),
                ) { Text(f.uppercase()) }
            }
        }

        val q = quality.roundToInt()
        Text("Image quality: ${if (q == 0) "Default" else q.toString()}", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = quality,
            onValueChange = { quality = it },
            onValueChangeFinished = { scope.launch { miningSettings.setImageQuality(if (quality.roundToInt() == 0) -1 else quality.roundToInt()) } },
            valueRange = 0f..100f,
            steps = 99,
            enabled = mining.imageFormat != "png",
        )
        if (mining.imageFormat == "png") Text("PNG is lossless; quality doesn't apply.", style = MaterialTheme.typography.bodySmall)

        OutlinedButton(onClick = { confirmReset = true }, Modifier.fillMaxWidth()) { Text("Reset settings") }
        Button(
            onClick = { confirmDelete = true },
            Modifier.fillMaxWidth(),
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        ) { Text("Delete all user data") }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset settings?") },
            text = { Text("All settings go back to their defaults. Profiles and library folders are kept, and so are your notes, dictionaries, favourites, positions and the history of heard words and lookups.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    scope.launch { onReset(); onMessage("Settings reset") }
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all user data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This removes your notes, imported dictionaries, settings, favourites, playback positions and the history of heard words and lookups, and the app restarts empty. " +
                            "Your audiobook files and your Anki collection are not touched.",
                    )
                    Text("Type DELETE to confirm.")
                    OutlinedTextField(value = typed, onValueChange = { typed = it }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = typed == "DELETE",
                    onClick = {
                        confirmDelete = false
                        context.getSystemService(ActivityManager::class.java).clearApplicationUserData()
                    },
                ) { Text("Delete everything") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
