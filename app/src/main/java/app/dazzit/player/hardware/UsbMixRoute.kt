package app.dazzit.player.hardware

import android.media.AudioFormat as AndroidFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.usb.UsbDirectStreamSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import uniffi.dazzit_core.AudioFormat as NativeFormat
import uniffi.dazzit_core.MixUsbConverter

internal fun integerPcmBits(encoding: Int) = when (encoding) {
    AndroidFormat.ENCODING_PCM_16BIT -> 16
    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 24
    AndroidFormat.ENCODING_PCM_32BIT -> 32
    else -> 0
}

/** Only an actual overlap can carry a different clock beyond the boundary. */
internal fun keepUsbClock(
    lockedHz: Int,
    decodedHz: Int,
    mixed: Boolean,
    strict: Boolean,
): Boolean = lockedHz == decodedHz || (mixed && !strict && decodedHz in 8_000..768_000)

/** Playback-thread owner. Both integer bypass and Rust mix output go through
 * the same sink, so there is exactly one USB volume and mute stage. */
internal class UsbMixRoute(
    initial: UsbDirectStreamSink?,
    private val open: ((AudioFormat) -> UsbDirectStreamSink?)?,
    private val onOutput: (String, OutputFacts) -> Unit,
) {
    var sink = initial
        private set
    val active get() = sink?.isNativeTransportActive == true
    private var converter: MixUsbConverter? = null
    private var converterRate = 0
    private var lastFacts: OutputFacts? = null
    private var lastTrack: String? = null
    private var bufferedProcessing = 0L
    var heldRate = 0
        private set

    fun start(format: AudioFormat) {
        if (sink == null) sink = open?.invoke(format)
    }

    fun supports(rate: Int, channels: Int): Boolean {
        val usb = sink ?: return false
        return usb.isNativeTransportActive && usb.activeAltSetting?.channels == channels &&
            (rate == usb.clockLockedRateHz || rate == heldRate && rate > 0)
    }

    fun handoff(rate: Int, channels: Int, mixed: Boolean, strict: Boolean): Boolean {
        val usb = sink ?: return true
        if (usb.activeAltSetting?.channels != channels ||
            !keepUsbClock(usb.clockLockedRateHz, rate, mixed, strict)
        ) return false
        heldRate = if (rate != usb.clockLockedRateHz) rate else 0
        return true
    }

    /** False when a held clock had to be released and the DAC didn't reopen. */
    fun seek(format: AudioFormat): Boolean {
        resetConverter()
        if (heldRate == 0) return true
        close()
        start(format)
        return active
    }

    fun writeRaw(id: String, source: AudioFormat, pcm: ByteBuffer, count: Int, encoding: Int): Boolean {
        val usb = sink ?: return false
        val bits = integerPcmBits(encoding)
        if (bits == 0 || !flushConverter(usb) || !usb.writeDecodedPcm(pcm, count, encoding)) return false
        report(id, source, bits, count / (bits / 8), processed = false)
        return true
    }

    fun writeMix(id: String, source: AudioFormat, rate: Int, channels: Int, samples: FloatArray): Boolean {
        val usb = sink ?: return false
        if (!supports(rate, channels) || channels !in 1..2) return false
        if (converterRate != rate && !flushConverter(usb)) return false
        val native = converter ?: MixUsbConverter(
            NativeFormat(rate.toUInt(), 32u, channels.toUByte()),
            NativeFormat(usb.clockLockedRateHz.toUInt(), (usb.activeAltSetting?.bitResolution ?: 24).toUShort(), channels.toUByte()),
        ).also { converter = it; converterRate = rate }
        val input = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        input.asFloatBuffer().put(samples)
        val bytes = native.convert(input.array(), false)
        if (!writeConverted(usb, bytes)) return false
        report(id, source, 32, bytes.size / 4, processed = true)
        return true
    }

    private fun writeConverted(usb: UsbDirectStreamSink, bytes: ByteArray) =
        bytes.isEmpty() || usb.writeDecodedPcm(ByteBuffer.wrap(bytes), bytes.size, AndroidFormat.ENCODING_PCM_32BIT)

    private fun report(id: String, source: AudioFormat, bits: Int, samples: Int, processed: Boolean) {
        val usb = sink as? UsbDirectPcmSink ?: return
        val alt = usb.activeAltSetting ?: return
        // Do not restore a clean path while earlier mixed PCM is still ahead
        // of it in the ring or in the submitted USB transfers.
        if (processed || usb.usesAppVolume) {
            bufferedProcessing = -1
        } else if (bufferedProcessing < 0) {
            bufferedProcessing = (usb.health().bufferMs + 50L) * usb.clockLockedRateHz / 1000L
        } else if (bufferedProcessing > 0) {
            bufferedProcessing = (bufferedProcessing - samples / alt.channels).coerceAtLeast(0L)
        }
        val actual = AudioFormat(usb.clockLockedRateHz, minOf(source.bitDepth, bits, alt.bitResolution), alt.channels)
        val facts = OutputFacts(
            usb.deviceId, OutputDeviceType.USB_DAC, MixerBehavior.EXCLUSIVE_DIRECT, actual,
            effectsActive = processed || bufferedProcessing != 0L,
            volumeMode = if (usb.usesAppVolume) VolumeMode.SOFTWARE else VolumeMode.HARDWARE,
            verification = if (source.bitDepth in 16..32 && source == actual && !processed && usb.completedFrames() > 0L) {
                Verification.VERIFIED
            } else Verification.ASSUMED,
        )
        if (lastTrack != id || lastFacts != facts) {
            lastTrack = id
            lastFacts = facts
            onOutput(id, facts)
        }
    }

    /** Send the last interpolated frames before the stream changes rate or goes back to integers. */
    private fun flushConverter(usb: UsbDirectStreamSink): Boolean {
        val written = converter?.let { writeConverted(usb, it.convert(ByteArray(0), true)) } ?: true
        resetConverter()
        return written
    }

    private fun resetConverter() {
        converter?.close()
        converter = null
        converterRate = 0
    }

    fun finish() {
        val usb = sink ?: return
        flushConverter(usb)
        if (usb is UsbDirectPcmSink) usb.finishPlayback() else usb.markEndOfStream()
    }

    fun close() {
        resetConverter()
        sink?.closeQuietly()
        sink = null
        heldRate = 0
        lastFacts = null
        lastTrack = null
        bufferedProcessing = 0L
    }
}
