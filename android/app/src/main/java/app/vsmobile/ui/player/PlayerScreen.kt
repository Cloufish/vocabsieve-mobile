package app.vsmobile.ui.player

import app.vsmobile.settings.ColourBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.vsmobile.AppContainer
import app.vsmobile.library.Chapter
import app.vsmobile.library.TranscriptStatus
import app.vsmobile.playback.PlayerUiState
import app.vsmobile.playback.rememberNotificationPermissionRequester
import app.vsmobile.ui.mining.BookDeckDialogHost
import app.vsmobile.ui.mining.MiningSheet
import app.vsmobile.ui.theme.ScaledText
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.ui.mining.MiningViewModel
import app.vsmobile.ui.mining.MiningViewModelFactory
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.languageInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val speedPresets = listOf(0.75f, 1.0f, 1.1f, 1.2f, 1.3f, 1.5f, 1.75f, 2.0f)
private val sleepMinutes = listOf(5, 10, 15, 30, 60)

@Composable
fun PlayerScreen(bookId: String, container: AppContainer, onMessage: (String) -> Unit = {}, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val vm: PlayerViewModel = viewModel(
        key = "player:$bookId",
        factory = PlayerViewModel.Factory(
            bookId, container.playerConnection, container.libraryRepository, container.playerSettings, context.applicationContext.contentResolver,
            container.bookStateRepository, container.miningSettings, tapDictionary = { tapDictionaryOf(container) }, wordStates = container.wordStates,
        ),
    )
    val requestNotifications = rememberNotificationPermissionRequester()
    DisposableEffect(requestNotifications) {
        container.playerConnection.onFirstPlayback = requestNotifications
        onDispose { container.playerConnection.onFirstPlayback = null }
    }

    val book by vm.book.collectAsStateWithLifecycle()
    val state by vm.player.collectAsStateWithLifecycle()
    val transcript by vm.transcript.collectAsStateWithLifecycle()
    val currentIndex by vm.currentIndex.collectAsStateWithLifecycle()
    val wordStates by vm.wordStates.collectAsStateWithLifecycle()
    val ankiLabels by remember(container) { container.trackingSettings.prefs.map { it.colourBy == ColourBy.ANKI } }.collectAsStateWithLifecycle(true)
    val mining by vm.mining.collectAsStateWithLifecycle()
    val interfacePrefs by remember(container) { container.interfaceSettings.prefs }.collectAsStateWithLifecycle(InterfacePrefs())
    var deckDialog by remember { mutableStateOf(false) }
    var bookmarksOpen by remember { mutableStateOf(false) }
    val follow = remember { FollowState() }
    val tokenizerMode by remember(container) { container.profileStore.active.map { languageInfo(it.lang).tokenizer } }
        .collectAsStateWithLifecycle(TokenizerMode.SPACED)

    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val b = book
    if (b == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!loaded) CircularProgressIndicator() else Text("Book not found")
        }
        return
    }
    val ready = state.bookId == b.id
    val chapterIndex = if (ready) state.chapterIndex else 0

    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(b.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                BookMenu(onDeck = { deckDialog = true }, onBookmarks = { bookmarksOpen = true })
            }
            ChapterPicker(b.chapters, chapterIndex, onPick = vm::seekChapter)
        }
        state.connectionError?.let {
            Text("Playback error: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
        }
        state.playbackError?.let {
            Text("Playback error: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val t = transcript) {
                TranscriptUi.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is TranscriptUi.Missing -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("No transcript (${t.expectedName} not found)", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp))
                    Button(onClick = vm::mineThisMoment, enabled = ready) { Text("Mine this moment") }
                }
                TranscriptUi.Unreadable -> StatusMessage("Transcript unreadable")
                is TranscriptUi.Ready -> Column(Modifier.fillMaxSize()) {
                    if (t.stale) AssistChip(onClick = {}, enabled = false, label = { Text("Transcript older than audio") }, modifier = Modifier.padding(horizontal = 16.dp))
                    ScaledText(interfacePrefs.textScale) {
                        TranscriptView(
                            cues = t.cues,
                            currentIndex = currentIndex,
                            follow = follow,
                            onSeekToCue = vm::seekToCue,
                            onWordTap = { c, t, w -> vm.onWordTap(c, t, w, tokenizerMode) },
                            onSelection = { vm.onSelection(it, tokenizerMode) },
                            tokenizerMode = tokenizerMode,
                            wordStates = wordStates,
                            ankiLabels = ankiLabels,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        Controls(state, loaded = ready, hasNext = chapterIndex < b.chapters.size - 1, vm = vm)
    }

    mining?.let { session ->
        val miningVm: MiningViewModel = viewModel(
            key = "mining:${session.serial}",
            factory = MiningViewModelFactory(session.request, container, context),
        )
        MiningSheet(miningVm, interfacePrefs.textScale, interfacePrefs.freqDisplay, onDismiss = vm::dismissMining, onMessage = onMessage)
    }
    if (deckDialog) BookDeckDialogHost(b, container, onDismiss = { deckDialog = false }, onMessage = onMessage)
    if (bookmarksOpen) {
        BookmarksSheet(
            vm.bookmarks,
            onOpen = { bookmarksOpen = false; vm.mineBookmark(it, tokenizerMode) },
            onDelete = vm::deleteBookmark,
            onDismiss = { bookmarksOpen = false },
        )
    }
}

@Composable
private fun BookMenu(onDeck: () -> Unit, onBookmarks: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("\u22EE") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Deck for this book\u2026") }, onClick = { open = false; onDeck() })
            DropdownMenuItem(text = { Text("Bookmarks") }, onClick = { open = false; onBookmarks() })
        }
    }
}

