package app.vsmobile.ui.player

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Whether to offer rating [bookId] on Hardcover: it is finished, not rated, and the offer wasn't answered yet. */
internal fun showsRatingPrompt(bookId: String, hasToken: Boolean, finished: Set<String>, done: Set<String>, rated: Set<String>): Boolean =
    hasToken && bookId in finished && bookId !in done && bookId !in rated

/** Above the player's controls once the book is finished: rate it on Hardcover, or not now; [next] names the next book in its series. */
@Composable
internal fun FinishedPrompt(onRate: () -> Unit, onDismiss: () -> Unit, next: String? = null) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().testTag("finished-prompt")) {
        androidx.compose.foundation.layout.Column {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Finished! Rate it on Hardcover?", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Not now") }
                TextButton(onClick = onRate) { Text("Rate") }
            }
            next?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) }
        }
    }
}
