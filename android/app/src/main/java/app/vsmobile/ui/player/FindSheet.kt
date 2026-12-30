package app.vsmobile.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vsmobile.transcript.Cue
import java.text.Normalizer
import java.util.Locale

/** Lowercased and without accents, so "uber" finds "über" and "ecole" finds "École". */
internal fun fold(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)

/** Indexes of the cues whose text contains [query] (ignoring case and accents); none for a blank query. */
fun findCues(cues: List<Cue>, query: String): List<Int> {
    val q = fold(query.trim())
    if (q.isEmpty()) return emptyList()
    return cues.indices.filter { fold(cues[it].text).contains(q) }
}

/** [text] with the first match of [query] in [style]. Folding keeps lengths for the Latin, Greek and Cyrillic letters this targets. */
internal fun highlighted(text: String, query: String, style: SpanStyle = SpanStyle(fontWeight = FontWeight.Bold)): AnnotatedString {
    val folded = fold(text)
    val q = fold(query.trim())
    val at = if (q.isEmpty() || folded.length != text.length) -1 else folded.indexOf(q)
    return buildAnnotatedString {
        append(text)
        if (at >= 0) addStyle(style, at, at + q.length)
    }
}

/** Find a word or phrase in this chapter's transcript; tapping a result plays from that line. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindSheet(cues: List<Cue>, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val hits = remember(cues, query) { findCues(cues, query) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Find in this chapter") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("find-query"),
        )
        if (query.isNotBlank()) {
            Text(
                app.vsmobile.ui.theme.numerals(if (hits.size == 1) "1 line" else "${hits.size} lines"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(bottom = 24.dp)) {
            items(hits, key = { it }) { i ->
                Row(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("find-hit-$i")) {
                    Text(
                        app.vsmobile.ui.theme.numerals(formatTime(cues[i].startMs)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(end = 12.dp, top = 2.dp),
                    )
                    Text(highlighted(cues[i].text, query, app.vsmobile.ui.theme.markedWord()), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = app.vsmobile.ui.theme.ReadingFamily))
                }
            }
        }
    }
}
