package app.vsmobile.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.vsmobile.stats.cardsLabel
import app.vsmobile.stats.cardsThisWeek
import app.vsmobile.stats.daysLabel
import app.vsmobile.stats.formatListened
import app.vsmobile.stats.heatLevel
import app.vsmobile.stats.streakSummary
import java.time.LocalDate

/** Weeks shown in the graph (about a year; it scrolls, newest on the right). */
private const val WEEKS = 53

/** Four steps from the empty square to the theme's ink colour. */
@Composable
private fun levelColors(): List<Color> {
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.primary
    return listOf(0.3f, 0.55f, 0.8f, 1f).map { lerp(empty, ink, it) }
}

/** A year of listening, one square per day (weeks as columns, Monday on top), darker green for more time. */
@Composable
fun ListeningGraph(days: Map<Long, Long>, today: Long, modifier: Modifier = Modifier) {
    val cell = 12.dp
    val gap = 2.dp
    val empty = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val outline = MaterialTheme.colorScheme.onSurface
    val levels = levelColors()
    // The column of today's week is the last one; its first row is that week's Monday.
    val lastMonday = today - (LocalDate.ofEpochDay(today).dayOfWeek.value - 1)
    val firstMonday = lastMonday - 7L * (WEEKS - 1)
    val scroll = rememberScrollState()
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.horizontalScroll(scroll)) {
        Canvas(Modifier.size(width = (cell + gap) * WEEKS, height = (cell + gap) * 7).testTag("listening-graph")) {
            val c = cell.toPx()
            val step = c + gap.toPx()
            val radius = CornerRadius(2.dp.toPx())
            for (w in 0 until WEEKS) for (d in 0 until 7) {
                val day = firstMonday + 7L * w + d
                if (day > today) continue
                val level = heatLevel(days[day] ?: 0L)
                val topLeft = Offset(w * step, d * step)
                drawRoundRect(if (level == 0) empty else levels[level - 1], topLeft, Size(c, c), radius)
                if (day == today) drawRoundRect(outline, topLeft, Size(c, c), radius, style = Stroke(1.dp.toPx()))
            }
        }
    }
}

/** The last seven days as squares of the graph, today's outlined, so the week is seen without opening the statistics. */
@Composable
fun WeekStrip(days: Map<Long, Long>, today: Long, modifier: Modifier = Modifier) {
    val cell = 10.dp
    val gap = 3.dp
    val empty = MaterialTheme.colorScheme.outlineVariant
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val levels = levelColors()
    Canvas(modifier.size(width = (cell + gap) * 7 - gap, height = cell).testTag("week-strip")) {
        val c = cell.toPx()
        val radius = CornerRadius(2.dp.toPx())
        for (i in 0 until 7) {
            val level = heatLevel(days[today - 6 + i] ?: 0L)
            val topLeft = Offset(i * (c + gap.toPx()), 0f)
            drawRoundRect(if (level == 0) empty else levels[level - 1], topLeft, Size(c, c), radius)
            if (i == 6) drawRoundRect(outline, topLeft, Size(c, c), radius, style = Stroke(1.dp.toPx()))
        }
    }
}

@Composable
fun ListeningStatsDialog(days: Map<Long, Long>, today: Long, onDismiss: () -> Unit, cards: Map<Long, Int> = emptyMap(), onOpenCards: (() -> Unit)? = null) {
    val s = streakSummary(days, today)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = onOpenCards?.let { open -> { TextButton(onClick = open, modifier = Modifier.testTag("open-cards")) { Text("See cards") } } },
        title = { Text("Listening") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.Start) {
                ListeningGraph(days, today)
                Spacer(Modifier.height(16.dp))
                Stat("Daily average", formatListened(s.dailyAverageMs))
                Stat("Days listened", "${s.daysPercent}%")
                Stat("Longest streak", daysLabel(s.longest))
                Stat("Current streak", daysLabel(s.current), Modifier.testTag("current-streak"))
                Spacer(Modifier.height(8.dp))
                Stat("Cards added today", cardsLabel(cards[today] ?: 0), Modifier.testTag("cards-today"))
                Stat("Cards in the last 7 days", cardsLabel(cardsThisWeek(cards, today)))
                Spacer(Modifier.height(12.dp))
                Text("A day counts from 1 minute of listening.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    // One baseline: the figures are Literata's, whose letters sit at another height than Atkinson's.
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).alignByBaseline())
        Text(app.vsmobile.ui.theme.numerals(value), style = MaterialTheme.typography.titleSmall, modifier = Modifier.alignByBaseline())
    }
}
