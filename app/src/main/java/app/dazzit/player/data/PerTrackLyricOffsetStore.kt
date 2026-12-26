package app.dazzit.player.data

/**
 * Per-track lyric timing offsets kept separate from global `lyricsOffsetMs`.
 *
 * Keyed strictly by track ID and URI (never track title/name), so duplicate names never collide.
 * Uses the same sign convention as `LyricsComponents.kt`:
 * - display position = playbackPositionMs + globalOffsetMs + trackOffsetMs (clamped >= 0)
 * - seek target      = lyricTimestampMs - (globalOffsetMs + trackOffsetMs) (clamped >= 0)
 */
class PerTrackLyricOffsetStore(
    initialOffsets: Map<String, Int> = emptyMap(),
) {
    companion object {
        const val MIN_OFFSET_MS = -5_000
        const val MAX_OFFSET_MS = 5_000

        fun clampOffsetMs(offsetMs: Int): Int = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

        fun trackKey(trackId: String, uri: String? = null): String {
            val cleanId = trackId.trim()
            val cleanUri = uri?.trim().orEmpty()
            if (cleanId.isEmpty() && cleanUri.isEmpty()) return ""
            return "${cleanId.length}:$cleanId:$cleanUri"
        }
    }

    private val lock = Any()
    private val offsets = mutableMapOf<String, Int>().apply {
        initialOffsets.forEach { (key, value) ->
            val clamped = clampOffsetMs(value)
            if (key.isNotEmpty() && clamped != 0) put(key, clamped)
        }
    }

    fun getOffsetMs(trackId: String, uri: String? = null): Int {
        val key = trackKey(trackId, uri)
        if (key.isEmpty()) return 0
        return synchronized(lock) { offsets[key] ?: 0 }
    }

    fun setOffsetMs(trackId: String, uri: String? = null, offsetMs: Int): Int {
        val key = trackKey(trackId, uri)
        if (key.isEmpty()) return 0
        val clamped = clampOffsetMs(offsetMs)
        synchronized(lock) {
            if (clamped == 0) offsets.remove(key) else offsets[key] = clamped
        }
        return clamped
    }

    fun adjustOffsetMs(trackId: String, uri: String? = null, deltaMs: Int): Int {
        val key = trackKey(trackId, uri)
        if (key.isEmpty()) return 0
        return synchronized(lock) {
            val next = ((offsets[key] ?: 0).toLong() + deltaMs.toLong())
                .coerceIn(MIN_OFFSET_MS.toLong(), MAX_OFFSET_MS.toLong())
                .toInt()
            if (next == 0) offsets.remove(key) else offsets[key] = next
            next
        }
    }

    fun reset(trackId: String, uri: String? = null): Boolean {
        val key = trackKey(trackId, uri)
        if (key.isEmpty()) return false
        return synchronized(lock) { offsets.remove(key) != null }
    }

    fun clear() = synchronized(lock) { offsets.clear() }

    fun combinedOffsetMs(trackId: String, uri: String? = null, globalOffsetMs: Int = 0): Int =
        clampOffsetMs(globalOffsetMs) + getOffsetMs(trackId, uri)

    fun effectiveLyricPositionMs(
        playbackPositionMs: Long,
        trackId: String,
        uri: String? = null,
        globalOffsetMs: Int = 0,
    ): Long {
        val base = playbackPositionMs.coerceAtLeast(0L)
        val total = combinedOffsetMs(trackId, uri, globalOffsetMs).toLong()
        return if (total > 0L && base > Long.MAX_VALUE - total) Long.MAX_VALUE
        else (base + total).coerceAtLeast(0L)
    }

    fun seekPositionMs(
        lyricTimestampMs: Long,
        trackId: String,
        uri: String? = null,
        globalOffsetMs: Int = 0,
    ): Long {
        val base = lyricTimestampMs.coerceAtLeast(0L)
        val total = combinedOffsetMs(trackId, uri, globalOffsetMs).toLong()
        return if (total < 0L && base > Long.MAX_VALUE + total) Long.MAX_VALUE
        else (base - total).coerceAtLeast(0L)
    }

    fun snapshot(): Map<String, Int> = synchronized(lock) { offsets.toMap() }
}
