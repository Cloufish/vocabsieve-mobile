package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.vsmobile.anki.AnkiError
import app.vsmobile.lang.SUPPORTED_LANGUAGES
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.ColourBy
import app.vsmobile.settings.FieldMatch
import app.vsmobile.settings.Profile
import app.vsmobile.settings.TrackingPrefs
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.tracking.TrackerState
import app.vsmobile.tracking.WordState
import app.vsmobile.ui.theme.LocalDarkTheme
import app.vsmobile.tracking.Cognates
import app.vsmobile.ui.theme.wordColor
import app.vsmobile.ui.theme.wordStateLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What the Tracking tab asks of Anki; every call can fail, so each returns a [Result]. */
class TrackingAnki(
    /** Notes matching the query that don't match the second one (when given). */
    val count: suspend (query: String, excluding: String?) -> Result<Int>,
    val modelNames: suspend () -> Result<List<String>>,
    val modelFieldNames: suspend (model: String) -> Result<List<String>>,
    val guiBrowse: suspend (query: String) -> Result<Unit>,
    val deckNames: suspend () -> Result<List<String>> = { Result.success(emptyList()) },
)

private sealed interface CountState {
    data object Loading : CountState
    data class Matched(val notes: Int) : CountState
    data object NotConnected : CountState
    data class Failed(val message: String) : CountState
}

private fun countState(r: Result<Int>): CountState = r.fold(
    { CountState.Matched(it) },
    { if (it is AnkiError.Unreachable) CountState.NotConnected else CountState.Failed(it.message ?: "unknown error") },
)

private fun countText(c: CountState): String = when (c) {
    CountState.Loading -> "Counting…"
    is CountState.Matched -> "Matched ${c.notes} ${if (c.notes == 1) "note" else "notes"}"
    CountState.NotConnected -> "Anki is not connected"
    is CountState.Failed -> "Couldn't count notes: ${c.message}"
}

/**
 * Tracking settings of the active [profile]. Edits are saved when a field loses focus, and once more when the
 * screen is left, which is why saving runs in [appScope] (the screen's own scope is cancelled by then). The fields
 * are keyed by profile and a save only applies if that profile is still active, so a profile switch can't carry one
 * profile's text into another's settings.
 */
