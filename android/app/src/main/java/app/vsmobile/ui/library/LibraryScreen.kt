package app.vsmobile.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.ui.settings.rememberRootPicker
import app.vsmobile.ui.settings.rootLabel
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.vsmobile.library.Book
import app.vsmobile.library.embeddedCover
import app.vsmobile.library.TranscriptStatus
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
    // The lost root a pick should replace, or null for a plain add.
    var replacing by remember { mutableStateOf<String?>(null) }
    val picker = rememberRootPicker(
        onPicked = { uri -> viewModel.onRootPicked(uri, replacing); replacing = null },
        onError = onMessage,
    )

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = viewModel::refresh, modifier = modifier.fillMaxSize()) {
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
                items(books, key = { it.id }) { book -> BookRow(book, onClick = { onOpenBook(book) }) }
            }
        }
    }
}

@Composable
private fun BookRow(book: Book, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(book)
        Column(Modifier.padding(start = 12.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium)
            Text("${book.chapters.size} chapters", style = MaterialTheme.typography.bodySmall)
            Text(srtSummary(book), style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun srtSummary(book: Book): String {
    val ready = book.chapters.count { it.status != TranscriptStatus.MISSING }
    val stale = book.chapters.count { it.status == TranscriptStatus.STALE }
    return "$ready/${book.chapters.size} transcripts" + if (stale > 0) ", $stale stale" else ""
}

internal fun initials(title: String): String =
    title.split(' ', '-', '_').filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }

@Composable
private fun Cover(book: Book) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, book.coverUri) {
        // Folder image first; otherwise the picture embedded in the first mp3, resolved here so the scan stays fast.
        val uri = book.coverUri?.let(Uri::parse)
            ?: book.chapters.firstOrNull()?.let { ch ->
                embeddedCover(context, Uri.parse(ch.mp3Uri), context.cacheDir, book.id)?.let(Uri::fromFile)
            }
            ?: return@produceState
        value = withContext(Dispatchers.IO) { loadThumbnail(context, uri, 160) }
    }
    val shape = RoundedCornerShape(8.dp)
    val bmp = bitmap
    if (bmp != null) {
        Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.size(56.dp).clip(shape), contentScale = ContentScale.Crop)
    } else {
        Box(
            Modifier.size(56.dp).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials(book.title), style = MaterialTheme.typography.titleMedium)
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
