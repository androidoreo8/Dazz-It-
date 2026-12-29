package app.dazzit.player.ui

/** Playback callbacks and transport controls can arrive on different threads. */
internal class PlaybackProgress(private val record: (LibraryTrack, Long) -> Unit) {
    private var track: LibraryTrack? = null
    private var position = 0L
    private var pending = 0L

    @Synchronized fun begin(next: LibraryTrack, startMs: Long = 0L) {
        flush()
        track = next
        position = startMs
    }

    @Synchronized fun seek(ms: Long) {
        flush()
        position = ms
    }

    @Synchronized fun advance(id: String, ms: Long) {
        if (track?.id != id) return
        val delta = ms - position
        position = ms
        if (delta !in 1L..2500L) return
        pending += delta
        if (pending >= SAVE_EVERY_MS) flush()
    }

    @Synchronized fun flush() {
        val current = track ?: return
        if (pending == 0L) return
        val elapsed = pending
        pending = 0L
        record(current, elapsed)
    }

    companion object {
        /** Each save rewrites the whole listening history. Pauses, seeks and song changes save at once. */
        const val SAVE_EVERY_MS = 30_000L
    }
}
