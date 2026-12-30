package app.vsmobile.ui.theme

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * The highlighter. It means one thing everywhere: this is your place in the book, or this is your word. Nothing else in the
 * app is drawn in this colour, so it can be found at a glance.
 */

@Composable
fun markerColor(): Color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = if (LocalDarkTheme.current) 0.55f else 0.6f)

/** Moves a text button by its own padding, so its words line up with the text above. */
fun Modifier.textAligned(): Modifier = offset(x = (-12).dp).widthIn(min = 1.dp)

/** A word marked in its sentence. */
@Composable
fun markedWord(): SpanStyle = SpanStyle(
    // One word is a small area: in the dark it needs the full colour to be seen.
    background = if (LocalDarkTheme.current) MaterialTheme.colorScheme.tertiaryContainer else markerColor(),
    fontWeight = FontWeight.SemiBold,
)
