package app.vsmobile.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.anki.ANKIDROID_PERMISSION
import app.vsmobile.anki.AnkiClient
import app.vsmobile.anki.AnkiDroidGateway
import app.vsmobile.anki.AnkiError
import app.vsmobile.anki.AnkiProblem
import app.vsmobile.anki.DefaultModelResult
import app.vsmobile.anki.DefaultNoteType
import app.vsmobile.anki.createDefaultNoteType
import app.vsmobile.settings.AnkiConnection
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.FieldMap
import app.vsmobile.settings.normalizeApiUrl
import app.vsmobile.ui.anki.rememberAnkiDroidAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val DISABLED_LABEL = "<disabled>"
internal const val LISTS_UNAVAILABLE = "The lists below are unavailable: "
private const val SAVE_DEBOUNCE_MS = 500L

/** Decks, note types and the selected note type's fields, as reported by Anki. */
private data class AnkiLists(
    val decks: List<String> = emptyList(),
    val models: List<String> = emptyList(),
    val fields: List<String> = emptyList(),
    val error: Throwable? = null,
)

private suspend fun loadLists(client: AnkiClient, noteType: String): AnkiLists {
    val decks = client.deckNames()
    val models = client.modelNames()
    (decks.exceptionOrNull() ?: models.exceptionOrNull())?.let { return AnkiLists(error = it) }
    // A missing note type is a config problem the Status page reports, not an unreachable server.
    val fields = client.modelFieldNames(noteType).getOrDefault(emptyList())
    return AnkiLists(decks.getOrThrow(), models.getOrThrow(), fields)
}

