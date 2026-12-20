package app.dazzit.player.ui.screens

/** Carry sub-millisecond time between frames, including on 90 and 120 Hz screens. */
internal class VisualizerClock {
    private var previous: Long? = null
    private var remainder = 0L

    fun advance(ns: Long): Long {
        val before = previous
        previous = ns
        if (before == null) return 0
        val delta = (ns - before).coerceIn(0L, 100_000_000L) + remainder
        remainder = delta % 1_000_000L
        return delta / 1_000_000L
    }
}

/** First item at or after the requested timestamp, including simultaneous items. */
internal inline fun <T> List<T>.firstAt(time: Long, timestamp: (T) -> Long): Int {
    var lo = 0
    var hi = size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (timestamp(get(mid)) < time) lo = mid + 1 else hi = mid
    }
    return lo
}
