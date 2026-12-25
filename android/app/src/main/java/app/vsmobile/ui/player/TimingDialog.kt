package app.vsmobile.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.vsmobile.transcript.MAX_CUE_SHIFT_MS
import app.vsmobile.transcript.cueShiftLabel

/** Moves this book's transcript against the audio, for subtitles that run ahead of or behind the voice. */
@Composable
fun TimingDialog(offsetMs: Long, onChange: (Long) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Transcript timing") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "If a line lights up before you hear it, move the text later; if it lights up after, move it earlier. " +
                        "Card audio is cut with the same timing. Applies to this book only.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    app.vsmobile.ui.theme.numerals(cueShiftLabel(offsetMs)),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag("timing-value"),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepButton("\u22120.5", "timing-earlier-big", offsetMs > -MAX_CUE_SHIFT_MS) { onChange(offsetMs - 500) }
                    StepButton("\u22120.1", "timing-earlier", offsetMs > -MAX_CUE_SHIFT_MS) { onChange(offsetMs - 100) }
                    StepButton("+0.1", "timing-later", offsetMs < MAX_CUE_SHIFT_MS) { onChange(offsetMs + 100) }
                    StepButton("+0.5", "timing-later-big", offsetMs < MAX_CUE_SHIFT_MS) { onChange(offsetMs + 500) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { TextButton(onClick = { onChange(0) }, enabled = offsetMs != 0L, modifier = Modifier.testTag("timing-reset")) { Text("Reset") } },
    )
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.StepButton(label: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = Modifier.weight(1f).testTag(tag),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
    ) { Text(app.vsmobile.ui.theme.numerals(label)) }
}
