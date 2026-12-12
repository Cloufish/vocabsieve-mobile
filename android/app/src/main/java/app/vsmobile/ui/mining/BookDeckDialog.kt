package app.vsmobile.ui.mining

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.vsmobile.AppContainer
import app.vsmobile.data.BookPrefs
import app.vsmobile.library.Book
import app.vsmobile.mining.suggestedBookDeck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/** Per-book deck: a text field, a picker over Anki's decks, and use-for-this-book / use-global / cancel. */
@Composable
fun BookDeckDialog(
    initial: String,
    globalDeck: String,
    deckNames: List<String>?,
    onUse: (String) -> Unit,
    onUseGlobal: () -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    var menu by remember { mutableStateOf(false) }
    val missing = deckNames != null && text.isNotBlank() && text.trim() !in deckNames
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Deck for this book") },
        text = {
            Column {
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().testTag("deck-field"))
                if (!deckNames.isNullOrEmpty()) {
                    Box {
                        TextButton(onClick = { menu = true }) { Text("Choose from Anki \u25BE") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            deckNames.forEach { d -> DropdownMenuItem(text = { Text(d) }, onClick = { text = d; menu = false }) }
                        }
                    }
                }
                if (missing) Text(DECK_MISSING_MESSAGE, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Text("Global deck: $globalDeck", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onUse(text) }, enabled = text.isNotBlank()) { Text("Use for this book") } },
        dismissButton = {
            Column {
                TextButton(onClick = onUseGlobal) { Text("Use global deck") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        },
    )
}

/** The dialog for the player's book menu, which has no mining sheet to ask. */
@Composable
fun BookDeckDialogHost(book: Book, container: AppContainer, onDismiss: () -> Unit, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf<Triple<String, String?, List<String>?>?>(null) }
    LaunchedEffect(book.id) {
        val global = container.ankiSettings.prefs.first().deck
        val override = try {
            container.database.bookPrefsDao().get(book.id)?.deckOverride
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        loaded = Triple(global, override, container.ankiConnect.deckNames().getOrNull())
    }
    val (global, override, names) = loaded ?: return
    fun save(deck: String?) {
        scope.launch {
            try {
                container.database.bookPrefsDao().upsert(BookPrefs(book.id, deck?.trim()?.takeIf { it.isNotEmpty() }))
                if (deck != null && names != null && deck.trim() !in names) onMessage(DECK_MISSING_MESSAGE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Couldn't save deck: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        onDismiss()
    }
    BookDeckDialog(
        initial = override ?: suggestedBookDeck(global, book.title),
        globalDeck = global,
        deckNames = names,
        onUse = ::save,
        onUseGlobal = { save(null) },
        onCancel = onDismiss,
    )
}
