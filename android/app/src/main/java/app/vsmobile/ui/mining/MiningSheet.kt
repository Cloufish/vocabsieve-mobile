package app.vsmobile.ui.mining

import app.vsmobile.mining.deckNamesBook
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import app.vsmobile.ui.theme.ScaledText
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.dict.LookupResult
import app.vsmobile.freq.formatFreq
import app.vsmobile.settings.FreqDisplay

/** Everything the sheet can do; the view model supplies the real ones, tests supply their own. */
class MiningActions(
    val onSentence: (String) -> Unit = {},
    val onWord: (String) -> Unit = {},
    val onUseLemma: (Boolean) -> Unit = {},
    val onWebLookup: () -> Unit = {},
    val onPage1: (Int) -> Unit = {},
    val onPage2: (Int) -> Unit = {},
    val onDef1: (String) -> Unit = {},
    val onDef2: (String) -> Unit = {},
    val onNudgeStart: (Int) -> Unit = {},
    val onNudgeEnd: (Int) -> Unit = {},
    val onPlay: () -> Unit = {},
    val onTags: (String) -> Unit = {},
    val onDeck: () -> Unit = {},
    val onAdd: (force: Boolean) -> Unit = {},
    val onViewLast: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onPlayPron: (Int) -> Unit = {},
    val onNoPron: () -> Unit = {},
    val onDeleteExisting: () -> Unit = {},
)

