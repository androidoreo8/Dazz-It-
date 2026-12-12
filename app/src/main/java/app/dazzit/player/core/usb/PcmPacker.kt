package app.dazzit.player.core.usb

/**
 * Bit-exact packing of decoded PCM samples into USB audio slots.
 * Internal PCM is 32-bit Int, MSB-justified: an N-bit sample x is stored as x << (32 - N).
 */
object PcmPacker {
    fun justify(sample: Int, bits: Int): Int {
        require(bits in 1..32) { "bits must be 1..32" }
        return sample shl (32 - bits)
    }

    fun unjustify(sample: Int, bits: Int): Int {
        require(bits in 1..32) { "bits must be 1..32" }
        return sample shr (32 - bits)
    }

    fun pack(samples: IntArray, slotBytes: Int): ByteArray? {
        if (slotBytes !in 2..4) return null
        val out = ByteArray(samples.size * slotBytes)
        var pos = 0
        when (slotBytes) {
            2 -> {
                for (s in samples) {
                    val v = s shr 16
                    out[pos++] = (v and 0xFF).toByte()
                    out[pos++] = ((v shr 8) and 0xFF).toByte()
                }
            }
            3 -> {
                for (s in samples) {
                    out[pos++] = ((s ushr 8) and 0xFF).toByte()
                    out[pos++] = ((s ushr 16) and 0xFF).toByte()
                    out[pos++] = ((s ushr 24) and 0xFF).toByte()
                }
            }
            4 -> {
                for (s in samples) {
                    out[pos++] = (s and 0xFF).toByte()
                    out[pos++] = ((s ushr 8) and 0xFF).toByte()
                    out[pos++] = ((s ushr 16) and 0xFF).toByte()
                    out[pos++] = ((s ushr 24) and 0xFF).toByte()
                }
            }
        }
        return out
    }

    fun unpack(bytes: ByteArray, slotBytes: Int): IntArray? {
        if (slotBytes !in 2..4 || bytes.size % slotBytes != 0) return null
        val count = bytes.size / slotBytes
        return IntArray(count) { idx ->
            val offset = idx * slotBytes
            var b0 = 0
            var b1 = 0
            var b2 = 0
            var b3 = 0
            when (slotBytes) {
                2 -> {
                    b2 = bytes[offset].toInt() and 0xFF
                    b3 = bytes[offset + 1].toInt() and 0xFF
                }
                3 -> {
                    b1 = bytes[offset].toInt() and 0xFF
                    b2 = bytes[offset + 1].toInt() and 0xFF
                    b3 = bytes[offset + 2].toInt() and 0xFF
                }
                4 -> {
                    b0 = bytes[offset].toInt() and 0xFF
                    b1 = bytes[offset + 1].toInt() and 0xFF
                    b2 = bytes[offset + 2].toInt() and 0xFF
                    b3 = bytes[offset + 3].toInt() and 0xFF
                }
            }
            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }
    }
}
