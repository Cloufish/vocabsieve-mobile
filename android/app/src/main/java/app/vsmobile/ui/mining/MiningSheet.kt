package app.vsmobile.ui.mining

import app.vsmobile.mining.NoteBuilder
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
import app.vsmobile.R
import app.vsmobile.ui.theme.LocalDarkTheme
import app.vsmobile.ui.theme.ScaledText
import app.vsmobile.ui.theme.bookText
import app.vsmobile.ui.theme.bookWord
import app.vsmobile.ui.theme.inLanguage
import app.vsmobile.ui.theme.markedWord
import app.vsmobile.ui.theme.numerals
import app.vsmobile.ui.theme.textAligned
import androidx.compose.foundation.layout.size
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.dict.LookupResult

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
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    /** The language of the sentence and the word. */
    lang: String,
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
            TextIn(lang, textScale) {
                // Under the card, not over its buttons.
                Column {
                    MiningPopupContent(state, vm.request, vm.actions(openWeb, openDeck = { deckDialog = true }), onExpand = { expanded = true })
                    SnackbarHost(snackbar, Modifier.padding(top = 8.dp))
                }
            }
        }
    } else ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        TextIn(lang, textScale) {
            MiningSheetContent(state, vm.request, vm.actions(openWeb, openDeck = { deckDialog = true }), messages = { SnackbarHost(snackbar) })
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
private fun TextIn(lang: String, scale: Float, content: @Composable () -> Unit) = ScaledText(scale) {
    MaterialTheme(typography = MaterialTheme.typography.inLanguage(lang), content = content)
}

@Composable
fun MiningSheetContent(
    state: MiningUiState,
    request: MiningRequest,
    actions: MiningActions,
    /** The sheet's short messages, shown above its buttons. */
    messages: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().imePadding()) {
    Column(
        Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The word is marked inside the field, as it will be bold on the card.
        val marked = markedWord()
        OutlinedTextField(
            value = state.sentence, onValueChange = actions.onSentence, label = { Text("Sentence") },
            textStyle = MaterialTheme.typography.bookText,
            visualTransformation = androidx.compose.ui.text.input.VisualTransformation { text ->
                TransformedText(boldSelection(text.text, request.selection, request.selectionStart, marked), OffsetMapping.Identity)
            },
            modifier = Modifier.fillMaxWidth().testTag("sentence"),
        )
        if (request.unverified) {
            Text(
                "Check the sentence \u2014 no transcript for this moment",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
            )
        }
        if (request.maybePartial) {
            Text("May be part of a sentence", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
        }

        Column {
            OutlinedTextField(
                value = state.word, onValueChange = actions.onWord, label = { Text("Word") }, singleLine = true,
                textStyle = MaterialTheme.typography.bookText,
                trailingIcon = {
                    IconButton(onClick = actions.onWebLookup) { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = "Web lookup") }
                },
                modifier = Modifier.fillMaxWidth().testTag("word"),
            )
            Row(
                Modifier.fillMaxWidth().toggleable(value = state.useLemma, role = Role.Switch, onValueChange = actions.onUseLemma).padding(top = 8.dp).testTag("lemma"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Look up the dictionary form", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = state.useLemma, onCheckedChange = null)
            }
        }

        DefinitionPanel(
            tag = "def1", title = "Definition 1", results = state.group1, index = state.group1Index,
            notice = state.group1Notice, loading = state.group1Loading, blankWord = state.word.isBlank(), edit = state.def1Edit,
            allowEdit = state.prefs.allowEditDefinitions, othersFound = state.hasDefinition2, onPage = actions.onPage1, onEdit = actions.onDef1,
        )
        if (state.prefs.group2Enabled) {
            DefinitionPanel(
                tag = "def2", title = "Definition 2", results = state.group2, index = state.group2Index,
                notice = null, loading = state.group2Loading, blankWord = state.word.isBlank(), edit = state.def2Edit,
                allowEdit = state.prefs.allowEditDefinitions, othersFound = state.hasDefinition1, onPage = actions.onPage2, onEdit = actions.onDef2,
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
        DeckNotice(state, request, actions.onDeck)

        if (state.duplicateWarning) {
            DuplicateNotice(state.word, state.deleting, actions.onDeleteExisting, Modifier.testTag("duplicate"))
        }
        TextButton(onClick = actions.onViewLast, modifier = Modifier.textAligned()) { Text("View last note") }
    }
    messages()
    // Always in reach, however long the definitions are.
    HorizontalDivider()
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = actions.onClear) { Text("Discard") }
        Button(onClick = { actions.onAdd(false) }, enabled = !state.adding && state.sentence.isNotBlank(), modifier = Modifier.testTag("add-note")) { Text("Add note") }
    }
    }
}

@Composable
private fun AudioSection(state: MiningUiState, actions: MiningActions) {
    val range = state.actualRange ?: state.requestedRange
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Audio", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = actions.onPlay, enabled = state.hasClip,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 18.dp),
                modifier = Modifier.testTag("play-clip"),
            ) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(range?.let { (s, e) -> numerals("Play ${clipSeconds(e - s)}") } ?: AnnotatedString("Play"), Modifier.padding(start = 6.dp))
            }
        }
        state.clipError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        ClipEdge("Start", range?.first, "start", onNudge = actions.onNudgeStart)
        ClipEdge("End", range?.second, "end", onNudge = actions.onNudgeEnd)
    }
}

