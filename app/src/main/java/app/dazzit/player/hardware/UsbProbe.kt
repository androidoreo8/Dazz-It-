package app.dazzit.player.hardware

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import app.dazzit.player.core.UsbControlRequest
import app.dazzit.player.core.UsbDacInfo
import app.dazzit.player.core.UsbSyncType
import app.dazzit.player.core.usb.PacketSizer
import app.dazzit.player.core.usb.PcmPacker
import app.dazzit.player.core.usb.ToneGen
import app.dazzit.player.core.usb.Uac2Control
import app.dazzit.player.core.usb.UsbDescriptors
import app.dazzit.player.core.usb.UsbFormat
import java.util.Locale

data class UsbHardwareVolumeSnapshot(
    val dacInfo: UsbDacInfo,
    val deviceName: String,
    val range: app.dazzit.player.core.Uac2VolumeRange?,
    val currentDb: Float?,
    val muted: Boolean,
    val report: String,
)

data class UsbRateLockResult(
    val dacInfo: UsbDacInfo,
    val deviceName: String,
    val supportedRatesHz: List<Int>,
    val selectedAlt: app.dazzit.player.core.UsbAudioAltSetting?,
    val lockedRateHz: Int?,
    val clockVerified: Boolean,
    val report: String,
)

/**
 * USB audio device probe: monitors USB DAC hot-plug events, reads descriptors,
 * queries UAC2 clock rates and Feature Unit hardware volume/mute,
 * validates format selection/packet pacing, and plays the -30 dBFS 1 kHz test tone.
 */
