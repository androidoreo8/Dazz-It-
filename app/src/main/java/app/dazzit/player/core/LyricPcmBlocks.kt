package app.dazzit.player.core

/**
 * A continuous 8 kHz clock across codec buffers. Carry the fractional frame
 * instead of rounding each packet (1024 AAC samples at 44.1 kHz ≈ 185.76
 * analysis frames). Rebase the fraction if the decoder changes sample rate.
 * The receiver must consume each S16LE stereo buffer before returning.
 */
internal class LyricPcmBlocks(private val emit: (ByteArray) -> Boolean) {
    private val block = ByteArray(4096)
    private var used = 0
    private var rate = 0
    private var phase = 0
    private var count = 0
    private var left = 0f
    private var right = 0f

    fun accept(pcm: FloatArray, frames: Int, sampleRate: Int, channels: Int): Boolean {
        if (channels !in 1..2 || sampleRate !in 8000..192000 || frames !in 0..pcm.size / channels) return false
        if (rate != sampleRate) {
            if (rate > 0) phase = (phase.toLong() * sampleRate / rate).toInt()
            rate = sampleRate
        }
        var index = 0
        repeat(frames) {
            val l = pcm[index++]
            val r = if (channels == 1) l else pcm[index++]
            if (!l.isFinite() || !r.isFinite()) return false
            left += l
            right += r
            count++
            phase += 8000
            if (phase >= rate) {
                phase -= rate
                write(left / count)
                write(right / count)
                count = 0
                left = 0f
                right = 0f
                if (used == block.size) {
                    if (!emit(block)) return false
                    used = 0
                }
            }
        }
        return true
    }

    private fun write(sample: Float) {
        val value = (sample * 32768f).toInt().coerceIn(-32768, 32767)
        block[used++] = value.toByte()
        block[used++] = (value shr 8).toByte()
    }

    fun finish(): Boolean = used == 0 || emit(block.copyOf(used))
}
