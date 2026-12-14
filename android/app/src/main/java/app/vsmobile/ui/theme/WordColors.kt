package app.vsmobile.ui.theme

import androidx.compose.ui.graphics.Color
import app.vsmobile.tracking.WordState

private val UNKNOWN_LIGHT = Color(0xFF0B57D0)
private val UNKNOWN_DARK = Color(0xFFA8C7FA)
private val LEARNING_LIGHT = Color(0xFF8A4B00)
private val LEARNING_DARK = Color(0xFFFFB870)

/** The colour of a word: known words and words without a state keep [normal]; the others are blue and amber. Both reach 4.5:1 on the theme surfaces. */
fun wordColor(state: WordState?, dark: Boolean, normal: Color): Color = when (state) {
    WordState.UNKNOWN -> if (dark) UNKNOWN_DARK else UNKNOWN_LIGHT
    WordState.LEARNING -> if (dark) LEARNING_DARK else LEARNING_LIGHT
    WordState.KNOWN, null -> normal
}

/** What a state is called: in Anki cards mode by the cards, in Score mode by the score. Also the legend's words. */
fun wordStateLabel(state: WordState, anki: Boolean): String = when (state) {
    WordState.UNKNOWN -> if (anki) "not in Anki" else "unknown"
    WordState.LEARNING -> if (anki) "young or new" else "learning"
    WordState.KNOWN -> if (anki) "mature" else "known"
}
