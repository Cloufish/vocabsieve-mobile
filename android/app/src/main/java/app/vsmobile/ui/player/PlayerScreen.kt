package app.vsmobile.ui.player

import androidx.compose.ui.platform.testTag
import app.vsmobile.hardcover.details
import kotlinx.coroutines.launch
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
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import app.vsmobile.ui.theme.inLanguage
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.ui.mining.MiningViewModel
import app.vsmobile.ui.mining.MiningViewModelFactory
import app.vsmobile.lang.languageInfo
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val speedPresets = listOf(0.75f, 1.0f, 1.1f, 1.2f, 1.3f, 1.5f, 1.75f, 2.0f)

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
    // The transcript (or the cover instead), and how soon it follows playback again after a manual scroll.
    val view by remember(container) {
        container.playerSettings.prefs.map { PlayerView(it.showTranscript, it.followAfterSeconds, it.downloadCovers) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(PlayerView())
    val language by remember(container) { container.profileStore.active.map { languageInfo(it.lang) } }
        .collectAsStateWithLifecycle(languageInfo("de"))
    val tokenizerMode = language.tokenizer
    val hardcoverToken by container.hardcoverSettings.token.collectAsStateWithLifecycle("")
    val languageName by container.profileStore.active.collectAsStateWithLifecycle(null)
    val finishedIds by remember(container) { container.bookStateRepository.finishedIds() }.collectAsStateWithLifecycle(emptySet())
    val promptsDone by container.hardcoverSettings.promptsDone.collectAsStateWithLifecycle(emptySet())
    val rated by container.hardcoverSettings.ratings.collectAsStateWithLifecycle(emptyMap())
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val b = book
    if (b == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!loaded) CircularProgressIndicator() else Text("Book not found")
        }
        return
    }
    val ready = state.bookId == b.id
    // The screen stays on while the book plays here, as when reading along.
    val androidView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(androidView, state.isPlaying) {
        androidView.keepScreenOn = state.isPlaying
        onDispose { androidView.keepScreenOn = false }
    }

    Column(modifier.fillMaxSize()) {
        state.connectionError?.let {
            Text("Playback error: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
        }
        state.playbackError?.let {
            Text("Playback error: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!view.showTranscript) {
                // Transcript hidden: the cover alone, as a plain audiobook player shows it.
                Column(Modifier.fillMaxSize().padding(24.dp).testTag("cover-only"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    app.vsmobile.ui.library.Cover(b, view.downloadCovers, size = 280.dp, targetPx = 840)
                }
            } else when (val t = transcript) {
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
                        MaterialTheme(typography = typography.copy(bodyLarge = typography.bodyLarge.copy(fontFamily = fontFamily)).inLanguage(language.code)) {
                        TranscriptView(
                            cues = t.cues,
                            currentIndex = currentIndex,
                            follow = follow,
                            followAfterMs = view.followAfterSeconds * 1000L,
                            playing = state.isPlaying,
                            onSeekToCue = vm::seekToCue,
                            onWordTap = { c, t, w -> vm.onWordTap(c, t, w, tokenizerMode) },
                            onSelection = { vm.onSelection(it, tokenizerMode) },
                            tokenizerMode = tokenizerMode,
                            wordStates = wordColours?.states,
                            wordPlaces = wordColours?.places.orEmpty(),
                            ankiLabels = wordColours?.anki ?: true,
                            modifier = Modifier.weight(1f),
                        )
                        }
                    }
                }
            }
        }
        if (showsRatingPrompt(b.id, hardcoverToken.isNotBlank(), finishedIds, promptsDone, rated.keys)) {
            val library by container.libraryRepository.books.collectAsStateWithLifecycle()
            val next by androidx.compose.runtime.produceState<String?>(null, b.id) {
                value = try {
                    container.hardcover.bookFor(b.id, app.vsmobile.hardcover.hardcoverRef(context, b), background = true)
                        ?.let { container.hardcover.details(it.id, background = true) }
                        ?.series?.let { app.vsmobile.hardcover.nextInSeriesLine(it, library) }
                } catch (e: app.vsmobile.hardcover.HardcoverException) {
                    null
                }
            }
            FinishedPrompt(
                next = next,
                onRate = { sheets.rate = true; scope.launch { container.hardcoverSettings.setPromptDone(b.id) } },
                onDismiss = { scope.launch { container.hardcoverSettings.setPromptDone(b.id) } },
            )
        }
        Controls(state, loaded = ready, vm = vm)
    }
    if (sheets.about) {
        val library by container.libraryRepository.books.collectAsStateWithLifecycle()
        app.vsmobile.ui.hardcover.HardcoverBookInfo(container.hardcover, b.id, app.vsmobile.hardcover.hardcoverRef(context, b), library, onDismiss = { sheets.about = false })
    }
    if (sheets.rate) {
        app.vsmobile.ui.hardcover.HardcoverRateDialog(
            container.hardcover, b.id, app.vsmobile.hardcover.hardcoverRef(context, b),
            onDismiss = { sheets.rate = false }, onSaved = onMessage,
            language = languageName?.let { app.vsmobile.lang.languageInfo(it.lang).englishName },
        )
    }

    mining?.let { session ->
        val miningVm: MiningViewModel = viewModel(
            key = "mining:${session.serial}",
            factory = MiningViewModelFactory(session.request, container, context),
        )
        MiningSheet(miningVm, interfacePrefs.textScale, onDismiss = vm::dismissMining, onMessage = onMessage, lang = language.code, onAdded = onAdded)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Controls(state: PlayerUiState, loaded: Boolean, vm: PlayerViewModel) {
    var seeking by remember { mutableStateOf<Float?>(null) }
    var showSpeed by remember { mutableStateOf(false) }
    val duration = state.durationMs.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(app.vsmobile.ui.theme.numerals(formatTime(seeking?.toLong() ?: state.positionMs)), style = MaterialTheme.typography.labelMedium)
            val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Slider(
                value = (seeking ?: state.positionMs.toFloat()).coerceIn(0f, duration.toFloat()),
                onValueChange = { seeking = it },
                onValueChangeFinished = { seeking?.let { vm.seekTo(it.toLong()) }; seeking = null },
                valueRange = 0f..duration.toFloat(),
                interactionSource = interaction,
                // A small dot on a thin line: the tall bar of the default thumb looked like a marker in the text.
                thumb = {
                    Box(
                        Modifier.size(14.dp).background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape)
                            .testTag("seek-thumb"),
                    )
                },
                track = { s ->
                    SliderDefaults.Track(sliderState = s, modifier = Modifier.height(4.dp), thumbTrackGapSize = 0.dp, drawStopIndicator = null)
                },
                modifier = Modifier.weight(1f).height(32.dp).padding(horizontal = 8.dp),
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
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .testTag("time-shown"),
            )
        }
        // One row: speed, the line and skip buttons around play, bookmark and repeat. Chapters are in the title's list.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { showSpeed = true },
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier.widthIn(min = 44.dp).semantics { contentDescription = "Speed ${formatSpeed(state.speed)}" }.testTag("speed"),
            ) { Text(app.vsmobile.ui.theme.numerals(formatSpeed(state.speed).replace("x", "\u00D7")), style = MaterialTheme.typography.labelLarge) }
            ControlButton(app.vsmobile.R.drawable.ic_line_previous, "Previous line") { vm.previousSentence() }
            ControlButton(app.vsmobile.R.drawable.ic_skip_back, "Skip back") { vm.skip(-1) }
            FilledIconButton(onClick = vm::playPause, enabled = loaded, modifier = Modifier.size(56.dp)) {
                Icon(
                    painterResource(if (state.isPlaying) app.vsmobile.R.drawable.ic_pause else app.vsmobile.R.drawable.ic_play),
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(30.dp),
                )
            }
            ControlButton(app.vsmobile.R.drawable.ic_skip_forward, "Skip forward") { vm.skip(1) }
            ControlButton(app.vsmobile.R.drawable.ic_line_next, "Next line") { vm.nextSentence() }
            ControlButton(app.vsmobile.R.drawable.ic_bookmark_add, "Bookmark this line") { vm.bookmark() }
            val loop by vm.loop.collectAsStateWithLifecycle()
            IconToggleButton(
                checked = loop != null,
                onCheckedChange = { vm.toggleLoop() },
                enabled = loaded,
                colors = IconButtonDefaults.iconToggleButtonColors(
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                modifier = Modifier.size(44.dp).testTag("loop"),
            ) {
                Icon(painterResource(app.vsmobile.R.drawable.ic_repeat), contentDescription = if (loop != null) "Stop repeating this line" else "Repeat this line", modifier = Modifier.size(24.dp))
            }
        }
        val pauseEachLine by vm.pauseEachLine.collectAsStateWithLifecycle()
        if (pauseEachLine) {
            TextButton(onClick = vm::togglePauseEachLine, modifier = Modifier.align(Alignment.CenterHorizontally).testTag("pause-each-line-on")) {
                Text("Pausing after each line \u00B7 Turn off")
            }
        }
    }
    if (showSpeed) SpeedDialog(state.speed, onPick = vm::setSpeed, onDismiss = { showSpeed = false })
}

@Composable
private fun ControlButton(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(24.dp))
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


/**
 * The active profile's language and a key check over its word table and its Group 1 and Group 2 local dictionaries
 * (complete imports only; Wiktionary, Lingva and other remote sources are never asked).
 */
internal suspend fun tapDictionaryOf(container: AppContainer): TapDictionary {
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
    val table = container.lemmatizers.forLanguage(lang)
    return TapDictionary(lang, words = { container.wordKeysFor(lang).found(it) }) { key -> table?.lemmas(key).orEmpty().isNotEmpty() || ids.isNotEmpty() && dao.hasKey(ids, key) }
}

/** The player's layout settings: transcript or cover, seconds before following again (0: wait for a tap), online covers. */
private data class PlayerView(val showTranscript: Boolean = true, val followAfterSeconds: Int = 5, val downloadCovers: Boolean = true)
