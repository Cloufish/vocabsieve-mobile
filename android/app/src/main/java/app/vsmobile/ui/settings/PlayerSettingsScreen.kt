package app.vsmobile.ui.settings

import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.selection.selectable
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.vsmobile.ui.theme.InkSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.PlayerPrefs
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun PlayerSettingsScreen(
    settings: PlayerSettings,
    miningSettings: MiningSettings,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    fonts: app.vsmobile.ui.theme.FontStore? = null,
    /** Sends a test POST to the goal webhook and returns what happened; null hides the webhook field. */
    onTestWebhook: (suspend (String) -> String)? = null,
) {
    val prefs by settings.prefs.collectAsStateWithLifecycle(initialValue = PlayerPrefs(emptyList()))
    val mining by miningSettings.prefs.collectAsStateWithLifecycle(initialValue = MiningPrefs())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val picker = rememberRootPicker(
        onPicked = { uri -> scope.launch { settings.addRoot(uri) } },
        onError = onMessage,
    )
    // Local slider state so dragging is smooth; persisted when the drag finishes.
    var skip by remember(prefs.skipSeconds) { mutableFloatStateOf(prefs.skipSeconds.toFloat()) }
    var speed by remember(prefs.defaultSpeed) { mutableFloatStateOf(prefs.defaultSpeed) }
    var lastN by remember(mining.lastNSeconds) { mutableFloatStateOf(mining.lastNSeconds.toFloat()) }
    var clipPadding by remember(mining.clipPaddingMs) { mutableFloatStateOf(mining.clipPaddingMs.toFloat()) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section("Library folders")
        prefs.libraryRoots.forEach { root ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(rootLabel(root), Modifier.weight(1f).padding(end = 12.dp))
                TextButton(onClick = {
                    scope.launch {
                        settings.removeRoot(root)
                        // Release the read grant we took, so grants don't pile up.
                        try {
                            context.contentResolver.releasePersistableUriPermission(
                                Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        } catch (e: SecurityException) {
                            // grant was already gone
                        }
                    }
                }) { Text("Remove") }
            }
        }
        Button(onClick = picker) { Text("Add library folder") }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Download missing covers")
                Text(
                    "For books with no cover image, search Apple Books and Open Library by the folder name",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = prefs.downloadCovers, onCheckedChange = { b -> scope.launch { settings.setDownloadCovers(b) } })
        }

        Section("Playback")
        Text("Skip interval: ${skip.roundToInt()} s")
        InkSlider(
            value = skip,
            onValueChange = { skip = it },
            onValueChangeFinished = { scope.launch { settings.setSkipSeconds(skip.roundToInt()) } },
            valueRange = 5f..60f,
            steps = 54,
        )

        Text("Default speed: ${"%.1f".format((speed * 10).roundToInt() / 10f)}x")
        InkSlider(
            value = speed,
            onValueChange = { speed = it },
            onValueChangeFinished = { scope.launch { settings.setDefaultSpeed((speed * 10).roundToInt() / 10f) } },
            valueRange = 0.5f..3.0f,
            steps = 24,
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Go back a little when resuming")
                Text(
                    "After a pause of 10 s or more: 2 s back, 5 s after a minute, 10 s after an hour",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = prefs.rewindOnResume, onCheckedChange = { b -> scope.launch { settings.setRewindOnResume(b) } }, modifier = Modifier.testTag("rewind-on-resume"))
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Skip silences")
                Text(
                    "Shortens long pauses in the narration. Card audio is not changed",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = prefs.skipSilence, onCheckedChange = { b -> scope.launch { settings.setSkipSilence(b) } }, modifier = Modifier.testTag("skip-silence"))
        }

        Section("Looking words up")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Pause after tapping a word", Modifier.weight(1f).padding(end = 12.dp))
            Switch(checked = prefs.autoPauseOnTap, onCheckedChange = { b -> scope.launch { settings.setAutoPause(b) } })
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Play on after the lookup closes or the card is added", Modifier.weight(1f).padding(end = 12.dp))
            Switch(
                checked = prefs.resumeAfterLookup,
                enabled = prefs.autoPauseOnTap,
                onCheckedChange = { b -> scope.launch { settings.setResumeAfterLookup(b) } },
                modifier = Modifier.testTag("resume-after-lookup"),
            )
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Go back to the word's line after the lookup")
                Text(
                    "When the book was playing as you tapped the word",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = prefs.rewindAfterLookup, onCheckedChange = { b -> scope.launch { settings.setRewindAfterLookup(b) } }, modifier = Modifier.testTag("rewind-after-lookup"))
        }

        Section("Transcript")
        Text("Follow playback again after scrolling the transcript")
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 3, 5, 10, 30).forEach { s ->
                androidx.compose.material3.FilterChip(
                    selected = prefs.followAfterSeconds == s,
                    onClick = { scope.launch { settings.setFollowAfterSeconds(s) } },
                    label = { Text(if (s == 0) "Only on Follow" else "$s s") },
                    modifier = Modifier.testTag("follow-after-$s"),
                )
            }
        }

        if (fonts != null) FontSection(prefs.readerFont, fonts, onSelect = { f -> scope.launch { settings.setReaderFont(f.name) } }, onMessage = onMessage)

        Section("Daily goal")
        var goal by remember(prefs.dailyGoalMinutes) { mutableFloatStateOf(prefs.dailyGoalMinutes.toFloat()) }
        Text(if (goal.roundToInt() == 0) "Daily listening goal for this profile: none" else "Daily listening goal for this profile: ${goal.roundToInt()} min")
        InkSlider(
            value = goal,
            onValueChange = { goal = (it / 5).roundToInt() * 5f },
            onValueChangeFinished = { scope.launch { settings.setDailyGoalMinutes(goal.roundToInt()) } },
            valueRange = 0f..120f,
            steps = 23,
            modifier = Modifier.testTag("daily-goal"),
        )
        // The evening reminder needs notifications; ask for them when an hour is picked (Android 13+).
        val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        ) { granted -> if (!granted) onMessage("Notifications are off, so the reminder can't appear") }
        val context = LocalContext.current
        Text("Remind me in the evening if the goal isn't reached")
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(-1) + app.vsmobile.stats.REMINDER_HOURS).forEach { h ->
                androidx.compose.material3.FilterChip(
                    selected = prefs.goalReminderHour == h,
                    enabled = prefs.dailyGoalMinutes > 0,
                    onClick = {
                        scope.launch { settings.setGoalReminderHour(h) }
                        if (h >= 0 && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    },
                    label = { if (h < 0) Text("Off") else Text(app.vsmobile.ui.theme.numerals("%d:00".format(h))) },
                    modifier = Modifier.testTag("goal-reminder-$h"),
                )
            }
        }
        if (onTestWebhook != null) {
            var url by remember { mutableStateOf<String?>(null) }
            var testResult by remember { mutableStateOf<String?>(null) }
            val shown = url ?: prefs.goalWebhookUrl
            OutlinedTextField(
                value = shown,
                onValueChange = { v -> url = v; testResult = null; scope.launch { settings.setGoalWebhookUrl(v) } },
                label = { Text("Webhook when the goal is reached") },
                placeholder = { Text("https://…/webhook/…") },
                supportingText = {
                    Text(
                        testResult ?: if (prefs.dailyGoalMinutes == 0 && shown.isNotBlank()) "Set a daily goal first"
                        else "For this profile only. Once a day, the app sends a POST with JSON (profile, date, minutes, cards, streak) — for example to an n8n Webhook node",
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag("goal-webhook"),
            )
            TextButton(
                onClick = { scope.launch { testResult = "Sending…"; testResult = onTestWebhook(shown) } },
                enabled = shown.isNotBlank(),
                modifier = Modifier.testTag("goal-webhook-test"),
            ) { Text("Send a test") }
        }

        Section("Cards")
        Text("Clip padding: ${clipPadding.roundToInt()} ms")
        InkSlider(
            value = clipPadding,
            onValueChange = { clipPadding = (it / 50).roundToInt() * 50f },
            onValueChangeFinished = { scope.launch { miningSettings.setClipPaddingMs(clipPadding.roundToInt()) } },
            valueRange = 0f..1000f,
            steps = 19,
        )
        Text("Extra audio kept before and after a mined sentence.", style = MaterialTheme.typography.bodySmall)

        Text("\"Mine this moment\" length: ${lastN.roundToInt()} s")
        InkSlider(
            value = lastN,
            onValueChange = { lastN = it },
            onValueChangeFinished = { scope.launch { miningSettings.setLastNSeconds(lastN.roundToInt()) } },
            valueRange = 5f..60f,
            steps = 54,
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Headset \"next\" button mines the current sentence", Modifier.weight(1f).padding(end = 12.dp))
            Switch(checked = mining.headsetNextMines, onCheckedChange = { b -> scope.launch { miningSettings.setHeadsetNextMines(b) } })
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
}

/** "Transcript font": pick one; a named font needs the user's own file, the closest system font stands in until then. */
@Composable
private fun FontSection(
    selected: String,
    fonts: app.vsmobile.ui.theme.FontStore,
    onSelect: (app.vsmobile.ui.theme.ReaderFont) -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val version by fonts.version.collectAsStateWithLifecycle()
    var pending by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val font = pending?.let { app.vsmobile.ui.theme.ReaderFont.of(it) }
        pending = null
        if (uri != null && font != null) scope.launch {
            fonts.import(font) { context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Couldn't open the file") }
                .onSuccess { onSelect(font); onMessage("${font.label} added") }
                .onFailure { onMessage(it.message ?: "Couldn't add the font") }
        }
    }
    androidx.compose.material3.HorizontalDivider()
    Text("Transcript font", style = MaterialTheme.typography.titleMedium)
    Text(
        "These fonts are sold by their makers, so add your own .ttf or .otf file for each. Until then a similar system font is used.",
        style = MaterialTheme.typography.bodySmall,
    )
    androidx.compose.runtime.key(version) {
        app.vsmobile.ui.theme.ReaderFont.entries.forEach { f ->
            val has = fonts.has(f)
            Row(
                Modifier.fillMaxWidth().selectable(selected = selected == f.name, onClick = { onSelect(f) }).testTag("font-${f.name}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.RadioButton(selected = selected == f.name, onClick = { onSelect(f) })
                Column(Modifier.weight(1f)) {
                    Text(f.label, fontFamily = fonts.family(f))
                    val detail = when {
                        f == app.vsmobile.ui.theme.ReaderFont.DEFAULT -> null
                        has -> "${f.style} · your file"
                        else -> "${f.style} · system stand-in"
                    }
                    detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                if (f != app.vsmobile.ui.theme.ReaderFont.DEFAULT) {
                    if (has) TextButton(onClick = { fonts.delete(f) }) { Text("Remove file") }
                    else TextButton(onClick = { pending = f.name; filePicker.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*")) }) { Text("Add file…") }
                }
            }
        }
    }
}