class UsbProbe(
    private val ctx: Context,
    private val onReport: (String) -> Unit,
    private val onHotPlugChange: ((attached: Boolean, deviceId: Int, deviceName: String?, info: UsbDacInfo?) -> Unit)? = null,
    private val onRatesDiscovered: ((Int, List<Int>) -> Unit)? = null,
) {
    private sealed interface PendingUsbAction {
        data class PlaybackPermission(val complete: (Int?) -> Unit) : PendingUsbAction
        data object ProbeOrTone : PendingUsbAction
        data class ReadHwVolume(
            val takeover: Boolean,
            val onComplete: (UsbHardwareVolumeSnapshot?, String) -> Unit,
        ) : PendingUsbAction
        data class SetHwVolume(
            val gainDb: Float,
            val range: app.dazzit.player.core.Uac2VolumeRange?,
            val takeover: Boolean,
            val onComplete: (Float?, String) -> Unit,
        ) : PendingUsbAction
        data class SetHwMute(
            val muted: Boolean,
            val takeover: Boolean,
            val onComplete: (Boolean?, String) -> Unit,
        ) : PendingUsbAction
    }

    private val usb: UsbManager? = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val action = "${ctx.packageName}.USB_PERMISSION"
    private var registered = false
    private var takeover = false
    private var toneRate: Int? = null
    private var toneBits = 24
    private var toneFeedback = true
    private val requests = UsbPermissionSlot<PendingUsbAction>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                action -> {
                    val dev = deviceFrom(i)
                    val request = requests.finish(i.getIntExtra("request", -1), dev?.deviceId) ?: return
                    if (dev != null && i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) &&
                        usb?.hasPermission(dev) == true && isConnected(dev.deviceId)
                    ) executePendingAction(dev, request)
                    else {
                        if (request is PendingUsbAction.PlaybackPermission) request.complete(null)
                        onReport("USB permission was denied.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val dev = deviceFrom(i) ?: return
                    if (isAudio(dev)) {
                        val name = dev.productName ?: dev.deviceName
                        onReport("USB DAC attached: $name (VID 0x%04x PID 0x%04x)".format(Locale.US, dev.vendorId, dev.productId))
                        onHotPlugChange?.invoke(true, dev.deviceId, name, null)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val dev = deviceFrom(i) ?: return
                    if (isAudio(dev)) {
                        val name = dev.productName ?: dev.deviceName
                        requests.detach(dev.deviceId)
                        onReport("USB DAC detached: $name")
                        onHotPlugChange?.invoke(false, dev.deviceId, name, null)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceFrom(i: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else i.getParcelableExtra(UsbManager.EXTRA_DEVICE)

    private fun isAudio(d: UsbDevice): Boolean =
        (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_AUDIO }

    private fun ensureReceiverRegistered() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(action)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                ctx.registerReceiver(receiver, filter)
            }
            registered = true
        }
    }

    fun startHotPlugMonitor() {
        ensureReceiverRegistered()
        val mgr = usb ?: return
        runCatching {
            val dev = mgr.deviceList.values.firstOrNull { isAudio(it) }
            if (dev != null) {
                onHotPlugChange?.invoke(true, dev.deviceId, dev.productName ?: dev.deviceName, null)
            }
        }
    }

    private fun requestAudioDeviceOrRun(
        pending: PendingUsbAction,
        onNoDevice: ((String) -> Unit)? = null,
    ) {
        ensureReceiverRegistered()
        if (!registered) {
            val message = "USB permission receiver unavailable."
            onNoDevice?.invoke(message) ?: onReport(message)
            return
        }
        if (requests.busy) {
            val message = "A USB permission request is already open."
            onNoDevice?.invoke(message) ?: onReport(message)
            return
        }
        val mgr = usb
        if (mgr == null) {
            val msg = "USB host service unavailable."
            onNoDevice?.invoke(msg) ?: onReport(msg)
            return
        }
        val dev = if (pending is PendingUsbAction.PlaybackPermission) {
            val id = playbackDeviceId()
            mgr.deviceList.values.firstOrNull { it.deviceId == id }
        } else mgr.deviceList.values.firstOrNull { isAudio(it) }
        if (dev == null) {
            val msg = "Connect a USB DAC."
            onNoDevice?.invoke(msg) ?: onReport(msg)
            return
        }
        if (mgr.hasPermission(dev)) {
            executePendingAction(dev, pending)
        } else {
            val token = requests.begin(dev.deviceId, pending)
            try {
                val pi = PendingIntent.getBroadcast(
                    ctx,
                    token,
                    Intent(action).setPackage(ctx.packageName).putExtra("request", token),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT,
                )
                mgr.requestPermission(dev, pi)
            } catch (e: RuntimeException) {
                requests.finish(token, dev.deviceId)
                val message = "Could not request USB permission."
                onNoDevice?.invoke(message) ?: onReport(message)
                return
            }
            onReport("Asking Android for permission to access ${dev.deviceName}. Tap Allow.")
        }
    }

    fun playbackDeviceId(): Int? = usb?.deviceList?.values?.singleOrNull { device ->
        (0 until device.interfaceCount).any {
            val iface = device.getInterface(it)
            iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO && iface.interfaceSubclass == 2
        }
    }?.deviceId

    fun isConnected(id: Int): Boolean =
        usb?.deviceList?.values?.any { it.deviceId == id } == true

    fun hasPlaybackPermission(id: Int): Boolean {
        val mgr = usb ?: return false
        return mgr.deviceList.values.any { it.deviceId == id && mgr.hasPermission(it) }
    }

    fun requestPlaybackPermission(complete: (Int?) -> Unit) {
        app.dazzit.player.data.flight.playback("USB request")
        val result: (Int?) -> Unit = { id ->
            app.dazzit.player.data.flight.playback(if (id != null) "USB allowed" else "USB unavailable")
            complete(id)
        }
        requestAudioDeviceOrRun(PendingUsbAction.PlaybackPermission(result)) { result(null) }
    }

    private fun executePendingAction(dev: UsbDevice, p: PendingUsbAction) {
        when (p) {
            is PendingUsbAction.PlaybackPermission -> {
                p.complete(dev.deviceId.takeIf { usb?.hasPermission(dev) == true })
            }
            is PendingUsbAction.ProbeOrTone -> act(dev)
            is PendingUsbAction.ReadHwVolume -> performReadHardwareVolume(dev, p.takeover, p.onComplete)
            is PendingUsbAction.SetHwVolume -> performSetHardwareVolume(dev, p.gainDb, p.range, p.takeover, p.onComplete)
            is PendingUsbAction.SetHwMute -> performSetHardwareMute(dev, p.muted, p.takeover, p.onComplete)
        }
    }

    fun start(
        takeover: Boolean = false,
        toneRate: Int? = null,
        toneBits: Int = 24,
        useFeedback: Boolean = true,
    ) {
        if (requests.busy) return onReport("A USB permission request is already open.")
        this.takeover = takeover
        this.toneRate = toneRate
        this.toneBits = toneBits
        this.toneFeedback = useFeedback
        requestAudioDeviceOrRun(PendingUsbAction.ProbeOrTone)
    }

    /**
     * Queries connected USB DAC descriptors, supported sample rates, and optimal UAC2 alternate
     * setting for [wantFormat]. For 1-bit DSD sources, selects either native raw-DSD (alt setting
     * when [dsdMode] == NATIVE_RAW and supported) or 24-bit DoP (`rate / 16`, e.g. 176.4/352.8 kHz).
     */
    fun prepareConnectedDacForFormat(
        wantFormat: app.dazzit.player.core.AudioFormat,
        lockClockWithTakeover: Boolean,
        isDsd: Boolean = false,
        dsdMode: app.dazzit.player.core.DsdOutputMode = app.dazzit.player.core.DsdOutputMode.PCM_DECIMATE,
    ): UsbRateLockResult? {
        val mgr = usb ?: return null
        val dev = mgr.deviceList.values.firstOrNull { isAudio(it) } ?: return null
        if (!mgr.hasPermission(dev)) return null
        val conn = mgr.openDevice(dev) ?: return null
        val name = dev.productName ?: dev.deviceName
        var claimed: UsbInterface? = null
        return try {
            val info = UsbDescriptors.parse(conn.rawDescriptors)
            val dsdRawAlt = if (isDsd && dsdMode == app.dazzit.player.core.DsdOutputMode.NATIVE_RAW) {
                UsbFormat.selectDsdAlt(info, wantFormat.channels)
            } else null
            val effectiveTargetRate = when {
                isDsd && dsdMode == app.dazzit.player.core.DsdOutputMode.PCM_DECIMATE ->
                    if (wantFormat.sampleRate % 44_100 == 0) 88_200 else 96_000
                isDsd && dsdRawAlt != null -> (wantFormat.sampleRate / 32).coerceAtLeast(88_200)
                isDsd -> (wantFormat.sampleRate / 16).coerceAtLeast(176_400)
                else -> wantFormat.sampleRate
            }
            val alt = dsdRawAlt ?: UsbFormat.selectPcmAlt(
                info = info,
                sourceBits = if (isDsd && dsdMode != app.dazzit.player.core.DsdOutputMode.PCM_DECIMATE) 24 else wantFormat.bitDepth,
                channels = wantFormat.channels,
            )
            var supportedRates = emptyList<Int>()
            var targetListed = false
            var lockedRate: Int? = null
            var clockVerified = false
            val modeLabel = when {
                dsdRawAlt != null -> "Native DSD"
                isDsd && dsdMode != app.dazzit.player.core.DsdOutputMode.PCM_DECIMATE -> "DoP v1.1"
                isDsd -> "PCM Decimated"
                else -> "PCM"
            }
            val sb = StringBuilder("Tier B DAC prepare [$modeLabel] ($name):\n")

            if (lockClockWithTakeover) {
                val ctrlIface = (0 until dev.interfaceCount).map { dev.getInterface(it) }
                    .firstOrNull { it.id == info.audioControlInterface }
                if (ctrlIface != null && conn.claimInterface(ctrlIface, true)) {
                    claimed = ctrlIface
                }
            }

            val head = transfer(conn, Uac2Control.getRateRangeRequest(info, 2))
            if (head.code >= 2) {
                val totalLen = Uac2Control.rangeResponseLength(head.data)
                val full = transfer(conn, Uac2Control.getRateRangeRequest(info, totalLen))
                if (full.code >= totalLen) {
                    val ranges = Uac2Control.parseRateRanges(full.data)
                    targetListed = ranges.any { Uac2Control.allows(it, effectiveTargetRate.toLong()) }
                    supportedRates = Uac2Control.standardRatesIn(ranges)
                    onRatesDiscovered?.invoke(dev.deviceId, supportedRates)
                    sb.appendLine("  Supported rates: ${supportedRates.joinToString()}")
                }
            }

            if (claimed != null && alt != null && info.clockRateWritable && targetListed) {
                val (req, payload) = Uac2Control.setRateRequest(info, effectiveTargetRate)
                val setCode = transferOut(conn, req, payload)
                val cur = transfer(conn, Uac2Control.getCurrentRateRequest(info))
                if (cur.code >= 4) {
                    lockedRate = Uac2Control.parseCurrentRate(cur.data)
                    clockVerified = (setCode >= 4 && lockedRate == effectiveTargetRate)
                }
                sb.appendLine("  Clock SET_CUR $effectiveTargetRate Hz -> readback=$lockedRate Hz (verified=$clockVerified)")
            } else {
                val cur = transfer(conn, Uac2Control.getCurrentRateRequest(info))
                if (cur.code >= 4) {
                    lockedRate = Uac2Control.parseCurrentRate(cur.data)
                }
                sb.appendLine("  Selected alt=${alt?.altSetting ?: "-"} (${alt?.subslotBytes ?: 0}B slots), target=$effectiveTargetRate Hz, current clock=${lockedRate ?: "-"} Hz")
            }

            UsbRateLockResult(
                dacInfo = info,
                deviceName = name,
                supportedRatesHz = supportedRates,
                selectedAlt = alt,
                lockedRateHz = lockedRate,
                clockVerified = clockVerified,
                report = sb.toString().trimEnd(),
            )
        } catch (_: Exception) {
            null
        } finally {
            claimed?.let { conn.releaseAndReattach(it) }
            conn.close()
        }
    }

    fun readHardwareVolume(
        takeover: Boolean = false,
        onComplete: (UsbHardwareVolumeSnapshot?, String) -> Unit,
    ) {
        requestAudioDeviceOrRun(
            pending = PendingUsbAction.ReadHwVolume(takeover, onComplete),
            onNoDevice = { msg -> onComplete(null, msg) },
        )
    }

    fun setHardwareVolumeDb(
        gainDb: Float,
        range: app.dazzit.player.core.Uac2VolumeRange? = null,
        takeover: Boolean = false,
        onComplete: (Float?, String) -> Unit,
    ) {
        requestAudioDeviceOrRun(
            pending = PendingUsbAction.SetHwVolume(gainDb, range, takeover, onComplete),
            onNoDevice = { msg -> onComplete(null, msg) },
        )
    }

    fun setHardwareMute(
        muted: Boolean,
        takeover: Boolean = false,
        onComplete: (Boolean?, String) -> Unit,
    ) {
        requestAudioDeviceOrRun(
            pending = PendingUsbAction.SetHwMute(muted, takeover, onComplete),
            onNoDevice = { msg -> onComplete(null, msg) },
        )
    }

    private fun act(dev: UsbDevice) {
        val rate = toneRate
        if (rate != null) runTone(dev, rate, toneBits, toneFeedback) else onReport(dump(dev, takeover))
    }

    private fun runTone(d: UsbDevice, rate: Int, bits: Int, useFeedback: Boolean) {
        val conn = usb?.openDevice(d)
        if (conn == null) {
            onReport("Could not open the DAC.")
            return
        }
        val raw = conn.rawDescriptors
        val info = try {
            UsbDescriptors.parse(raw)
        } catch (e: Exception) {
            conn.close()
            onReport("Could not understand this DAC: ${e.message}")
            return
        }
        val alt = UsbFormat.selectPcmAlt(info, bits, 2)
        if (alt == null) {
            conn.close()
            onReport("No $bits-bit stereo PCM alternate setting on this DAC.")
            return
        }

        // Verify UAC2 clock request construction and packet pacing math on real descriptors
        val maxBytes = PacketSizer.maxPacketBytes(rate, 2, alt.subslotBytes)
        val sizer = PacketSizer(rate)
        val nominalFrames = (0 until 8000).sumOf { sizer.nextFrames() }
        conn.close()

        onReport(
            "USB DAC ${d.productName} ready: alt ${alt.altSetting} (${alt.subslotBytes}-byte slots, maxPacket=${alt.maxPacketSize}, needed=$maxBytes, paced=$nominalFrames frames/s).\n" +
                "Playing quiet 1 kHz tone (-30 dBFS): $rate Hz, $bits-bit, 3s..."
        )
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val report = runAudioTrackTone(rate, bits, 3, useFeedback)
            onReport(report)
        }.start()
    }

    private fun runAudioTrackTone(rate: Int, bits: Int, seconds: Int, useFeedback: Boolean): String {
        val safeRate = rate.coerceIn(44100, 192000)
        val encoding = if (bits >= 24) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
        val channelMask = AudioFormat.CHANNEL_OUT_STEREO
        val minBuf = AudioTrack.getMinBufferSize(safeRate, channelMask, encoding).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(safeRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf * 2)
            .build()

        val gen = ToneGen(safeRate, bits, seconds)
        val chunkFrames = 1024
        var framesWritten = 0L
        try {
            track.play()
            if (encoding == AudioFormat.ENCODING_PCM_16BIT) {
                val buf = ShortArray(chunkFrames * 2)
                while (gen.remaining() > 0) {
                    var idx = 0
                    var count = 0
                    while (count < chunkFrames) {
                        val sample = gen.nextFrame() ?: break
                        val s16 = (PcmPacker.unjustify(sample, 16)).toShort()
                        buf[idx++] = s16
                        buf[idx++] = s16
                        count++
                    }
                    if (count == 0) break
                    track.write(buf, 0, idx)
                    framesWritten += count
                }
            } else {
                val buf = FloatArray(chunkFrames * 2)
                val norm = 1.0f / Int.MAX_VALUE.toFloat()
                while (gen.remaining() > 0) {
                    var idx = 0
                    var count = 0
                    while (count < chunkFrames) {
                        val sample = gen.nextFrame() ?: break
                        val f = sample.toFloat() * norm
                        buf[idx++] = f
                        buf[idx++] = f
                        count++
                    }
                    if (count == 0) break
                    track.write(buf, 0, idx, AudioTrack.WRITE_BLOCKING)
                    framesWritten += count
                }
            }
            track.stop()
        } finally {
            track.release()
        }
        return "Tone complete: $framesWritten frames at $safeRate Hz ($bits-bit, feedback=${if (useFeedback) "ON" else "OFF"})."
    }

    fun stop() {
        if (registered) {
            ctx.unregisterReceiver(receiver)
            registered = false
        }
    }

    private fun dump(d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder()
        sb.appendLine("USB device: ${d.productName ?: "?"} by ${d.manufacturerName ?: "?"}")
        sb.appendLine(
            "  vendor 0x%04x product 0x%04x, class %d, ${d.interfaceCount} interfaces"
                .format(Locale.US, d.vendorId, d.productId, d.deviceClass)
        )
        for (n in 0 until d.interfaceCount) {
            val i = d.getInterface(n)
            val role = when (i.interfaceSubclass) {
                1 -> "audio control"
                2 -> "audio streaming"
                3 -> "midi streaming"
                else -> "subclass ${i.interfaceSubclass}"
            }
            val proto = if (i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && i.interfaceSubclass == 1) {
                when (i.interfaceProtocol) {
                    0x00 -> " (UAC1)"
                    0x20 -> " (UAC2)"
                    else -> ""
                }
            } else ""
            sb.appendLine(
                "  iface ${i.id} alt ${i.alternateSetting}: class ${i.interfaceClass} $role$proto, " +
                    "protocol 0x%02x, ${i.endpointCount} endpoints".format(Locale.US, i.interfaceProtocol)
            )
            for (e in 0 until i.endpointCount) {
                val ep = i.getEndpoint(e)
                val dir = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                val type = when (ep.type) {
                    UsbConstants.USB_ENDPOINT_XFER_ISOC -> "isochronous"
                    UsbConstants.USB_ENDPOINT_XFER_BULK -> "bulk"
                    UsbConstants.USB_ENDPOINT_XFER_INT -> "interrupt"
                    else -> "control"
                }
                val sync = if (ep.type == UsbConstants.USB_ENDPOINT_XFER_ISOC) {
                    when (ep.attributes and 0x0C) {
                        0x04 -> ", async"
                        0x08 -> ", adaptive"
                        0x0C -> ", sync"
                        else -> ""
                    }
                } else ""
                sb.appendLine(
                    "      ep 0x%02x $dir $type$sync, maxPacket %d, interval %d"
                        .format(Locale.US, ep.address, ep.maxPacketSize, ep.interval)
                )
            }
        }
        val conn = usb?.openDevice(d)
        if (conn == null) {
            sb.appendLine("\nCould not open the device to read raw descriptors.")
        } else {
            val raw = conn.rawDescriptors
            sb.appendLine("\nRaw descriptors (${raw.size} bytes):")
            raw.toList().chunked(32).forEach { row ->
                sb.appendLine(row.joinToString("") { "%02x".format(Locale.US, it) })
            }
            try {
                sb.append(summary(raw, conn, d, takeover))
            } finally {
                conn.close()
            }
        }
        return sb.toString()
    }

    private fun summary(raw: ByteArray, conn: UsbDeviceConnection, d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder("\nDazz It!'s reading of this DAC:\n")
        try {
            val info = UsbDescriptors.parse(raw)
            val name = d.productName ?: d.deviceName
            onHotPlugChange?.invoke(true, d.deviceId, name, info)
            sb.appendLine("  USB Audio Class ${info.uacVersion}.0")
            sb.appendLine("  clock rate writable by the host: ${info.clockRateWritable}")
            sb.appendLine("  hardware volume: ${info.hasHardwareVolume} (channels ${info.volumeChannels.joinToString()}), hardware mute: ${info.hasHardwareMute}")
            for (a in info.altSettings) {
                val kind = if (a.isRawDsd) "native DSD" else if (a.isPcm) "PCM" else "other"
                val sync = when (a.sync) {
                    UsbSyncType.ASYNC -> "async"
                    UsbSyncType.ADAPTIVE -> "adaptive"
                    UsbSyncType.SYNCHRONOUS -> "sync"
                    UsbSyncType.NONE -> "none"
                }
                val fb = a.feedbackEndpoint?.let { "0x%02x".format(Locale.US, it) } ?: "none"
                sb.appendLine(
                    "  alt ${a.altSetting}: $kind ${a.bitResolution}-bit in ${a.subslotBytes}-byte slots, " +
                        "${a.channels} ch, $sync, max packet ${a.maxPacketSize}, feedback endpoint $fb"
                )
            }
            sb.append(askRates(conn, info, d, takeover))
        } catch (e: Exception) {
            sb.appendLine("  could not parse: ${e.message}")
        }
        return sb.toString()
    }

    private class Reply(val code: Int, val data: ByteArray)

    private fun transfer(conn: UsbDeviceConnection, r: UsbControlRequest): Reply {
        val buf = ByteArray(r.length)
        val n = conn.controlTransfer(r.requestType, r.request, r.value, r.index, buf, buf.size, 1000)
        return Reply(n, buf.copyOf(maxOf(n, 0)))
    }

    private fun transferOut(conn: UsbDeviceConnection, r: UsbControlRequest, payload: ByteArray): Int =
        conn.controlTransfer(r.requestType, r.request, r.value, r.index, payload, payload.size, 1000)

    private fun show(r: UsbControlRequest): String =
        "type 0x%02x req 0x%02x value 0x%04x index 0x%04x len %d"
            .format(Locale.US, r.requestType, r.request, r.value, r.index, r.length)

    private inline fun <T> withAudioControlInterface(
        d: UsbDevice,
        info: UsbDacInfo,
        takeover: Boolean,
        block: (conn: UsbDeviceConnection, claimed: Boolean, note: String?) -> T,
    ): T {
        val conn = usb?.openDevice(d) ?: throw IllegalStateException("Could not open USB device")
        var claimedIface: UsbInterface? = null
        var note: String? = null
        try {
            if (takeover) {
                val iface = (0 until d.interfaceCount).map { d.getInterface(it) }
                    .firstOrNull { it.id == info.audioControlInterface }
                if (iface == null) {
                    note = "Audio control interface ${info.audioControlInterface} not found"
                } else if (conn.claimInterface(iface, true)) {
                    claimedIface = iface
                } else {
                    note = "Could not claim interface ${iface.id}"
                }
            }
            return block(conn, claimedIface != null, note)
        } finally {
            claimedIface?.let { conn.releaseAndReattach(it) }
            conn.close()
        }
    }

    private fun performReadHardwareVolume(
        d: UsbDevice,
        takeover: Boolean,
        onComplete: (UsbHardwareVolumeSnapshot?, String) -> Unit,
    ) {
        val conn = usb?.openDevice(d)
        if (conn == null) {
            onComplete(null, "Could not open ${d.productName ?: d.deviceName}.")
            return
        }
        val raw = conn.rawDescriptors
        conn.close()

        val info = try {
            UsbDescriptors.parse(raw)
        } catch (e: Exception) {
            onComplete(null, "Could not understand this DAC: ${e.message}")
            return
        }

        val name = d.productName ?: d.deviceName
        if (!info.hasHardwareVolume && !info.hasHardwareMute) {
            onComplete(
                UsbHardwareVolumeSnapshot(
                    dacInfo = info,
                    deviceName = name,
                    range = null,
                    currentDb = null,
                    muted = false,
                    report = "$name exposes no UAC2 Feature Unit hardware volume or mute.",
                ),
                "$name exposes no UAC2 hardware volume or mute.",
            )
            return
        }

        val sb = StringBuilder("UAC2 Feature Unit query ($name):\n")
        try {
            val snapshot = withAudioControlInterface(d, info, takeover) { ctrlConn, claimed, claimNote ->
                if (claimNote != null) sb.appendLine("  $claimNote")
                val channels = Uac2Control.effectiveVolumeChannels(info)
                val primaryCh = channels.firstOrNull() ?: 0
                var parsedRange: app.dazzit.player.core.Uac2VolumeRange? = null
                var currentDb: Float? = null
                var muted = false

                if (info.hasHardwareVolume) {
                    val headReq = Uac2Control.getVolumeRangeRequest(info, primaryCh, 2)
                    val head = transfer(ctrlConn, headReq)
                    sb.appendLine("  GET_RANGE ch $primaryCh header -> code ${head.code}")
                    if (head.code >= 2) {
                        val totalLen = Uac2Control.volumeRangeResponseLength(head.data)
                        val full = transfer(ctrlConn, Uac2Control.getVolumeRangeRequest(info, primaryCh, totalLen))
                        if (full.code >= totalLen) {
                            val ranges = Uac2Control.parseVolumeRanges(full.data)
                            parsedRange = ranges.firstOrNull()
                            parsedRange?.let { r ->
                                sb.appendLine(
                                    "  volume range: %.2f dB to %.2f dB (step %.3f dB)"
                                        .format(Locale.US, r.minDb, r.maxDb, r.stepDb)
                                )
                            }
                        }
                    }

                    val cur = transfer(ctrlConn, Uac2Control.getCurrentVolumeRequest(info, primaryCh))
                    sb.appendLine("  GET_CUR volume ch $primaryCh -> code ${cur.code}")
                    if (cur.code >= 2) {
                        currentDb = Uac2Control.parseVolumeDb(cur.data)
                        sb.appendLine("  current hardware volume: %.2f dB".format(Locale.US, currentDb))
                    } else if (!takeover && !claimed) {
                        sb.appendLine("  (transfer blocked while Android owns DAC; enable Takeover to force claim)")
                    }
                }

                if (info.hasHardwareMute) {
                    val muteCh = 0
                    val muteReply = transfer(ctrlConn, Uac2Control.getMuteRequest(info, muteCh))
                    sb.appendLine("  GET_CUR mute ch $muteCh -> code ${muteReply.code}")
                    if (muteReply.code >= 1) {
                        muted = muteReply.data[0].toInt() != 0
                        sb.appendLine("  hardware mute: $muted")
                    }
                }

                UsbHardwareVolumeSnapshot(
                    dacInfo = info,
                    deviceName = name,
                    range = parsedRange,
                    currentDb = currentDb,
                    muted = muted,
                    report = sb.toString().trimEnd(),
                )
            }
            onComplete(snapshot, snapshot.report)
        } catch (e: Exception) {
            onComplete(null, "UAC2 hardware volume query failed: ${e.message}")
        }
    }

    private fun performSetHardwareVolume(
        d: UsbDevice,
        gainDb: Float,
        range: app.dazzit.player.core.Uac2VolumeRange?,
        takeover: Boolean,
        onComplete: (Float?, String) -> Unit,
    ) {
        val conn = usb?.openDevice(d)
        if (conn == null) {
            onComplete(null, "Could not open ${d.productName ?: d.deviceName}.")
            return
        }
        val raw = conn.rawDescriptors
        conn.close()

        val info = try {
            UsbDescriptors.parse(raw)
        } catch (e: Exception) {
            onComplete(null, "Could not understand DAC descriptors: ${e.message}")
            return
        }

        try {
            val requests = Uac2Control.setVolumeDbRequests(info, gainDb, range)
            val result = withAudioControlInterface(d, info, takeover) { ctrlConn, _, _ ->
                var allOk = true
                val codes = mutableListOf<Int>()
                for ((req, payload) in requests) {
                    val code = transferOut(ctrlConn, req, payload)
                    codes += code
                    if (code < payload.size) allOk = false
                }
                val appliedDb = Uac2Control.parseVolumeDb(requests.first().second)
                allOk = allOk && requests.all { (req, _) ->
                    val reply = transfer(ctrlConn, Uac2Control.getCurrentVolumeRequest(info, req.value and 255))
                    reply.code == 2 && Uac2Control.parseVolumeDb(reply.data) == appliedDb
                }
                val msg = if (allOk) {
                    "USB hardware volume set to %.2f dB (ch=%d)".format(Locale.US, appliedDb, requests.size)
                } else {
                    "USB volume transfer incomplete (codes=${codes.joinToString()}); try Takeover mode"
                }
                Pair(if (allOk) appliedDb else null, msg)
            }
            onComplete(result.first, result.second)
        } catch (e: Exception) {
            onComplete(null, "Could not set USB hardware volume: ${e.message}")
        }
    }

    private fun performSetHardwareMute(
        d: UsbDevice,
        muted: Boolean,
        takeover: Boolean,
        onComplete: (Boolean?, String) -> Unit,
    ) {
        val conn = usb?.openDevice(d)
        if (conn == null) {
            onComplete(null, "Could not open ${d.productName ?: d.deviceName}.")
            return
        }
        val raw = conn.rawDescriptors
        conn.close()

        val info = try {
            UsbDescriptors.parse(raw)
        } catch (e: Exception) {
            onComplete(null, "Could not understand DAC descriptors: ${e.message}")
            return
        }

        try {
            val requests = Uac2Control.setMuteRequests(info, muted)
            val result = withAudioControlInterface(d, info, takeover) { ctrlConn, _, _ ->
                var allOk = true
                val codes = mutableListOf<Int>()
                for ((req, payload) in requests) {
                    val code = transferOut(ctrlConn, req, payload)
                    codes += code
                    if (code < payload.size) allOk = false
                }
                val read = transfer(ctrlConn, Uac2Control.getMuteRequest(info, 0))
                allOk = allOk && read.code == 1 && (read.data[0].toInt() != 0) == muted
                val msg = if (allOk) {
                    "USB hardware mute ${if (muted) "ON" else "OFF"}"
                } else {
                    "USB mute transfer incomplete (codes=${codes.joinToString()}); try Takeover mode"
                }
                Pair(if (allOk) muted else null, msg)
            }
            onComplete(result.first, result.second)
        } catch (e: Exception) {
            onComplete(null, "Could not toggle USB hardware mute: ${e.message}")
        }
    }

    private fun askRates(conn: UsbDeviceConnection, info: UsbDacInfo, d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder("\nSample rates (questions to the DAC's clock, read-only):\n")
        var claimed: UsbInterface? = null
        try {
            if (takeover) {
                val iface = (0 until d.interfaceCount).map { d.getInterface(it) }
                    .firstOrNull { it.id == info.audioControlInterface }
                if (iface == null) {
                    sb.appendLine("  could not find the audio control interface")
                } else {
                    val ok = conn.claimInterface(iface, true)
                    sb.appendLine("  took over interface ${iface.id} (Android audio driver detached): $ok")
                    if (ok) claimed = iface
                }
            } else {
                sb.appendLine("  (no takeover: Android's audio driver still owns the DAC)")
            }

            val curReq = Uac2Control.getCurrentRateRequest(info)
            val cur = transfer(conn, curReq)
            sb.appendLine("  asked current rate [${show(curReq)}] -> code ${cur.code}")
            if (cur.code >= 4) sb.appendLine("  current rate: ${Uac2Control.parseCurrentRate(cur.data)} Hz")

            val headReq = Uac2Control.getRateRangeRequest(info, 2)
            val head = transfer(conn, headReq)
            sb.appendLine("  asked how many ranges [${show(headReq)}] -> code ${head.code}")
            if (head.code >= 2) {
                val total = Uac2Control.rangeResponseLength(head.data)
                val fullReq = Uac2Control.getRateRangeRequest(info, total)
                val full = transfer(conn, fullReq)
                sb.appendLine("  asked all ranges [${show(fullReq)}] -> code ${full.code}")
                if (full.code >= total) {
                    val ranges = Uac2Control.parseRateRanges(full.data)
                    for (r in ranges) sb.appendLine("  range: ${r.minHz} to ${r.maxHz} Hz, step ${r.stepHz}")
                    val common = Uac2Control.standardRatesIn(ranges)
                    onRatesDiscovered?.invoke(d.deviceId, common)
                    sb.appendLine("  common rates allowed: ${common.joinToString()}")
                    sb.appendLine("  raw range answer: ${full.data.joinToString("") { "%02x".format(Locale.US, it) }}")
                }
            }
        } catch (e: Exception) {
            sb.appendLine("  could not read rates: ${e.message}")
        } finally {
            claimed?.let {
                val released = runCatching { conn.releaseInterface(it) }.getOrDefault(false)
                val reattached = runCatching { uniffi.dazzit_core.reattachUsbDriver(conn.fileDescriptor, it.id.toUByte()) }.getOrDefault(false)
                sb.appendLine("  gave the interface back: $released (driver reattach: $reattached)")
            }
        }
        return sb.toString()
    }
}
