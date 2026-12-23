package app.dazzit.player.core

/**
 * Clean-room, off-by-default 2nd-order sigma-delta PCM -> DSD64 modulator foundation.
 *
 * NOTE: Modulating PCM to DSD alters samples mathematically, so any path using this
 * MUST remain labeled `Processing` by `rust-core/src/fidelity.rs` (never `Bit-Perfect`).
 * Uses a conservative ±0.5 headroom limiter for modulator stability.
 */
class PcmToDsdModulator(
    private val oversamplingRatio: Int = 64,
    private val inputGain: Float = 0.5f,
) {
    private var err1L = 0.0
    private var err2L = 0.0
    private var err1R = 0.0
    private var err2R = 0.0

    fun reset() {
        err1L = 0.0
        err2L = 0.0
        err1R = 0.0
        err2R = 0.0
    }

    /**
     * Modulates a single stereo PCM sample pair ([-1f..1f]) into [oversamplingRatio / 8] bytes
     * each of MSB-first 1-bit DSD samples (left and right planes).
     */
    fun modulateStereoSample(left: Float, right: Float): Pair<ByteArray, ByteArray> {
        val bytesPerSample = (oversamplingRatio / 8).coerceAtLeast(1)
        val outL = ByteArray(bytesPerSample)
        val outR = ByteArray(bytesPerSample)
        val inL = (left * inputGain).coerceIn(-0.5f, 0.5f).toDouble()
        val inR = (right * inputGain).coerceIn(-0.5f, 0.5f).toDouble()

        var bitIndex = 0
        for (b in 0 until bytesPerSample) {
            var byteL = 0
            var byteR = 0
            for (bit in 7 downTo 0) {
                val sumL = inL + 1.5 * err1L - 0.5625 * err2L
                val yL = if (sumL >= 0.0) 1.0 else -1.0
                err2L = err1L
                err1L = sumL - yL
                if (yL > 0.0) byteL = byteL or (1 shl bit)

                val sumR = inR + 1.5 * err1R - 0.5625 * err2R
                val yR = if (sumR >= 0.0) 1.0 else -1.0
                err2R = err1R
                err1R = sumR - yR
                if (yR > 0.0) byteR = byteR or (1 shl bit)

                bitIndex++
            }
            outL[b] = byteL.toByte()
            outR[b] = byteR.toByte()
        }
        return outL to outR
    }
}
