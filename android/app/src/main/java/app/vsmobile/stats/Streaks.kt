package app.vsmobile.stats

/** A day counts towards streaks once at least this much was listened. */
const val STREAK_MIN_MS = 60_000L

data class StreakSummary(
    /** Average over the days that count. */
    val dailyAverageMs: Long,
    /** Days that count, as a percentage of the days since the first recorded one (today included). */
    val daysPercent: Int,
    val longest: Int,
    /** Days in a row up to today; today not listened yet doesn't break it. */
    val current: Int,
)

fun streakSummary(days: Map<Long, Long>, today: Long): StreakSummary {
    val active = days.filter { (d, ms) -> d <= today && ms >= STREAK_MIN_MS }.keys.sorted()
    if (active.isEmpty()) return StreakSummary(0, 0, 0, 0)
    val span = today - active.first() + 1
    var longest = 1
    var run = 1
    for (i in 1 until active.size) {
        run = if (active[i] == active[i - 1] + 1) run + 1 else 1
        if (run > longest) longest = run
    }
    val set = active.toHashSet()
    var day = if (today in set) today else today - 1
    var current = 0
    while (day in set) { current++; day-- }
    return StreakSummary(
        dailyAverageMs = active.sumOf { days.getValue(it) } / active.size,
        daysPercent = (active.size * 100 / span).toInt(),
        longest = longest,
        current = current,
    )
}

/** 0 = not counted, 1..4 = more listening (under 15 min, 30 min, 1 h, 1 h or more). */
fun heatLevel(ms: Long): Int = when {
    ms < STREAK_MIN_MS -> 0
    ms < 15 * 60_000L -> 1
    ms < 30 * 60_000L -> 2
    ms < 60 * 60_000L -> 3
    else -> 4
}

fun daysLabel(n: Int) = if (n == 1) "1 day" else "$n days"

/** Notes added per local epoch day, from their creation times (epoch ms). */
fun cardsPerDay(createdAt: List<Long>, zone: java.time.ZoneId): Map<Long, Int> =
    createdAt.groupingBy { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }.eachCount()

/** Cards added in the 7 days ending with [today]. */
fun cardsThisWeek(cards: Map<Long, Int>, today: Long): Int = (today - 6..today).sumOf { cards[it] ?: 0 }

fun cardsLabel(n: Int) = if (n == 1) "1 card" else "$n cards"

/** The Library's line: "Listened today: 12 min of 30 · 3 cards · streak 4 days"; a reached goal gets a check mark. */
fun listenedTodayLine(listenedMs: Long, goalMinutes: Int, cardsToday: Int?, streak: Int): String {
    val time = formatListened(listenedMs) +
        if (goalMinutes > 0) " of $goalMinutes" + (if (listenedMs >= goalMinutes * 60_000L) " \u2713" else "") else ""
    return "Listened today: $time" +
        (cardsToday?.let { " \u00B7 ${cardsLabel(it)}" } ?: "") +
        (if (streak > 0) " \u00B7 streak ${daysLabel(streak)}" else "")
}
