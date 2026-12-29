package app.vsmobile.ui.hardcover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vsmobile.hardcover.BookRef
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.HardcoverException
import app.vsmobile.hardcover.HcDetails
import app.vsmobile.hardcover.details
import app.vsmobile.hardcover.lengthLabel
import app.vsmobile.hardcover.nextInSeriesLine
import app.vsmobile.hardcover.pageUrl
import app.vsmobile.hardcover.seriesLabel
import app.vsmobile.library.Book
import app.vsmobile.library.coverQuery

private sealed interface Info {
    data object Loading : Info
    data object None : Info
    data class Failed(val message: String) : Info
    data class Found(val details: HcDetails) : Info
}

/**
 * What Hardcover knows about library book [bookId]: its authors, series and the next book in it (and whether the
 * [library] has that one), length, narrators, genres, moods and description.
 */
@Composable
fun HardcoverBookInfo(hardcover: Hardcover, bookId: String, ref: BookRef, library: List<Book>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf<Info>(Info.Loading) }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        info = Info.Loading
        info = try {
            val book = hardcover.lookup(bookId, ref)
            if (book == null) Info.None else hardcover.details(book.id)?.let { Info.Found(it) } ?: Info.None
        } catch (e: HardcoverException) {
            Info.Failed(e.message.orEmpty())
        }
    }
    val found = (info as? Info.Found)?.details
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(found?.book?.title ?: "About this book") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (val i = info) {
                    Info.Loading -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text("Looking it up on Hardcover\u2026")
                    }
                    Info.None -> Text("Hardcover has no book called \"${coverQuery(ref.title)}\". Rate it to pick one.")
                    is Info.Failed -> {
                        Text(i.message, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { attempt++ }) { Text("Try again") }
                    }
                    is Info.Found -> {
                        val d = i.details
                        Text(authorLine(d.book), style = MaterialTheme.typography.bodyMedium)
                        Text(ratingsLine(d.book), style = MaterialTheme.typography.bodySmall)
                        d.series?.let { s ->
                            Text(seriesLabel(s), style = MaterialTheme.typography.bodyMedium)
                            nextInSeriesLine(s, library)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        lengthLabel(d.pages, d.audioSeconds)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (d.narrators.isNotEmpty()) Text("Read by ${d.narrators.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                        if (d.genres.isNotEmpty()) Labelled("Genres", d.genres.joinToString(", "))
                        if (d.moods.isNotEmpty()) Labelled("Moods", d.moods.joinToString(", "))
                        d.description?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = if (expanded) Int.MAX_VALUE else 8,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable { expanded = !expanded }.testTag("hardcover-description"),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            found?.book?.pageUrl()?.let { url -> TextButton(onClick = { openUrl(context, url) }) { Text("Open on Hardcover") } }
        },
    )
}

@Composable
private fun Labelled(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
