package app.vsmobile.ui.hardcover

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.vsmobile.R
import app.vsmobile.hardcover.BookRef
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.HardcoverException
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.MyBook
import app.vsmobile.hardcover.pageUrl
import app.vsmobile.hardcover.scoreLabel
import app.vsmobile.library.coverQuery
import kotlinx.coroutines.launch
import java.util.Locale

/** The rating after tapping star [tapped]: that many stars, or half a star less when it shows that many already. */
internal fun nextRating(current: Double, tapped: Int): Double = if (current == tapped.toDouble()) tapped - 0.5 else tapped.toDouble()

/** "3" or "4.5". */
internal fun starsText(rating: Double): String =
    if (rating % 1.0 == 0.0) rating.toInt().toString() else String.format(Locale.ROOT, "%.1f", rating)

/** "Michael Ende · 1973". */
internal fun authorLine(book: HcBook): String =
    listOfNotNull(book.authors.take(2).joinToString(", ").ifEmpty { null }, book.year?.toString()).joinToString(" \u00B7 ")

/** "★ 4.3 · 250 ratings". */
internal fun ratingsLine(book: HcBook): String =
    scoreLabel(book)?.let { "$it \u00B7 ${book.ratingsCount} rating${if (book.ratingsCount == 1) "" else "s"}" } ?: "No ratings on Hardcover yet"

private sealed interface Match {
    data object Loading : Match
    data object None : Match
    data class Found(val book: HcBook) : Match
    data class Failed(val message: String) : Match
}

/**
 * Rates a library book on Hardcover: finds its Hardcover book (the user can pick another), shows the user's earlier
 * rating, and saves the new one, marking the book read.
 */
@Composable
fun HardcoverRateDialog(
    hardcover: Hardcover,
    bookId: String,
    ref: BookRef,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
    /** The language being learnt, named in the review field: a review is writing practice. */
    language: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ownName = remember(ref) { coverQuery(ref.title) }
    var attempt by remember { mutableIntStateOf(0) }
    var match by remember { mutableStateOf<Match>(Match.Loading) }
    var mine by remember { mutableStateOf<MyBook?>(null) }
    var rating by remember { mutableStateOf(0.0) }
    var review by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(ownName) }
    var results by remember { mutableStateOf<List<HcBook>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(attempt) {
        match = Match.Loading
        match = try {
            hardcover.lookup(bookId, ref)?.let { Match.Found(it) } ?: Match.None.also { picking = true }
        } catch (e: HardcoverException) {
            Match.Failed(e.message.orEmpty())
        }
    }
    val found = (match as? Match.Found)?.book
    LaunchedEffect(found?.id) {
        mine = null
        if (found == null) return@LaunchedEffect
        mine = try {
            hardcover.myBook(found.id)
        } catch (e: HardcoverException) {
            error = e.message
            null
        }
        mine?.rating?.let { if (rating == 0.0) rating = it }
        mine?.review?.let { if (review.isBlank()) review = it }
    }
    val search = {
        searching = true
        error = null
        scope.launch {
            results = try {
                hardcover.search(query.trim())
            } catch (e: HardcoverException) {
                error = e.message
                emptyList()
            }
            searching = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rate on Hardcover") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (val m = match) {
                    Match.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Text("Looking it up on Hardcover\u2026", Modifier.padding(start = 12.dp))
                    }
                    is Match.Failed -> {
                        Text(m.message, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { attempt++ }) { Text("Try again") }
                    }
                    Match.None -> Text("Hardcover has no book called \"$ownName\"")
                    is Match.Found -> {
                        Text(m.book.title, style = MaterialTheme.typography.titleMedium)
                        authorLine(m.book).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        Text(ratingsLine(m.book), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!picking) TextButton(onClick = { picking = true }) { Text("Not this book?") }
                    }
                }
                if (picking) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search Hardcover") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) search() }),
                        trailingIcon = {
                            TextButton(onClick = { search() }, enabled = query.isNotBlank() && !searching, modifier = Modifier.testTag("hardcover-search")) { Text("Search") }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("hardcover-query"),
                    )
                    if (searching) CircularProgressIndicator(Modifier.size(20.dp))
                    results?.let { list ->
                        if (list.isEmpty() && !searching) Text("Nothing found", style = MaterialTheme.typography.bodyMedium)
                        for (b in list) {
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    scope.launch {
                                        hardcover.choose(bookId, b)
                                        match = Match.Found(b)
                                        picking = false
                                        results = null
                                    }
                                }.padding(vertical = 8.dp),
                            ) {
                                Text(b.title, style = MaterialTheme.typography.bodyLarge)
                                authorLine(b).takeIf { it.isNotEmpty() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if (found != null && !picking) {
                    RatingStars(rating, onRate = { rating = it }, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        if (rating > 0) "${starsText(rating)} of 5" else "Tap a star; tap it again for half a star less",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    mine?.rating?.let { Text("You rated it ${starsText(it)} \u2605 on Hardcover", style = MaterialTheme.typography.bodySmall) }
                    androidx.compose.material3.OutlinedTextField(
                        value = review,
                        onValueChange = { review = it },
                        label = { Text(if (language != null) "Review in $language (optional)" else "Review (optional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("hardcover-review"),
                    )
                    Text("Saving marks the book as read on Hardcover.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = found != null && rating > 0 && !saving && !picking,
                onClick = {
                    val book = found ?: return@TextButton
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            hardcover.rate(book.id, rating, mine, libraryBookId = bookId, review = review, audio = ref.info == null)
                            onSaved("Rated ${starsText(rating)} \u2605 on Hardcover")
                            onDismiss()
                        } catch (e: HardcoverException) {
                            error = e.message
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                found?.pageUrl()?.let { url -> TextButton(onClick = { openUrl(context, url) }) { Text("Open") } }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** Five stars; tapping one gives that many, tapping it again half a star less. */
@Composable
internal fun RatingStars(rating: Double, onRate: (Double) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier) {
        for (n in 1..5) {
            val fill = (rating - (n - 1)).coerceIn(0.0, 1.0)
            IconButton(
                onClick = { onRate(nextRating(rating, n)) },
                modifier = Modifier.testTag("star-$n").semantics { contentDescription = "$n star${if (n == 1) "" else "s"}" },
            ) {
                Box {
                    Icon(painterResource(R.drawable.ic_star_outline), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (fill > 0) Icon(
                        painterResource(R.drawable.ic_star), contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                        modifier = if (fill < 1) Modifier.clip(StartHalf) else Modifier,
                    )
                }
            }
        }
    }
}

/** The start half of a box (the right half in right-to-left text), for a half star. */
private val StartHalf = GenericShape { size, direction ->
    val half = size.width / 2
    addRect(if (direction == LayoutDirection.Ltr) Rect(0f, 0f, half, size.height) else Rect(half, 0f, size.width, size.height))
}

/** Opens [url] in the app that handles it (Hardcover's, or the browser). */
fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No browser: nothing to open it with.
    }
}
