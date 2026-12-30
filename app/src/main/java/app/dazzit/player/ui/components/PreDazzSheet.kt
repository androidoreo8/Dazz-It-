package app.dazzit.player.ui.components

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
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import app.dazzit.player.hardware.releaseAndReattach
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.ui.PreDazzMain
import app.dazzit.player.core.usb.UsbDescriptors
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.hig.rememberPopupCardSurface
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uniffi.dazzit_core.RustCuePreviewEngine

enum class PreDazzRouteKind(val wireValue: String) {
    AAUDIO("aaudio"),
    DIRECT_USB("direct_usb"),
}

data class PreDazzRouteOption(
    val id: String,
    val label: String,
    val subtitle: String,
    val kind: PreDazzRouteKind,
    val deviceId: Int,
    val usbBus: Int = 0,
    val usbAddr: Int = 0,
    val isUsbAudio: Boolean = false,
    val outputType: OutputDeviceType = if (isUsbAudio) OutputDeviceType.USB_DAC else OutputDeviceType.OTHER,
    val needsPermission: Boolean = false,
    val usbDeviceName: String? = null,
)

data class PreDazzStatusSnapshot(
    val state: String,
    val routeCombo: String?,
    val positionMs: Long,
    val durationMs: Long,
    val volume: Float,
    val underruns: Int,
    val lastError: String?,
)

@Serializable
private data class PreDazzStatusWire(
    val state: String = "Stopped",
    @SerialName("route_combo") val routeCombo: String? = null,
    @SerialName("position_ms") val positionMs: ULong = 0uL,
    @SerialName("duration_ms") val durationMs: ULong = 0uL,
    val volume: Float = 1f,
    val underruns: UInt = 0u,
    @SerialName("last_error") val lastError: String? = null,
)

private val preDazzJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

private fun String.normalizedDeviceName() = lowercase().filter { it.isLetterOrDigit() }

private fun deviceNamesOverlap(a: String, b: String): Boolean {
    val left = a.normalizedDeviceName()
    val right = b.normalizedDeviceName()
    return left.isNotEmpty() && right.isNotEmpty() && (left in right || right in left)
}

fun isSamePreDazzRoute(
    main: PreDazzRouteOption,
    cue: PreDazzRouteOption,
    sameUsbHardware: Boolean = false,
): Boolean {
    if (main.kind != cue.kind) {
        val android = if (main.kind == PreDazzRouteKind.AAUDIO) main else cue
        return android.isUsbAudio && (sameUsbHardware || deviceNamesOverlap(main.label, cue.label))
    }
    return when (main.kind) {
        PreDazzRouteKind.AAUDIO -> main.deviceId > 0 && cue.deviceId > 0 && main.deviceId == cue.deviceId
        PreDazzRouteKind.DIRECT_USB -> {
            val sameTopology = main.usbBus > 0 && main.usbAddr > 0 &&
                main.usbBus == cue.usbBus && main.usbAddr == cue.usbAddr
            val sameFd = main.deviceId >= 0 && cue.deviceId >= 0 && main.deviceId == cue.deviceId
            sameTopology || sameFd
        }
    }
}

fun classifyPreDazzCombo(main: PreDazzRouteOption, cue: PreDazzRouteOption): String =
    when (main.kind to cue.kind) {
        PreDazzRouteKind.DIRECT_USB to PreDazzRouteKind.AAUDIO -> "DirectUsbMainAndAaudioCue"
        PreDazzRouteKind.AAUDIO to PreDazzRouteKind.DIRECT_USB -> "AaudioMainAndDirectUsbCue"
        PreDazzRouteKind.AAUDIO to PreDazzRouteKind.AAUDIO -> "DualAaudio"
        else -> "DualDirectUsb"
    }

fun formatPreDazzComboLabel(combo: String?): String =
    when (combo) {
        "DirectUsbMainAndAaudioCue" -> "USB DAC → Android Audio"
        "AaudioMainAndDirectUsbCue" -> "Android Audio → USB DAC"
        "DualAaudio" -> "Dual Android Audio"
        "DualDirectUsb" -> "Dual USB DAC"
        else -> "Dual Output"
    }

private val stoppedCue = PreDazzStatusSnapshot(
    state = "Stopped",
    routeCombo = null,
    positionMs = 0L,
    durationMs = 0L,
    volume = 1f,
    underruns = 0,
    lastError = null,
)

private fun decodeCueStatus(json: String): PreDazzStatusSnapshot? = runCatching {
    val wire = preDazzJson.decodeFromString<PreDazzStatusWire>(json)
    PreDazzStatusSnapshot(
        state = wire.state.ifBlank { "Stopped" },
        routeCombo = wire.routeCombo?.takeIf { it.isNotBlank() },
        positionMs = wire.positionMs.coerceAtMost(Long.MAX_VALUE.toULong()).toLong(),
        durationMs = wire.durationMs.coerceAtMost(Long.MAX_VALUE.toULong()).toLong(),
        volume = wire.volume.coerceIn(0f, 1f),
        underruns = wire.underruns.coerceAtMost(Int.MAX_VALUE.toUInt()).toInt(),
        lastError = wire.lastError?.takeIf { it.isNotBlank() },
    )
}.getOrNull()

