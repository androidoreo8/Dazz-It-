package app.dazzit.player.hardware

import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitTempoMode
import java.util.concurrent.atomic.AtomicReference

/** Single-use offer from the playback thread. No decoder work on the UI thread. */
internal class ManualMixGate {
    private class Offer(val from: String, val to: String, val requested: Boolean = false)
    private val offer = AtomicReference<Offer?>()

    fun clear() { offer.set(null) }

    fun request(from: String, to: String): Boolean {
        val current = offer.get() ?: return false
        return !current.requested && current.from == from && current.to == to &&
            offer.compareAndSet(current, Offer(from, to, true))
    }

    fun update(config: DixxitMixConfig, now: Long, buffered: Boolean): DixxitMixConfig? {
        val current = offer.get()
        val matches = current != null && current.from == config.song1Id && current.to == config.song2Id
        if (matches && current?.requested == true && offer.compareAndSet(current, null)) {
            if (!buffered || now >= config.mixStartMs) return null
            return DixxitMixConfig(
                song1Id = config.song1Id, song2Id = config.song2Id,
                song1DurationMs = config.song1DurationMs, song2DurationMs = config.song2DurationMs,
                song1Bpm = config.song1Bpm, song2Bpm = config.song2Bpm,
                mixStartMs = (now - 1).coerceAtLeast(0), mixEndMs = minOf(now + 2_000L, config.song1DurationMs),
                tempoMode = DixxitTempoMode.ORIGINAL,
            )
        }
        if (!buffered || config.mixStartMs - now < 2_100L || config.song1Id == config.song2Id) {
            offer.compareAndSet(current, null)
        } else if (!matches) {
            offer.compareAndSet(current, Offer(config.song1Id, config.song2Id))
        }
        return null
    }
}

/** Avoid holding a second decoder during startup or on constrained devices. */
internal fun localPreloadAtMs(duration: Long, mixing: Boolean, early: Boolean): Long {
    val usual = (duration - if (mixing) 28_000L else 5_000L).coerceAtLeast(1_000L)
    return if (mixing && early) minOf(usual, 10_000L) else usual
}
