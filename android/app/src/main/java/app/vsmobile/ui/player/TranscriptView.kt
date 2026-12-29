package app.vsmobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.runsRightToLeft
import app.vsmobile.lang.writtenLeftToRight
import app.vsmobile.tracking.WordState
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.tokenize
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.toSize
import app.vsmobile.transcript.WordSpan
import app.vsmobile.ui.theme.LocalDarkTheme
import app.vsmobile.ui.theme.wordColor
import app.vsmobile.ui.theme.wordStateLabel
import kotlin.math.hypot

internal fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TranscriptView(
    cues: List<Cue>,
    currentIndex: Int,
    follow: FollowState,
    onSeekToCue: (Int) -> Unit,
    onWordTap: (cueIndex: Int, tokenIndex: Int, word: String) -> Unit,
    onSelection: (WordSpan) -> Unit = {},
    modifier: Modifier = Modifier,
    /** How cues split into words; CJK makes every Han, Kana or Hangul character its own word. */
    tokenizerMode: TokenizerMode = TokenizerMode.SPACED,
    /** Word as the view tokenizes it -> state; null (or a word missing) means the normal colour and no description. */
    wordStates: Map<String, WordState>? = null,
    /** For text without spaces between its words, instead of [wordStates]: a cue's text -> where a token starts -> its word's state. */
    wordPlaces: Map<String, Map<Int, WordState>> = emptyMap(),
    /** Describes states by Anki cards ("mature") instead of by score ("known"). */
    ankiLabels: Boolean = false,
    /** After a manual scroll, follow playback again once it has played this long since the last scroll; 0: only "Follow" does. */
    followAfterMs: Long = 0,
    /** The book is playing: the wait above only runs then, so reading back while paused isn't interrupted. */
    playing: Boolean = false,
) {
    val listState = rememberLazyListState()
    var selected by remember { mutableStateOf<WordSpan?>(null) }
    // Only a finger drag/fling reaches onPreScroll with UserInput; our own animateScrollToItem does not.
    val userScrollDetector = remember(follow) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available != Offset.Zero) follow.onUserScroll()
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(follow.following, follow.scrolls, playing, followAfterMs) {
        if (!follow.following && playing && followAfterMs > 0) {
            delay(followAfterMs)
            follow.onFollowTapped()
        }
    }

    LaunchedEffect(currentIndex, follow.following) {
        if (currentIndex in cues.indices && follow.onCueChanged()) {
            // Negative offset leaves the cue about a third of the viewport below the top edge.
            listState.animateScrollToItem(currentIndex, -listState.layoutInfo.viewportSize.height / 3)
        }
    }

    Box(modifier.nestedScroll(userScrollDetector)) {
        val cueHighlight = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = if (LocalDarkTheme.current) 0.55f else 0.6f)
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(cues, key = { i, c -> "${c.startMs}:$i" }) { index, cue ->
                val current = index == currentIndex
                // The line being read is marked like a highlighter stroke; the mark slides from line to line.
                val mark by animateColorAsState(if (current) cueHighlight else Color.Transparent, label = "cue-mark")
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 1.dp).height(IntrinsicSize.Min)
                        .background(mark, RoundedCornerShape(6.dp)),
                ) {
                    // The whole strip beside the line, not just the time, jumps there.
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClickLabel = "Play from here") { onSeekToCue(index) }
                            .testTag("timestamp-$index"),
                    ) {
                        Text(
                            app.vsmobile.ui.theme.numerals(formatTime(cue.startMs)),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        )
                    }
                    CueWords(
                        cue = cue, cueIndex = index, current = current,
                        selected = selected?.takeIf { it.cueIndex == index },
                        onSelected = { selected = it },
                        onWordTap = onWordTap, onSelection = onSelection,
                        tokenizerMode = tokenizerMode, wordStates = wordStates, places = wordPlaces[cue.text], ankiLabels = ankiLabels,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (!follow.following) {
            ExtendedFloatingActionButton(
                onClick = { follow.onFollowTapped() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) { Text("Follow") }
        }
    }
}

