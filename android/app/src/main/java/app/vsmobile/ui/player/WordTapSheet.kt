package app.vsmobile.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.vsmobile.transcript.WordTap
import app.vsmobile.transcript.tokenize

/** Placeholder until the mining sheet arrives in plan A3. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordTapSheet(tap: WordTap, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp).padding(bottom = 24.dp)) {
            val tokens = tokenize(tap.cue.text)
            Text(
                buildAnnotatedString {
                    tokens.forEachIndexed { i, t ->
                        if (i == tap.tokenIndex) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(t.text) } else append(t.text)
                    }
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(tap.word, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text("Mining arrives in plan A3", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
