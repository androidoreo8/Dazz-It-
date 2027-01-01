package app.dazzit.player.integrations.widdit

import kotlin.math.abs

/** What this phone is playing right now. */
internal data class WidditLocalPlayback(
    val id: String,
    val title: String,
    val artist: String,
    val playing: Boolean,
    val positionMs: Long,
)

/**
 * Tells a listener's own pause, seek or skip apart from a change that came from the room,
 * so a received change is never sent straight back.
 */
internal class WidditPlaybackEcho {
    private var agreed: WidditLocalPlayback? = null
    private var agreedAt = 0L
    private var awaiting: WidditLocalPlayback? = null
    private var awaitUntil = 0L
    private var last: WidditLocalPlayback? = null
    private var lastAt = 0L
    private var changed: WidditLocalPlayback? = null

    fun reset() {
        agreed = null
        awaiting = null
        last = null
        changed = null
    }

    /** The room moved. Stay quiet until this phone has caught up, or clearly cannot. */
    fun received(room: WidditLocalPlayback, now: Long) {
        if (room.id.isBlank()) {
            reset()
            agree(room, now)
            return
        }
        awaiting = room
        agreedAt = now
        awaitUntil = now + SETTLE_MS
        changed = null
    }

    /** True when [local] should be sent to the room. Call about twice a second. */
    fun sample(local: WidditLocalPlayback, now: Long, host: Boolean): Boolean {
        val before = last
        val beforeAt = lastAt
        last = local
        lastAt = now
        awaiting?.let { target ->
            val matched = sameSong(target, local)
            val caughtUp = matched && target.playing == local.playing &&
                abs(local.positionMs - target.at(now - agreedAt)) <= SEEK_MS
            // A guest missing the song must not publish their personal queue when it advances.
            if (caughtUp || now >= awaitUntil && (matched || host)) {
                awaiting = null
                agree(local, now)
            }
            return false
        }
        val base = agreed
        if (base == null) {
            agree(local, now)
            return false
        }
        if (local.id.isBlank()) return false
        if (base.id.isBlank() && !host) return false
        // After agreement both IDs are local. Two versions may have identical tags.
        if (base.id != local.id || base.playing != local.playing) {
            // A loading song can report paused for a moment. Send only what holds for two samples.
            val seen = changed
            changed = local
            if (seen == null || seen.id != local.id || seen.playing != local.playing) return false
            agree(local, now)
            return true
        }
        changed = null
        // A guest who is merely buffering must not drag everyone back, so only a jump counts there.
        val moved = if (host) abs(local.positionMs - base.at(now - agreedAt)) > SEEK_MS
            else before != null && abs(local.positionMs - before.at(now - beforeAt)) > SEEK_MS
        if (moved) agree(local, now)
        return moved
    }

    private fun agree(local: WidditLocalPlayback, now: Long) {
        agreed = local
        agreedAt = now
        changed = null
    }

    private fun WidditLocalPlayback.at(elapsed: Long) = if (playing) positionMs + elapsed.coerceAtLeast(0) else positionMs

    // File IDs differ between phones, so the same song may only match by name.
    private fun sameSong(a: WidditLocalPlayback, b: WidditLocalPlayback) = (a.id == b.id && !a.id.isDeviceUri()) ||
        (a.title.isNotBlank() && a.title.equals(b.title, ignoreCase = true) && a.artist.equals(b.artist, ignoreCase = true))

    private companion object {
        const val SEEK_MS = 2_000L
        const val SETTLE_MS = 15_000L
    }
}

// MediaStore row numbers and document paths are only meaningful on the sending phone.
internal fun String.isDeviceUri() = startsWith("content://") || startsWith("file://")