fun parsePreDazzStatusJson(json: String): PreDazzStatusSnapshot =
    if (json.isBlank()) stoppedCue
    else decodeCueStatus(json) ?: stoppedCue.copy(lastError = "Cue engine status unavailable")

private fun formatPreDazzTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

private fun parseUsbBusAddr(deviceName: String): Pair<Int, Int> {
    val parts = deviceName.trim().split('/').filter { it.isNotBlank() }
    if (parts.size < 2) return 0 to 0
    val addr = parts.last().toIntOrNull() ?: 0
    val bus = parts[parts.lastIndex - 1].toIntOrNull() ?: 0
    return if (bus in 1..255 && addr in 1..255) bus to addr else 0 to 0
}

private fun audioDeviceLabel(type: Int): String? = when (type) {
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired Headphones"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset"
    AudioDeviceInfo.TYPE_LINE_ANALOG -> "Line Out"
    AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Digital Out"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in Speaker"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth Audio"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio (Android)"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Headset (Android)"
    AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB Accessory"
    else -> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) {
            "Bluetooth LE Audio"
        } else {
            null
        }
    }
}

private fun isUsbAudioDeviceType(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_USB_DEVICE ||
        type == AudioDeviceInfo.TYPE_USB_HEADSET ||
        type == AudioDeviceInfo.TYPE_USB_ACCESSORY

private fun enumeratePreDazzRoutes(context: Context): List<PreDazzRouteOption> {
    val options = mutableListOf<PreDazzRouteOption>()
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.forEach { dev ->
        val label = audioDeviceLabel(dev.type) ?: return@forEach
        val product = dev.productName?.toString()?.trim().orEmpty()
        val usb = isUsbAudioDeviceType(dev.type)
        val subtitle = buildString {
            if (product.isNotBlank() && !product.equals(label, ignoreCase = true)) {
                append(product)
                append(" · ")
            }
            append("Android Audio")
        }
        options += PreDazzRouteOption(
            id = "aaudio:${dev.id}:${dev.type}",
            label = if (usb && product.isNotBlank()) product else label,
            subtitle = subtitle,
            kind = PreDazzRouteKind.AAUDIO,
            deviceId = dev.id,
            isUsbAudio = usb,
            outputType = when {
                usb -> OutputDeviceType.USB_DAC
                dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputDeviceType.SPEAKER
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER -> OutputDeviceType.BLUETOOTH
                dev.type == AudioDeviceInfo.TYPE_LINE_DIGITAL -> OutputDeviceType.OTHER
                else -> OutputDeviceType.HEADSET
            },
        )
    }

    val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    usbManager?.deviceList?.values?.forEach { device ->
        val hasAudioClass = device.deviceClass == UsbConstants.USB_CLASS_AUDIO ||
            (0 until device.interfaceCount).any { idx ->
                device.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_AUDIO
            }
        if (!hasAudioClass) return@forEach
        val (bus, addr) = parseUsbBusAddr(device.deviceName)
        val hasPermission = runCatching { usbManager.hasPermission(device) }.getOrDefault(false)
        val product = runCatching { device.productName?.trim().orEmpty() }.getOrDefault("")
        val manufacturer = runCatching { device.manufacturerName?.trim().orEmpty() }.getOrDefault("")
        val label = listOf(manufacturer, product).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { "USB Audio DAC" }
        val subtitle = buildString {
            append("Direct USB")
            if (bus > 0 && addr > 0) append(" · Bus $bus/$addr")
            if (!hasPermission) append(" · Permission needed")
        }
        options += PreDazzRouteOption(
            id = "usb:$bus:$addr:${device.vendorId}:${device.productId}",
            label = label,
            subtitle = subtitle,
            kind = PreDazzRouteKind.DIRECT_USB,
            deviceId = -1,
            usbBus = bus,
            usbAddr = addr,
            isUsbAudio = true,
            needsPermission = !hasPermission,
            usbDeviceName = device.deviceName,
        )
    }

    return options
}

internal fun resolveMainRoute(
    routes: List<PreDazzRouteOption>,
    live: PreDazzMain,
): PreDazzRouteOption = routes.singleOrNull {
    if (live.usbPath != null) {
        it.kind == PreDazzRouteKind.DIRECT_USB && it.usbDeviceName == live.usbPath &&
            it.usbBus in 1..255 && it.usbAddr in 1..255
    } else {
        it.kind == PreDazzRouteKind.AAUDIO && it.deviceId > 0 && it.deviceId == live.androidId
    }
} ?: PreDazzRouteOption(
    id = "main:unknown",
    label = "Waiting for Main",
    subtitle = "Start playback to confirm the output",
    kind = PreDazzRouteKind.AAUDIO,
    deviceId = -1,
)

internal fun isSameOrAmbiguousPreDazzCue(
    main: PreDazzRouteOption,
    cue: PreDazzRouteOption,
    routes: List<PreDazzRouteOption>,
): Boolean {
    if (main.deviceId <= 0 && (main.kind == PreDazzRouteKind.AAUDIO || main.usbBus <= 0 || main.usbAddr <= 0)) {
        // An unknown Main cannot rule out any device of its type.
        if (main.outputType == OutputDeviceType.OTHER || main.outputType == cue.outputType) return true
    }
    if (main.kind != cue.kind && main.isUsbAudio && cue.isUsbAudio) {
        val dacs = routes.filter { it.kind == PreDazzRouteKind.DIRECT_USB }
        if (isSamePreDazzRoute(main, cue, sameUsbHardware = dacs.size <= 1)) return true
        // A generic Android label cannot prove the two USB stacks target different DACs.
        val android = if (main.kind == PreDazzRouteKind.AAUDIO) main else cue
        val direct = if (main.kind == PreDazzRouteKind.DIRECT_USB) main else cue
        val matched = dacs.singleOrNull { deviceNamesOverlap(it.label, android.label) } ?: return true
        return isSamePreDazzRoute(direct, matched)
    }
    return isSamePreDazzRoute(main, cue)
}

internal fun canUsePreDazzCue(
    main: PreDazzRouteOption,
    cue: PreDazzRouteOption,
    routes: List<PreDazzRouteOption>,
): Boolean {
    if (routes.singleOrNull { it.id == main.id } != main || routes.singleOrNull { it.id == cue.id } != cue) return false
    when (cue.kind) {
        PreDazzRouteKind.AAUDIO -> if (cue.deviceId <= 0) return false
        PreDazzRouteKind.DIRECT_USB -> if (cue.usbBus !in 1..255 || cue.usbAddr !in 1..255 || cue.needsPermission) return false
    }
    return !isSameOrAmbiguousPreDazzCue(main, cue, routes)
}

private data class OpenUsbCue(
    val connection: UsbDeviceConnection,
    val claimedInterfaces: List<UsbInterface>,
    val rawDescriptors: ByteArray,
)

private fun findUsbDeviceForOption(usbManager: UsbManager, option: PreDazzRouteOption): UsbDevice? {
    option.usbDeviceName?.let { name -> usbManager.deviceList[name] }?.let { return it }
    if (option.usbBus <= 0 || option.usbAddr <= 0) return null
    return usbManager.deviceList.values.firstOrNull { device ->
        val hasAudioClass = device.deviceClass == UsbConstants.USB_CLASS_AUDIO ||
            (0 until device.interfaceCount).any { idx ->
                device.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_AUDIO
            }
        hasAudioClass && parseUsbBusAddr(device.deviceName) == (option.usbBus to option.usbAddr)
    }
}

private fun openDirectUsbCue(context: Context, option: PreDazzRouteOption): OpenUsbCue {
    val manager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        ?: error("USB host unavailable")
    val device = findUsbDeviceForOption(manager, option)
        ?: error("USB DAC disconnected")
    if (!manager.hasPermission(device)) {
        error("USB permission required")
    }
    val conn = manager.openDevice(device)
        ?: error("Unable to open USB DAC")
    val claimed = mutableListOf<UsbInterface>()
    var handedOff = false
    try {
        val raw = conn.rawDescriptors
        if (raw == null || raw.isEmpty()) error("Could not read USB descriptors")
        val info = UsbDescriptors.parse(raw)
        val ifaceIds = (info.altSettings.map { it.interfaceNumber } + info.audioControlInterface).toSet()
        for (id in ifaceIds) {
            val iface = (0 until device.interfaceCount)
                .map { device.getInterface(it) }
                .firstOrNull { it.id == id }
                ?: error("Missing USB interface $id")
            if (!conn.claimInterface(iface, true)) {
                error("USB DAC busy")
            }
            claimed.add(iface)
        }

        handedOff = true
        return OpenUsbCue(
            connection = conn,
            claimedInterfaces = claimed.toList(),
            rawDescriptors = raw,
        )
    } finally {
        if (!handedOff) {
            claimed.asReversed().forEach { iface ->
                conn.releaseAndReattach(iface)
            }
            runCatching { conn.close() }
        }
    }
}

private fun requestPreDazzUsbPermission(
    context: Context,
    option: PreDazzRouteOption,
    permissionAction: String,
): String? {
    val manager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        ?: return "USB host unavailable"
    val device = findUsbDeviceForOption(manager, option)
        ?: return "USB DAC disconnected"
    val intent = Intent(permissionAction).setPackage(context.packageName)
        .putExtra("requestedDevice", device.deviceName)
    val pendingIntent = PendingIntent.getBroadcast(
        context,
        option.id.hashCode(),
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return runCatching { manager.requestPermission(device, pendingIntent) }
        .exceptionOrNull()
        ?.message
        ?.ifBlank { "Could not request USB permission" }
}

@Suppress("DEPRECATION")
private fun resolveReadableCueSource(context: Context, uri: Uri): Pair<String, ParcelFileDescriptor?>? {
    fun readable(path: String?) = path?.takeIf {
        it.isNotBlank() && runCatching { File(it).canRead() }.getOrDefault(false)
    }
    return when (uri.scheme?.lowercase()) {
        null, "", "file" -> readable(uri.path)?.let { it to null }
        "content" -> {
            val resolver = context.contentResolver
            val data = MediaStore.Audio.Media.DATA
            val path = runCatching {
                resolver.query(uri, arrayOf(data), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(data)) else null
                }
            }.getOrNull()
            readable(path)?.let { return it to null }
            runCatching {
                resolver.openFileDescriptor(uri, "r")?.let { pfd -> "/proc/self/fd/${pfd.fd}" to pfd }
            }.getOrNull()
        }
        else -> null
    }
}

private fun routeIcon(option: PreDazzRouteOption): ImageVector = when {
    option.isUsbAudio -> Icons.Default.Usb
    option.label.contains("Bluetooth", ignoreCase = true) -> Icons.Default.BluetoothAudio
    option.label.contains("Speaker", ignoreCase = true) -> Icons.Default.Speaker
    else -> Icons.Default.Headphones
}

/** All commands, including polling and disposal, run on the same serial IO dispatcher. */
private class PreDazzController(val readMain: () -> PreDazzMain) {
    private var engine: RustCuePreviewEngine? = null
    private var pfd: ParcelFileDescriptor? = null
    private var activeUsbConnection: UsbDeviceConnection? = null
    private var activeUsbClaimedInterfaces: List<UsbInterface> = emptyList()
    var available by mutableStateOf(false)
        private set
    var routes by mutableStateOf<List<PreDazzRouteOption>>(emptyList())
        private set
    var main by mutableStateOf(resolveMainRoute(emptyList(), PreDazzMain()))
        private set
    var cue by mutableStateOf<PreDazzRouteOption?>(null)
        private set
    var selectedTrack by mutableStateOf<LibraryTrack?>(null)
        private set
    var status by mutableStateOf(stoppedCue)
        private set
    var banner by mutableStateOf<String?>(null)
        private set
    var pollError by mutableStateOf<String?>(null)
        private set

    fun initialize() {
        engine = runCatching { RustCuePreviewEngine() }.getOrNull()
        available = engine != null
        if (!available) banner = "Cue engine unavailable in this build"
    }

    private fun closePfd() {
        runCatching { pfd?.close() }
        pfd = null
    }

    private fun releaseUsb() {
        val conn = activeUsbConnection
        val claimed = activeUsbClaimedInterfaces
        activeUsbConnection = null
        activeUsbClaimedInterfaces = emptyList()
        if (conn != null) {
            claimed.asReversed().forEach { iface ->
                conn.releaseAndReattach(iface)
            }
            runCatching { conn.close() }
        }
    }

    fun dispose() {
        try {
            runCatching { engine?.stop() }
        } finally {
            releaseUsb()
            closePfd()
            runCatching { engine?.close() }
            engine = null
        }
    }

    private fun stopAndRelease() {
        try {
            engine?.stop()
        } finally {
            releaseUsb()
            closePfd()
        }
        status = stoppedCue
        pollError = null
    }

    fun refreshRoutes(context: Context, removedPorts: Set<Int> = emptySet(), detachedUsb: String? = null) {
        // A removal callback wins over a lagging device list. A later scan can
        // offer a reconnected port again but cannot restart the old preview.
        val result = runCatching {
            enumeratePreDazzRoutes(context).filterNot {
                (it.kind == PreDazzRouteKind.AAUDIO && it.deviceId in removedPorts) ||
                    (detachedUsb != null && it.usbDeviceName == detachedUsb)
            }
        }
        val next = result.getOrDefault(emptyList())
        val nextMain = resolveMainRoute(next, runCatching { readMain() }.getOrDefault(PreDazzMain()))
        val compatible = next.filter { canUsePreDazzCue(nextMain, it, next) }
        val nextCue = if (main.id == "main:unknown" && nextMain.id != "main:unknown") {
            compatible.firstOrNull()
        } else {
            compatible.firstOrNull { it.id == cue?.id }
        }
        if (main != nextMain || cue != nextCue) {
            val stopped = stop()
            main = nextMain
            cue = if (stopped) nextCue else null
        }
        routes = next
        result.exceptionOrNull()?.let { banner = it.detail("Could not check audio outputs") }
    }

    fun selectCue(option: PreDazzRouteOption) {
        if (option == cue || option !in routes || !canUsePreDazzCue(main, option, routes)) return
        if (stop()) cue = option
    }

    private fun Throwable.detail(fallback: String) =
        message?.removePrefix("msg=")?.takeIf { it.isNotBlank() } ?: cause?.message ?: fallback

    fun poll() {
        val active = engine ?: return
        runCatching {
            status = decodeCueStatus(active.statusJson()) ?: error("Cue engine status unavailable")
            if (status.state == "Stopped" && (activeUsbConnection != null || pfd != null)) {
                val ended = status
                stopAndRelease()
                status = ended
            }
            pollError = null
        }.onFailure { pollError = it.detail("Cue engine status unavailable") }
    }

    private fun command(fallback: String, action: RustCuePreviewEngine.() -> Unit) {
        val active = engine ?: return
        val failure = runCatching { active.action() }.exceptionOrNull()
        poll()
        banner = failure?.detail(fallback)
    }

    fun stop(): Boolean = runCatching {
        stopAndRelease()
        if (available) banner = null
    }.onFailure {
        poll()
        banner = it.detail("Stop failed")
    }.isSuccess

    private fun RustCuePreviewEngine.loadTrack(
        path: String,
        main: PreDazzRouteOption,
        cue: PreDazzRouteOption,
        cueUsbDescriptors: ByteArray,
    ) = load(
        path = path,
        mainKind = main.kind.wireValue,
        mainDeviceId = main.deviceId,
        mainUsbBus = main.usbBus.coerceIn(0, 255).toUByte(),
        mainUsbAddr = main.usbAddr.coerceIn(0, 255).toUByte(),
        cueKind = cue.kind.wireValue,
        cueDeviceId = cue.deviceId,
        cueUsbBus = cue.usbBus.coerceIn(0, 255).toUByte(),
        cueUsbAddr = cue.usbAddr.coerceIn(0, 255).toUByte(),
        cueUsbDescriptors = cueUsbDescriptors,
    )

    fun showBanner(message: String?) {
        banner = message
    }

    fun loadAndPlay(context: Context, track: LibraryTrack, volume: Float) {
        refreshRoutes(context)
        val output = cue
        if (output == null || !canUsePreDazzCue(main, output, routes)) {
            banner = "Choose a different output for Cue"
            return
        }
        command("Failed to start cue preview") {
            stopAndRelease()
            selectedTrack = track
            val source = track.uri?.let { resolveReadableCueSource(context, it) }
                ?: error("Could not open local file for PreDazz preview")
            pfd = source.second
            try {
                val usbCue = if (output.kind == PreDazzRouteKind.DIRECT_USB) {
                    openDirectUsbCue(context, output).also {
                        activeUsbConnection = it.connection
                        activeUsbClaimedInterfaces = it.claimedInterfaces
                    }
                } else {
                    null
                }
                val resolvedCue = if (usbCue != null) {
                    output.copy(deviceId = usbCue.connection.fileDescriptor)
                } else {
                    output
                }
                loadTrack(
                    path = source.first,
                    main = main,
                    cue = resolvedCue,
                    cueUsbDescriptors = usbCue?.rawDescriptors ?: ByteArray(0),
                )
                setVolume(volume)
                // Claiming USB can itself change Android's routing.
                val live = enumeratePreDazzRoutes(context)
                check(resolveMainRoute(live, readMain()) == main && canUsePreDazzCue(main, output, live)) {
                    "Audio output changed"
                }
                play()
            } catch (failure: Throwable) {
                // Preserve the original failure if the engine also fails to stop.
                runCatching { stopAndRelease() }
                throw failure
            }
        }
    }

    fun toggle(context: Context, volume: Float) {
        val previous = main
        refreshRoutes(context)
        if (previous != main) return
        when (status.state) {
            "Playing" -> command("Pause failed") { pause() }
            "Paused" -> command("Play failed") { play() }
            else -> selectedTrack?.let { loadAndPlay(context, it, volume) }
        }
    }

    fun seek(targetMs: Long) {
        if (status.state != "Stopped") command("Seek failed") {
            seekMs(targetMs.coerceAtLeast(0L).toULong())
        }
    }

    fun volume(value: Float) {
        runCatching { engine?.setVolume(value) }.onFailure { banner = it.detail("Volume change failed") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreDazzSheet(
    localTracks: List<LibraryTrack>,
    readMain: () -> PreDazzMain,
    mainStopped: Boolean,
    mainOutputsIdle: () -> Boolean,
    onPlayNext: (LibraryTrack) -> Unit,
    onAddToQueue: (LibraryTrack) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = rememberHigColors()
    val isDark = colors.isDark
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    val io = remember { Dispatchers.IO.limitedParallelism(1) }
    val scope = rememberCoroutineScope()
    val controller = remember { PreDazzController(readMain) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var refreshNonce by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableLongStateOf(0L) }
    var cueVolume by remember { mutableFloatStateOf(0.85f) }

    val permissionAction = remember(context.packageName) { "${context.packageName}.PREDAZZ_USB_PERMISSION" }

    DisposableEffect(context, permissionAction) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(recvContext: Context?, intent: Intent?) {
                if (intent == null) return
                if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED ||
                    intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                    val detached = if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                        IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)?.deviceName
                    } else null
                    scope.launch(io) { controller.refreshRoutes(context, detachedUsb = detached) }
                    return
                }
                if (intent.action != permissionAction) return
                val path = intent.getStringExtra("requestedDevice") ?: return
                val manager = context.getSystemService(UsbManager::class.java) ?: return
                val device = manager.deviceList[path]
                refreshNonce++
                scope.launch(io) {
                    controller.showBanner(when {
                        device == null -> "USB DAC disconnected"
                        manager.hasPermission(device) -> null
                        else -> "USB permission denied"
                    })
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(permissionAction).apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val manager = context.getSystemService(AudioManager::class.java)
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (addedDevices.any { it.isSink }) scope.launch(io) { controller.refreshRoutes(context) }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                val removed = removedDevices.filter { it.isSink }.mapTo(mutableSetOf()) { it.id }
                if (removed.isNotEmpty()) scope.launch(io) { controller.refreshRoutes(context, removedPorts = removed) }
            }
        }
        runCatching { manager?.registerAudioDeviceCallback(callback, null) }
        onDispose {
            runCatching { manager?.unregisterAudioDeviceCallback(callback) }
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) scope.launch(io) { controller.stop() }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        scope.launch(io) { controller.initialize() }
        onDispose {
            CoroutineScope(io).launch { controller.dispose() }
        }
    }

    LaunchedEffect(refreshNonce, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(io) {
                controller.refreshRoutes(context)
                while (true) {
                    val waitMs = if (controller.status.state != "Stopped") 300L else 1_500L
                    delay(waitMs)
                    controller.refreshRoutes(context)
                }
            }
        }
    }

    val routes = controller.routes
    val cueRoutes = remember(routes) {
        routes.filter {
            (it.kind == PreDazzRouteKind.AAUDIO && it.deviceId > 0) ||
                (it.kind == PreDazzRouteKind.DIRECT_USB && it.usbBus > 0 && it.usbAddr > 0)
        }
    }
    val mainRoute = controller.main
    val cueRoute = controller.cue
    val comboWire = cueRoute?.let { classifyPreDazzCombo(mainRoute, it) }
    val selectedTrack = controller.selectedTrack
    val status = controller.status
    val localBanner = controller.banner ?: controller.pollError
    var probing by remember { mutableStateOf(false) }
    val canPlay = controller.available && cueRoute != null && !probing
    val active = status.state != "Stopped" || controller.pollError != null

    val playableLocalTracks = remember(localTracks) {
        localTracks.filter { track ->
            val uri = track.uri ?: return@filter false
            if (track.isReferenceTone) return@filter false
            // Apply the same offline restrictions to raw paths as to file:// sources.
            if (uri.scheme.isNullOrEmpty()) {
                track.copy(uri = uri.buildUpon().scheme("file").build()).canPlayOffline()
            } else {
                track.canPlayOffline()
            }
        }
    }
    val filteredTracks = remember(playableLocalTracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) playableLocalTracks.take(40)
        else playableLocalTracks.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }.take(40)
    }

    val shouldPoll = status.state != "Stopped" || controller.pollError != null
    LaunchedEffect(lifecycle, shouldPoll) {
        if (!shouldPoll) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(300L)
                withContext(io) { controller.poll() }
            }
        }
    }

    val cardShape = remember { ContinuousRoundedShape(HigRadius.group) }

    HigSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("predazz_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PreDazz",
                        style = HigType.title2.copy(fontWeight = FontWeight.Bold),
                        color = onSurface,
                    )
                    Text(
                        text = "Pre-listen on a second output before queuing",
                        style = HigType.caption1,
                        color = onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { refreshNonce++ },
                        modifier = Modifier.size(HigSpacing.minTouch),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh outputs",
                            tint = onSurface,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(HigSpacing.minTouch),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close PreDazz",
                            tint = onSurface,
                        )
                    }
                }
            }

            if (app.dazzit.player.BuildConfig.DUAL_DAZZ_LAB && Build.VERSION.SDK_INT >= 36) {
                DualDazzLab(
                    idle = mainStopped && !active && controller.available && mainRoute.deviceId <= 0 &&
                        mainRoute.kind == PreDazzRouteKind.AAUDIO,
                    mainOutputsIdle = mainOutputsIdle,
                    running = probing,
                    setRunning = { probing = it },
                )
            }

            // Main Output Card + Combo Pill
            val (mainBg, mainBorder) = rememberPopupCardSurface(
                selected = false,
                fallback = colors.secondaryGroupedBackground,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(mainBg, cardShape)
                    .then(
                        if (mainBorder != null) Modifier.border(BorderStroke(0.5.dp, mainBorder), cardShape)
                        else Modifier,
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "ACTIVE MAIN OUTPUT",
                        style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                        color = onSurfaceVariant,
                    )
                    if (comboWire != null) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(primary.copy(alpha = if (isDark) 0.20f else 0.14f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = formatPreDazzComboLabel(comboWire),
                                style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                                color = primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = routeIcon(mainRoute),
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mainRoute.label,
                            style = HigType.subheadline.copy(fontWeight = FontWeight.SemiBold),
                            color = onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = mainRoute.subtitle,
                            style = HigType.caption1,
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (mainRoute.id == "main:unknown") {
                Text(
                    text = "Start Main playback before choosing Cue",
                    style = HigType.caption1,
                    color = colors.systemRed,
                )
            }

            // Cue Output selector (AAudio and Direct USB outputs)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CUE OUTPUT",
                    style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                    color = onSurfaceVariant,
                )
                if (cueRoutes.isEmpty()) {
                    val (emptyBg, emptyBorder) = rememberPopupCardSurface(
                        selected = false,
                        fallback = colors.secondaryGroupedBackground,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(emptyBg, cardShape)
                            .then(
                                if (emptyBorder != null) Modifier.border(BorderStroke(0.5.dp, emptyBorder), cardShape)
                                else Modifier,
                            )
                            .padding(14.dp),
                    ) {
                        Text(
                            text = "No compatible Cue outputs detected. Tap Refresh.",
                            style = HigType.subheadline,
                            color = onSurfaceVariant,
                        )
                    }
                } else {
                    cueRoutes.forEach { option ->
                        key(option.id) {
                            val selected = option == cueRoute
                            val sameOrAmbiguous = isSameOrAmbiguousPreDazzCue(mainRoute, option, routes)
                            val needsUsbPermission =
                                option.kind == PreDazzRouteKind.DIRECT_USB && option.needsPermission && !sameOrAmbiguous
                            val blocked = !canUsePreDazzCue(mainRoute, option, routes)
                            val (rowBg, rowBorder) = rememberPopupCardSurface(
                                selected = selected,
                                fallback = if (selected) primary.copy(alpha = 0.14f) else colors.secondaryGroupedBackground,
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(cardShape)
                                    .background(rowBg, cardShape)
                                    .then(
                                        if (selected) Modifier.border(BorderStroke(1.dp, primary.copy(alpha = 0.6f)), cardShape)
                                        else if (rowBorder != null) Modifier.border(BorderStroke(0.5.dp, rowBorder), cardShape)
                                        else Modifier,
                                    )
                                    .clickable(enabled = !blocked && !selected) {
                                        scope.launch(io) { controller.selectCue(option) }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = HigSpacing.minTouch - 20.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = routeIcon(option),
                                        contentDescription = null,
                                        tint = if (selected) primary else onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = option.label,
                                            style = HigType.subheadline.copy(fontWeight = FontWeight.Medium),
                                            color = onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (sameOrAmbiguous) "Same as Main or unverified" else option.subtitle,
                                            style = HigType.caption1,
                                            color = if (sameOrAmbiguous) colors.systemRed else onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected cue output",
                                            tint = primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                if (needsUsbPermission) {
                                    HigButton(
                                        text = "Grant USB Permission",
                                        onClick = {
                                            val err = requestPreDazzUsbPermission(context, option, permissionAction)
                                            if (err != null) {
                                                scope.launch(io) { controller.showBanner(err) }
                                            }
                                        },
                                        style = HigButtonStyle.Tinted,
                                        size = HigButtonSize.Small,
                                        leadingIcon = Icons.Default.Usb,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Cue Deck Card
            val (deckBg, deckBorder) = rememberPopupCardSurface(
                selected = false,
                fallback = colors.secondaryGroupedBackground,
            )
            val durationMs = (status.durationMs.takeIf { active && it > 0L } ?: selectedTrack?.durationMs ?: 0L)
                .coerceAtLeast(1L)
            val displayPosMs = if (isScrubbing) scrubMs else status.positionMs.coerceIn(0L, durationMs)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(deckBg, cardShape)
                    .then(
                        if (deckBorder != null) Modifier.border(BorderStroke(0.5.dp, deckBorder), cardShape)
                        else Modifier,
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "CUE DECK",
                    style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                    color = onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = selectedTrack?.title ?: "No track selected",
                        style = HigType.headline,
                        color = onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = selectedTrack?.artist?.ifBlank { "Local Library" } ?: "Pick a local track below",
                        style = HigType.caption1,
                        color = onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Position scrubber
                Column {
                    HigSlider(
                        value = (displayPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { frac ->
                            isScrubbing = true
                            scrubMs = (frac * durationMs).toLong()
                        },
                        onValueChangeFinished = {
                            val target = scrubMs
                            isScrubbing = false
                            scope.launch(io) { controller.seek(target) }
                        },
                        enabled = canPlay && status.state != "Stopped",
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatPreDazzTime(displayPosMs),
                            style = HigType.caption2,
                            color = onSurfaceVariant,
                        )
                        Text(
                            text = if (selectedTrack != null) formatPreDazzTime(durationMs) else "0:00",
                            style = HigType.caption2,
                            color = onSurfaceVariant,
                        )
                    }
                }

                // Transport controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HigButton(
                        text = if (status.state == "Playing") "Pause" else "Play Cue",
                        onClick = { scope.launch(io) { controller.toggle(context, cueVolume) } },
                        style = HigButtonStyle.Filled,
                        size = HigButtonSize.Medium,
                        leadingIcon = if (status.state == "Playing") Icons.Default.Pause else Icons.Default.PlayArrow,
                        enabled = selectedTrack != null && canPlay,
                        modifier = Modifier.weight(1f),
                    )
                    HigButton(
                        text = "Stop",
                        onClick = { scope.launch(io) { controller.stop() } },
                        style = HigButtonStyle.Gray,
                        size = HigButtonSize.Medium,
                        leadingIcon = Icons.Default.Stop,
                        enabled = active && controller.available,
                    )
                }

                // Cue Volume
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Cue Vol",
                        style = HigType.caption1,
                        color = onSurfaceVariant,
                        modifier = Modifier.width(52.dp),
                    )
                    HigSlider(
                        value = cueVolume,
                        onValueChange = { vol ->
                            cueVolume = vol.coerceIn(0f, 1f)
                            scope.launch(io) { controller.volume(cueVolume) }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "Cue volume" },
                    )
                    Text(
                        text = "${(cueVolume * 100).toInt()}%",
                        style = HigType.caption2,
                        color = onSurfaceVariant,
                        modifier = Modifier.width(34.dp),
                    )
                }

                // Queue actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HigButton(
                        text = "Up Next",
                        onClick = { selectedTrack?.let(onPlayNext) },
                        style = HigButtonStyle.Tinted,
                        size = HigButtonSize.Small,
                        enabled = selectedTrack != null,
                        modifier = Modifier.weight(1f),
                    )
                    HigButton(
                        text = "Add to Queue",
                        onClick = { selectedTrack?.let(onAddToQueue) },
                        style = HigButtonStyle.Gray,
                        size = HigButtonSize.Small,
                        leadingIcon = Icons.AutoMirrored.Outlined.QueueMusic,
                        enabled = selectedTrack != null,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Honest status / error banner (never claims Bit-Perfect)
                val bannerText = localBanner ?: status.lastError ?: when {
                    status.state == "Playing" -> "Cue preview playing · ${status.underruns} underruns"
                    status.state == "Paused" -> "Cue preview paused"
                    cueRoute == null -> "Choose a different output for Cue"
                    else -> "Main playback is unaffected"
                }
                val isError = localBanner != null || status.lastError != null
                Text(
                    text = bannerText,
                    style = HigType.caption1,
                    color = if (isError) colors.systemRed else onSurfaceVariant,
                )
            }

            // Local Track Picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "LOCAL TRACKS",
                    style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                    color = onSurfaceVariant,
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search local tracks") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                        )
                    },
                    singleLine = true,
                    shape = cardShape,
                )
                if (filteredTracks.isEmpty()) {
                    Text(
                        text = "No matching local tracks.",
                        style = HigType.subheadline,
                        color = onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        filteredTracks.forEach { track ->
                            key(track.id) {
                                val isSelected = track.id == selectedTrack?.id
                                val (itemBg, itemBorder) = rememberPopupCardSurface(
                                    selected = isSelected,
                                    fallback = if (isSelected) primary.copy(alpha = 0.14f) else colors.secondaryGroupedBackground,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = HigSpacing.minTouch)
                                        .clip(cardShape)
                                        .background(itemBg, cardShape)
                                        .then(
                                            if (itemBorder != null) Modifier.border(BorderStroke(0.5.dp, itemBorder), cardShape)
                                            else Modifier,
                                        )
                                        .clickable(enabled = canPlay) {
                                            scope.launch(io) { controller.loadAndPlay(context, track, cueVolume) }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = HigType.subheadline.copy(fontWeight = FontWeight.Medium),
                                            color = onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = listOf(track.artist, track.album)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · ")
                                                .ifBlank { "Local file" },
                                            style = HigType.caption1,
                                            color = onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = formatPreDazzTime(track.durationMs),
                                        style = HigType.caption2,
                                        color = if (isSelected) primary else onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
