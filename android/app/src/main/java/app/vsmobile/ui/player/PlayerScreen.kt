package app.vsmobile.ui.player

import androidx.compose.ui.platform.testTag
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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import app.vsmobile.AppContainer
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val speedPresets = listOf(0.75f, 1.0f, 1.1f, 1.2f, 1.3f, 1.5f, 1.75f, 2.0f)
private val sleepMinutes = listOf(5, 10, 15, 30, 60)

/** The player's view model in [owner], shared by the screen and the app bar. */
@Composable
fun playerViewModel(bookId: String, container: AppContainer, owner: ViewModelStoreOwner): PlayerViewModel {
    val context = LocalContext.current
    return viewModel(
        viewModelStoreOwner = owner,
        key = "player:$bookId",
        factory = PlayerViewModel.Factory(
            bookId, container.playerConnection, container.libraryRepository, container.playerSettings, context.applicationContext.contentResolver,
            container.bookStateRepository, container.miningSettings, tapDictionary = { tapDictionaryOf(container) }, wordStates = container.wordStates,
        ),
    )
}

@Composable
fun PlayerScreen(
    vm: PlayerViewModel,
    sheets: PlayerSheets,
    container: AppContainer,
    onMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    /** A note was added: the message and the Anki search that finds it. */
    onAdded: (text: String, browseQuery: String) -> Unit = { t, _ -> onMessage(t) },
) {
    val context = LocalContext.current
    val requestNotifications = rememberNotificationPermissionRequester()
    DisposableEffect(requestNotifications) {
        container.playerConnection.onFirstPlayback = requestNotifications
        onDispose { container.playerConnection.onFirstPlayback = null }
    }

    val book by vm.book.collectAsStateWithLifecycle()
    val state by vm.player.collectAsStateWithLifecycle()
    val transcript by vm.transcript.collectAsStateWithLifecycle()
    val currentIndex by vm.currentIndex.collectAsStateWithLifecycle()
    val wordColours by vm.wordColours.collectAsStateWithLifecycle()
    val mining by vm.mining.collectAsStateWithLifecycle()
    val interfacePrefs by remember(container) { container.interfaceSettings.prefs }.collectAsStateWithLifecycle(InterfacePrefs())
    val readerFont by remember(container) { container.playerSettings.prefs.map { it.readerFont }.distinctUntilChanged() }.collectAsStateWithLifecycle("DEFAULT")
    val fontVersion by container.fonts.version.collectAsStateWithLifecycle()
    val fontFamily = remember(readerFont, fontVersion) { container.fonts.family(app.vsmobile.ui.theme.ReaderFont.of(readerFont)) }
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
                        val typography = MaterialTheme.typography
                        MaterialTheme(typography = typography.copy(bodyLarge = typography.bodyLarge.copy(fontFamily = fontFamily))) {
                        TranscriptView(
                            cues = t.cues,
                            currentIndex = currentIndex,
                            follow = follow,
                            onSeekToCue = vm::seekToCue,
                            onWordTap = { c, t, w -> vm.onWordTap(c, t, w, tokenizerMode) },
                            onSelection = { vm.onSelection(it, tokenizerMode) },
                            tokenizerMode = tokenizerMode,
                            wordStates = wordColours?.states,
                            ankiLabels = wordColours?.anki ?: true,
                            modifier = Modifier.weight(1f),
                        )
                        }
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
        MiningSheet(miningVm, interfacePrefs.textScale, interfacePrefs.freqDisplay, onDismiss = vm::dismissMining, onMessage = onMessage, onAdded = onAdded)
    }
    if (sheets.deck) BookDeckDialogHost(b, container, onDismiss = { sheets.deck = false }, onMessage = onMessage)
    if (sheets.bookmarks) {
        BookmarksSheet(
            vm.bookmarks,
            onOpen = { sheets.bookmarks = false; vm.mineBookmark(it, tokenizerMode) },
            onDelete = vm::deleteBookmark,
            onDismiss = { sheets.bookmarks = false },
        )
    }
    if (sheets.timing) {
        val offset by vm.cueOffsetMs.collectAsStateWithLifecycle()
        TimingDialog(offset, onChange = vm::setCueOffsetMs, onDismiss = { sheets.timing = false })
    }
    if (sheets.find) {
        val t by vm.transcript.collectAsStateWithLifecycle()
        when (val ready = t) {
            is TranscriptUi.Ready -> FindSheet(ready.cues, onPick = { i -> sheets.find = false; vm.seekToCue(i) }, onDismiss = { sheets.find = false })
            TranscriptUi.Loading -> Unit
            else -> LaunchedEffect(Unit) {
                sheets.find = false
                onMessage("This chapter has no transcript to search")
            }
        }
    }
}

