package app.dazzit.player.hardware

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.media.AudioFormat as AndroidFormat
import app.dazzit.player.core.UsbAudioAltSetting
import app.dazzit.player.core.usb.PcmPacker
import app.dazzit.player.core.usb.UsbDescriptors
import app.dazzit.player.core.usb.UsbFormat
import app.dazzit.player.core.usb.UsbSoftwareVolume
import app.dazzit.player.core.usb.UsbDirectStreamSink
import app.dazzit.player.core.usb.UsbStreamHealth
import uniffi.dazzit_core.UsbPcmStream
import uniffi.dazzit_core.reattachUsbDriver
import uniffi.dazzit_core.startUsbPcmStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Releases a previously claimed USB interface and asks Linux usbfs to rebind the
 * kernel audio driver (`snd-usb-audio`) so Android and other apps regain audio.
 */
internal fun UsbDeviceConnection.releaseAndReattach(iface: UsbInterface) {
    runCatching { releaseInterface(iface) }
    runCatching { reattachUsbDriver(fileDescriptor, iface.id.toUByte()) }
}

/**
 * Live Tier B USB PCM sink backed by Rust's usbfs isochronous worker (`start_usb_pcm_stream`).
 * Claims the UAC2 control and streaming interfaces cleanly and releases them back to Android
 * whenever playback finishes, pauses, or falls back to AudioTrack.
 */