@Composable
private fun StatusMessage(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp))
    }
}

private fun statusLabel(s: TranscriptStatus) = when (s) {
    TranscriptStatus.READY -> "transcript"
    TranscriptStatus.STALE -> "transcript (older than audio)"
    TranscriptStatus.MISSING -> "no transcript"
}

@Composable
private fun ChapterPicker(chapters: List<Chapter>, selected: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.clickable { open = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(chapters.getOrNull(selected)?.name.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
            Text(" \u25BE", style = MaterialTheme.typography.bodyMedium)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            chapters.forEachIndexed { i, ch ->
                DropdownMenuItem(
                    text = { Text("${ch.name} \u2014 ${statusLabel(ch.status)}") },
                    onClick = { open = false; onPick(i) },
                )
            }
        }
    }
}

@Composable
private fun Controls(state: PlayerUiState, loaded: Boolean, hasNext: Boolean, vm: PlayerViewModel) {
    var seeking by remember { mutableStateOf<Float?>(null) }
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    val duration = state.durationMs.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(seeking?.toLong() ?: state.positionMs), style = MaterialTheme.typography.labelMedium)
            Slider(
                value = (seeking ?: state.positionMs.toFloat()).coerceIn(0f, duration.toFloat()),
                onValueChange = { seeking = it },
                onValueChangeFinished = { seeking?.let { vm.seekTo(it.toLong()) }; seeking = null },
                valueRange = 0f..duration.toFloat(),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            ControlButton("\u23EE", enabled = loaded) { vm.seekChapter(state.chapterIndex - 1) }
            ControlButton("\u25C0\u25C0") { vm.skip(-1) }
            ControlButton("\u25C0|") { vm.previousSentence() }
            FilledIconButton(onClick = vm::playPause, enabled = loaded) { Text(if (state.isPlaying) "\u23F8" else "\u25B6") }
            ControlButton("|\u25B6") { vm.nextSentence() }
            ControlButton("\u25B6\u25B6") { vm.skip(1) }
            ControlButton("\u23ED", enabled = loaded && hasNext) { vm.seekChapter(state.chapterIndex + 1) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { showSpeed = true }) { Text(formatSpeed(state.speed)) }
            TextButton(onClick = { showSleep = true }) { Text(sleepLabel(state)) }
            TextButton(onClick = vm::bookmark) { Text("Bookmark") }
        }
    }
    if (showSpeed) SpeedDialog(state.speed, onPick = vm::setSpeed, onDismiss = { showSpeed = false })
    if (showSleep) SleepDialog(vm, onDismiss = { showSleep = false })
}

private fun sleepLabel(s: PlayerUiState): String = when {
    s.sleepRemainingMs != null -> "Sleep ${formatTime(s.sleepRemainingMs)}"
    s.sleepEndOfChapter -> "Sleep: end of chapter"
    else -> "Sleep"
}

@Composable
private fun ControlButton(symbol: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
        Text(symbol)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedDialog(speed: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Speed ${formatSpeed(speed)}") },
        text = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    speedPresets.forEach { p ->
                        FilterChip(selected = kotlin.math.abs(speed - p) < 0.005f, onClick = { onPick(p) }, label = { Text("$p") })
                    }
                }
                Slider(
                    value = speed.coerceIn(0.5f, 3.0f),
                    onValueChange = { onPick((it * 10).roundToInt() / 10f) },
                    valueRange = 0.5f..3.0f,
                    steps = 24,
                )
            }
        },
    )
}

@Composable
private fun SleepDialog(vm: PlayerViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Sleep timer") },
        text = {
            Column {
                sleepMinutes.forEach { m ->
                    TextButton(onClick = { vm.setSleep(m * 60_000L); onDismiss() }) { Text("$m minutes") }
                }
                TextButton(onClick = { vm.setSleepEndOfChapter(); onDismiss() }) { Text("End of chapter") }
                TextButton(onClick = { vm.setSleep(null); onDismiss() }) { Text("Off") }
            }
        },
    )
}

/**
 * The active profile's language and a key check over its Group 1 and Group 2 local dictionaries (complete imports
 * only; Wiktionary, Lingva and other remote sources are never asked).
 */
private suspend fun tapDictionaryOf(container: AppContainer): TapDictionary {
    // Two reads of the settings store: re-read if a profile switch slipped in between, so the language and the
    // dictionary names always come from the same profile.
    var profile = container.profileStore.active.first()
    var prefs = container.miningSettings.prefs.first()
    while (true) {
        val again = container.profileStore.active.first()
        if (again == profile) break
        profile = again
        prefs = container.miningSettings.prefs.first()
    }
    val lang = profile.lang
    val ids = container.dictionaryRegistry.localIds(prefs.group1 + prefs.group2)
    val dao = container.database.dictDao()
    return TapDictionary(lang) { key -> ids.isNotEmpty() && dao.hasKey(ids, key) }
}
