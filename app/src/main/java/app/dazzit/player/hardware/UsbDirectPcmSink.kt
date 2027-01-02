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
import app.dazzit.player.core.usb.Uac2Control
import app.dazzit.player.core.usb.UsbDescriptors
import app.dazzit.player.core.usb.UsbFormat
import uniffi.dazzit_core.UsbDecodeFeed
import uniffi.dazzit_core.UsbFeedStep
import uniffi.dazzit_core.UsbPcmLevel
import uniffi.dazzit_core.usbPcmLevel
import app.dazzit.player.core.usb.UsbDirectStreamSink
import app.dazzit.player.core.usb.UsbStreamHealth
import uniffi.dazzit_core.UsbPcmStream
import uniffi.dazzit_core.reattachUsbDriver
import uniffi.dazzit_core.startUsbPcmStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

internal fun usbClockReport(rate: Int, readback: Int?, clock: Int?, alt: UsbAudioAltSetting, ready: Boolean) =
    "USB PCM requested=$rate readback=${readback ?: "unknown"} clock=${clock ?: "unknown"} " +
        "interface=${alt.interfaceNumber} alt=${alt.altSetting} slot=${alt.subslotBytes} " +
        "sync=${alt.sync} maxPacket=${alt.maxPacketSize} ready=$ready"

/**
 * Releases a previously claimed USB interface and asks Linux usbfs to rebind the
 * kernel audio driver (`snd-usb-audio`) so Android and other apps regain audio.
 */