@Composable
fun AnkiSettingsScreen(
    settings: AnkiSettings,
    client: AnkiClient,
    gateway: AnkiDroidGateway,
    appScope: CoroutineScope,
    onRecheckConfig: suspend () -> Unit,
    onAccessGranted: suspend () -> Unit = {},
    noPronSource: Boolean = false,
    onOpenSources: () -> Unit = {},
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** The active profile's language: some have a default note type of their own. */
    lang: String = "de",
) {
    val loaded by settings.prefs.collectAsStateWithLifecycle(initialValue = null)
    val prefs = loaded ?: return
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val lists by produceState(AnkiLists(), prefs.target, prefs.noteType, refresh) {
        settings.awaitTarget(prefs.target) // the client follows settings' cache, which trails the prefs flow by a hair
        value = loadLists(client, prefs.noteType)
    }
    val direct = prefs.connection == AnkiConnection.ANKIDROID
    val allowAccess = rememberAnkiDroidAccess { granted ->
        if (granted) {
            refresh++
            scope.launch { onAccessGranted() }
        } else {
            onMessage("VocabSieve still has no access to AnkiDroid")
        }
    }

    // Local text state, saved debounced on change and flushed on dispose. Not keyed on prefs: the debounced save
    // normalises the URL, and re-seeding mid-typing would clobber the user's input.
    var apiUrl by rememberSaveable { mutableStateOf(prefs.apiUrl) }
    var deck by rememberSaveable { mutableStateOf(prefs.deck) }
    var tags by rememberSaveable { mutableStateOf(prefs.tags) }
    val latestPrefs by rememberUpdatedState(prefs)

    LaunchedEffect(apiUrl) {
        if (normalizeApiUrl(apiUrl) != latestPrefs.apiUrl) { delay(SAVE_DEBOUNCE_MS); settings.setApiUrl(apiUrl) }
    }
    LaunchedEffect(deck) {
        if (deck != latestPrefs.deck) { delay(SAVE_DEBOUNCE_MS); settings.setDeck(deck) }
    }
    LaunchedEffect(tags) {
        if (tags != latestPrefs.tags) { delay(SAVE_DEBOUNCE_MS); settings.setTags(tags) }
    }
    // The composition scope dies with the screen; flush unsaved edits through the app scope.
    DisposableEffect(Unit) {
        onDispose {
            val p = latestPrefs
            // Read the state delegates directly: they hold the newest text even if it was never recomposed.
            val a = apiUrl
            val d = deck
            val t = tags
            appScope.launch {
                if (normalizeApiUrl(a) != p.apiUrl) settings.setApiUrl(a)
                if (d != p.deck) settings.setDeck(d)
                if (t != p.tags) settings.setTags(t)
            }
        }
    }

    fun saveFields(f: FieldMap) = scope.launch { settings.setFields(f) }

    // Declared before the launcher so the grant callback can retry; assigned right after.
    var create: (Boolean) -> Unit = {}
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) create(true) else onMessage("AnkiDroid permission denied — can't create the note type")
    }
    create = { prompted ->
        scope.launch {
            val result = withContext(Dispatchers.IO) { createDefaultNoteType(gateway, prefs.deck, lang) }
            val name = DefaultNoteType.nameFor(lang)
            when (result) {
                is DefaultModelResult.Created, is DefaultModelResult.AlreadyExists -> {
                    settings.setNoteType(name)
                    settings.setFields(DefaultNoteType.fieldMap())
                    // Prefs may be unchanged while the note type now exists in Anki, so the prefs-driven recheck can't cover this.
                    onRecheckConfig()
                    refresh++
                    onMessage(
                        when {
                            result is DefaultModelResult.Created && result.deckCreated ->
                                "Created note type $name and deck \"${prefs.deck}\""
                            result is DefaultModelResult.Created -> "Created note type $name"
                            result is DefaultModelResult.AlreadyExists && result.deckCreated ->
                                "Note type $name already exists — now using it; created deck \"${prefs.deck}\""
                            else -> "Note type $name already exists — now using it"
                        },
                    )
                }
                DefaultModelResult.AnkiDroidMissing -> onMessage("AnkiDroid isn't installed")
                DefaultModelResult.PermissionNeeded ->
                    if (prompted) onMessage("AnkiDroid permission denied — can't create the note type")
                    else permissionLauncher.launch(ANKIDROID_PERMISSION)
                is DefaultModelResult.Failed -> onMessage(result.message)
            }
        }
    }

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Enable sending notes to Anki", Modifier.weight(1f))
            Switch(
                checked = prefs.enabled,
                onCheckedChange = { b -> scope.launch { settings.setEnabled(b) } },
            )
        }

        ConnectionChoice(prefs.connection) { c -> scope.launch { settings.setConnection(c) } }

        if (!direct) OutlinedTextField(
            value = apiUrl,
            onValueChange = { apiUrl = it },
            label = { Text("AnkiConnect API") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { scope.launch { settings.setApiUrl(apiUrl) } }),
            modifier = Modifier.fillMaxWidth().testTag("api-url"),
        )

        lists.error?.let { e ->
            Text(LISTS_UNAVAILABLE + (e.message ?: e.javaClass.simpleName), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if ((e as? AnkiError.Unreachable)?.problem == AnkiProblem.NO_ACCESS) Button(onClick = allowAccess) { Text("Allow access to AnkiDroid") }
        }

        DropdownField(
            label = "Deck",
            value = deck,
            options = lists.decks,
            editable = true,
            onValueChange = { deck = it },
            onCommit = { v -> scope.launch { settings.setDeck(v) } },
        )
        if (deck.isBlank()) Text(NO_DECK_SETTING, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("no-deck"))

        OutlinedTextField(
            value = tags,
            onValueChange = { tags = it },
            label = { Text("Default tags") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { scope.launch { settings.setTags(tags) } }),
            modifier = Modifier.fillMaxWidth().testTag("tags"),
        )

        DropdownField(
            label = "Note type",
            value = prefs.noteType,
            options = lists.models,
            onValueChange = {},
            onCommit = { v -> scope.launch { settings.setNoteType(v) } },
        )
        OutlinedButton(onClick = { create(false) }) { Text("Use default note type") }

        Text("Field mapping", style = MaterialTheme.typography.titleMedium)
        val options = lists.fields + DISABLED_LABEL
        val f = prefs.fields
        MappingDropdown("Sentence", f.sentence, options) { saveFields(f.copy(sentence = it)) }
        MappingDropdown("Word", f.word, options) { saveFields(f.copy(word = it)) }
        MappingDropdown("Definition", f.definition, options) { saveFields(f.copy(definition = it)) }
        MappingDropdown("Definition#2", f.definition2, options) { saveFields(f.copy(definition2 = it)) }
        MappingDropdown("Sentence audio (clip from the book)", f.sentenceAudio, options, tag = "map-Sentence audio") { saveFields(f.copy(sentenceAudio = it)) }
        Text(
            if (f.sentenceAudio.isEmpty()) "Off: the clip is added to the end of the Sentence field." else "The clip goes into ${f.sentenceAudio}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("sentence-audio-hint"),
        )
        MappingDropdown("Word audio (Forvo, Wiktionary)", f.pronunciation, options, tag = "map-Pronunciation") { saveFields(f.copy(pronunciation = it)) }
        if (noPronSource && f.pronunciation.isNotEmpty()) {
            Text(
                "No pronunciation source is on, so this field stays empty. Turn on Forvo or Wiktionary audio in Sources.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.testTag("no-pron-source"),
            )
            OutlinedButton(onClick = onOpenSources) { Text("Open Sources") }
        }

        Button(onClick = {
            scope.launch {
                client.guiBrowse("deck:\"${prefs.deck}\"").onFailure { onMessage("Couldn't open AnkiDroid: ${it.message}") }
            }
        }) { Text("Preview in AnkiDroid") }
    }
}

