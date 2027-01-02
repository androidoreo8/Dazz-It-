package app.dazzit.player.integrations.widdit

import kotlin.math.abs

/** An earlier queue update can echo the previous song after a handoff. Epoch
 * distinguishes such an echo from a fresh restart at exactly the same position. */
internal class WidditPlaybackHistory {
    private val recent = LinkedHashSet<String>()
    private var latest: String? = null

    fun stale(room: WidditRoom) = room.signature() in recent && room.signature() != latest

    fun accept(room: WidditRoom): Boolean = remember(room.signature())

    fun remember(signature: String): Boolean {
        if (!recent.add(signature)) return false
        latest = signature
        if (recent.size > 16) recent.remove(recent.first())
        return true
    }

    fun reset() {
        latest = null
        recent.clear()
    }

    private fun WidditRoom.signature() = "$trackId|$playing|$positionMs|$playbackEpochMs"
}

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
    private var changed: WidditLocalPlayback? = null

    fun reset() {
        agreed = null
        awaiting = null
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

    /** Explicit handoff or user action. Future polls must not repeat this command. */
    fun committed(local: WidditLocalPlayback, now: Long) {
        awaiting = null
        agree(local, now)
    }

    /** True when [local] should be sent to the room. Call about twice a second. */
    fun sample(local: WidditLocalPlayback, now: Long, host: Boolean): Boolean {
        // Only the host runs a clock. A guest cannot distinguish a stalled output
        // or focus loss from a user command by sampling the player.
        if (!host) return false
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
        val moved = abs(local.positionMs - base.at(now - agreedAt)) > SEEK_MS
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
