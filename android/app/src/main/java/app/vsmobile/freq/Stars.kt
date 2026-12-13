package app.vsmobile.freq

import app.vsmobile.settings.FreqDisplay

/** One to five stars for a frequency [rank] (1 = most frequent), 0 beyond the 60 000th word. */
fun stars(rank: Int): Int = when {
    rank <= 1500 -> 5
    rank <= 5000 -> 4
    rank <= 15000 -> 3
    rank <= 30000 -> 2
    rank <= 60000 -> 1
    else -> 0
}

fun formatFreq(rank: Int, display: FreqDisplay): String = when (display) {
    FreqDisplay.STARS -> stars(rank).let { "★".repeat(it) + "☆".repeat(5 - it) }
    FreqDisplay.RANK -> "#$rank"
}
