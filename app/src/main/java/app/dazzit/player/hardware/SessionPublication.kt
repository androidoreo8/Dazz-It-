package app.dazzit.player.hardware

/**
 * Position is published through MediaSession playback state. It never changes the
 * controls, cover or text in the notification. Keep only the latest snapshot.
 */
internal class SessionPublication {
    private var last: MediaSessionSnapshot? = null
    private var lastCover: Any? = null

    private var postedState = -1
    private var postedLocked = false
    private var postedTrack: String? = null
    private var postedPosition = 0L
    private var postedAt = 0L

    /** Android moves the position on by itself. It only needs telling when that no longer matches. */
    fun stateChanged(state: Int, track: String, position: Long, playing: Boolean, now: Long, locked: Boolean = false): Boolean {
        val expected = postedPosition + if (playing) now - postedAt else 0L
        if (locked == postedLocked && state == postedState && track == postedTrack && kotlin.math.abs(expected - position) < 1_000L) return false
        postedLocked = locked
        postedState = state
        postedTrack = track
        postedPosition = position
        postedAt = now
        return true
    }

    fun reset() {
        postedState = -1
        last = null
        lastCover = null
    }

    fun changed(next: MediaSessionSnapshot, cover: Any?): Boolean {
        val previous = last
        if (previous != null && lastCover === cover &&
            previous.track == next.track && previous.route == next.route &&
            previous.durationMs == next.durationMs && previous.outputStatus == next.outputStatus &&
            previous.isPaused == next.isPaused && previous.isPlaying == next.isPlaying &&
            previous.transportLocked == next.transportLocked && previous.buffering == next.buffering
        ) return false
        last = next
        lastCover = cover
        return true
    }
}
