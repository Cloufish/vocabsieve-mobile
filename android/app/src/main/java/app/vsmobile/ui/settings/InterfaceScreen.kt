package app.vsmobile.ui.settings

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.settings.Accent
import app.vsmobile.settings.FreqDisplay
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.settings.InterfaceSettings
import app.vsmobile.settings.MAX_TEXT_SCALE
import app.vsmobile.settings.MIN_TEXT_SCALE
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.ThemeMode
import app.vsmobile.ui.theme.ScaledText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InterfaceScreen(settings: InterfaceSettings, miningSettings: MiningSettings, modifier: Modifier = Modifier) {
    val prefs by settings.prefs.collectAsStateWithLifecycle(initialValue = InterfacePrefs())
    val mining by miningSettings.prefs.collectAsStateWithLifecycle(initialValue = MiningPrefs())
    val scope = rememberCoroutineScope()
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val accentEnabled = !(prefs.dynamicColor && dynamicSupported)
    var scale by remember(prefs.textScale) { mutableFloatStateOf(prefs.textScale) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Theme", style = MaterialTheme.typography.titleMedium)
        ThemeMode.entries.forEach { mode ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = prefs.theme == mode, role = Role.RadioButton) { scope.launch { settings.setTheme(mode) } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = prefs.theme == mode, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(mode.name.lowercase().replaceFirstChar { it.uppercase() })
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Material You colours")
                if (!dynamicSupported) Text("Android 12+", style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = prefs.dynamicColor && dynamicSupported,
                onCheckedChange = { scope.launch { settings.setDynamicColor(it) } },
                enabled = dynamicSupported,
            )
        }

        Text("Colours", style = MaterialTheme.typography.titleMedium)
        FlowRow(Modifier.alpha(if (accentEnabled) 1f else 0.4f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Accent.entries.forEach { a ->
                val selected = prefs.accent == a
                // The page colour with a dot of ink, so each choice shows what the screens will look like.
                val page = app.vsmobile.ui.theme.accentColorScheme(a, dark = false).surface
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(40.dp).background(page, CircleShape)
                            .border(BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant), CircleShape)
                            .clickable(enabled = accentEnabled, role = Role.RadioButton, onClickLabel = a.label) { scope.launch { settings.setAccent(a) } },
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(18.dp).background(Color(a.seed), CircleShape)) }
                    Text(a.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }

        Text("Text size: ${(scale * 100).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = scale,
            onValueChange = { scale = (it * 10).roundToInt() / 10f },
            onValueChangeFinished = { scope.launch { settings.setTextScale(scale) } },
            valueRange = MIN_TEXT_SCALE..MAX_TEXT_SCALE,
            steps = 7,
        )
        Text("Applies to the transcript, the e-book reader and the mining sheet.", style = MaterialTheme.typography.bodySmall)
        ScaledText(scale) {
            Text("The quick brown fox jumps over the lazy dog.", style = MaterialTheme.typography.bodyLarge)
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Allow editing definitions", Modifier.weight(1f))
            Switch(checked = mining.allowEditDefinitions, onCheckedChange = { scope.launch { miningSettings.setAllowEditDefinitions(it) } })
        }

        Text("Frequency display", style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FreqDisplay.entries.forEachIndexed { i, f ->
                SegmentedButton(
                    selected = prefs.freqDisplay == f,
                    onClick = { scope.launch { settings.setFreqDisplay(f) } },
                    shape = SegmentedButtonDefaults.itemShape(i, FreqDisplay.entries.size),
                ) { Text(if (f == FreqDisplay.STARS) "Stars" else "Rank") }
            }
        }
    }
}
