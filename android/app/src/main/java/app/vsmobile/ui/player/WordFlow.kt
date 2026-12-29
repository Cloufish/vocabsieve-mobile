package app.vsmobile.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutIdParentData
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection

/** The layout id of a run of spaces in a [WordFlow]: it takes no room at the start or end of a line. */
internal object SpaceRun

/** The layout id of a word written from left to right; it matters only in a [WordFlow] that runs from right to left. */
internal object LeftToRightWord

/** A child of a [WordFlow] line: its index among the children and where it starts. */
internal data class Placed(val index: Int, val x: Int)

/**
 * Children laid out like text: in the layout direction, and one that doesn't fit starts the next line. A [SpaceRun] child goes
 * only between two others on the same line, so no line begins indented by the space before its first word, and the
 * space at a line's end doesn't push its last word down. In a line from right to left, neighbouring [LeftToRightWord]s
 * keep their own order.
 */
@Composable
internal fun WordFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier, WordFlowPolicy)
}

private fun IntrinsicMeasurable.isSpace() = (parentData as? LayoutIdParentData)?.layoutId === SpaceRun
private fun IntrinsicMeasurable.isLeftToRight() = (parentData as? LayoutIdParentData)?.layoutId === LeftToRightWord

private object WordFlowPolicy : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val widths = placeables.map { it.width }
        val space = measurables.map { it.isSpace() }
        var lines = flowLines(widths, space, constraints.maxWidth)
        val heights = lines.map { line -> line.maxOf { placeables[it.index].height } }
        val widest = lines.maxOfOrNull { line -> line.last().let { it.x + widths[it.index] } } ?: 0
        if (layoutDirection == LayoutDirection.Rtl) {
            val leftToRight = measurables.map { it.isLeftToRight() }
            if (leftToRight.any { it }) lines = lines.map { turnLeftToRight(it, widths, space, leftToRight) }
        }
        val width = widest.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = heights.sum().coerceIn(constraints.minHeight, constraints.maxHeight)
        return layout(width, height) {
            var y = 0
            lines.forEachIndexed { n, line ->
                for (p in line) placeables[p.index].placeRelative(p.x, y)
                y += heights[n]
            }
        }
    }

    // A row sized to its tallest child (each transcript line beside its time strip) asks for these: they must be the
    // lines' height, not every child's height stacked.
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = linesHeight(measurables, width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = linesHeight(measurables, width)
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.filterNot { it.isSpace() }.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.sumOf { it.maxIntrinsicWidth(height) }

    private fun linesHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val widths = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        return flowLines(widths, measurables.map { it.isSpace() }, width).sumOf { line ->
            line.maxOf { p -> measurables[p.index].minIntrinsicHeight(minOf(widths[p.index], width)) }
        }
    }
}

/**
 * The lines [widths] make within [maxWidth]: an item starts a new line when it doesn't fit after the spaces before it.
 * Items marked in [space] are placed only between two other items on one line; at a line's start or end they're left out.
 */
internal fun flowLines(widths: List<Int>, space: List<Boolean>, maxWidth: Int): List<List<Placed>> {
    val lines = ArrayList<List<Placed>>()
    var line = ArrayList<Placed>()
    var x = 0
    val pending = ArrayList<Int>() // spaces since the last item, waiting to see whether the next one fits after them
    for (i in widths.indices) {
        if (space[i]) {
            if (line.isNotEmpty()) pending += i
            continue
        }
        val gap = pending.sumOf { widths[it] }
        if (line.isNotEmpty() && x + gap + widths[i] > maxWidth) {
            lines += line
            line = ArrayList()
            x = 0
        }
        if (line.isNotEmpty()) for (s in pending) { line += Placed(s, x); x += widths[s] }
        pending.clear()
        line += Placed(i, x)
        x += widths[i]
    }
    if (line.isNotEmpty()) lines += line
    return lines
}

/**
 * [line] of a text from right to left, with every run of [leftToRight] items (and the spaces between them) turned round:
 * placed from the right like the rest, they'd read "15 iPhone".
 */
internal fun turnLeftToRight(line: List<Placed>, widths: List<Int>, space: List<Boolean>, leftToRight: List<Boolean>): List<Placed> {
    val out = ArrayList(line)
    var i = 0
    while (i < line.size) {
        if (!leftToRight[line[i].index]) { i++; continue }
        var last = i
        for (j in i + 1..line.lastIndex) {
            if (leftToRight[line[j].index]) last = j else if (!space[line[j].index]) break
        }
        var x = line[i].x
        for (k in last downTo i) {
            out[k] = Placed(line[k].index, x)
            x += widths[line[k].index]
        }
        i = last + 1
    }
    return out
}

/** [text] split into runs of spaces and runs of anything else, the spaces marked: " – " gives " ", "–", " ". */
internal fun gapRuns(text: String): List<Pair<String, Boolean>> =
    Regex("""\s+|\S+""").findAll(text).map { it.value to it.value.isBlank() }.toList()

/** Marks a [WordFlow] child as a run of spaces. */
internal fun Modifier.spaceRun(): Modifier = layoutId(SpaceRun)

/** Marks a [WordFlow] child as a word written from left to right. */
internal fun Modifier.leftToRightWord(): Modifier = layoutId(LeftToRightWord)
