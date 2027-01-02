package app.dazzit.player.data

import kotlin.math.roundToInt

/** Call with modes matching the active resolution. Zero means leave the choice to Android. */
internal fun preferredModeId(targetHz: Int, modes: List<Pair<Int, Float>>): Int {
    if (targetHz <= 0) return 0
    val floor = minOf(targetHz, 60) - 1.5f
    return modes.filter { it.second in floor..(targetHz + 1.5f) }
        .maxByOrNull { it.second }?.first ?: 0
}

/** Window reports can be lost and timestamps can straddle inactivity or a screen change. */
internal class DisplayPacing {
    private var last = 0L
    private var previousCost = 0L
    private var elapsed = 0L
    private var intervals = 0L
    var lost = 0L
        private set
    var hz = 0f
        private set
    val fps get() = if (elapsed > 0) (intervals * 1e9 / elapsed).toFloat() else 0f

    fun disconnect() { last = 0L }

    fun record(stamp: Long, total: Long, refresh: Float, dropped: Int) {
        val delta = stamp - last
        if (last > 0 && dropped == 0 && delta > 0 && (delta <= 250_000_000L || previousCost >= delta)) {
            elapsed += delta
            intervals++
        }
        last = stamp
        previousCost = total
        lost += dropped.coerceAtLeast(0)
        hz = if (refresh in 1f..1000f) refresh else 0f
    }
}

internal fun frameBudgetNs(deadline: Long, refresh: Float): Long = when {
    deadline > 0 -> deadline
    refresh in 1f..1000f -> (1e9 / refresh).roundToInt().toLong()
    else -> 0L
}
