package app.vsmobile.ui.status

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vsmobile.anki.ANKIDROID_PACKAGE
import app.vsmobile.anki.AnkiProblem
import app.vsmobile.data.AnkiRefresh
import app.vsmobile.settings.AnkiConnection
import app.vsmobile.status.AnkiStatus
import app.vsmobile.status.Check
import app.vsmobile.status.Conn
import app.vsmobile.status.FixIt
import app.vsmobile.status.TranscriptCounts
import app.vsmobile.tracking.TrackerState
import kotlinx.coroutines.delay

private val ankiConnectChecklist = listOf(
    "Is AnkiConnect Android installed and its service started (open it and tap \"Start service\")?",
    "Is AnkiDroid installed and opened at least once?",
    "Is battery optimisation off for AnkiDroid and AnkiConnect Android?",
    "Does the API URL in Anki settings match (default http://127.0.0.1:8765)?",
)

private val ankiDroidChecklist = listOf(
    "Open AnkiDroid once and wait until it has finished syncing.",
    "Does your phone put AnkiDroid to sleep? Take it off the list of sleeping or restricted apps in the battery settings.",
)

fun relativeAge(thenMs: Long?, nowMs: Long): String {
    if (thenMs == null) return "never"
    val s = ((nowMs - thenMs) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s s ago"
        s < 3600 -> "${s / 60} min ago"
        else -> "${s / 3600} h ago"
    }
}