internal fun UsbDeviceConnection.releaseAndReattach(iface: UsbInterface) {
    releaseUsbInterface(
        release = { releaseInterface(iface) },
        reconnect = { reattachUsbDriver(fileDescriptor, iface.id.toUByte()) },
        report = { released, connected ->
            if (app.dazzit.player.data.flight.enabled.value) {
                app.dazzit.player.data.flight.usbRelease(released, connected)
            }
        },
    )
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
    private val volume: UsbPlaybackVolume?,
    private val onClosed: (UsbDirectPcmSink) -> Unit,
) : UsbDirectStreamSink {

    sealed interface OpenResult {
        data class Ready(val sink: UsbDirectPcmSink) : OpenResult
        data class Unavailable(val reason: String) : OpenResult
    }

    private val closed = AtomicBoolean(false)
    val usesAppVolume get() = volume?.scaled == true
    fun requestVolume(level: Float, raise: Boolean) = volume?.request(level, raise)
    fun completedFrames() = if (closed.get()) 0L else stream.completedFrames().toLong()

    @Volatile
    private var transportHealthy = true

    /** Decodes and queues the next block inside Rust. No sample passes through Kotlin. */
    fun pump(feed: UsbDecodeFeed): UsbFeedStep {
        check(isNativeTransportActive) { "Direct USB stopped. Check output and press Play." }
        val gain = volume?.let { current -> current.gain().takeIf { current.scaled } }
        return feed.pump(stream, gain)
    }

    fun seek(feed: UsbDecodeFeed, positionMs: Long): UsbFeedStep =
        feed.seekMs(stream, positionMs.coerceAtLeast(0L).toULong())

    override val isNativeTransportActive: Boolean
        get() = !closed.get() && transportHealthy

    override fun writeDecodedPcm(buffer: ByteBuffer, byteCount: Int, pcmEncoding: Int): Boolean {
        if (!isNativeTransportActive || byteCount <= 0) return false
        val dup = buffer.duplicate()
        val base = dup.position()
        val ints: IntArray = when (pcmEncoding) {
            AndroidFormat.ENCODING_PCM_FLOAT -> {
                IntArray(byteCount / 4) { i ->
                    val idx = base + i * 4
                    val bits = (dup.get(idx).toInt() and 0xFF) or ((dup.get(idx + 1).toInt() and 0xFF) shl 8) or
                        ((dup.get(idx + 2).toInt() and 0xFF) shl 16) or (dup.get(idx + 3).toInt() shl 24)
                    floatToMsbI32(Float.fromBits(bits))
                }
            }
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
        volume?.apply(ints)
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
            framesConsumed = completedFrames(),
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
        val stats = stream.finishStats()
        check(stats.urbsCompleted > 0uL && stats.packetErrors == 0uL) { "USB playback was not confirmed." }
    }

    override fun closeQuietly() {
        retire()?.close()
    }

    /** End native I/O before retaining an idle claim for the user's hold policy. */
    fun retire(): AutoCloseable? {
        if (!closed.compareAndSet(false, true)) return null
        transportHealthy = false
        runCatching { stream.stop() }
        runCatching { stream.finishStats() }
        runCatching { stream.close() }
        app.dazzit.player.data.flight.playback("USB retire")
        onClosed(this)
        return AutoCloseable {
            app.dazzit.player.data.flight.playback("USB release attempt")
            claimedInterfaces.asReversed().forEach { connection.releaseAndReattach(it) }
            runCatching { connection.close() }
        }
    }

    companion object {
        fun open(
            context: Context,
            sampleRateHz: Int,
            bitDepth: Int,
            channels: Int,
            useFeedback: Boolean = true,
            initialVolume: (() -> Float)? = null,
            forceSoftware: Boolean = false,
            duck: () -> Float = { 1f },
            onLevel: (UsbDirectPcmSink, Float, UsbPcmLevel?) -> Unit = { _, _, _ -> },
            onClosed: (UsbDirectPcmSink) -> Unit = {},
            expectedDevice: Int? = null,
            onClock: (String) -> Unit = {},
        ): OpenResult {
            val manager = context.getSystemService(UsbManager::class.java)
                ?: return OpenResult.Unavailable("USB host unavailable")
            val device: UsbDevice = manager.deviceList.values.singleOrNull { dev ->
                (0 until dev.interfaceCount).any { idx ->
                    val iface = dev.getInterface(idx)
                    iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO && iface.interfaceSubclass == 2
                }
            } ?: return OpenResult.Unavailable("No USB DAC attached")

            if (expectedDevice != null && device.deviceId != expectedDevice) return OpenResult.Unavailable("DAC changed")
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
                    ?: return OpenResult.Unavailable("Unsupported $effBits-bit, ${effChannels}ch format")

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

                fun report(readback: Int?, ready: Boolean) {
                    val line = usbClockReport(sampleRateHz, readback, info.clockSourceId, alt, ready)
                    PlaybackDiagnosticsLog.report("USB clock", line)
                    onClock(line)
                }
                // Rust returns a stream only after two exact GET_CUR matches.
                // On refusal, sample the idle clock before releasing the claim.
                val stream = try {
                    startUsbPcmStream(
                        fd = conn.fileDescriptor,
                        rawDescriptors = raw,
                        sampleRate = sampleRateHz.toUInt(),
                        bitDepth = effBits.toUByte(),
                        channels = effChannels.toUByte(),
                        useFeedback = useFeedback,
                    )
                } catch (e: Exception) {
                    val idle = runCatching {
                        val req = Uac2Control.getCurrentRateRequest(info)
                        val bytes = ByteArray(4)
                        val n = conn.controlTransfer(req.requestType, req.request, req.value, req.index, bytes, 4, 1000)
                        if (n == 4) Uac2Control.parseCurrentRate(bytes) else null
                    }.getOrNull()
                    report(idle, false)
                    throw e
                }
                lateinit var sink: UsbDirectPcmSink
                val volume = initialVolume?.let { current ->
                    UsbPlaybackVolume(alt.bitResolution, current(), forceSoftware, duck,
                        control = { level, prior ->
                            usbPcmLevel(conn.fileDescriptor, raw, alt.interfaceNumber.toUByte(),
                                alt.altSetting.toUByte(), level, prior)
                        },
                        report = { level, read -> onLevel(sink, level, read) },
                    )
                }
                sink = UsbDirectPcmSink(
                        deviceId = device.deviceId,
                        deviceName = device.deviceName,
                        activeAltSetting = alt,
                        clockLockedRateHz = sampleRateHz,
                        connection = conn,
                        claimedInterfaces = claimed,
                        stream = stream,
                        volume = volume,
                        onClosed = onClosed,
                )
                started = true
                report(sink.clockLockedRateHz, true)
                app.dazzit.player.data.flight.playback("USB open")
                return OpenResult.Ready(sink)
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