/** One end of the clip: where it is, between the two buttons that move it by half a second. */
@Composable
private fun ClipEdge(label: String, atMs: Long?, tag: String, onNudge: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = { onNudge(-NUDGE) }, modifier = Modifier.testTag("$tag-minus")) {
            Icon(painterResource(R.drawable.ic_remove), contentDescription = "$label half a second earlier")
        }
        Text(
            numerals(atMs?.let(::formatClipTime) ?: "\u2013"), style = MaterialTheme.typography.titleSmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(min = 64.dp).testTag("clip-$tag"),
        )
        IconButton(onClick = { onNudge(NUDGE) }, modifier = Modifier.testTag("$tag-plus")) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = "$label half a second later")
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
    /** The other group has a definition, so the note can be added without this one. */
    othersFound: Boolean,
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
            Text(
                if (results.size > 1) "${result.source}, ${index + 1} of ${results.size}" else result.source,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            if (results.size > 1) {
                IconButton(onClick = { onPage(-1) }, enabled = index > 0, modifier = Modifier.testTag("$tag-prev")) {
                    Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = "Previous dictionary")
                }
                IconButton(onClick = { onPage(1) }, enabled = index < results.size - 1, modifier = Modifier.testTag("$tag-next")) {
                    Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "Next dictionary")
                }
            }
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
                // Red only when no group has a definition, since only then the note is refused.
                color = if (html.isEmpty() && edit == null) missingColor(othersFound) else Color.Unspecified,
            )
            if (allowEdit) TextButton(onClick = { editing = true }, modifier = Modifier.textAligned()) { Text("Edit definition") }
        }
    }
}

/** The sentence with [selection] in bold where the note will have it: at [start], else its first whole-word occurrence. */
internal fun boldSelection(sentence: String, selection: String, start: Int? = null, style: SpanStyle = SpanStyle(fontWeight = FontWeight.Bold)): AnnotatedString = buildAnnotatedString {
    append(sentence)
    NoteBuilder.selectionRange(sentence, selection, start)?.let { addStyle(style, it.first, it.last + 1) }
}

/** What a group without a definition is written in: an error only when no other group has one, a remark otherwise. */
@Composable
private fun missingColor(othersFound: Boolean): Color =
    if (othersFound) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error

/** "2.4 s": how long the clip is. */
internal fun clipSeconds(ms: Long): String = "${ms.coerceAtLeast(0) / 1000}.${ms.coerceAtLeast(0) / 100 % 10} s"