private fun MiningViewModel.actions(openWeb: () -> Unit, openDeck: () -> Unit) = MiningActions(
    onSentence = ::setSentence, onWord = ::setWord, onUseLemma = ::setUseLemma, onWebLookup = openWeb,
    onPage1 = ::pageGroup1, onPage2 = ::pageGroup2, onDef1 = ::setDef1, onDef2 = ::setDef2,
    onNudgeStart = ::nudgeStart, onNudgeEnd = ::nudgeEnd, onPlay = ::playClip,
    onTags = ::setTags, onDeck = openDeck,
    onAdd = ::addNote, onViewLast = ::viewLastNote, onClear = ::clear,
    onPlayPron = ::playPronunciation, onNoPron = ::selectNoPronunciation, onDeleteExisting = ::deleteExisting,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiningSheet(
    vm: MiningViewModel,
    textScale: Float,
    freqDisplay: FreqDisplay,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    /** A note was added: the message, and the Anki search that finds it (for a "View in Anki" button). */
    onAdded: (text: String, browseQuery: String) -> Unit = { t, _ -> onMessage(t) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var deckDialog by remember { mutableStateOf(false) }
    // The sheet is its own window, so the Scaffold's snackbar would be hidden behind it: messages shown while it is
    // open go to a host inside it. Messages that close the sheet go to [onMessage] (the Scaffold).
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val inSheet: (String) -> Unit = { m -> scope.launch { snackbar.showSnackbar(m) } }

    LaunchedEffect(vm) {
        vm.events.collect { e ->
            when (e) {
                is MiningEvent.Message -> inSheet(e.text)
                is MiningEvent.Close -> {
                    val q = e.browseQuery
                    if (e.text != null && q != null) onAdded(e.text, q) else e.text?.let(onMessage)
                    onDismiss()
                }
            }
        }
    }

    val openWeb = {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(webLookupUrl(state.prefs.webLookupPattern, state.word)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            inSheet("No app can open web lookups")
        } catch (e: SecurityException) {
            inSheet("No app can open web lookups")
        }
    }

    // A small card first (word, definition, sentence, +); "Edit" opens the full sheet.
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (!expanded) {
        androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
            ScaledText(textScale) {
                Box {
                    MiningPopupContent(state, vm.request, vm.actions(openWeb, openDeck = { deckDialog = true }), onExpand = { expanded = true })
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    } else ModalBottomSheet(onDismissRequest = onDismiss) {
        ScaledText(textScale) {
            Box {
                MiningSheetContent(state, vm.request, vm.actions(openWeb, openDeck = { deckDialog = true }), freqDisplay)
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
    ClipPreview(state.file, state.playRequest, state.clipVersion)
    UrlPreview(state.pron.playUrl, state.pron.playRequest, vm::pronPlayFailed)
    if (deckDialog) {
        BookDeckDialog(
            initial = vm.deckDialogInitial(),
            globalDeck = state.globalDeck,
            deckNames = state.deckNames,
            onUse = { vm.setDeckOverride(it); deckDialog = false },
            onUseGlobal = { vm.setDeckOverride(null); deckDialog = false },
            onCancel = { deckDialog = false },
        )
    }
}

@Composable
fun MiningSheetContent(
    state: MiningUiState,
    request: MiningRequest,
    actions: MiningActions,
    freqDisplay: FreqDisplay = FreqDisplay.STARS,
) {
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.sentence, onValueChange = actions.onSentence, label = { Text("Sentence") },
            modifier = Modifier.fillMaxWidth().testTag("sentence"),
        )
        Text(boldSelection(state.sentence, request.selection), style = MaterialTheme.typography.bodyMedium)
        if (request.unverified) {
            Text(
                "Check the sentence \u2014 no transcript for this moment",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
            )
        }
        if (request.maybePartial) {
            Text("May be part of a sentence", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.word, onValueChange = actions.onWord, label = { Text("Word") }, singleLine = true,
                supportingText = state.freqRank?.let { r -> { Text(formatFreq(r, freqDisplay), Modifier.testTag("freq")) } },
                modifier = Modifier.weight(1f).testTag("word"),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Lemma", style = MaterialTheme.typography.labelSmall)
                Switch(checked = state.useLemma, onCheckedChange = actions.onUseLemma, modifier = Modifier.testTag("lemma"))
            }
            TextButton(onClick = actions.onWebLookup) { Text("Web lookup") }
        }

        DefinitionPanel(
            tag = "def1", title = "Definition 1", results = state.group1, index = state.group1Index,
            notice = state.group1Notice, loading = state.group1Loading, blankWord = state.word.isBlank(), edit = state.def1Edit,
            allowEdit = state.prefs.allowEditDefinitions, onPage = actions.onPage1, onEdit = actions.onDef1,
        )
        if (state.prefs.group2Enabled) {
            DefinitionPanel(
                tag = "def2", title = "Definition 2", results = state.group2, index = state.group2Index,
                notice = null, loading = state.group2Loading, blankWord = state.word.isBlank(), edit = state.def2Edit,
                allowEdit = state.prefs.allowEditDefinitions, onPage = actions.onPage2, onEdit = actions.onDef2,
            )
        }

        if (!request.textOnly) AudioSection(state, actions)
        else if (state.prefs.forvoKey.isBlank()) {
            Text(NO_FORVO_WARNING, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("no-forvo-note"))
        }
        if (state.pron.enabled) PronunciationRow(state.pron, actions)

        OutlinedTextField(
            value = state.tags, onValueChange = actions.onTags, label = { Text("Tags") },
            modifier = Modifier.fillMaxWidth().testTag("tags"),
        )
        Text(
            "Deck: ${state.deck}", style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().clickable(onClick = actions.onDeck).padding(vertical = 8.dp).testTag("deck"),
        )
        DeckNotice(state, request)

        if (state.duplicateWarning) {
            DuplicateNotice(state.word, state.deleting, actions.onDeleteExisting, Modifier.testTag("duplicate"))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { actions.onAdd(false) }, enabled = !state.adding && state.sentence.isNotBlank(), modifier = Modifier.testTag("add-note")) { Text("Add note") }
            OutlinedButton(onClick = actions.onViewLast) { Text("View last note") }
            TextButton(onClick = actions.onClear) { Text("🗑") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioSection(state: MiningUiState, actions: MiningActions) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Audio", style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = actions.onPlay, enabled = state.hasClip) { Text("▶ Play") }
            (state.actualRange ?: state.requestedRange)?.let { (s, e) ->
                Text(formatClipRange(s, e), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("clip-range"))
            }
        }
        state.clipError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
            Text("Start", modifier = Modifier.align(Alignment.CenterVertically))
            TextButton(onClick = { actions.onNudgeStart(-NUDGE) }, modifier = Modifier.testTag("start-minus")) { Text("−0.5s") }
            TextButton(onClick = { actions.onNudgeStart(NUDGE) }, modifier = Modifier.testTag("start-plus")) { Text("+0.5s") }
            Text("End", modifier = Modifier.align(Alignment.CenterVertically).padding(start = 8.dp))
            TextButton(onClick = { actions.onNudgeEnd(-NUDGE) }, modifier = Modifier.testTag("end-minus")) { Text("−0.5s") }
            TextButton(onClick = { actions.onNudgeEnd(NUDGE) }, modifier = Modifier.testTag("end-plus")) { Text("+0.5s") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PronunciationRow(pron: PronState, actions: MiningActions) {
    Column(Modifier.testTag("pron-row"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Pronunciation", style = MaterialTheme.typography.titleSmall)
        if (pron.loading) Text("Looking up…", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pron.items.forEachIndexed { i, item ->
                FilterChip(selected = pron.selected == i, onClick = { actions.onPlayPron(i) }, label = { Text(item.label) }, modifier = Modifier.testTag("pron-chip-$i"))
            }
            if (pron.items.isNotEmpty()) {
                FilterChip(selected = pron.selected == null, onClick = actions.onNoPron, label = { Text("None") }, modifier = Modifier.testTag("pron-none"))
            }
        }
        if (pron.fieldUnmapped) Text("Map the Pronunciation field in Settings → Anki to attach a recording", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.testTag("pron-unmapped"))
        pron.playError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        pron.statuses.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private const val NUDGE = 500

@Composable
private fun DefinitionPanel(
    tag: String,
    title: String,
    results: List<LookupResult>,
    index: Int,
    notice: String?,
    loading: Boolean,
    blankWord: Boolean,
    edit: String?,
    allowEdit: Boolean,
    onPage: (Int) -> Unit,
    onEdit: (String) -> Unit,
) {
    var editing by remember(index, results) { mutableStateOf(false) }
    val result = results.getOrNull(index)
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
        if (result == null) {
            Text(if (blankWord) "Type a word to look it up" else if (loading) "Looking up…" else "No dictionary configured", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onPage(-1) }, enabled = index > 0, modifier = Modifier.testTag("$tag-prev")) { Text("‹") }
            Text("${index + 1}/${results.size} · ${result.source}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { onPage(1) }, enabled = index < results.size - 1, modifier = Modifier.testTag("$tag-next")) { Text("›") }
        }
        val (text, html) = definitionOf(result, edit)
        if (editing) {
            OutlinedTextField(
                value = edit ?: if (html.isEmpty()) "" else text, onValueChange = onEdit, modifier = Modifier.fillMaxWidth().testTag("$tag-field"),
            )
            TextButton(onClick = { editing = false }) { Text("Done") }
        } else {
            Text(
                if (html.isEmpty()) AnnotatedString(text) else AnnotatedString.fromHtml(html),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("$tag-text"),
                // No definition (not found, not installed, unavailable): red, since "+" will refuse to add.
                color = if (html.isEmpty() && edit == null) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
            if (allowEdit) TextButton(onClick = { editing = true }) { Text("Edit") }
        }
    }
}

/** The sentence with the first whole-word occurrence of [selection] in bold. */
internal fun boldSelection(sentence: String, selection: String): AnnotatedString = buildAnnotatedString {
    var from = 0
    var at = -1
    while (selection.isNotEmpty()) {
        val i = sentence.indexOf(selection, from, ignoreCase = true)
        if (i < 0) break
        val end = i + selection.length
        if ((i == 0 || !sentence[i - 1].isLetterOrDigit()) && (end == sentence.length || !sentence[end].isLetterOrDigit())) {
            at = i
            break
        }
        from = i + 1
    }
    if (at < 0) {
        append(sentence)
    } else {
        append(sentence.substring(0, at))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(sentence.substring(at, at + selection.length)) }
        append(sentence.substring(at + selection.length))
    }
}

/** Shown when Anki already has the note; duplicates are never added. */
const val DUPLICATE_MESSAGE = "Already in Anki — not added"

/** The small card: word, the first definition, the sentence, and a + that adds the note as it is. */
@Composable
fun MiningPopupContent(state: MiningUiState, request: MiningRequest, actions: MiningActions, onExpand: () -> Unit) {
    androidx.compose.material3.Card(Modifier.fillMaxWidth().testTag("mining-popup")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.word.ifBlank { request.selection },
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).testTag("popup-word"),
                )
                TextButton(onClick = onExpand, modifier = Modifier.testTag("popup-edit")) { Text("Edit") }
                androidx.compose.material3.FilledIconButton(
                    onClick = { actions.onAdd(false) },
                    enabled = !state.adding && state.sentence.isNotBlank() && !state.duplicateWarning,
                    modifier = Modifier.testTag("popup-add"),
                ) { Text("+", style = MaterialTheme.typography.titleLarge) }
            }
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PopupDefinition(state.group1.getOrNull(state.group1Index), state.def1Edit, state.group1Loading, "popup-def")
                // Group 2 (often a translation) goes on the card too, so it is shown as well.
                if (state.prefs.group2Enabled) {
                    PopupDefinition(state.group2.getOrNull(state.group2Index), state.def2Edit, state.group2Loading, "popup-def2")
                }
            }
            Text(
                boldSelection(state.sentence, request.selection),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("popup-sentence"),
            )
            DeckNotice(state, request)
            if (state.duplicateWarning) DuplicateNotice(state.word, state.deleting, actions.onDeleteExisting)
        }
    }
}

/** One group's definition in the popup: red when there is none, since "+" then refuses to add. */
@Composable
private fun PopupDefinition(result: LookupResult?, edit: String?, loading: Boolean, tag: String) {
    if (result == null) {
        Text(
            if (loading) "Looking up…" else "No definition",
            style = MaterialTheme.typography.bodyMedium,
            color = if (loading) Color.Unspecified else MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(tag),
        )
        return
    }
    Column {
        val (text, html) = definitionOf(result, edit)
        Text(
            if (html.isEmpty()) AnnotatedString(text) else AnnotatedString.fromHtml(html),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag(tag),
            color = if (html.isEmpty() && edit == null) MaterialTheme.colorScheme.error else Color.Unspecified,
        )
        Text(result.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "Already in Anki", with a way to delete that note (after a confirmation) so the word can be added afresh. */
@Composable
private fun DuplicateNotice(word: String, deleting: Boolean, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    var confirm by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(DUPLICATE_MESSAGE, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { confirm = true }, enabled = !deleting, modifier = Modifier.testTag("delete-existing")) { Text("Delete from Anki") }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete from Anki?") },
            text = { Text("The Anki note for \"$word\" and its cards, with their review history, will be deleted.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; onDelete() }, modifier = Modifier.testTag("delete-confirm")) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

const val NO_DECK_WARNING = "No deck set: choose one in Settings → Anki, or with Deck for this book…"

fun otherBookDeckNote(deck: String): String =
    "Notes go to \"$deck\", which isn't named after this book. Deck for this book… gives it its own."

/** A blank deck in red; a deck not named after the book, in grey. Nothing until the deck settings are read. */
@Composable
private fun DeckNotice(state: MiningUiState, request: MiningRequest) {
    if (!state.deckKnown) return
    val deck = state.deck
    when {
        deck.isBlank() -> Text(
            NO_DECK_WARNING, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("deck-notice"),
        )
        !deckNamesBook(deck, request.book.title) -> Text(
            otherBookDeckNote(deck), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("deck-notice"),
        )
    }
}
