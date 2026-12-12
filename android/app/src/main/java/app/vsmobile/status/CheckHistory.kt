package app.vsmobile.status

enum class Conn { UNKNOWN, CONNECTED, UNREACHABLE, ERROR, DISABLED }

data class Check(val atMs: Long, val conn: Conn, val latencyMs: Long?)

/** Immutable rolling window of recent checks, oldest first. */
class CheckHistory private constructor(val windowMs: Long, val checks: List<Check>) {
    constructor(windowMs: Long = 30 * 60_000L) : this(windowMs, emptyList())

    fun add(c: Check): CheckHistory =
        CheckHistory(windowMs, (checks + c).filter { it.atMs >= c.atMs - windowMs })

    fun uptimeFraction(): Float =
        if (checks.isEmpty()) 0f else checks.count { it.conn == Conn.CONNECTED }.toFloat() / checks.size
}
