package app.dazzit.player.hardware

import kotlin.math.abs

/** Count complete interleaved frames only. Stopping on the right channel swaps stereo. */
internal fun leadingQuietSamples(samples: FloatArray, channels: Int, budget: Long, start: Int = 0): Int {
    if (channels <= 0) return 0
    val limit = minOf((samples.size - start).toLong(), budget).toInt()
    var offset = 0
    while (offset + channels <= limit) {
        for (ch in 0 until channels) {
            if (abs(samples[start + offset + ch]) >= 0.002f) return offset
        }
        offset += channels
    }
    return offset
}

/** Reject quiet passages with an audible peak on either channel. */
internal fun isQuietTail(samples: FloatArray): Boolean {
    if (samples.isEmpty()) return false
    var energy = 0.0
    for (value in samples) {
        if (abs(value) >= 0.002f) return false
        energy += value * value
    }
    return energy < samples.size * 0.0008 * 0.0008
}

internal fun quietTailReady(remainingMs: Long, quietMs: Float): Boolean = when {
    remainingMs <= 14_000L -> quietMs >= 1200f
    remainingMs <= 24_000L -> quietMs >= 1800f
    else -> false
}

/** Unknown intro only. Retain actual pre-roll PCM even across short codec blocks. */
internal class IntroGuard(rate: Int, private val channels: Int) {
    private val history = FloatArray((rate / 20) * channels)
    private var remaining = (rate * 3L / 2) * channels
    private var held = 0
    var skippedFrames = 0L
        private set
    var done = false
        private set

    fun accept(samples: FloatArray, start: Int): FloatArray? {
        if (done) return samples
        val count = samples.size - start
        val quiet = leadingQuietSamples(samples, channels, remaining, start)
        remaining -= quiet
        skippedFrames += quiet / channels
        val keep = minOf(quiet, history.size)
        val old = minOf(held, history.size - keep)
        history.copyInto(history, 0, held - old, held)
        samples.copyInto(history, old, start + quiet - keep, start + quiet)
        held = old + keep
        if (quiet == count && remaining > 0) return null
        done = true
        skippedFrames -= held / channels
        if (held == 0 && start == 0) return samples
        val result = FloatArray(held + count - quiet)
        history.copyInto(result, 0, 0, held)
        samples.copyInto(result, held, start + quiet)
        return result
    }
}