/** Taps closer than this to a word count as hitting it (the gaps between lines are not otherwise tappable). */
private val TAP_SLOP = 12.dp

private fun Rect.distanceTo(p: Offset): Float {
    val dx = maxOf(left - p.x, 0f, p.x - right)
    val dy = maxOf(top - p.y, 0f, p.y - bottom)
    return hypot(dx, dy)
}

/** Index of the word whose box is nearest [p]; with [maxDistance] set, null when none is that close. */
private fun nearestWord(rects: Map<Int, Rect>, p: Offset, maxDistance: Float = Float.MAX_VALUE): Int? =
    rects.minByOrNull { it.value.distanceTo(p) }?.takeIf { it.value.distanceTo(p) <= maxDistance }?.key

/**
 * One cue's words, from the side its text is read from. A tap on a word reports it; a long press starts a selection that a
 * drag extends over the adjacent words (clamped to this cue), and releasing reports it.
 */
@Composable
internal fun CueWords(
    cue: Cue,
    cueIndex: Int,
    current: Boolean,
    selected: WordSpan?,
    onSelected: (WordSpan?) -> Unit,
    onWordTap: (cueIndex: Int, tokenIndex: Int, word: String) -> Unit,
    onSelection: (WordSpan) -> Unit,
    tokenizerMode: TokenizerMode,
    wordStates: Map<String, WordState>?,
    ankiLabels: Boolean,
    modifier: Modifier = Modifier,
    /** Where a token starts in the cue -> the state of the word it is part of; for text without spaces between its words. */
    places: Map<Int, WordState>? = null,
) {
    val rightToLeft = remember(cue.text) { runsRightToLeft(cue.text) }
    val tokens = remember(cue.text, tokenizerMode) { tokenize(cue.text, tokenizerMode) }
    val wordTokenIndices = remember(tokens) { tokens.indices.filter { tokens[it].isWord } }
    // Word number -> its box inside this WordFlow, filled in as the words are laid out.
    val rects = remember(cue.text, tokenizerMode) { HashMap<Int, Rect>() }
    val slop = with(LocalDensity.current) { TAP_SLOP.toPx() }
    val highlight = MaterialTheme.colorScheme.primaryContainer
    val onHighlight = MaterialTheme.colorScheme.onPrimaryContainer
    val normal = LocalContentColor.current
    val dark = LocalDarkTheme.current
    val style = MaterialTheme.typography.bodyLarge
    // Not bold for the current line: a weight change would reflow the text under the reader's eyes.
    val weight = FontWeight.Normal

    // The text's own direction, not the phone's: an Arabic book on an English phone, or the other way round.
    CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
    WordFlow(
        modifier
            .absolutePadding(right = 8.dp, top = 8.dp, bottom = 8.dp)
            .testTag("cue-$cueIndex")
            .pointerInput(cue.text, tokenizerMode) {
                detectTapGestures { p ->
                    nearestWord(rects, p, slop)?.let { w ->
                        val t = wordTokenIndices[w]
                        onWordTap(cueIndex, t, tokens[t].text)
                    }
                }
            }
            .pointerInput(cue.text, tokenizerMode) {
                var anchor = -1
                var span: WordSpan? = null
                detectDragGesturesAfterLongPress(
                    onDragStart = { p ->
                        anchor = nearestWord(rects, p) ?: -1
                        if (anchor >= 0) { span = WordSpan(cueIndex, anchor, anchor); onSelected(span) }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (anchor >= 0) nearestWord(rects, change.position)?.let { span = WordSpan(cueIndex, anchor, it); onSelected(span) }
                    },
                    onDragEnd = {
                        span?.let(onSelection)
                        onSelected(null)
                    },
                    onDragCancel = { onSelected(null) },
                )
            },
    ) {
        var word = 0
        var leftToRight = false
        for (piece in layoutPieces(tokens)) {
            when (piece) {
                // Spaces apart: one at a line's start or end takes no room.
                is LinePiece.Gap -> for ((run, blank) in gapRuns(piece.text)) {
                    Text(run, style = style, fontWeight = weight, modifier = if (blank) Modifier.spaceRun() else Modifier)
                }
                is LinePiece.Word -> Row(
                    if (!rightToLeft) Modifier
                    else {
                        leftToRight = writtenLeftToRight(tokens[piece.tokenIndex].text) ?: leftToRight
                        if (leftToRight) Modifier.leftToRightWord() else Modifier
                    },
                ) {
                    // The punctuation touching a word moves to the next line with it: no "„" left at a line's end.
                    if (piece.before.isNotEmpty()) Text(piece.before, style = style, fontWeight = weight)
                    val tokenIndex = piece.tokenIndex
                    val token = tokens[tokenIndex]
                    val w = word++
                    val inSelection = selected != null && w in minOf(selected.fromToken, selected.toToken)..maxOf(selected.fromToken, selected.toToken)
                    val state = places?.get(token.start) ?: wordStates?.get(token.text)
                    Text(
                        token.text,
                        style = style,
                        fontWeight = weight,
                        // On the selection's background the word colours could miss 4.5:1, so a selected word is plain.
                        color = if (inSelection) onHighlight else wordColor(state, dark, normal),
                        modifier = Modifier
                            .testTag("word-$cueIndex-$tokenIndex")
                            .onGloballyPositioned {
                                // In the WordFlow's space, where the taps arrive: the word's place in its group plus the group's.
                                val group = it.parentLayoutCoordinates?.positionInParent() ?: Offset.Zero
                                rects[w] = Rect(group + it.positionInParent(), it.size.toSize())
                            }
                            .background(if (inSelection) highlight else Color.Transparent)
                            .semantics {
                                if (state != null) stateDescription = wordStateLabel(state, ankiLabels)
                                onClick(label = "Look up") { onWordTap(cueIndex, tokenIndex, token.text); true }
                            },
                    )
                    if (piece.after.isNotEmpty()) Text(piece.after, style = style, fontWeight = weight)
                }
            }
        }
    }
    }
}