@Composable
private fun StatusMessage(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp))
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
            Text(app.vsmobile.ui.theme.numerals(formatTime(seeking?.toLong() ?: state.positionMs)), style = MaterialTheme.typography.labelMedium)
            Slider(
                value = (seeking ?: state.positionMs.toFloat()).coerceIn(0f, duration.toFloat()),
                onValueChange = { seeking = it },
                onValueChangeFinished = { seeking?.let { vm.seekTo(it.toLong()) }; seeking = null },
                valueRange = 0f..duration.toFloat(),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            // Tap: chapter length → time left in the chapter → time left in the book (both at the current speed).
            val shown by vm.timeShown.collectAsStateWithLifecycle()
            val book by vm.book.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val lengths by androidx.compose.runtime.produceState<List<Long>?>(null, book?.id, book?.chapters) {
                value = book?.let { app.vsmobile.library.chapterDurations(context, it, context.cacheDir) }
            }
            Text(
                app.vsmobile.ui.theme.numerals(timeLabel(shown, seeking?.toLong() ?: state.positionMs, state.durationMs, state.speed, state.chapterIndex, lengths)),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = "Change what the time shows") { vm.nextTimeShown() }
                    .padding(horizontal = 4.dp, vertical = 14.dp)
                    .testTag("time-shown"),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            ControlButton(app.vsmobile.R.drawable.ic_chapter_previous, "Previous chapter", enabled = loaded) { vm.seekChapter(state.chapterIndex - 1) }
            ControlButton(app.vsmobile.R.drawable.ic_skip_back, "Skip back") { vm.skip(-1) }
            ControlButton(app.vsmobile.R.drawable.ic_line_previous, "Previous line") { vm.previousSentence() }
            FilledIconButton(onClick = vm::playPause, enabled = loaded, modifier = Modifier.size(64.dp)) {
                Icon(
                    painterResource(if (state.isPlaying) app.vsmobile.R.drawable.ic_pause else app.vsmobile.R.drawable.ic_play),
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(32.dp),
                )
            }
            ControlButton(app.vsmobile.R.drawable.ic_line_next, "Next line") { vm.nextSentence() }
            ControlButton(app.vsmobile.R.drawable.ic_skip_forward, "Skip forward") { vm.skip(1) }
            ControlButton(app.vsmobile.R.drawable.ic_chapter_next, "Next chapter", enabled = loaded && hasNext) { vm.seekChapter(state.chapterIndex + 1) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { showSpeed = true }) { Text(app.vsmobile.ui.theme.numerals(formatSpeed(state.speed))) }
            TextButton(onClick = { showSleep = true }) { Text(app.vsmobile.ui.theme.numerals(sleepLabel(state))) }
            TextButton(onClick = vm::bookmark) { Text("Bookmark") }
            val loop by vm.loop.collectAsStateWithLifecycle()
            TextButton(onClick = vm::toggleLoop, enabled = loaded, modifier = Modifier.testTag("loop")) { Text(if (loop != null) "Repeating \u21BB" else "Repeat") }
        }
        val pauseEachLine by vm.pauseEachLine.collectAsStateWithLifecycle()
        if (pauseEachLine) {
            TextButton(onClick = vm::togglePauseEachLine, modifier = Modifier.align(Alignment.CenterHorizontally).testTag("pause-each-line-on")) {
                Text("Pausing after each line \u00B7 Turn off")
            }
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
private fun ControlButton(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(26.dp))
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