@Composable
fun StatusScreen(
    status: AnkiStatus,
    counts: TranscriptCounts,
    onRetry: () -> Unit,
    onRecheckConfig: () -> Unit,
    fixIt: FixIt,
    outbox: OutboxSummary = OutboxSummary(),
    lastNote: LastNote? = null,
    onRetryOutbox: () -> Unit = {},
    refresh: AnkiRefresh? = null,
    tracker: TrackerState = TrackerState(),
    onRefreshTracking: () -> Unit = {},
    onOpenInAnki: (Long) -> Unit = {},
    onAllowAccess: () -> Unit = {},
) {
    // Ticks once a second so "last seen" stays current; stops when the screen leaves composition.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    var fixMessage by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ConnectionCard(status, now, onRetry, onAllowAccess, fixIt) { fixMessage = it }
        ConfigCard(status, onRecheckConfig)
        OutboxCard(outbox, onRetryOutbox)
        LastNoteCard(lastNote, now, onOpenInAnki)
        TrackingCard(refresh, tracker, now, onRefreshTracking)
            SectionCard("Transcripts") {
                Text("${counts.ready} ready · ${counts.missing} missing · ${counts.stale} stale")
        }
            SectionCard("Fix-it") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val direct = status.connection == AnkiConnection.ANKIDROID
                    if (status.conn == Conn.UNREACHABLE && status.problem == null) {
                        (if (direct) ankiDroidChecklist else ankiConnectChecklist).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    }
                    if (direct) OutlinedButton(
                        onClick = { fixMessage = if (fixIt.openAnkiDroid()) null else "AnkiDroid is not installed" },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Open AnkiDroid") }
                    else OutlinedButton(
                        onClick = { fixMessage = if (fixIt.openAnkiConnect()) null else "AnkiConnect Android is not installed" },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Open AnkiConnect Android") }
                    OutlinedButton(
                        onClick = { fixMessage = null; fixIt.batteryOptimisationForSelf() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Battery optimisation: this app") }
                    if (!direct) OutlinedButton(
                        onClick = {
                            fixMessage = if (fixIt.appDetails(FixIt.ANKICONNECT_PACKAGE)) null else "AnkiConnect Android is not installed"
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Battery optimisation: AnkiConnect Android") }
                    OutlinedButton(
                        onClick = { fixMessage = if (fixIt.appDetails(ANKIDROID_PACKAGE)) null else "AnkiDroid is not installed" },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Battery optimisation: AnkiDroid") }
                    fixMessage?.let { Text(it, color = StatusRed) }
                }
            }
    }
}

/** Outbox counts for the Status page; queued includes notes being sent. */
data class OutboxSummary(val queued: Int = 0, val failed: Int = 0, val localOnly: Int = 0, val latestError: String? = null)

data class LastNote(val word: String, val sentAtMs: Long, val ankiNoteId: Long)

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, tag: String? = null) {
    Row(
        Modifier.fillMaxWidth().let { if (tag != null) it.testTag(tag) else it },
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

@Composable
private fun ConnectionCard(
    status: AnkiStatus,
    now: Long,
    onRetry: () -> Unit,
    onAllowAccess: () -> Unit,
    fixIt: FixIt,
    onFixMessage: (String?) -> Unit,
) {
    val direct = status.connection == AnkiConnection.ANKIDROID
    SectionCard(if (direct) "AnkiDroid" else "AnkiConnect") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(connColor(status.conn)))
            Text(
                if (status.conn == Conn.UNKNOWN) "Checking…" else connWord(status.conn),
                Modifier.padding(start = 8.dp),
                fontWeight = FontWeight.Bold,
            )
        }
        if (status.conn == Conn.DISABLED) Text("Disabled — notes are kept locally", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!direct) InfoRow("API URL", status.apiUrl.ifEmpty { "—" })
        InfoRow("API version", status.apiVersion?.toString() ?: "—", tag = "version-row")
        InfoRow("Latency", status.latencyMs?.let { "$it ms" } ?: "—")
        InfoRow("Last seen", relativeAge(status.lastSeenMs, now))
        status.lastError?.let { Text(it, color = StatusRed, style = MaterialTheme.typography.bodySmall) }
        when (status.problem) {
            AnkiProblem.NO_ACCESS -> Button(onClick = onAllowAccess) { Text("Allow access to AnkiDroid") }
            AnkiProblem.NOT_INSTALLED -> Button(
                onClick = { onFixMessage(if (fixIt.getAnkiDroid()) null else "Couldn't open the app store") },
            ) { Text("Get AnkiDroid") }
            AnkiProblem.NOT_SET_UP -> Button(
                onClick = { onFixMessage(if (fixIt.openAnkiDroid()) null else "AnkiDroid is not installed") },
            ) { Text("Open AnkiDroid") }
            null -> {}
        }
        HistoryStrip(status.history.checks)
        Text(
            if (status.history.checks.isEmpty()) "— uptime (last 30 min)"
            else "${(status.history.uptimeFraction() * 100).toInt()}% uptime (last 30 min)",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = onRetry) { Text("Check now") }
    }
}

@Composable
private fun HistoryStrip(checks: List<Check>) {
    // Newest on the right; reverseLayout keeps the newest bars visible when the strip overflows.
    LazyRow(Modifier.fillMaxWidth().height(24.dp), reverseLayout = true) {
        items(checks.asReversed()) { c ->
            Box(
                Modifier
                    .width(4.dp)
                    .height(24.dp)
                    .background(
                        when (c.conn) {
                            Conn.CONNECTED -> StatusGreen
                            Conn.UNREACHABLE, Conn.ERROR -> StatusRed
                            Conn.UNKNOWN, Conn.DISABLED -> StatusGrey
                        },
                    ),
            )
        }
    }
}

@Composable
private fun ConfigCard(status: AnkiStatus, onRecheck: () -> Unit) {
    SectionCard("Anki configuration") {
        val issues = status.configIssues
        status.configError?.let { Text("Couldn't check configuration: $it", color = StatusRed) }
        when {
            !issues.isNullOrEmpty() -> issues.forEach { Text(it.message) }
            issues != null -> if (status.configError == null) Text("All good: deck, note type and fields found")
            status.configError == null -> Text("Not checked yet")
        }
        OutlinedButton(onClick = onRecheck) { Text("Re-check") }
    }
}

@Composable
private fun OutboxCard(outbox: OutboxSummary, onRetry: () -> Unit) {
    SectionCard("Outbox") {
        Text("${outbox.queued} queued · ${outbox.failed} failed")
        if (outbox.localOnly > 0) Text("${outbox.localOnly} kept locally (Anki disabled)", style = MaterialTheme.typography.bodySmall)
        outbox.latestError?.let { Text(it, color = StatusRed, style = MaterialTheme.typography.bodySmall) }
        Button(onClick = onRetry) { Text("Retry now") }
    }
}

@Composable
private fun LastNoteCard(note: LastNote?, now: Long, onOpen: (Long) -> Unit) {
    SectionCard("Last note added") {
        if (note == null) {
            Text("No notes sent yet")
        } else {
            Text("${note.word} · ${relativeAge(note.sentAtMs, now)}")
            OutlinedButton(onClick = { onOpen(note.ankiNoteId) }) { Text("Open in AnkiDroid") }
        }
    }
}

@Composable
private fun TrackingCard(refresh: AnkiRefresh?, tracker: TrackerState, now: Long, onRefresh: () -> Unit) {
    SectionCard("Tracking data") {
        if (refresh == null) {
            Text("Not refreshed yet")
        } else {
            Text("${refresh.matureNotes} mature · ${refresh.youngNotes} young · ${refresh.newNotes} new notes")
            InfoRow("Last refreshed", relativeAge(refresh.refreshedAt, now))
        }
        tracker.unavailable?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        tracker.error?.let { Text(it, color = StatusRed, style = MaterialTheme.typography.bodySmall) }
        Button(onClick = onRefresh, enabled = !tracker.refreshing) { Text(if (tracker.refreshing) "Refreshing…" else "Refresh now") }
    }
}
