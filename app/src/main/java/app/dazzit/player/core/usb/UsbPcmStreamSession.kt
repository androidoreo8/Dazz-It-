package app.dazzit.player.core.usb

import android.media.AudioFormat as AndroidFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.UsbAudioAltSetting
import app.dazzit.player.core.UsbDacInfo
import java.nio.ByteBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class UsbStreamHealth(
    val bufferMs: Int,
    val underruns: Int,
    val queuedFrames: Int,
    val framesConsumed: Long,
)

/**
 * Interface for pushing decoded PCM directly to a Tier B USB DAC sink.
 * Returns `true` when the sink consumed the buffer natively (bypassing AudioTrack),
 * or `false` when no native usbfs URB transport is active.
 */
interface UsbDirectStreamSink {
    val activeAltSetting: UsbAudioAltSetting?
    val clockLockedRateHz: Int
    val isNativeTransportActive: Boolean
    fun writeDecodedPcm(buffer: ByteBuffer, byteCount: Int, pcmEncoding: Int): Boolean
    fun health(): UsbStreamHealth
    fun markEndOfStream()
    fun closeQuietly()
}

/**
 * Kotlin Tier B USB PCM ring-buffer session bridging decoded 16/24/32-bit LE samples
 * into MSB-justified i32 frames, tracking live buffer depth and underrun count,
 * and packing frames identically to `rust-core/src/usb/stream.rs`.
 */
class UsbPcmStreamSession(
    val format: AudioFormat,
    val altSetting: UsbAudioAltSetting,
    capacityFrames: Int = format.sampleRate.coerceAtLeast(44_100),
) : UsbPcmFrameSource {
    private val lock = ReentrantLock()
    private val channels = format.channels.coerceAtLeast(1)
    private val maxSamples = capacityFrames * channels
    private val queue = ArrayDeque<Int>(maxSamples.coerceAtMost(192_000 * 2))
    private var eof = false
    private var stopped = false
    private var underruns = 0
    private var framesConsumed = 0L

    fun pushMsbI32(samples: IntArray): Int = lock.withLock {
        if (stopped || eof) return@withLock 0
        val room = (maxSamples - queue.size).coerceAtLeast(0)
        val accept = minOf(samples.size, room)
        for (i in 0 until accept) {
            queue.addLast(samples[i])
        }
        accept
    }

    /**
     * Converts Android MediaCodec little-endian PCM bytes (16-bit, packed 24-bit, or 32-bit)
     * into MSB-justified 32-bit integers without rounding or scaling (`usb/pcm.rs` rule).
     */
    fun pushLePcmBuffer(buffer: ByteBuffer, byteCount: Int, androidPcmEncoding: Int): Int {
        val dup = buffer.duplicate()
        val base = dup.position()
        val ints: IntArray = when (androidPcmEncoding) {
            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                val count = byteCount / 3
                IntArray(count) { i ->
                    val idx = base + i * 3
                    val b0 = dup.get(idx).toInt() and 0xFF
                    val b1 = dup.get(idx + 1).toInt() and 0xFF
                    val b2 = dup.get(idx + 2).toInt() and 0xFF
                    // Packed 24-bit LE positioned into top 24 bits of signed i32
                    (b0 shl 8) or (b1 shl 16) or (b2 shl 24)
                }
            }
            AndroidFormat.ENCODING_PCM_32BIT -> {
                val count = byteCount / 4
                IntArray(count) { i ->
                    val idx = base + i * 4
                    val b0 = dup.get(idx).toInt() and 0xFF
                    val b1 = dup.get(idx + 1).toInt() and 0xFF
                    val b2 = dup.get(idx + 2).toInt() and 0xFF
                    val b3 = dup.get(idx + 3).toInt() and 0xFF
                    b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                }
            }
            else -> {
                val count = byteCount / 2
                IntArray(count) { i ->
                    val idx = base + i * 2
                    val b0 = dup.get(idx).toInt() and 0xFF
                    val b1 = dup.get(idx + 1).toInt() and 0xFF
                    val raw16 = b0 or (b1 shl 8)
                    PcmPacker.justify(raw16.toShort().toInt(), 16)
                }
            }
        }
        return pushMsbI32(ints)
    }

    fun markEof() = lock.withLock {
        eof = true
    }

    fun stop() = lock.withLock {
        stopped = true
        queue.clear()
    }

    fun snapshotHealth(): UsbStreamHealth = lock.withLock {
        val queuedFrames = queue.size / channels
        val ms = ((queuedFrames * 1000L) / format.sampleRate.coerceAtLeast(1)).toInt()
        UsbStreamHealth(
            bufferMs = ms,
            underruns = underruns,
            queuedFrames = queuedFrames,
            framesConsumed = framesConsumed,
        )
    }

    override fun remainingFrames(): Long? = lock.withLock {
        when {
            stopped -> 0L
            eof -> (queue.size / channels).toLong()
            else -> null
        }
    }

    override fun readInterleavedFrames(frames: Int, channels: Int, out: MutableList<Int>): Int =
        lock.withLock {
            if (stopped) return@withLock 0
            val ch = channels.coerceAtLeast(1)
            val avail = queue.size / ch
            if (avail < frames && !eof) {
                underruns++
            }
            val toRead = minOf(frames, avail)
            repeat(toRead * ch) {
                out.add(queue.removeFirst())
            }
            if (toRead == 0 && !eof && !stopped) {
                repeat(frames * ch) { out.add(0) }
                return@withLock frames
            }
            framesConsumed += toRead
            toRead
        }

    companion object {
        fun createForDac(info: UsbDacInfo, format: AudioFormat): UsbPcmStreamSession? {
            val alt = UsbFormat.selectPcmAlt(info, format.bitDepth, format.channels) ?: return null
            return UsbPcmStreamSession(format = format, altSetting = alt)
        }
    }
}