internal class UsbDirectPcmSink private constructor(
    val deviceId: Int,
    val deviceName: String,
    override val activeAltSetting: UsbAudioAltSetting?,
    override val clockLockedRateHz: Int,
    private val connection: UsbDeviceConnection,
    private val claimedInterfaces: List<UsbInterface>,
    private val stream: UsbPcmStream,
    private val softwareGain: (() -> Float)? = null,
) : UsbDirectStreamSink {

    sealed interface OpenResult {
        data class Ready(val sink: UsbDirectPcmSink) : OpenResult
        data class Unavailable(val reason: String) : OpenResult
    }

    private val closed = AtomicBoolean(false)
    private val softwareVolume = softwareGain?.let { UsbSoftwareVolume(activeAltSetting?.bitResolution ?: 24) }
    /** The app's level control sits in this path, so it is never reported as untouched. */
    val usesAppVolume get() = softwareVolume != null
    @Volatile
    private var transportHealthy = true

    override val isNativeTransportActive: Boolean
        get() = !closed.get() && transportHealthy

    override fun writeDecodedPcm(buffer: ByteBuffer, byteCount: Int, pcmEncoding: Int): Boolean {
        if (!isNativeTransportActive || byteCount <= 0) return false
        val dup = buffer.duplicate()
        val base = dup.position()
        val ints: IntArray = when (pcmEncoding) {
            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                val count = byteCount / 3
                IntArray(count) { i ->
                    val idx = base + i * 3
                    val b0 = dup.get(idx).toInt() and 0xFF
                    val b1 = dup.get(idx + 1).toInt() and 0xFF
                    val b2 = dup.get(idx + 2).toInt() and 0xFF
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
        if (ints.isEmpty()) return true
        if (softwareGain != null) softwareVolume?.apply(ints, softwareGain.invoke())
        return writeMsbI32(ints)
    }

    fun writeMsbI32(samples: IntArray): Boolean {
        if (!isNativeTransportActive) return false
        if (samples.isEmpty()) return true
        val sampleList = samples.toList()
        var offset = 0
        var emptyPushes = 0
        while (offset < sampleList.size && !closed.get()) {
            val slice = if (offset == 0) sampleList else sampleList.subList(offset, sampleList.size)
            val accepted = runCatching { stream.pushPcmI32(slice).toInt() }.getOrElse {
                transportHealthy = false
                closeQuietly()
                return false
            }
            if (accepted > 0) {
                offset += accepted
                emptyPushes = 0
            } else {
                emptyPushes++
                if (emptyPushes > 600) {
                    transportHealthy = false
                    closeQuietly()
                    return false
                }
                try {
                    Thread.sleep(2)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return offset >= sampleList.size
    }

    private var lastUnderruns = 0
    private var lastReportMs = -10_000L
    override fun health(): UsbStreamHealth {
        if (closed.get()) return UsbStreamHealth(0, 0, 0, 0L)
        val ms = runCatching { stream.bufferedMs().toInt() }.getOrDefault(0)
        val underruns = runCatching { stream.underruns().toInt() }.getOrDefault(0)
        val now = android.os.SystemClock.elapsedRealtime()
        if (underruns > lastUnderruns && now - lastReportMs >= 10_000L) {
            PlaybackDiagnosticsLog.report("USB underruns", "$underruns total")
            lastReportMs = now
            lastUnderruns = underruns
        }
        return UsbStreamHealth(
            bufferMs = ms,
            underruns = underruns,
            queuedFrames = 0,
            framesConsumed = 0L,
        )
    }

    override fun markEndOfStream() {
        if (!closed.get()) {
            runCatching { stream.markEof() }
        }
    }

    /** Natural completion only. stop() discards queued PCM, finishStats() drains it. */
    fun finishPlayback() {
        if (!isNativeTransportActive) return
        markEndOfStream()
        runCatching { stream.finishStats() }
    }

    override fun closeQuietly() {
        if (!closed.compareAndSet(false, true)) return
        transportHealthy = false
        runCatching { stream.stop() }
        runCatching { stream.finishStats() }
        runCatching { stream.close() }
        claimedInterfaces.asReversed().forEach { iface ->
            connection.releaseAndReattach(iface)
        }
        runCatching { connection.close() }
    }

    companion object {
        fun open(
            context: Context,
            sampleRateHz: Int,
            bitDepth: Int,
            channels: Int,
            useFeedback: Boolean = true,
            softwareGain: (() -> Float)? = null,
        ): OpenResult {
            val manager = context.getSystemService(UsbManager::class.java)
                ?: return OpenResult.Unavailable("USB host unavailable")
            val device: UsbDevice = manager.deviceList.values.firstOrNull { dev ->
                (0 until dev.interfaceCount).any { idx ->
                    val iface = dev.getInterface(idx)
                    iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO && iface.interfaceSubclass == 2
                }
            } ?: return OpenResult.Unavailable("No USB DAC attached")

            if (!manager.hasPermission(device)) {
                return OpenResult.Unavailable("USB permission required")
            }

            val conn = manager.openDevice(device)
                ?: return OpenResult.Unavailable("Unable to open USB DAC")

            val claimed = mutableListOf<UsbInterface>()
            var started = false
            try {
                val raw = conn.rawDescriptors
                val info = UsbDescriptors.parse(raw)
                val effChannels = channels.coerceIn(1, 8)
                val effBits = bitDepth.coerceIn(16, 32)
                val alt = UsbFormat.selectPcmAlt(info, effBits, effChannels)
                    ?: return OpenResult.Unavailable("Unsupported $effBits-bit/${effChannels}ch format")

                val ifaceIds = setOf(info.audioControlInterface, alt.interfaceNumber)
                for (id in ifaceIds) {
                    val iface = (0 until device.interfaceCount)
                        .map { device.getInterface(it) }
                        .firstOrNull { it.id == id }
                        ?: return OpenResult.Unavailable("Missing USB interface $id")
                    if (!conn.claimInterface(iface, true)) {
                        return OpenResult.Unavailable("USB DAC busy")
                    }
                    claimed.add(iface)
                }

                // Rust start_alt() programs and reads back the UAC2 clock once before streaming.
                val stream = startUsbPcmStream(
                    fd = conn.fileDescriptor,
                    rawDescriptors = raw,
                    sampleRate = sampleRateHz.toUInt(),
                    bitDepth = effBits.toUByte(),
                    channels = effChannels.toUByte(),
                    useFeedback = useFeedback,
                )
                started = true
                return OpenResult.Ready(
                    UsbDirectPcmSink(
                        deviceId = device.deviceId,
                        deviceName = device.deviceName,
                        activeAltSetting = alt,
                        clockLockedRateHz = sampleRateHz,
                        connection = conn,
                        claimedInterfaces = claimed,
                        stream = stream,
                        softwareGain = softwareGain,
                    )
                )
            } catch (e: LinkageError) {
                return OpenResult.Unavailable("Native USB core unavailable")
            } catch (e: Exception) {
                return OpenResult.Unavailable(e.message ?: "Clock lock failed")
            } finally {
                if (!started) {
                    claimed.asReversed().forEach { conn.releaseAndReattach(it) }
                    runCatching { conn.close() }
                }
            }
        }
    }
}
