package app.vsmobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.data.Bookmark
import kotlinx.coroutines.flow.Flow

/** `cueText`, or "(no transcript) m:ss" for a bookmark saved without one. */
internal fun bookmarkTitle(b: Bookmark): String = b.cueText ?: "(no transcript) ${formatTime(b.positionMs)}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksSheet(
    bookmarks: Flow<List<Bookmark>>,
    onOpen: (Bookmark) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
    /** The line under each bookmark's text; the chapter and time by default. */
    subtitle: (Bookmark) -> String = { "${it.chapterName} \u00B7 ${formatTime(it.positionMs)}" },
) {
    val list by bookmarks.collectAsStateWithLifecycle(initialValue = emptyList())
    ModalBottomSheet(onDismissRequest = onDismiss) {
        if (list.isEmpty()) {
            Text("No bookmarks yet. The bookmark button keeps the line you are at.", modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = MaterialTheme.typography.bodyLarge)
        }
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            items(list, key = { it.id }) { b -> BookmarkRow(b, subtitle(b), onOpen = { onOpen(b) }, onDelete = { onDelete(b.id) }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarkRow(b: Bookmark, subtitle: String, onOpen: () -> Unit, onDelete: () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        if (state.currentValue != SwipeToDismissBoxValue.Settled) onDelete()
    }
    SwipeToDismissBox(state, backgroundContent = { Box(Modifier.fillMaxWidth()) }) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onOpen)
                .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).testTag("bookmark-${b.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(bookmarkTitle(b), style = MaterialTheme.typography.bodyLarge.copy(fontFamily = app.vsmobile.ui.theme.ReadingFamily), maxLines = 3)
                Text(app.vsmobile.ui.theme.numerals(subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            TextButton(onClick = onDelete, modifier = Modifier.testTag("bookmark-delete-${b.id}")) { Text("Delete") }
        }
    }
}
