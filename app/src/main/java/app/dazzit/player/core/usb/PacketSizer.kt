package app.dazzit.player.core.usb

/**
 * How many audio frames go into each USB microframe (125 microseconds).
 * Uses exact integer arithmetic (nominal) or Q16.16 asynchronous feedback from the DAC.
 */
class PacketSizer(rate: Int) {
    private var isFeedback: Boolean = false
    private var nominalRate: Long = rate.toLong()
    private var feedbackQ16: Long = 0L
    private var acc: Long = 0L

    fun setFeedbackQ16(q16: Long) {
        if (q16 <= 0L || q16 >= (200L shl 16)) return
        if (!isFeedback) {
            acc = (acc shl 16) / MICROFRAMES_PER_SECOND
            isFeedback = true
        }
        feedbackQ16 = q16
    }

    fun nextFrames(): Int {
        return if (!isFeedback) {
            acc += nominalRate
            val frames = acc / MICROFRAMES_PER_SECOND
            acc %= MICROFRAMES_PER_SECOND
            frames.toInt()
        } else {
            acc += feedbackQ16
            val frames = acc ushr 16
            acc = acc and 0xFFFFL
            frames.toInt()
        }
    }

    companion object {
        const val MICROFRAMES_PER_SECOND: Long = 8000L

        fun maxPacketBytes(rate: Int, channels: Int, slotBytes: Int): Int {
            val frames = (rate + MICROFRAMES_PER_SECOND.toInt() - 1) / MICROFRAMES_PER_SECOND.toInt() + 1
            return frames * channels * slotBytes
        }

        fun parseFeedback(bytes: ByteArray): Long? {
            if (bytes.size < 4) return null
            return ((bytes[0].toInt() and 0xFF).toLong()) or
                (((bytes[1].toInt() and 0xFF).toLong()) shl 8) or
                (((bytes[2].toInt() and 0xFF).toLong()) shl 16) or
                (((bytes[3].toInt() and 0xFF).toLong()) shl 24)
        }
    }
}