/** Shown when Anki already has the note; duplicates are never added. */
const val DUPLICATE_MESSAGE = "Already in Anki — not added"

/** An index card on top of the page: the word, its definitions, the sentence with the word marked, and the note's button. */
@Composable
fun MiningPopupContent(state: MiningUiState, request: MiningRequest, actions: MiningActions, onExpand: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large, color = if (LocalDarkTheme.current) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().testTag("mining-popup"),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                state.word.ifBlank { request.selection },
                style = MaterialTheme.typography.bookWord,
                modifier = Modifier.fillMaxWidth().testTag("popup-word"),
            )
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val first = @Composable { PopupDefinition(state.group1.getOrNull(state.group1Index), state.def1Edit, state.group1Loading, state.hasDefinition2, "popup-def") }
                // Group 2 (often a translation) goes on the card too, so it is shown as well.
                val second = @Composable {
                    if (state.prefs.group2Enabled) PopupDefinition(state.group2.getOrNull(state.group2Index), state.def2Edit, state.group2Loading, state.hasDefinition1, "popup-def2")
                }
                // A definition comes before the remark that the other group has none.
                if (!state.group1Loading && !state.hasDefinition1 && state.hasDefinition2) { second(); first() } else { first(); second() }
            }
            Text(
                boldSelection(state.sentence, request.selection, request.selectionStart, markedWord()),
                style = MaterialTheme.typography.bookText.copy(fontSize = 15.sp, lineHeight = 22.sp),
                modifier = Modifier.fillMaxWidth().testTag("popup-sentence"),
            )
            DeckNotice(state, request, actions.onDeck)
            if (state.duplicateWarning) DuplicateNotice(state.word, state.deleting, actions.onDeleteExisting)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onExpand, modifier = Modifier.textAligned().testTag("popup-edit")) { Text("Edit") }
                Button(
                    onClick = { actions.onAdd(false) },
                    enabled = !state.adding && state.sentence.isNotBlank() && !state.duplicateWarning,
                    modifier = Modifier.testTag("popup-add"),
                ) { Text("Add note") }
            }
        }
    }
}

/** One group's definition in the popup. A group without one says so: in red when the note would be refused, small and grey otherwise. */
@Composable
private fun PopupDefinition(result: LookupResult?, edit: String?, loading: Boolean, othersFound: Boolean, tag: String) {
    val (text, html) = if (result == null && edit == null) (if (loading) "Looking up…" else "No definition") to "" else definitionOf(result, edit)
    if (html.isEmpty() && edit == null) {
        Text(
            text,
            style = if (othersFound) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = if (result == null && loading) MaterialTheme.colorScheme.onSurfaceVariant else missingColor(othersFound),
            modifier = Modifier.testTag(tag),
        )
        return
    }
    Column {
        Text(if (html.isEmpty()) AnnotatedString(text) else AnnotatedString.fromHtml(html), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag(tag))
        result?.let { Text(it.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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

/** Names the deck itself, without the decks above it. */
fun otherBookDeckNote(deck: String): String =
    "Goes to the deck \u201c${deck.substringAfterLast("::")}\u201d, which isn't named after this book. Tap to change it."

/** A blank deck in red; a deck not named after the book, in grey. Nothing until the deck settings are read. Tapping it chooses the book's deck. */
@Composable
private fun DeckNotice(state: MiningUiState, request: MiningRequest, onDeck: () -> Unit) {
    if (!state.deckKnown) return
    val deck = state.deck
    val modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Choose the deck for this book", onClick = onDeck).padding(vertical = 4.dp).testTag("deck-notice")
    when {
        deck.isBlank() -> Text(NO_DECK_WARNING, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = modifier)
        !deckNamesBook(deck, request.book.title) -> Text(
            otherBookDeckNote(deck), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier,
        )
    }
}