@Composable
private fun ConnectionChoice(selected: AnkiConnection, onSelect: (AnkiConnection) -> Unit) {
    Column(Modifier.selectableGroup()) {
        Text("Connection", style = MaterialTheme.typography.titleMedium)
        ConnectionOption(AnkiConnection.ANKIDROID, "AnkiDroid", "Direct. No other app needed.", selected, onSelect)
        ConnectionOption(AnkiConnection.ANKICONNECT, "AnkiConnect", "Through the AnkiConnect Android app, or Anki on a computer.", selected, onSelect)
    }
}

@Composable
private fun ConnectionOption(option: AnkiConnection, name: String, hint: String, selected: AnkiConnection, onSelect: (AnkiConnection) -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = option == selected, role = Role.RadioButton) { onSelect(option) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = option == selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(name)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A role-to-field dropdown; the empty (disabled) mapping is shown and stored as [DISABLED_LABEL] / "". */
@Composable
private fun MappingDropdown(role: String, current: String, options: List<String>, tag: String = "map-$role", onChange: (String) -> Unit) {
    DropdownField(
        label = role,
        value = current.ifEmpty { DISABLED_LABEL },
        options = options,
        onValueChange = {},
        onCommit = { onChange(if (it == DISABLED_LABEL) "" else it) },
        tag = tag,
    )
}

/**
 * Outlined dropdown. Read-only unless [editable]; then free text is allowed, typing searches the options, and the text is committed on selection or
 * focus loss. Non-editable dropdowns commit only on selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DropdownField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    onCommit: (String) -> Unit,
    editable: Boolean = false,
    tag: String = "dropdown-$label",
) {
    var expanded by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    // Typing into an editable field searches its options; opening the menu without typing shows them all.
    var typed by remember { mutableStateOf(false) }
    val shown = if (editable && typed) matchingOptions(options, value) else options
    ExposedDropdownMenuBox(expanded = expanded && shown.isNotEmpty(), onExpandedChange = { expanded = it; if (it) typed = false }) {
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it); if (editable) { typed = true; expanded = true } },
            readOnly = !editable,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
                .menuAnchor(if (editable) ExposedDropdownMenuAnchorType.PrimaryEditable else ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .onFocusChanged {
                    if (editable) {
                        if (hadFocus && !it.isFocused) onCommit(value)
                        hadFocus = it.isFocused
                    }
                },
        )
        ExposedDropdownMenu(expanded = expanded && shown.isNotEmpty(), onDismissRequest = { expanded = false }) {
            shown.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        expanded = false
                        onValueChange(option)
                        onCommit(option)
                    },
                )
            }
        }
    }
}

const val NO_DECK_SETTING = "No deck set: notes can't go to Anki without one"

/** The [options] with every word of [query] somewhere in their name, ignoring case; all of them for a blank query. */
internal fun matchingOptions(options: List<String>, query: String): List<String> {
    val words = query.lowercase().split(Regex("""\s+|::""")).filter { it.isNotEmpty() }
    return options.filter { o -> val name = o.lowercase(); words.all { it in name } }
}
