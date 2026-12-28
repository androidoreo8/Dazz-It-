package app.dazzit.player.stream

import app.dazzit.player.ui.LibraryTrack
import java.util.concurrent.atomic.AtomicReference

/** Queue cancellation closes only an unclaimed reader. Playback owns a claimed reader. */
internal class StreamDeck(val from: String, val track: LibraryTrack, reader: ReadAhead?) : AutoCloseable {
    val progressive = reader != null
    val intro = reader?.introCueMs ?: 0L
    private val pending = AtomicReference(reader)
    fun claim(): ReadAhead? = pending.getAndSet(null)
    override fun close() { claim()?.close() }
}
