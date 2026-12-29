package app.vsmobile.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import app.vsmobile.library.chapterDurations
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.library.Chapter
import app.vsmobile.library.TranscriptStatus

/** What the app bar's menu opens on the player screen. */
class PlayerSheets {
    var deck by mutableStateOf(false)
    var bookmarks by mutableStateOf(false)
    var find by mutableStateOf(false)
    var timing by mutableStateOf(false)
    var rate by mutableStateOf(false)
    var about by mutableStateOf(false)
}

/**
 * The player's title: the book's title without its author ("Author - Title") and the chapter. Chapter names often repeat
 * the title ("Der Marsianer - Track 002"); then the chapter's name says it all.
 */
fun playerTitle(bookTitle: String, chapterName: String): String {
    val title = bookTitle.substringAfter(" - ").trim().ifEmpty { bookTitle }
    return when {
        chapterName.isBlank() -> title
        chapterName.contains(title, ignoreCase = true) -> chapterName
        else -> "$title – $chapterName"
    }
}

/** The app bar's title on the player screen; tapping it lists the chapters. */
@Composable
fun PlayerBarTitle(vm: PlayerViewModel) {
    val book by vm.book.collectAsStateWithLifecycle()
    val state by vm.player.collectAsStateWithLifecycle()
    val b = book ?: return
    val context = LocalContext.current
    val durations by produceState<List<Long>?>(null, b.id, b.chapters) { value = chapterDurations(context, b, context.cacheDir) }
    ChapterTitle(b.title, b.chapters, if (state.bookId == b.id) state.chapterIndex else 0, startsMs = durations?.let(::chapterStarts), onPick = vm::seekChapter)
}

@Composable
internal fun ChapterTitle(
    bookTitle: String,
    chapters: List<Chapter>,
    selected: Int,
    /** Where each chapter starts in the book; null while unknown. */
    startsMs: List<Long>? = null,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "Choose a chapter", role = Role.DropdownList) { open = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                playerTitle(bookTitle, chapters.getOrNull(selected)?.name.orEmpty()),
                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(" \u25BE", style = MaterialTheme.typography.titleMedium)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            chapters.forEachIndexed { i, ch ->
                DropdownMenuItem(
                    text = { Text("${ch.name} \u2014 ${statusLabel(ch.status)}") },
                    trailingIcon = startsMs?.getOrNull(i)?.let { ms -> { Text(app.vsmobile.ui.theme.numerals(formatTime(ms)), Modifier.padding(start = 12.dp).testTag("chapter-start-$i"), style = MaterialTheme.typography.bodyMedium) } },
                    onClick = { open = false; onPick(i) },
                )
            }
        }
    }
}

private fun statusLabel(s: TranscriptStatus) = when (s) {
    TranscriptStatus.READY -> "transcript"
    TranscriptStatus.STALE -> "transcript (older than audio)"
    TranscriptStatus.MISSING -> "no transcript"
}

/** The app bar's ⋮ menu on the player screen. */
@Composable
fun PlayerBarMenu(
    sheets: PlayerSheets,
    pauseEachLine: Boolean = false,
    onTogglePauseEachLine: (() -> Unit)? = null,
    showTranscript: Boolean = true,
    onToggleTranscript: (() -> Unit)? = null,
    /** Offers "Rate on Hardcover" and "About this book" when a Hardcover token is set. */
    canRate: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(app.vsmobile.R.drawable.ic_more), contentDescription = "Book menu") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onToggleTranscript != null) DropdownMenuItem(
                text = { Text(if (showTranscript) "Hide transcript" else "Show transcript") },
                onClick = { open = false; onToggleTranscript() },
                modifier = Modifier.testTag("toggle-transcript"),
            )
            DropdownMenuItem(text = { Text("Deck for this book\u2026") }, onClick = { open = false; sheets.deck = true })
            DropdownMenuItem(text = { Text("Bookmarks") }, onClick = { open = false; sheets.bookmarks = true })
            DropdownMenuItem(text = { Text("Find in transcript") }, onClick = { open = false; sheets.find = true }, modifier = Modifier.testTag("find-in-transcript"))
            DropdownMenuItem(text = { Text("Transcript timing\u2026") }, onClick = { open = false; sheets.timing = true }, modifier = Modifier.testTag("transcript-timing"))
            if (canRate) DropdownMenuItem(text = { Text("Rate on Hardcover\u2026") }, onClick = { open = false; sheets.rate = true })
            if (canRate) DropdownMenuItem(text = { Text("About this book\u2026") }, onClick = { open = false; sheets.about = true })
            if (onTogglePauseEachLine != null) DropdownMenuItem(
                text = { Text("Pause after each line") },
                trailingIcon = { androidx.compose.material3.Checkbox(checked = pauseEachLine, onCheckedChange = null) },
                onClick = { open = false; onTogglePauseEachLine() },
                modifier = Modifier.testTag("pause-each-line"),
            )
        }
    }
}

/** Where each chapter starts in the whole book: the sum of the durations before it. */
internal fun chapterStarts(durations: List<Long>): List<Long> = durations.runningFold(0L) { acc, d -> acc + d }.dropLast(1)