/** A line laid out for wrapping: words with the punctuation that touches them, and the gaps between, where lines may break. */
internal sealed interface LinePiece {
    /** [tokenIndex] is the word's token; [before] and [after] are the punctuation glued to it ("„", "?“,"). */
    data class Word(val tokenIndex: Int, val before: String, val after: String) : LinePiece
    data class Gap(val text: String) : LinePiece
}

/**
 * [tokens] (as [tokenize] gives them) grouped so a line breaks only at spaces: punctuation before a space goes with the
 * word before it, punctuation after a space with the word after it. The pieces' texts together are the line's text.
 */
internal fun layoutPieces(tokens: List<app.vsmobile.transcript.Token>): List<LinePiece> {
    val out = ArrayList<LinePiece>()
    var pending = "" // punctuation waiting for the next word
    fun glueAfter(s: String): Boolean {
        val last = out.lastOrNull() as? LinePiece.Word ?: return false
        out[out.lastIndex] = last.copy(after = last.after + s)
        return true
    }
    for ((i, t) in tokens.withIndex()) {
        if (t.isWord) {
            out += LinePiece.Word(i, pending, "")
            pending = ""
            continue
        }
        val text = t.text
        val head = text.takeWhile { !it.isWhitespace() }
        if (head.length == text.length) {
            // No space: after a word it belongs to that word ("du?"), at the start of the line to the next one ("„Wer").
            if (pending.isEmpty() && glueAfter(text)) continue
            pending += text
            continue
        }
        if (pending.isNotEmpty()) { out += LinePiece.Gap(pending); pending = "" }
        val rest = text.substring(head.length)
        if (head.isNotEmpty() && !glueAfter(head)) out += LinePiece.Gap(head)
        val tail = rest.takeLastWhile { !it.isWhitespace() }
        out += LinePiece.Gap(rest.dropLast(tail.length))
        pending = tail
    }
    if (pending.isNotEmpty()) out += LinePiece.Gap(pending)
    return out
}
