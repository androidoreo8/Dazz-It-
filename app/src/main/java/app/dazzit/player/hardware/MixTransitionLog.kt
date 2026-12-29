package app.dazzit.player.hardware

/**
 * Opt-in, bounded, in-memory diagnostic log for Mixxit! transitions.
 * Strictly numeric/enum fields so names, URIs, paths, metadata, and audio bytes cannot enter.
 */
object MixTransitionLog {
    const val MAX_ENTRIES = 200

    enum class Event {
        CANDIDATE_CHECK,
        DECODER_READY,
        DECODER_FAILED,
        FIRST_MIXED_FRAME,
        QUIET_TAIL_TRIGGER,
        UNDERRUN,
        HANDOFF_DELAYED,
        HANDOFF_COMPLETE,
        FALLBACK_PLAIN,
    }

    enum class Outcome {
        OVERLAP,
        SILENT_ADVANCE,
        PLAIN_CHANGE,
    }

    data class Entry(
        val timestampMs: Long,
        val event: Event,
        val detailCode: Int? = null,
    )

    private val lock = Any()
    private val buffer = arrayOfNulls<Entry>(MAX_ENTRIES)
    private var next = 0
    private var count = 0

    @Volatile
    var enabled: Boolean = false

    fun record(
        event: Event,
        detailCode: Int? = null,
        timestampMs: Long = -1L,
    ) {
        if (!enabled) return
        synchronized(lock) {
            if (!enabled) return
            buffer[next] = Entry(timestampMs = if (timestampMs < 0) System.currentTimeMillis() else timestampMs, event = event, detailCode = detailCode)
            next = (next + 1) % MAX_ENTRIES
            if (count < MAX_ENTRIES) count++
        }
    }

    fun snapshot(): List<Entry> = synchronized(lock) {
        if (count == 0) return emptyList()
        val start = if (count < MAX_ENTRIES) 0 else next
        List(count) { i -> buffer[(start + i) % MAX_ENTRIES]!! }
    }

    fun clear() {
        synchronized(lock) {
            buffer.fill(null)
            next = 0
            count = 0
        }
    }

    fun classify(entries: List<Entry> = snapshot()): Outcome? = when {
        entries.isEmpty() -> null
        entries.any { it.event == Event.FIRST_MIXED_FRAME } -> Outcome.OVERLAP
        entries.any { it.event == Event.QUIET_TAIL_TRIGGER } -> Outcome.SILENT_ADVANCE
        else -> Outcome.PLAIN_CHANGE
    }
}
