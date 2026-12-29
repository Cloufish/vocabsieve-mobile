package app.vsmobile.ui.hardcover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.HardcoverException
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.STATUS_WANT_TO_READ
import app.vsmobile.hardcover.libraryBookFor
import app.vsmobile.hardcover.pageUrl
import app.vsmobile.hardcover.popular
import app.vsmobile.hardcover.wantToRead
import app.vsmobile.library.Book
import kotlinx.coroutines.launch

private enum class DiscoverList(val label: String) { AUDIOBOOKS("Audiobooks"), BOOKS("Books"), WANT("Your Want to Read") }

private sealed interface Listing {
    data object Loading : Listing
    data class Failed(val message: String) : Listing
    data class Ready(val books: List<HcBook>) : Listing
}

/**
 * Books to read next: the audiobooks and books most read on Hardcover in [lang] ([languageName]), and the user's Want to
 * Read shelf, each marked when the [library] already has it; tapping that mark opens the book with [onOpenBook].
 */
@Composable
fun HardcoverDiscover(
    hardcover: Hardcover,
    lang: String,
    languageName: String,
    library: List<Book>,
    onMessage: (String) -> Unit,
    onOpenBook: (Book) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(DiscoverList.AUDIOBOOKS) }
    var attempt by remember { mutableIntStateOf(0) }
    var listing by remember { mutableStateOf<Listing>(Listing.Loading) }
    LaunchedEffect(list, lang, attempt) {
        listing = Listing.Loading
        listing = try {
            Listing.Ready(
                when (list) {
                    DiscoverList.AUDIOBOOKS -> hardcover.popular(lang, audio = true)
                    DiscoverList.BOOKS -> hardcover.popular(lang, audio = false)
                    DiscoverList.WANT -> hardcover.wantToRead()
                },
            )
        } catch (e: HardcoverException) {
            Listing.Failed(e.message.orEmpty())
        }
    }
    val wanted = { book: HcBook ->
        scope.launch {
            onMessage(
                try {
                    val mine = hardcover.myBook(book.id)
                    if (mine == null) {
                        hardcover.setStatus(book.id, STATUS_WANT_TO_READ, null, audio = when (list) { DiscoverList.AUDIOBOOKS -> true; DiscoverList.BOOKS -> false; DiscoverList.WANT -> null })
                        "${book.title} is on your Want to Read shelf"
                    } else {
                        "${book.title} is already on your shelves"
                    }
                } catch (e: HardcoverException) {
                    e.message.orEmpty()
                },
            )
        }
    }
    Column(modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = list.ordinal) {
            DiscoverList.entries.forEach { l -> Tab(selected = l == list, onClick = { list = l }, text = { Text(l.label) }) }
        }
        when (val l = listing) {
            Listing.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is Listing.Failed -> Column(Modifier.padding(16.dp)) {
                Text(l.message, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { attempt++ }) { Text("Try again") }
            }
            is Listing.Ready -> if (l.books.isEmpty()) {
                Text(
                    if (list == DiscoverList.WANT) "Your Want to Read shelf on Hardcover is empty." else "Hardcover has no ${list.label.lowercase()} in $languageName yet.",
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (list != DiscoverList.WANT) {
                        item(key = "intro") {
                            Text(
                                "Most read on Hardcover in $languageName",
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    items(l.books, key = { it.id }) { book ->
                        val owned = remember(book, library) { libraryBookFor(book, library) }
                        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp)) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium)
                            Text(authorLine(book), style = MaterialTheme.typography.bodyMedium)
                            Text(ratingsLine(book), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (owned != null) Box(Modifier.weight(1f)) { TextButton(onClick = { onOpenBook(owned) }) { Text("In your library") } }
                                else Box(Modifier.weight(1f))
                                if (list != DiscoverList.WANT) TextButton(onClick = { wanted(book) }, modifier = Modifier.testTag("want-${book.id}")) { Text("Want to Read") }
                                book.pageUrl()?.let { url -> TextButton(onClick = { openUrl(context, url) }) { Text("Open") } }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
