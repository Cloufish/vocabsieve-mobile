package app.vsmobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.tokenize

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
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // Only a finger drag/fling reaches onPreScroll with UserInput; our own animateScrollToItem does not.
    val userScrollDetector = remember(follow) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available != Offset.Zero) follow.onUserScroll()
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(currentIndex, follow.following) {
        if (currentIndex in cues.indices && follow.onCueChanged()) {
            // Negative offset leaves the cue about a third of the viewport below the top edge.
            listState.animateScrollToItem(currentIndex, -listState.layoutInfo.viewportSize.height / 3)
        }
    }

    Box(modifier.nestedScroll(userScrollDetector)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(cues, key = { i, c -> "${c.startMs}:$i" }) { index, cue ->
                val current = index == currentIndex
                val barColor = if (current) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Box(Modifier.width(4.dp).fillMaxHeight().background(barColor))
                    Text(
                        formatTime(cue.startMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier
                            .testTag("timestamp-$index")
                            .clickable { onSeekToCue(index) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                    FlowRow(Modifier.weight(1f).padding(end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                        remember(cue.text) { tokenize(cue.text) }.forEachIndexed { tokenIndex, token ->
                            val style = MaterialTheme.typography.bodyLarge
                            val weight = if (current) FontWeight.Bold else FontWeight.Normal
                            if (token.isWord) {
                                Text(
                                    token.text,
                                    style = style,
                                    fontWeight = weight,
                                    modifier = Modifier
                                        .testTag("word-$index-$tokenIndex")
                                        .clickable { onWordTap(index, tokenIndex, token.text) },
                                )
                            } else {
                                Text(token.text, style = style, fontWeight = weight)
                            }
                        }
                    }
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
