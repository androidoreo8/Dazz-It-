package app.dazzit.player.hardware

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import java.util.concurrent.Executors

enum class OutputEndpointKind(val label: String) {
    USB_DAC("USB DAC"),
    BLUETOOTH("Bluetooth"),
    WIRED("Wired"),
    SPEAKER("Speaker"),
    CAST("Wireless / Cast"),
    OTHER("Audio Output"),
}

data class AudioOutputEndpoint(
    val id: Int,
    val name: String,
    val kind: OutputEndpointKind,
    val sampleRatesHz: List<Int>,
    val isActive: Boolean,
    val isUsbDac: Boolean,
)

data class CastRouteInfo(
    val id: String,
    val name: String,
    val description: String,
    val isSelected: Boolean,
    val volume: Int,
    val maxVolume: Int,
    val isSystemRoute: Boolean,
)

/**
 * Enumerates live Android audio output endpoints and wireless Cast / MediaRouter2 routes,
 * and opens Android's native Media Output Switcher or Cast picker cleanly.
 */
class AudioOutputController(private val context: Context) {

    fun listOutputEndpoints(preferredDeviceId: Int? = null): List<AudioOutputEndpoint> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return emptyList()
        val rawDevices = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
            ?: return emptyList()
        val activeId = DapDirectOutput.routedDevice()?.id ?: preferredDeviceId
        val wiredCount = rawDevices.count { isWiredPort(it.type) }
        val mapped = rawDevices.mapNotNull { info ->
            val kind = classifyDeviceType(info.type) ?: return@mapNotNull null
            val displayName = info.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: defaultNameForType(info.type, kind)
            val isUsb = kind == OutputEndpointKind.USB_DAC
            val rates = info.sampleRates?.toList()?.filter { it > 0 }?.sorted().orEmpty()
            AudioOutputEndpoint(
                id = info.id,
                name = if (kind == OutputEndpointKind.WIRED && wiredCount > 1) {
                    val label = when (info.type) {
                        AudioDeviceInfo.TYPE_LINE_ANALOG -> "Analog"
                        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Digital"
                        AudioDeviceInfo.TYPE_AUX_LINE -> "Aux"
                        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Headset"
                        else -> "Headphones"
                    }
                    "$label #${info.id} - $displayName"
                } else displayName,
                kind = kind,
                sampleRatesHz = rates,
                isActive = info.id == activeId,
                isUsbDac = isUsb,
            )
        }
        if (mapped.isEmpty()) return emptyList()
        return mapped.sortedWith(
            compareBy<AudioOutputEndpoint> {
                when (it.kind) {
                    OutputEndpointKind.USB_DAC -> 0
                    OutputEndpointKind.WIRED -> 1
                    OutputEndpointKind.BLUETOOTH -> 2
                    OutputEndpointKind.CAST -> 3
                    OutputEndpointKind.SPEAKER -> 4
                    OutputEndpointKind.OTHER -> 5
                }
            }.thenBy { it.name.lowercase() },
        )
    }

    fun selectOutputEndpoint(deviceId: Int): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val device = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == deviceId }
        }.getOrNull() ?: return false
        if (isWiredPort(device.type) || device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
            return DapDirectOutput.selectPort(context, device)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { am.setCommunicationDevice(device) }.getOrDefault(false)
        } else {
            @Suppress("DEPRECATION")
            when (device.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                    am.isSpeakerphoneOn = true
                    true
                }
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> {
                    am.isSpeakerphoneOn = false
                    am.startBluetoothSco()
                    true
                }
                else -> {
                    am.isSpeakerphoneOn = false
                    true
                }
            }
        }
    }

    fun listCastRoutes(): List<CastRouteInfo> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val router2 = runCatching { MediaRouter2.getInstance(context) }.getOrNull()
            if (router2 != null) {
                val activeIds = runCatching {
                    router2.systemController.selectedRoutes.map { it.id }.toSet()
                }.getOrDefault(emptySet())
                val routes = runCatching { router2.routes }.getOrDefault(emptyList())
                if (routes.isNotEmpty()) {
                    return routes.map { r ->
                        CastRouteInfo(
                            id = r.id,
                            name = r.name.toString().ifBlank { "Wireless Route" },
                            description = r.description?.toString()?.takeIf { it.isNotBlank() }
                                ?: if (r.isSystemRoute) "System Audio Route" else "Cast / Wireless Receiver",
                            isSelected = r.id in activeIds,
                            volume = r.volume,
                            maxVolume = r.volumeMax.coerceAtLeast(1),
                            isSystemRoute = r.isSystemRoute,
                        )
                    }.sortedBy { it.isSystemRoute }
                }
            }
        }
        @Suppress("DEPRECATION")
        val legacy = runCatching {
            context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
        }.getOrNull() ?: return emptyList()
        @Suppress("DEPRECATION")
        val selected = legacy.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
        @Suppress("DEPRECATION")
        return (0 until legacy.routeCount).mapNotNull { idx ->
            val info = runCatching { legacy.getRouteAt(idx) }.getOrNull() ?: return@mapNotNull null
            CastRouteInfo(
                id = "legacy_$idx:${info.name}",
                name = info.name?.toString().orEmpty().ifBlank { "Audio Route" },
                description = info.description?.toString().orEmpty().ifBlank { "Wireless Audio Route" },
                isSelected = selected != null && selected.name == info.name,
                volume = info.volume,
                maxVolume = info.volumeMax.coerceAtLeast(1),
                isSystemRoute = info == legacy.defaultRoute,
            )
        }
    }

    fun selectCastRoute(routeId: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val router2 = runCatching { MediaRouter2.getInstance(context) }.getOrNull()
            val target: MediaRoute2Info? = router2?.routes?.firstOrNull { it.id == routeId }
            if (router2 != null && target != null) {
                return runCatching {
                    router2.transferTo(target)
                    true
                }.getOrDefault(false)
            }
        }
        return false
    }

    fun disconnectCastToPhone(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val router2 = runCatching { MediaRouter2.getInstance(context) }.getOrNull()
            val systemRoute = router2?.routes?.firstOrNull { it.isSystemRoute }
            if (router2 != null && systemRoute != null) {
                return runCatching {
                    router2.transferTo(systemRoute)
                    true
                }.getOrDefault(false)
            }
        }
        return false
    }

    fun setCastRouteVolume(routeId: String, volume: Int): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val router2 = runCatching { MediaRouter2.getInstance(context) }.getOrNull()
            val target = router2?.routes?.firstOrNull { it.id == routeId }
            if (router2 != null && target != null) {
                return runCatching {
                    router2.systemController.setVolume(volume.coerceIn(0, target.volumeMax.coerceAtLeast(1)))
                    true
                }.getOrDefault(false)
            }
        }
        return false
    }

    fun openSystemOutputSwitcher(): Boolean {
        val mediaOutputIntent = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").apply {
            setPackage("com.android.systemui")
            putExtra("package_name", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(mediaOutputIntent); true }.getOrDefault(false)) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val volumePanel = Intent(Settings.Panel.ACTION_VOLUME).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(volumePanel); true }.getOrDefault(false)) {
                return true
            }
        }
        val btIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(btIntent); true }.getOrDefault(false)
    }

    fun openSystemCastSettings(): Boolean {
        val castIntent = Intent(Settings.ACTION_CAST_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(castIntent); true }.getOrDefault(false)
    }

    companion object {
        fun classifyDeviceType(type: Int): OutputEndpointKind? = when (type) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> OutputEndpointKind.USB_DAC

            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST,
            AudioDeviceInfo.TYPE_HEARING_AID,
            -> OutputEndpointKind.BLUETOOTH

            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_AUX_LINE,
            -> OutputEndpointKind.WIRED

            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
            -> OutputEndpointKind.SPEAKER

            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC,
            AudioDeviceInfo.TYPE_IP,
            AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
            -> OutputEndpointKind.CAST

            else -> null
        }

        private fun defaultNameForType(type: Int, kind: OutputEndpointKind): String = when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone Speaker"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired Headphones"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset"
            AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio DAC"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-C DAC / Headset"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth Audio"
            else -> kind.label
        }

        @Suppress("unused")
        private val callbackExecutor = Executors.newSingleThreadExecutor()
    }
}
