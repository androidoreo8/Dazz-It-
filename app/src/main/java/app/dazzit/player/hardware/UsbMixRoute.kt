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

/** Bits an untouched decoder block carries to the DAC. Float holds a 17 to 32-bit source as 24. */
internal fun usbRawBits(encoding: Int, sourceBits: Int) =
    if (encoding == AndroidFormat.ENCODING_PCM_FLOAT) { if (sourceBits > 16) 24 else 0 } else integerPcmBits(encoding)

internal fun pcmBytes(encoding: Int) = when (encoding) {
    AndroidFormat.ENCODING_PCM_FLOAT, AndroidFormat.ENCODING_PCM_32BIT -> 4
    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
    else -> 2
}

/** Exact for any 24-bit value held in a float. */
internal fun floatToMsbI32(sample: Float): Int =
    if (!sample.isFinite()) 0
    else (sample.toDouble() * 2147483648.0).coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()

/** Only an actual overlap can carry a different clock beyond the boundary. */
internal fun keepUsbClock(
    lockedHz: Int,
    decodedHz: Int,
    mixed: Boolean,
    strict: Boolean,
): Boolean = lockedHz == decodedHz || (mixed && !strict && decodedHz in 8_000..768_000)

/** Rust counts completed source frames for the lifetime of one USB stream.
 * A completion from an earlier track or a processed block cannot verify new PCM. */
internal class UsbFrameDelivery {
    private var submitted = 0L
    private var boundary = 0L
    private var track: String? = null
    private var processedThrough = 0L

    fun discontinuity() {
        boundary = submitted
        track = null
    }

    fun accepted(id: String?, frames: Int, processed: Boolean) {
        if (id != track) {
            boundary = submitted
            track = id
        }
        submitted += frames
        if (processed) {
            processedThrough = submitted
            boundary = submitted
        }
    }

    fun processing(completed: Long) = processedThrough > 0 && completed <= processedThrough
    fun delivered(completed: Long) = completed > boundary && completed <= submitted
}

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
    private var delivery = UsbFrameDelivery()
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
        delivery.discontinuity()
        lastFacts = null
        heldRate = if (rate != usb.clockLockedRateHz) rate else 0
        return true
    }

    /** Drain the overlap before changing USB slots. Never feed wider solo PCM into the old packer. */
    fun ensureDepth(source: AudioFormat, rate: Int, channels: Int) {
        val usb = sink ?: return
        if ((usb.activeAltSetting?.bitResolution ?: 0) >= source.bitDepth) return
        finish()
        close()
        start(AudioFormat(rate, source.bitDepth, channels))
        check(active && supports(rate, channels) &&
            (sink?.activeAltSetting?.bitResolution ?: 0) >= source.bitDepth) {
            "Direct USB could not open the next song's format. Check output and press Play."
        }
    }

    /** False when a held clock had to be released and the DAC didn't reopen. */
    fun seek(format: AudioFormat): Boolean {
        resetConverter()
        delivery.discontinuity()
        lastFacts = null
        if (heldRate == 0) return true
        close()
        start(format)
        return active
    }

    fun writeRaw(id: String, source: AudioFormat, pcm: ByteBuffer, count: Int, encoding: Int): Boolean {
        val usb = sink ?: return false
        val bits = usbRawBits(encoding, source.bitDepth)
        if (bits == 0 || !flushConverter(usb) || !usb.writeDecodedPcm(pcm, count, encoding)) return false
        // Nothing shows how a codec filled its floats, so they are never called verified.
        report(id, source, bits, count / pcmBytes(encoding), processed = false,
            proven = encoding != AndroidFormat.ENCODING_PCM_FLOAT)
        return true
    }

    /** Frames Rust decoded at the source's own depth and queued untouched apart from app volume. */
    fun reportNative(id: String, source: AudioFormat, frames: Int) =
        report(id, source, source.bitDepth, frames * source.channels, processed = false)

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

    private fun report(
        id: String, source: AudioFormat, bits: Int, samples: Int, processed: Boolean, proven: Boolean = true,
    ) {
        val usb = sink as? UsbDirectPcmSink ?: return
        val alt = usb.activeAltSetting ?: return
        delivery.accepted(id, samples / alt.channels, processed || usb.usesAppVolume)
        val completed = usb.completedFrames()
        val actual = AudioFormat(usb.clockLockedRateHz, minOf(source.bitDepth, bits, alt.bitResolution), alt.channels)
        val facts = OutputFacts(
            usb.deviceId, OutputDeviceType.USB_DAC, MixerBehavior.EXCLUSIVE_DIRECT, actual,
            effectsActive = processed || usb.usesAppVolume || delivery.processing(completed),
            volumeMode = if (usb.usesAppVolume) VolumeMode.SOFTWARE else VolumeMode.HARDWARE,
            verification = if (proven && source.bitDepth in 16..32 && source == actual && !processed && !usb.usesAppVolume && delivery.delivered(completed)) {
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
        val written = converter?.let {
            val tail = it.convert(ByteArray(0), true)
            val ok = writeConverted(usb, tail)
            if (ok && tail.isNotEmpty()) {
                val channels = requireNotNull(usb.activeAltSetting).channels
                delivery.accepted(null, tail.size / 4 / channels, processed = true)
            }
            ok
        } ?: true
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
        delivery = UsbFrameDelivery()
    }
}
