package app.vsmobile.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vsmobile.data.NoteEntity
import app.vsmobile.data.NoteStatus
import app.vsmobile.dict.htmlToPlain
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How many cards the list shows, newest first. */
const val RECENT_CARDS_LIMIT = 200

fun statusLabel(s: NoteStatus): String = when (s) {
    NoteStatus.SENT -> "In Anki"
    NoteStatus.PENDING, NoteStatus.SENDING -> "Waiting for Anki"
    NoteStatus.FAILED -> "Not added: see Anki status"
    NoteStatus.LOCAL_ONLY -> "Kept on the phone"
}

/** "Today", "Yesterday", or the date, for a day header. */
fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH))
}

/** The cards mined in this app, newest first, under day headers. Tapping a card that reached Anki opens it there. */
@Composable
fun RecentCardsScreen(
    notes: List<NoteEntity>?,
    onOpenInAnki: (NoteEntity) -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
) {
    if (notes == null) {
        Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(Modifier.padding(32.dp)) }
        return
    }
    if (notes.isEmpty()) {
        Text(
            "No cards yet. Tap a word in a transcript and add it with +.",
            modifier = modifier.padding(16.dp).testTag("cards-empty"),
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    val byDay = notes.groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }
    LazyColumn(modifier.fillMaxSize()) {
        byDay.forEach { (day, dayNotes) ->
            item(key = "day-$day") {
                Text(
                    app.vsmobile.ui.theme.numerals("${dayLabel(day, today)} \u2013 ${dayNotes.size}"),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(dayNotes, key = { it.id }) { n -> CardRow(n, onOpenInAnki) }
        }
    }
}

@Composable
private fun CardRow(n: NoteEntity, onOpenInAnki: (NoteEntity) -> Unit) {
    val sent = n.status == NoteStatus.SENT
    Column(
        Modifier.fillMaxWidth()
            .then(if (sent) Modifier.clickable(onClickLabel = "Open in Anki") { onOpenInAnki(n) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("card-${n.id}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(n.word, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                statusLabel(n.status),
                style = MaterialTheme.typography.labelMedium,
                color = if (n.status == NoteStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            htmlToPlain(n.sentence),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = app.vsmobile.ui.theme.ReadingFamily),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}
