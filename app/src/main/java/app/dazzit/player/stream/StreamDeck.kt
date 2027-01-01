package app.dazzit.player.stream

import app.dazzit.player.ui.LibraryTrack
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Only safe display messages survive an automatic attempt. Replaced on account change. */
internal class StreamPreloads {
    val scope = Any()
    val refusals = java.util.concurrent.ConcurrentHashMap<String, String>()
}

/** Queue cancellation closes only an unclaimed reader. Playback owns a claimed reader. */
internal class StreamDeck(
    val from: String,
    val track: LibraryTrack,
    reader: ReadAhead?,
    val scope: Any? = null,
) : AutoCloseable {
    val token = nextToken.incrementAndGet()
    val progressive = reader != null
    val intro = reader?.introCueMs ?: 0L
    private val pending = AtomicReference(reader)
    fun claim(): ReadAhead? = pending.getAndSet(null)
    override fun close() { claim()?.close() }

    private companion object { val nextToken = AtomicLong() }
}

/** A queue edit leaves claimed readers alone. Local mode revokes even a reader
 * between decoder startup and the main-thread track change. */
internal class MixStreamClaims {
    private val readers = mutableMapOf<Long, ReadAhead>()

    @Synchronized fun claim(deck: StreamDeck, allowed: () -> Boolean): ReadAhead? {
        if (!allowed()) return null
        return deck.claim()?.also { readers[deck.token] = it }
    }

    @Synchronized fun reader(token: Long): ReadAhead? = readers[token]

    @Synchronized fun release(token: Long) {
        readers.remove(token)?.close()
    }

    @Synchronized fun revoke() {
        readers.values.forEach { it.close() }
        readers.clear()
    }
}
