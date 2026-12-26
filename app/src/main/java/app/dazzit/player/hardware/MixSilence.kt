package app.dazzit.player.hardware

import kotlin.math.abs

/** Count complete interleaved frames only. Stopping on the right channel swaps stereo. */
internal fun leadingQuietSamples(samples: FloatArray, channels: Int, budget: Long): Int {
    if (channels <= 0) return 0
    val limit = minOf(samples.size.toLong(), budget).toInt()
    var offset = 0
    while (offset + channels <= limit) {
        for (ch in 0 until channels) {
            if (abs(samples[offset + ch]) >= 0.008f) return offset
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
        if (abs(value) > 0.016f) return false
        energy += value * value
    }
    return energy < samples.size * 0.004 * 0.004
}
