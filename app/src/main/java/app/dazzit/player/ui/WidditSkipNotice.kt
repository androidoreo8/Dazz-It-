package app.dazzit.player.ui

/** Count distinct output interruptions only. A low ring can be inaudible. */
internal class WidditSkipNotice {
    private var active = false
    private var previous = -1
    private var quietUntil = 0L
    private var firstSkip: Long? = null

    // Transport commands and output telemetry arrive on different threads.
    @Synchronized fun reset(active: Boolean) {
        this.active = active
        previous = -1
        firstSkip = null
    }

    @Synchronized fun sample(nowMs: Long, outputUnderruns: Int): Boolean {
        if (!active) return false
        val prior = previous
        previous = outputUnderruns
        if (prior < 0 || outputUnderruns < prior) {
            quietUntil = nowMs + 1500
            firstSkip = null
            return false
        }
        if (nowMs < quietUntil || outputUnderruns == prior) return false
        val first = firstSkip
        if (first == null || nowMs - first > 10_000) {
            firstSkip = nowMs
            return false
        }
        if (nowMs - first < 1000) return false
        firstSkip = null
        quietUntil = nowMs + 15_000
        return true
    }
}
