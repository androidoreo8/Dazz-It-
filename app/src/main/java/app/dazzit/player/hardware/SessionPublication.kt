package app.dazzit.player.hardware

/**
 * Position is published through MediaSession playback state. It never changes the
 * controls, cover or text in the notification. Keep only the latest snapshot.
 */
internal class SessionPublication {
    private var last: MediaSessionSnapshot? = null
    private var lastCover: Any? = null

    fun reset() {
        last = null
        lastCover = null
    }

    fun changed(next: MediaSessionSnapshot, cover: Any?): Boolean {
        val previous = last
        if (previous != null && lastCover === cover &&
            previous.track == next.track && previous.route == next.route &&
            previous.durationMs == next.durationMs && previous.outputStatus == next.outputStatus &&
            previous.isPaused == next.isPaused && previous.isPlaying == next.isPlaying &&
            previous.buffering == next.buffering
        ) return false
        last = next
        lastCover = cover
        return true
    }
}
