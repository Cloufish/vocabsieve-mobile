package app.vsmobile.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.data.BookState
import app.vsmobile.library.Book
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.library.bookProgress
import app.vsmobile.library.chapterDurations
import app.vsmobile.library.durationLabel
import app.vsmobile.library.embeddedCover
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
    modifier: Modifier = Modifier,
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val missing by viewModel.missingRoots.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val states by viewModel.states.collectAsStateWithLifecycle()
    val downloadCovers by viewModel.downloadCovers.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searched = searchBooks(books, query)
    var tab by rememberSaveable { mutableStateOf(LibraryTab.ALL) }
    val selecting = selection.isNotEmpty()
    BackHandler(enabled = selecting) { viewModel.clearSelection() }
    BackHandler(enabled = !selecting && query != null) { viewModel.setQuery(null) }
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
                onAll = { viewModel.selectAll(filterBooks(searched, states, tab).map { it.id }) },
                onCancel = viewModel::clearSelection,
                onMarkFinished = { viewModel.markSelected(true) },
                onMarkUnfinished = { viewModel.markSelected(false) },
            )
        } else if (loaded && books.isNotEmpty()) {
            PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 8.dp) {
                LibraryTab.entries.forEach { t ->
                    val count = filterBooks(searched, states, t).size
                    Tab(
                        selected = t == tab,
                        onClick = { tab = t },
                        text = { Text("${t.label.uppercase()} ($count)") },
                    )
                }
            }
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = viewModel::refresh, modifier = Modifier.fillMaxSize()) {
            when {
                !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                books.isEmpty() && missing.isEmpty() -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("No books yet", style = MaterialTheme.typography.titleMedium)
                    Text("Add a folder containing audiobook mp3s and .srt transcripts.", Modifier.padding(vertical = 8.dp))
                    Button(onClick = { replacing = null; picker() }) { Text("Add library folder") }
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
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
                    val shown = filterBooks(searched, states, tab)
                    if (shown.isEmpty()) {
                        item(key = "empty-tab") {
                            Text(
                                when (tab) {
                                    LibraryTab.NEW -> "No new books"
                                    LibraryTab.STARTED -> "No books in progress"
                                    LibraryTab.FINISHED -> "No finished books"
                                    LibraryTab.ALL -> "No books"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                    items(shown, key = { it.id }) { book ->
                        BookRow(
                            book,
                            state = states[book.id],
                            selected = book.id in selection,
                            downloadCovers = downloadCovers,
                            onClick = { if (selecting) viewModel.toggleSelection(book.id) else onOpenBook(book) },
                            onLongClick = { viewModel.toggleSelection(book.id) },
                        )
                        HorizontalDivider(Modifier.padding(start = 112.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    onAll: () -> Unit,
    onCancel: () -> Unit,
    onMarkFinished: () -> Unit,
    onMarkUnfinished: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$count selected", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
            TextButton(onClick = onAll) { Text("Select all") }
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
        Row {
            TextButton(onClick = onMarkFinished) { Text("Mark finished") }
            TextButton(onClick = onMarkUnfinished) { Text("Mark unfinished") }
        }
    }
    HorizontalDivider()
}

@Composable
private fun BookRow(
    book: Book,
    state: BookState?,
    selected: Boolean,
    downloadCovers: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    val finished = state?.finished == true
    val durations by produceState<List<Long>?>(null, book.id, book.chapters) {
        value = chapterDurations(context, book, context.cacheDir)
    }
    val progress = state?.let {
        bookProgress(it.chapterIndex, it.chapterName, it.positionMs, it.finished, book.chapters, durations)
    }
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
    Row(
        Modifier.fillMaxWidth()
            .semantics { this.selected = selected }
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // Cover with a thin progress strip under it, as audiobook players show it.
        Column(Modifier.width(88.dp)) {
            Box {
                Box(Modifier.alpha(if (finished && !selected) 0.6f else 1f)) { Cover(book, downloadCovers) }
                if (selected) {
                    Box(
                        Modifier.size(88.dp).clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                            .semantics { contentDescription = "Selected" },
                        contentAlignment = Alignment.Center,
                    ) { Text("✓", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineMedium) }
                }
            }
            if (progress != null && !finished) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp).padding(top = 2.dp),
                    drawStopIndicator = {},
                )
            }
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                "${book.chapters.size} chapters · ${srtSummary(book)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f, fill = false).height(8.dp))
            Text(
                timeLine(progress, finished, durations?.sum()),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.End).padding(top = 8.dp),
            )
        }
    }
}

/**
 * The time and percentage line of a book row: "2h 56m / 12h 35m · 23%" while listening, "✓ Finished · 12h 35m · 100%",
 * "10h 31m · 0%" for a book not started yet. Times are left out until the chapter lengths are known.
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
    return listOfNotNull(if (finished) "✓ Finished" else null, time, "$pct%").joinToString(" · ")
}

internal fun srtSummary(book: Book): String {
    val ready = book.chapters.count { it.status != TranscriptStatus.MISSING }
    val stale = book.chapters.count { it.status == TranscriptStatus.STALE }
    return "$ready/${book.chapters.size} transcripts" + if (stale > 0) ", $stale stale" else ""
}

internal fun initials(title: String): String =
    title.split(' ', '-', '_').filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }

@Composable
private fun Cover(book: Book, downloadCovers: Boolean) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, book.coverUri, downloadCovers) {
        // Folder image first; then the picture embedded in the first mp3; then (if allowed) one found online.
        // Resolved here, per row, so the library scan stays fast.
        val uri = book.coverUri?.let(Uri::parse)
            ?: book.chapters.firstOrNull()?.let { ch ->
                embeddedCover(context, Uri.parse(ch.mp3Uri), context.cacheDir, book.id)?.let(Uri::fromFile)
            }
            ?: (if (downloadCovers) onlineCover(book.title, context.cacheDir, book.id)?.let(Uri::fromFile) else null)
            ?: return@produceState
        value = withContext(Dispatchers.IO) { loadThumbnail(context, uri, 240) }
    }
    val shape = RoundedCornerShape(6.dp)
    val bmp = bitmap
    if (bmp != null) {
        Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.size(88.dp).clip(shape), contentScale = ContentScale.Crop)
    } else {
        Box(
            Modifier.size(88.dp).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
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
