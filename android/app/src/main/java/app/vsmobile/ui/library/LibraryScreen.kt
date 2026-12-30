package app.vsmobile.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import app.vsmobile.ui.theme.bookText
import app.vsmobile.ui.theme.bookTitle
import app.vsmobile.ui.theme.inLanguage
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.R
import androidx.compose.runtime.LaunchedEffect
import app.vsmobile.data.BookState
import app.vsmobile.library.BookCollection
import app.vsmobile.library.LibraryRow
import app.vsmobile.library.collectionBooks
import app.vsmobile.library.collectionsOf
import app.vsmobile.library.libraryRows
import app.vsmobile.hardcover.Hardcover
import app.vsmobile.hardcover.goal
import kotlinx.coroutines.launch
import app.vsmobile.hardcover.HcBook
import app.vsmobile.hardcover.hardcoverRef
import app.vsmobile.hardcover.scoreLabel
import app.vsmobile.library.Book
import app.vsmobile.ui.hardcover.HardcoverBookInfo
import app.vsmobile.ui.hardcover.HardcoverRateDialog
import app.vsmobile.ui.hardcover.starsText
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.library.bookProgress
import app.vsmobile.library.chapterDurations
import app.vsmobile.library.durationLabel
import app.vsmobile.library.embeddedCover
import app.vsmobile.library.epubCover
import app.vsmobile.library.ebookProgress
import app.vsmobile.library.epubInfo
import app.vsmobile.library.onlineCover
import app.vsmobile.ui.settings.rememberRootPicker
import app.vsmobile.ui.settings.rootLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenBook: (Book) -> Unit,
    onMessage: (String) -> Unit,
    /** The tab shown when the library opens: books in progress, unless a test asks otherwise. */
    initialTab: LibraryTab = LibraryTab.STARTED,
    /** Time listened today, shown above the tabs; null hides it. */
    listenedTodayMs: Long? = null,
    /** Milliseconds listened per epoch day, for the streak graph opened from "Listened today". */
    listeningDays: Map<Long, Long> = emptyMap(),
    /** Notes mined per epoch day. */
    cardsByDay: Map<Long, Int> = emptyMap(),
    /** Minutes to listen each day; 0 shows no goal. */
    dailyGoalMinutes: Int = 0,
    /** Opens the list of cards added; null hides the button. */
    onOpenCards: (() -> Unit)? = null,
    /** Hardcover with the user's token; null hides its ratings and the Rate action. */
    hardcover: Hardcover? = null,
    /** The user's rating of each library book they rated. */
    hardcoverRatings: Map<String, Double> = emptyMap(),
    /** The language being learnt, by name, for the review field. */
    hardcoverLanguage: String? = null,
    today: Long = java.time.LocalDate.now().toEpochDay(),
    modifier: Modifier = Modifier,
    /** Opens a book and goes on playing it. */
    onResume: (Book) -> Unit = onOpenBook,
    /** The sentence a book was left at; null when it has none. */
    lastLine: suspend (Book, BookState) -> String? = { _, _ -> null },
    /** The language of the books. */
    lang: String = "de",
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val missing by viewModel.missingRoots.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val states by viewModel.states.collectAsStateWithLifecycle()
    val favourites by viewModel.favourites.collectAsStateWithLifecycle()
    val open by viewModel.openCollection.collectAsStateWithLifecycle()
    val downloadCovers by viewModel.downloadCovers.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val chosenTab by viewModel.chosenTab.collectAsStateWithLifecycle()
    val tab = chosenTab ?: initialTab
    var showStats by remember { mutableStateOf(false) }
    // The row list is computed once per change of its own inputs, so typing in the search stays smooth.
    val allCollections = remember(books) { collectionsOf(books) }
    val searched = remember(books, query) { searchBooks(books, query) }
    val inTab = remember(searched, states, tab) { filterBooks(searched, states, tab) }
    // Started begins with the book listened to last, drawn large; the list below has the others.
    val current = inTab.firstOrNull()?.takeIf { tab == LibraryTab.STARTED && query == null }
    val shown = remember(inTab, current) { if (current == null) inTab else inTab.drop(1) }
    val counts = remember(searched, states) { LibraryTab.entries.associateWith { filterBooks(searched, states, it).size } }
    // New books group into their collections as on All (a series, or an audiobook with its e-book); Started and Finished
    // list single books by recency.
    val grouped = (tab == LibraryTab.ALL || tab == LibraryTab.NEW) && query.isNullOrBlank()
    // From all books' collections, never from the search result: their counts and covers must not change with the query.
    val matching = remember(allCollections, query, tab) {
        if (tab == LibraryTab.ALL) searchCollections(allCollections, query) else emptyList()
    }
    val rows = remember(shown, favourites, grouped, matching, tab, allCollections) { libraryRows(shown, favourites, grouped, matching, keepOrder = tab.byRecency && !grouped, whole = allCollections) }
    val entries = remember(rows) { withHeadings(rows) }
    val openBooks = remember(open, favourites) { open?.let { collectionBooks(it, favourites) } }
    val selecting = selection.isNotEmpty()
    val context = LocalContext.current
    // The book being rated on Hardcover.
    var rateBook by remember { mutableStateOf<Book?>(null) }
    // The book whose Hardcover info is shown, and the one being marked Did Not Finish.
    var infoBook by remember { mutableStateOf<Book?>(null) }
    var dnfBook by remember { mutableStateOf<Book?>(null) }
    val hcScope = androidx.compose.runtime.rememberCoroutineScope()
    // The user's reading goal on Hardcover, looked up once per library visit.
    val goal by androidx.compose.runtime.produceState<app.vsmobile.hardcover.HcGoal?>(null, hardcover) {
        value = try {
            hardcover?.goal(java.time.LocalDate.ofEpochDay(today), background = true)
        } catch (e: app.vsmobile.hardcover.HardcoverException) {
            null
        }
    }
    val selectedBook = remember(selection, books) { selection.singleOrNull()?.let { id -> books.firstOrNull { it.id == id } } }
    // Back leaves selection first, then the search, then the open collection.
    BackHandler(enabled = selecting || query != null || open != null) {
        when {
            selecting -> viewModel.clearSelection()
            query != null -> viewModel.setQuery(null)
            else -> viewModel.closeCollection()
        }
    }
    // The main list and an open collection keep separate scroll positions.
    val listState = rememberLazyListState()
    // Starring moves keys, and LazyColumn keeps the first visible item by key: pin the position instead, so the new
    // favourites section is seen and the list does not jump.
    DisposableEffect(favourites) {
        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        onDispose {}
    }
    // The lost root a pick should replace, or null for a plain add.
    var replacing by remember { mutableStateOf<String?>(null) }
    val picker = rememberRootPicker(
        onPicked = { uri -> viewModel.onRootPicked(uri, replacing); replacing = null },
        onError = onMessage,
    )

    Column(modifier.fillMaxSize()) {
        if (selecting) {
            SelectionBar(
                count = selection.size,
                onAll = {
                    viewModel.selectAll(
                        openBooks?.map { it.id }
                            ?: (listOfNotNull(current?.id) + rows.flatMap { r ->
                                when (r) {
                                    is LibraryRow.BookItem -> listOf(r.book.id)
                                    is LibraryRow.CollectionItem -> r.collection.books.map { it.id }
                                }
                            }).distinct(),
                    )
                },
                onCancel = viewModel::clearSelection,
                onMarkFinished = { viewModel.markSelected(true) },
                onMarkUnfinished = { viewModel.markSelected(false) },
                onFavourite = { viewModel.favouriteSelected(true) },
                onUnfavourite = { viewModel.favouriteSelected(false) },
                onRate = if (hardcover != null && selectedBook != null) { { rateBook = selectedBook } } else null,
                onAbout = if (hardcover != null && selectedBook != null) { { infoBook = selectedBook } } else null,
                onDidNotFinish = if (hardcover != null && selectedBook != null && states[selectedBook.id]?.finished == false) { { dnfBook = selectedBook } } else null,
            )
        }
        // Above the tabs, and above an open collection too.
        if (!selecting && listenedTodayMs != null && ((open == null && loaded && books.isNotEmpty()) || (open != null && openBooks != null))) {
            val streak = app.vsmobile.stats.streakSummary(listeningDays, today).current
            Column(Modifier.clickable(onClickLabel = "Show the listening statistics") { showStats = true }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        app.vsmobile.ui.theme.numerals(app.vsmobile.stats.listenedTodayLine(listenedTodayMs, dailyGoalMinutes, cardsByDay[today], streak)),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).testTag("listened-today"),
                    )
                    WeekStrip(listeningDays, today, Modifier.padding(start = 12.dp))
                }
                if (dailyGoalMinutes > 0) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { (listenedTodayMs.toFloat() / (dailyGoalMinutes * 60_000f)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).testTag("daily-goal-progress"),
                        drawStopIndicator = {},
                    )
                }
            }
        }
        val hcGoal = goal
        if (!selecting && open == null && hcGoal != null && loaded && books.isNotEmpty()) {
            Text(
                app.vsmobile.ui.theme.numerals(app.vsmobile.hardcover.goalLine(hcGoal)),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp).testTag("hardcover-goal"),
            )
        }
        if (showStats) ListeningStatsDialog(listeningDays, today, onDismiss = { showStats = false }, cards = cardsByDay, onOpenCards = onOpenCards?.let { open -> { showStats = false; open() } })
        if (!selecting && open == null && loaded && books.isNotEmpty()) {
            PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 8.dp) {
                LibraryTab.entries.forEach { t ->
                    Tab(
                        selected = t == tab,
                        onClick = { viewModel.chooseTab(t) },
                        text = { Text("${t.label} (${counts.getValue(t)})") },
                    )
                }
            }
        }
        if (open != null && openBooks != null) CollectionHeader(open!!.name, onBack = { if (selecting) viewModel.clearSelection() else viewModel.closeCollection() })
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = viewModel::refresh, modifier = Modifier.fillMaxSize()) {
            when {
                !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                books.isEmpty() && missing.isEmpty() -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("No books yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Choose the folder your books are in: audiobooks as mp3 files, with an .srt next to each for the transcript, and e-books as .epub files.",
                        style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
                    )
                    Button(onClick = { replacing = null; picker() }) { Text("Add library folder") }
                }
                openBooks != null -> {
                    val collectionState = rememberSaveable(open!!.id, saver = LazyListState.Saver) { LazyListState() }
                    DisposableEffect(favourites) {
                        collectionState.requestScrollToItem(collectionState.firstVisibleItemIndex, collectionState.firstVisibleItemScrollOffset)
                        onDispose {}
                    }
                    LazyColumn(Modifier.fillMaxSize().testTag("library-list"), state = collectionState, contentPadding = LIST_PADDING) {
                        items(openBooks, key = { it.id }) { book ->
                            val id = book.id
                            val isFavourite = id in favourites
                            BookRow(
                                book,
                                state = states[id],
                                favourite = isFavourite,
                                showCollection = false,
                                selecting = selecting,
                                selected = id in selection,
                                downloadCovers = downloadCovers,
                                onClick = { if (selecting) viewModel.toggleSelection(id) else onOpenBook(book) },
                                onLongClick = { viewModel.toggleSelection(id) },
                                onStar = { viewModel.setFavourite(id, !isFavourite) },
                                hardcover = hardcover,
                            )
                        }
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize().testTag("library-list"), state = listState, contentPadding = LIST_PADDING) {
                    items(missing, key = { "missing:$it" }) { root ->
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                "Folder access lost or unavailable, re-add: ${rootLabel(root)}",
                                color = MaterialTheme.colorScheme.error,
                            )
                            Row {
                                Button(onClick = { replacing = root; picker() }, modifier = Modifier.padding(end = 8.dp)) { Text("Re-add") }
                                Button(onClick = { viewModel.removeRoot(root) }) { Text("Remove") }
                            }
                        }
                    }
                    if (current != null) item(key = "continue") {
                        val state = states.getValue(current.id)
                        val isFavourite = current.id in favourites
                        ContinueBook(
                            current, state,
                            favourite = isFavourite, selecting = selecting, selected = current.id in selection,
                            downloadCovers = downloadCovers, lang = lang, lastLine = lastLine, hardcover = hardcover,
                            onClick = { if (selecting) viewModel.toggleSelection(current.id) else onOpenBook(current) },
                            onLongClick = { viewModel.toggleSelection(current.id) },
                            onStar = { viewModel.setFavourite(current.id, !isFavourite) },
                            onResume = { onResume(current) },
                        )
                    }
                    if (rows.isEmpty() && current == null) {
                        item(key = "empty-tab") {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
                                val searching = !query.isNullOrBlank()
                                Text(
                                    when {
                                        searching -> "No book here matches \u201c${query!!.trim()}\u201d"
                                        tab == LibraryTab.NEW -> "You have opened every book"
                                        tab == LibraryTab.STARTED -> "No book in progress"
                                        tab == LibraryTab.FINISHED -> "No book finished yet"
                                        else -> "No books"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                if (tab == LibraryTab.STARTED && !searching && counts.getValue(LibraryTab.NEW) > 0) {
                                    Text(
                                        "The book you open next will be here, at the sentence you stop at.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                                    )
                                    Button(onClick = { viewModel.chooseTab(LibraryTab.NEW) }) { Text("See new books") }
                                }
                            }
                        }
                    }
                    items(entries, key = { it.key }) { entry ->
                        when (entry) {
                            is ListEntry.Heading -> Text(
                                entry.text,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                                    .semantics { heading() },
                            )
                            is ListEntry.Item -> when (val row = entry.row) {
                                is LibraryRow.BookItem -> {
                                    val id = row.book.id
                                    BookRow(
                                        row.book,
                                        state = states[id],
                                        favourite = row.favourite,
                                        showCollection = row.showCollection,
                                        selecting = selecting,
                                        selected = id in selection,
                                        downloadCovers = downloadCovers,
                                        onClick = { if (selecting) viewModel.toggleSelection(id) else onOpenBook(row.book) },
                                        onLongClick = { viewModel.toggleSelection(id) },
                                        onStar = { viewModel.setFavourite(id, !row.favourite) },
                                        hardcover = hardcover,
                                        ratingMark = hardcover != null && tab == LibraryTab.FINISHED && states[id]?.finished == true,
                                        myRating = hardcoverRatings[id],
                                        onRate = { rateBook = row.book },
                                    )
                                }
                                is LibraryRow.CollectionItem -> {
                                    val c = row.collection
                                    CollectionRow(
                                        c,
                                        finished = c.books.count { states[it.id]?.finished == true },
                                        selected = c.books.all { it.id in selection },
                                        downloadCovers = downloadCovers,
                                        onClick = { if (selecting) viewModel.toggleCollection(c) else viewModel.openCollection(c.id) },
                                        onLongClick = { viewModel.toggleCollection(c) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val rating = rateBook
    if (rating != null && hardcover != null) {
        HardcoverRateDialog(
            hardcover, rating.id, hardcoverRef(context, rating),
            onDismiss = { rateBook = null; viewModel.clearSelection() },
            onSaved = onMessage,
            language = hardcoverLanguage,
        )
    }
    val about = infoBook
    if (about != null && hardcover != null) {
        HardcoverBookInfo(hardcover, about.id, hardcoverRef(context, about), books, onDismiss = { infoBook = null; viewModel.clearSelection() })
    }
    val dnf = dnfBook
    if (dnf != null && hardcover != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { dnfBook = null },
            title = { Text("Mark it Did Not Finish on Hardcover?") },
            text = { Text("\u201c${dnf.title}\u201d moves to your Did Not Finish shelf on Hardcover. Your place in the book here stays.") },
            confirmButton = {
                TextButton(onClick = {
                    dnfBook = null
                    viewModel.clearSelection()
                    hcScope.launch {
                        onMessage(
                            try {
                                val book = hardcover.lookup(dnf.id, hardcoverRef(context, dnf))
                                if (book == null) "Hardcover has no book called \u201c${dnf.title}\u201d"
                                else {
                                    hardcover.setStatus(book.id, app.vsmobile.hardcover.STATUS_DNF, hardcover.myBook(book.id))
                                    "Marked Did Not Finish on Hardcover"
                                }
                            } catch (e: app.vsmobile.hardcover.HardcoverException) {
                                e.message.orEmpty()
                            },
                        )
                    }
                }) { Text("Mark") }
            },
            dismissButton = { TextButton(onClick = { dnfBook = null }) { Text("Cancel") } },
        )
    }
}

/** One line of the main list: a heading or a row. */
internal sealed interface ListEntry {
    val key: String
    data class Heading(val text: String) : ListEntry { override val key get() = "heading:$text" }
    data class Item(val row: LibraryRow) : ListEntry { override val key get() = row.key }
}

/** "Favourites" above the favourite books, when there are any, and "Other books" above the rest that follows them. */
internal fun withHeadings(rows: List<LibraryRow>): List<ListEntry> {
    fun isFavourite(r: LibraryRow) = r is LibraryRow.BookItem && r.favourite
    val firstFavourite = rows.indexOfFirst(::isFavourite)
    if (firstFavourite < 0) return rows.map { ListEntry.Item(it) }
    val out = ArrayList<ListEntry>()
    var restHeaded = false
    rows.forEachIndexed { i, r ->
        if (i == firstFavourite) out += ListEntry.Heading("Favourites")
        else if (i > firstFavourite && !restHeaded && !isFavourite(r)) { out += ListEntry.Heading("Other books"); restHeaded = true }
        out += ListEntry.Item(r)
    }
    return out
}

@Composable
private fun CollectionHeader(name: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 12.dp).semantics { heading() },
        )
    }
    HorizontalDivider()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionBar(
    count: Int,
    onAll: () -> Unit,
    onCancel: () -> Unit,
    onMarkFinished: () -> Unit,
    onMarkUnfinished: () -> Unit,
    onFavourite: () -> Unit,
    onUnfavourite: () -> Unit,
    /** Rates the one selected book on Hardcover; null hides the action. */
    onRate: (() -> Unit)? = null,
    /** Shows what Hardcover knows about the one selected book; null hides the action. */
    onAbout: (() -> Unit)? = null,
    /** Marks the one selected started book Did Not Finish on Hardcover; null hides the action. */
    onDidNotFinish: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$count selected", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
            TextButton(onClick = onAll) { Text("Select all") }
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
        // Wraps, so nothing is cut off at large font sizes.
        FlowRow {
            TextButton(onClick = onMarkFinished) { Text("Mark finished") }
            TextButton(onClick = onMarkUnfinished) { Text("Mark unfinished") }
            TextButton(onClick = onFavourite) { Text("Add to favourites") }
            TextButton(onClick = onUnfavourite) { Text("Remove from favourites") }
            if (onRate != null) TextButton(onClick = onRate) { Text("Rate on Hardcover") }
            if (onAbout != null) TextButton(onClick = onAbout) { Text("About this book") }
            if (onDidNotFinish != null) TextButton(onClick = onDidNotFinish) { Text("Did not finish") }
        }
    }
    HorizontalDivider()
}

/** The list ends above the system's navigation bar, with room to reach the last row. */
private val LIST_PADDING = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = 24.dp)

private val ROW_COVER = 76.dp

/**
 * The book to go on with: larger than the rows below it, with the sentence it was left at under the highlighter. Tapping it
 * opens the book there; Play also starts it.
 */
@Composable
private fun ContinueBook(
    book: Book,
    state: BookState,
    favourite: Boolean,
    selecting: Boolean,
    selected: Boolean,
    downloadCovers: Boolean,
    lang: String,
    lastLine: suspend (Book, BookState) -> String?,
    hardcover: Hardcover?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStar: () -> Unit,
    onResume: () -> Unit,
) {
    val context = LocalContext.current
    val line by produceState<String?>(null, book, state) { value = lastLine(book, state) }
    val score by produceState<HcBook?>(null, book.id, hardcover) { value = hardcover?.bookFor(book.id, hardcoverRef(context, book), background = true) }
    val durations by produceState<List<Long>?>(null, book.id, book.chapters) { value = chapterDurations(context, book, context.cacheDir) }
    val progress = if (book.isEbook) ebookProgress(state) else bookProgress(state.chapterIndex, state.chapterName, state.positionMs, state.finished, book.chapters, durations)
    Column(
        Modifier.fillMaxWidth()
            .semantics { this.selected = selected }
            .background(rowBackground(selected))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, top = 8.dp, bottom = 12.dp)
            .testTag("continue"),
    ) {
        Row {
            CoverColumn(book, downloadCovers, dimmed = false, selected = selected, badge = false, size = 104.dp)
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                book.collection?.let {
                    Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                state.chapterName.takeIf { it.isNotBlank() && it != book.title }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                score?.let(::scoreLabel)?.let { HardcoverScore(it) }
                Text(app.vsmobile.ui.theme.numerals(timeLine(progress, false, durations?.sum())), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
            }
            if (selecting) Spacer(Modifier.width(16.dp)) else FavouriteButton(favourite, onStar)
        }
        line?.let { MarkedLine(it, lang, Modifier.padding(top = 14.dp, end = 16.dp)) }
        Row(Modifier.padding(top = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(progress = { progress?.fraction ?: 0f }, modifier = Modifier.weight(1f).height(4.dp), gapSize = 0.dp, drawStopIndicator = {})
            Button(
                onClick = onResume, enabled = !selecting,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 20.dp),
                modifier = Modifier.padding(start = 16.dp).testTag("continue-play"),
            ) {
                Icon(painterResource(if (book.isEbook) R.drawable.ic_book else R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(20.dp))
                Text(if (book.isEbook) "Read on" else "Play", Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** A sentence under the highlighter, which is drawn across it once as it appears, from the side the script starts on. */
@Composable
private fun MarkedLine(text: String, lang: String, modifier: Modifier = Modifier) {
    val stroke = remember(text) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(text) { stroke.animateTo(1f, androidx.compose.animation.core.tween(450)) }
    val marker = app.vsmobile.ui.theme.markerColor()
    val fromRight = app.vsmobile.lang.isRightToLeft(lang)
    Text(
        text,
        style = MaterialTheme.typography.inLanguage(lang).bookText, maxLines = 4, overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .drawBehind {
                val w = size.width * stroke.value
                drawRect(marker, topLeft = androidx.compose.ui.geometry.Offset(if (fromRight) size.width - w else 0f, 0f), size = size.copy(width = w))
            }
            .padding(horizontal = 10.dp, vertical = 8.dp).testTag("last-line"),
    )
}

@Composable
private fun FavouriteButton(favourite: Boolean, onStar: () -> Unit) {
    IconButton(onClick = onStar) {
        Icon(
            painterResource(if (favourite) R.drawable.ic_star else R.drawable.ic_star_outline),
            contentDescription = if (favourite) "Remove from favourites" else "Add to favourites",
            tint = if (favourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
private fun HardcoverScore(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.testTag("hardcover-score").semantics { contentDescription = "${label.removePrefix("\u2605 ")} on Hardcover" },
    )
}

/** The cover with a thin strip under it; [badge] is drawn at the bottom start, [selected] covers it with a tick. */
@Composable
private fun CoverColumn(
    cover: Book, downloadCovers: Boolean, dimmed: Boolean, selected: Boolean, badge: Boolean, size: androidx.compose.ui.unit.Dp = ROW_COVER, strip: @Composable () -> Unit = {},
) {
    Column(Modifier.width(size)) {
        Box {
            Box(Modifier.alpha(if (dimmed && !selected) 0.6f else 1f).then(if (dimmed) Modifier.testTag("cover-dimmed") else Modifier)) { Cover(cover, downloadCovers, size = size, targetPx = if (size > ROW_COVER) 360 else 240) }
            if (badge) {
                // Decorative: the row's own text says how many books the folder holds.
                Box(
                    Modifier.align(Alignment.BottomStart).padding(4.dp).size(24.dp).clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
                }
            }
            if (selected) {
                Box(
                    Modifier.size(size).clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                        .semantics { contentDescription = "Selected" },
                    contentAlignment = Alignment.Center,
                ) { Text("✓", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineMedium) }
            }
        }
        strip()
    }
}

@Composable
private fun rowBackground(selected: Boolean) = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface

/** A folder of books: the same layout as a book row, with the number of books and how many are finished. No duration probing. */
@Composable
private fun CollectionRow(
    collection: BookCollection,
    finished: Int,
    selected: Boolean,
    downloadCovers: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    // The folder's own image; otherwise drawn like the row of its first book in natural order.
    val cover = remember(collection) { collection.books.first().copy(coverUri = collection.coverUri) }
    Row(
        Modifier.fillMaxWidth()
            .semantics { this.selected = selected }
            .background(rowBackground(selected))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val n = collection.books.size
        CoverColumn(cover, downloadCovers, dimmed = n > 0 && finished >= n, selected = selected, badge = true)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(collection.name, style = MaterialTheme.typography.bookTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                collectionLine(n, finished),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BookRow(
    book: Book,
    state: BookState?,
    favourite: Boolean,
    showCollection: Boolean,
    selecting: Boolean,
    selected: Boolean,
    downloadCovers: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStar: () -> Unit,
    /** Shows the book's rating on Hardcover when set. */
    hardcover: Hardcover? = null,
    /** Says whether the user rated this (finished) book, and offers to when not. */
    ratingMark: Boolean = false,
    myRating: Double? = null,
    onRate: () -> Unit = {},
) {
    val context = LocalContext.current
    val finished = state?.finished == true
    val score by produceState<HcBook?>(null, book.id, hardcover) {
        value = hardcover?.bookFor(book.id, hardcoverRef(context, book), background = true)
    }
    // NOT_CHECKED until the user's rating is known: no mark flickers in before a rating given on Hardcover is found.
    val rated by produceState<Double?>(myRating ?: NOT_CHECKED, book.id, hardcover, myRating, ratingMark) {
        value = myRating ?: if (ratingMark && hardcover != null) hardcover.checkRated(book.id, hardcoverRef(context, book)) else null
    }
    val durations by produceState<List<Long>?>(null, book.id, book.chapters) {
        value = chapterDurations(context, book, context.cacheDir)
    }
    val progress = state?.let {
        if (book.isEbook) ebookProgress(it) else bookProgress(it.chapterIndex, it.chapterName, it.positionMs, it.finished, book.chapters, durations)
    }
    Row(
        Modifier.fillMaxWidth()
            .semantics { this.selected = selected }
            .background(rowBackground(selected))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        // Cover with a thin progress strip under it, as audiobook players show it.
        CoverColumn(book, downloadCovers, dimmed = finished, selected = selected, badge = false) {
            if (progress != null && !finished) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp).padding(top = 2.dp),
                    drawStopIndicator = {},
                )
            }
        }
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.bookTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (showCollection) book.collection?.let {
                Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (book.isEbook) Icon(
                    painterResource(R.drawable.ic_book), contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp).padding(end = 2.dp).testTag("ebook-icon"),
                )
                Text(
                    srtSummary(book),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                score?.let(::scoreLabel)?.let { HardcoverScore(it, Modifier.padding(start = 8.dp)) }
            }
            timeLine(progress, finished, durations?.sum()).takeIf { it.isNotEmpty() }?.let {
                Text(app.vsmobile.ui.theme.numerals(it), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            }
            if (ratingMark && rated != NOT_CHECKED) {
                val r = rated
                if (r != null) {
                    Text(
                        "Your rating: ${starsText(r)} \u2605",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    AssistChip(
                        onClick = onRate,
                        enabled = !selecting,
                        label = { Text("Not rated yet") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_star_outline), contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("not-rated"),
                    )
                }
            }
        }
        // Not shown while selecting: a tap there selects.
        if (selecting) Spacer(Modifier.width(16.dp)) else FavouriteButton(favourite, onStar)
    }
}

/**
 * The time and percentage line of a book row: "2h 56m / 12h 35m · 23%" while listening, "✓ Finished · 12h 35m · 100%",
 * "10h 31m" for a book not started yet. Times are left out until the chapter lengths are known.
 */
internal fun timeLine(progress: app.vsmobile.library.BookProgress?, finished: Boolean, totalMs: Long?): String {
    val total = totalMs?.takeIf { it > 0 }?.let(::durationLabel)
    val pct = when {
        finished -> 100
        progress == null -> 0
        else -> (progress.fraction * 100).toInt()
    }
    val time = when {
        finished -> total
        progress?.listenedMs != null && total != null -> "${durationLabel(progress.listenedMs)} / $total"
        else -> total
    }
    val started = finished || progress != null
    return listOfNotNull(if (finished) "✓ Finished" else null, time, if (started) "$pct%" else null).joinToString(" · ")
}

internal fun srtSummary(book: Book): String {
    if (book.isEbook) return "E-book"
    val ready = book.chapters.count { it.status != TranscriptStatus.MISSING }
    val stale = book.chapters.count { it.status == TranscriptStatus.STALE }
    return when (ready) {
        0 -> "No transcript"
        book.chapters.size -> "With transcript"
        else -> "$ready of ${book.chapters.size} transcripts"
    } + if (stale > 0) ", $stale older than the audio" else ""
}

internal fun initials(title: String): String =
    title.split(' ', '-', '_').filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }

@Composable
internal fun Cover(book: Book, downloadCovers: Boolean, size: androidx.compose.ui.unit.Dp = 88.dp, targetPx: Int = 240) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, book.coverUri, downloadCovers, targetPx) {
        // Folder image first; then the picture embedded in the first mp3 (or named by the EPUB); then (if allowed) one found online.
        // Resolved here, per row, so the library scan stays fast.
        val uri = book.coverUri?.let(Uri::parse)
            ?: book.chapters.firstOrNull()?.let { ch ->
                embeddedCover(context, Uri.parse(ch.mp3Uri), context.cacheDir, book.id)?.let(Uri::fromFile)
            }
            ?: book.epubUri?.let { epubCover(context, Uri.parse(it), context.cacheDir, book.id)?.let(Uri::fromFile) }
            ?: (if (downloadCovers) onlineCover(
                book.title, context.cacheDir, book.id, series = book.collection?.name,
                ebookInfo = book.epubUri?.let { epub -> { epubInfo(context, Uri.parse(epub)) } },
            )?.let(Uri::fromFile) else null)
            ?: return@produceState
        value = withContext(Dispatchers.IO) { loadThumbnail(context, uri, targetPx) }
    }
    val shape = RoundedCornerShape(6.dp)
    val bmp = bitmap
    if (bmp != null) {
        Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size).clip(shape), contentScale = ContentScale.Crop)
    } else {
        Box(
            Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials(book.title), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

private fun loadThumbnail(context: android.content.Context, uri: Uri, targetPx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
} catch (e: Exception) {
    null
}

/** Under a collection's name: "3 books", "3 books · 1 finished", "3 books · ✓ All finished". */
internal fun collectionLine(books: Int, finished: Int): String = when {
    books > 0 && finished >= books -> "$books books · ✓ All finished"
    finished > 0 -> "$books books · $finished finished"
    else -> "$books books"
}

/** A book row's rating while it isn't known yet whether the user rated the book. */
private const val NOT_CHECKED = -1.0