@Composable
fun TrackingScreen(
    settings: TrackingSettings,
    profile: Profile?,
    tracker: StateFlow<TrackerState>,
    anki: TrackingAnki,
    appScope: CoroutineScope,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** How long to wait before counting again after a count failed. */
    retryFailedAfterMs: Long = 10_000,
) {
    val loaded by settings.active.collectAsStateWithLifecycle(initialValue = null)
    val active = loaded
    if (active == null) {
        Box(modifier.fillMaxSize().testTag("tracking-loading"), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // The id and the settings come from one snapshot, so the fields and every save belong to the same profile.
    key(active.profileId) { TrackingContent(settings, active.profileId, profile, active.prefs, tracker, anki, appScope, onMessage, retryFailedAfterMs, modifier) }
}

@Composable
private fun TrackingContent(
    settings: TrackingSettings,
    profileId: String?,
    profile: Profile?,
    prefs: TrackingPrefs,
    tracker: StateFlow<TrackerState>,
    anki: TrackingAnki,
    appScope: CoroutineScope,
    onMessage: (String) -> Unit,
    retryFailedAfterMs: Long,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    fun save(change: (TrackingPrefs) -> TrackingPrefs) {
        appScope.launch { settings.update(forProfile = profileId, change) }
    }
    val lang = profile?.lang ?: "de"
    val cjk = lang == "ja" || lang == "zh"
    val trackerState by tracker.collectAsStateWithLifecycle()
    val notConnected = trackerState.unavailable != null

    val lifecycleOwner = LocalLifecycleOwner.current
    var mature by remember { mutableStateOf<CountState>(CountState.Loading) }
    var young by remember { mutableStateOf<CountState>(CountState.Loading) }
    var other by remember { mutableStateOf<CountState>(CountState.Loading) }
    // Runs when the tab opens, after a saved query changes and when Anki comes or goes; a newer run cancels an older one.
    LaunchedEffect(cjk, notConnected, prefs.matureSearch, prefs.youngSearch, prefs.allSearch) {
        if (cjk) return@LaunchedEffect
        if (notConnected) {
            mature = CountState.NotConnected
            young = CountState.NotConnected
            other = CountState.NotConnected
            return@LaunchedEffect
        }
        mature = CountState.Loading
        young = CountState.Loading
        other = CountState.Loading
        // Not in the background: the retry only runs while the screen is started.
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                mature = countState(anki.count(prefs.matureSearch, null))
                young = countState(anki.count(prefs.youngSearch, prefs.matureSearch))
                other = countState(anki.count(prefs.allSearch, "(${prefs.matureSearch}) or (${prefs.youngSearch})"))
                // Anki not answering: try again later, so the counts come back when it does.
                if (listOf(mature, young, other).none { it == CountState.NotConnected }) return@repeatOnLifecycle
                delay(retryFailedAfterMs)
            }
        }
    }
    var matchOpen by remember { mutableStateOf(false) }

    fun preview(query: String) {
        scope.launch { anki.guiBrowse(query).onFailure { onMessage("Couldn't open AnkiDroid: ${it.message}") } }
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (profile != null) {
            Text("Profile: ${profile.name}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (cjk) {
            Text("Word tracking isn't available for ${languageInfo(lang).englishName}", color = MaterialTheme.colorScheme.error)
        }

        Row(
            Modifier.fillMaxWidth().testTag("colours-switch").toggleable(
                value = prefs.colours, role = Role.Switch, onValueChange = { on -> save { it.copy(colours = on) } },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Colour words in the transcript", Modifier.weight(1f))
            Switch(checked = prefs.colours, onCheckedChange = null)
        }
        Column(Modifier.selectableGroup()) {
            Text("Colour words by", style = MaterialTheme.typography.titleMedium)
            for ((mode, label) in listOf(ColourBy.ANKI to "Anki cards", ColourBy.SCORE to "Score")) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("colour-by-$mode").selectable(
                        selected = prefs.colourBy == mode, role = Role.RadioButton, onClick = { save { it.copy(colourBy = mode) } },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = prefs.colourBy == mode, onClick = null)
                    Text(label, Modifier.padding(start = 8.dp))
                }
            }
        }
        // The legend: the three states in the colours the transcript uses.
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val anki = prefs.colourBy == ColourBy.ANKI
            val dark = LocalDarkTheme.current
            val normal = LocalContentColor.current
            listOf(WordState.KNOWN, WordState.LEARNING, WordState.UNKNOWN).forEach { s ->
                Text(
                    wordStateLabel(s, anki).replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.bodyMedium,
                    color = wordColor(s, dark, normal),
                )
            }
        }
        HorizontalDivider()

        Text("Anki tracking", style = MaterialTheme.typography.titleMedium)
        var decks by remember { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(notConnected) { if (!notConnected) anki.deckNames().onSuccess { d -> decks = d.sorted() } }
        DropdownField(
            label = "Deck",
            value = prefs.deck.ifEmpty { ALL_DECKS },
            options = listOf(ALL_DECKS) + decks,
            onValueChange = {},
            onCommit = { v -> save { it.copy(deck = if (v == ALL_DECKS) "" else v) } },
            tag = "tracking-deck",
        )
        Text(
            "Only notes in this deck and its subdecks count. Pick a parent deck, such as one language's, to track all the decks under it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        QueryBlock("mature", "Mature notes", TrackingPrefs().matureQuery, prefs.matureQuery, mature.takeUnless { cjk },
            onSave = { v -> save { it.copy(matureQuery = v) } }, onPreview = { preview(prefs.matureSearch) })
        QueryBlock("young", "Young notes", TrackingPrefs().youngQuery, prefs.youngQuery, young.takeUnless { cjk },
            onSave = { v -> save { it.copy(youngQuery = v) } }, onPreview = { preview("(${prefs.youngSearch}) -(${prefs.matureSearch})") })
        QueryBlock("all", "Other notes (new cards)", TrackingPrefs().allQuery, prefs.allQuery, other.takeUnless { cjk },
            onSave = { v -> save { it.copy(allQuery = v) } }, onPreview = { preview("(${prefs.allSearch}) -(${prefs.matureSearch}) -(${prefs.youngSearch})") })
        Text(
            "Each count leaves out the notes of the ones above it, so the last one is the new cards. Words in none of these notes are blue.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()

        Text("Match fields", style = MaterialTheme.typography.titleMedium)
        Text("Which field of each note type holds the word, and which its sentence.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { matchOpen = true }, Modifier.testTag("match-fields")) { Text("Match fields") }
        HorizontalDivider()

        Text("Word scoring", style = MaterialTheme.typography.titleMedium)
        if (prefs.colourBy == ColourBy.ANKI) {
            Text(
                "Only \"Known data lifetime\" affects the colours in this mode.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val knownLangsDefault = TrackingPrefs().knownLangs.joinToString(", ")
        CommitField(
            "known-langs", "Known languages (use commas)", prefs.knownLangs.joinToString(", "), keyboard = KeyboardType.Text,
            normalise = { text -> langCodes(text).joinToString(", ").ifEmpty { knownLangsDefault } },
            error = { text -> langCodes(text).firstOrNull { it !in SUPPORTED_LANGUAGES }?.let { "Unknown language code: $it" } },
            onCommit = { v -> save { it.copy(knownLangs = langCodes(v)) } },
        )
        NumberField("lifetime", "Known data lifetime (seconds)", prefs.lifetimeSeconds, 0..1_000_000) { n -> save { it.copy(lifetimeSeconds = n) } }
        NumberField("threshold", "Known threshold score", prefs.threshold, 1..1000) { n -> save { it.copy(threshold = n) } }
        NumberField("cognate-threshold", "Known threshold score (cognate)", prefs.cognateThreshold, 1..1000) { n -> save { it.copy(cognateThreshold = n) } }
        if (lang in Cognates.LANGUAGES) Text(
            "Cognates are words that resemble one in a language you know. Download the list for your language in Settings → Manage local resources.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val w = prefs.weights
        NumberField("w-lookup", "Score: lookup (max 1 per day)", w.lookup, 0..1000) { n -> save { it.copy(weights = it.weights.copy(lookup = n)) } }
        NumberField("w-mature-tgt", "Score: mature Anki target word", w.matureTgt, 0..1000) { n -> save { it.copy(weights = it.weights.copy(matureTgt = n)) } }
        NumberField("w-mature-ctx", "Score: mature Anki card context", w.matureCtx, 0..1000) { n -> save { it.copy(weights = it.weights.copy(matureCtx = n)) } }
        NumberField("w-young-tgt", "Score: young Anki target word", w.youngTgt, 0..1000) { n -> save { it.copy(weights = it.weights.copy(youngTgt = n)) } }
        NumberField("w-young-ctx", "Score: young Anki card context", w.youngCtx, 0..1000) { n -> save { it.copy(weights = it.weights.copy(youngCtx = n)) } }
    }

    if (matchOpen) {
        MatchFieldsDialog(
            chosen = prefs.fields, anki = anki, onDismiss = { matchOpen = false },
            onChoose = { model, change -> save { it.copy(fields = it.fields + (model to change(it.fields[model] ?: FieldMatch()))) } },
        )
    }
}

internal const val ALL_DECKS = "All decks"

private fun langCodes(text: String): List<String> = text.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()

@Composable
private fun QueryBlock(
    id: String,
    label: String,
    default: String,
    saved: String,
    /** Null when there is nothing to count (Japanese, Chinese). */
    count: CountState?,
    onSave: (String) -> Unit,
    onPreview: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // A blank query is stored as the default, so the field shows the default again.
        CommitField("$id-query", label, saved, normalise = { it.trim().ifBlank { default } }, onCommit = onSave)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(count?.let(::countText).orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onPreview, enabled = count != null && count != CountState.NotConnected, modifier = Modifier.testTag("preview-$id")) { Text("Preview in Anki Browser") }
        }
    }
}

@Composable
private fun NumberField(tag: String, label: String, saved: Int, range: IntRange, onSave: (Int) -> Unit) {
    val message = "${range.first}–${range.last}"
    CommitField(
        tag, label, saved.toString(), keyboard = KeyboardType.Number,
        error = { text -> if (text.trim().toIntOrNull()?.let { it in range } == true) null else message },
        onCommit = { v -> onSave(v.trim().toInt()) },
    )
}

/**
 * A text field that commits on focus loss, on Done and when it leaves the composition (a pending edit is not lost
 * by leaving the screen), never per keystroke. A value with an [error] is shown with it and not committed.
 * [normalise] runs on what is committed and the field then shows the result.
 */
@Composable
private fun CommitField(
    tag: String,
    label: String,
    saved: String,
    onCommit: (String) -> Unit,
    normalise: (String) -> String = { it.trim() },
    error: (String) -> String? = { null },
    keyboard: KeyboardType = KeyboardType.Text,
) {
    var text by remember { mutableStateOf(saved) }
    var committed by remember { mutableStateOf(saved) }
    var focused by remember { mutableStateOf(false) }
    val currentCommit by rememberUpdatedState(onCommit)
    val currentError by rememberUpdatedState(error)
    val currentNormalise by rememberUpdatedState(normalise)

    /** Stores the text if it is valid and new; returns the normalised text, or null when it is invalid. */
    fun flush(): String? {
        if (currentError(text) != null) return null
        val v = currentNormalise(text)
        if (v != committed) {
            committed = v
            currentCommit(v)
        }
        return v
    }
    DisposableEffect(Unit) { onDispose { flush() } }
    // A value that changed elsewhere shows up, unless the field is being edited or holds an unsaved edit.
    LaunchedEffect(saved) {
        if (!focused && text == committed && saved != committed) {
            text = saved
            committed = saved
        }
    }

    val problem = error(text)
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        isError = problem != null,
        supportingText = problem?.let { m -> { Text(m) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { flush()?.let { text = it } }),
        modifier = Modifier.fillMaxWidth().testTag(tag).onFocusChanged {
            if (focused && !it.isFocused) flush()?.let { v -> text = v }
            focused = it.isFocused
        },
    )
}
