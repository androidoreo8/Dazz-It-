package app.dazzit.player.stream.cast

import kotlinx.coroutines.Job

internal interface CastQueueRemote {
    fun append(current: String, url: String, metadata: CastMetadata, rejected: () -> Unit)
    fun remove(url: String)
}

/** One speculative successor. The URL is unique even for two copies of the same recording. */
internal class CastReceiverQueue(private val remote: CastQueueRemote) {
    private class Entry(val current: String, val signal: Job, val url: String)

    private var next: Entry? = null
    private var withdrawn: Entry? = null
    private var advancing = false
    private var idleSince: Long? = null
    private var unsupported = false

    fun offer(current: String, signal: Job, url: String, metadata: CastMetadata) {
        if (unsupported || !signal.isActive || next != null) return
        val entry = Entry(current, signal, url)
        next = entry
        remote.append(current, url, metadata) {
            if (next === entry) {
                // Retain the prepared source for a normal LOAD. Never resolve a guest song twice.
                unsupported = true
                next = null
                idleSince = null
            }
        }
    }

    fun discard() {
        val entry = next ?: return
        next = null
        idleSince = null
        // Even after REMOVE is acknowledged, an earlier status may arrive for B.
        // Keep its identity scoped to A so it cannot complete a later load.
        withdrawn = entry
        remote.remove(entry.url)
    }

    fun wasDiscarded(current: String, reported: String?): Boolean =
        withdrawn?.let { it.current == current && it.url == reported } == true

    fun matches(url: String?): Boolean = url != null && next?.url == url

    // A receiver can briefly report A finished while it promotes B. A preload alone is
    // never evidence of playback. Bound the wait if a receiver accepted and ignored INSERT.
    fun waitingForNext(now: Long, loading: Boolean): Boolean {
        if (next == null) return false
        val start = idleSince ?: now.also { idleSince = it }
        return now - start < if (loading) 12_000L else 1_000L
    }

    fun advance(complete: () -> Unit) {
        if (advancing || next == null) return
        advancing = true
        try {
            complete()
        } finally {
            advancing = false
            discard()
        }
    }

    // Called synchronously from the phone's normal choose/load path. A manual load
    // cannot claim the stream, even if the listener happened to pick the same song.
    fun take(signal: Job?): String? {
        val entry = next ?: return null
        if (entry.signal !== signal) return null
        next = null
        idleSince = null
        // At terminal idle the normal load replaces the whole queue instead.
        return entry.url.takeIf { advancing && signal.isActive }
    }
}
