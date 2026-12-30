package app.dazzit.player.stream.dacit

import android.content.*
import android.hardware.usb.*
import androidx.core.content.ContextCompat
import app.dazzit.player.stream.Bpa1UsbHost
import kotlinx.coroutines.*

internal data class RouteChoice(val options: DacItOptions, val send: Boolean)

// Legacy streaming records carry an address, never a verified app identity.
// USB still requires the matching physical role and current platform grant.
internal fun DacLink.canRestoreStream() = this == DacLink.USB

internal fun retryDelay(attempt: Int) = minOf(30_000L, 1500L shl attempt.coerceIn(0, 5))

internal fun usbType(accessory: Boolean, audioStreaming: Boolean, androidInterface: Boolean) = when {
    accessory -> "Android · USB accessory"
    audioStreaming -> "USB DAC"
    androidInterface -> "Android · Set up USB"
    else -> "USB device"
}

internal fun androidInterface(device: UsbDevice) = (0 until device.interfaceCount).any {
    val i = device.getInterface(it)
    i.interfaceClass == 255 && i.interfaceSubclass == 66 && i.interfaceProtocol == 1
}

internal fun usbLabel(device: UsbDevice) = usbType(Bpa1UsbHost.isAccessory(device),
    (0 until device.interfaceCount).any {
        device.getInterface(it).let { face -> face.interfaceClass == 1 && face.interfaceSubclass == 2 }
    }, androidInterface(device))

/** Main-thread lifecycle. Only a confirmed non-room route becomes a startup profile. */
internal class DacItReconnect(
    private val context: Context,
    private val scope: CoroutineScope,
    private val idle: () -> Boolean,
    private val connect: (RouteChoice) -> Boolean,
    private val status: (String?) -> Unit,
    private val notice: (String) -> Unit,
    private val usbLost: () -> Unit,
) {
    private val prefs = context.getSharedPreferences("dacit_peers", 0)
    private val manager = context.getSystemService(UsbManager::class.java)
    private var job: Job? = null
    private var attach: Job? = null
    private var attempt = 0
    private var started = false
    private var activeUsb = false
    private var disposed = false
    private var pending: RouteChoice? = null
    private val watcher = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val detached = intent.action == UsbManager.ACTION_USB_ACCESSORY_DETACHED ||
                intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED
            attach?.cancel()
            attach = scope.launch {
                delay(350)
                if (detached) {
                    if (activeUsb && usbEndpoint() == null) usbLost()
                } else if (prefs.getBoolean("attachAndroid", false) && idle() && job == null) attached()
            }
        }
    }

    fun start() {
        if (started || disposed) return
        started = true
        ContextCompat.registerReceiver(context, watcher, IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        attach = scope.launch {
            delay(1200)
            if (!idle()) return@launch
            if (prefs.getBoolean("attachAndroid", false) && attached()) return@launch
            if (prefs.getBoolean("start", false)) {
                val route = saved() ?: return@launch
                if (!route.options.link.canRestoreStream()) notice("Choose a wireless device in DAC It!")
                else if (!launchRoute(route)) notice("Last DAC It! connection unavailable")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        attach?.cancel()
        pending = null
        attempt = 0
        activeUsb = false
        status(null)
    }

    fun close() {
        disposed = true
        cancel()
        if (started) runCatching { context.unregisterReceiver(watcher) }
    }

    fun begin(route: RouteChoice) {
        val retry = pending != null
        job?.cancel()
        job = null
        pending = null
        if (!retry) attempt = 0
        activeUsb = route.options.link == DacLink.USB
        status(if (retry) "Reconnecting…" else null)
    }

    fun confirmed(route: RouteChoice) {
        val o = route.options
        if (o.room != null || disposed) return
        attempt = 0
        status(null)
        prefs.edit().putString("lastLink", o.link.name).putBoolean("lastSend", route.send)
            .putBoolean("lastPc", o.pc).putBoolean("lastEnhanced", o.enhanced)
            .putBoolean("lastQueue", o.queue).putString("lastAddress", o.address)
            .putString("address.${o.link}.${route.send}", o.address)
            .putString("page", o.link.name).putBoolean("pc", o.pc).putBoolean("paired", false)
            .putBoolean("legacy", !o.enhanced).putBoolean("queue", o.queue).apply()
    }

    fun lost(route: RouteChoice, connected: Boolean) {
        activeUsb = false
        if (disposed || route.options.room != null || !prefs.getBoolean("retry", false) ||
            (!connected && attempt == 0)) { cancel(); return }
        if (!route.options.link.canRestoreStream()) {
            cancel()
            notice("Select the wireless device again in DAC It!")
            return
        }
        pending = route.copy(options = route.options.copy(device = null))
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                val wait = retryDelay(attempt++)
                status("Retry in ${(wait + 999) / 1000}s")
                delay(wait)
                if (!idle() || !prefs.getBoolean("retry", false)) { cancelRetry(); return@launch }
                val next = pending ?: return@launch
                if (launchRoute(next)) return@launch
            }
        }
    }
    private fun cancelRetry() = cancel()

    private fun saved(): RouteChoice? {
        val link = DacLink.entries.firstOrNull { it.name == prefs.getString("lastLink", null) } ?: return null
        val settings = LinkPreferences.load(context)
        return RouteChoice(DacItOptions(link, prefs.getString("lastAddress", "").orEmpty(),
            queue = prefs.getBoolean("lastQueue", true), enhanced = prefs.getBoolean("lastEnhanced", true),
            pc = prefs.getBoolean("lastPc", false), preferences = settings, exclusive = settings.path == ReceiverPath.USB),
            prefs.getBoolean("lastSend", false))
    }

    private fun usbEndpoint(): Boolean? {
        val usb = manager ?: return null
        if (usb.accessoryList?.any { it.manufacturer == "DapDac" && it.model == "DAC" } == true) return false
        if (usb.deviceList.values.any(Bpa1UsbHost::isAccessory)) return true
        return null
    }

    private fun attached(): Boolean {
        val usb = manager ?: return false
        val role = usbEndpoint()
        if (role == null && usb.deviceList.values.none(::androidInterface)) return false
        val send = when (prefs.getString("attachRole", "Last")) {
            "Send" -> true
            "Receive" -> false
            else -> prefs.getBoolean("lastSend", role ?: true)
        }
        val link = DacLink.entries.firstOrNull { it.name == prefs.getString("attachMode", "Last") }
            ?: saved()?.options?.link ?: DacLink.USB
        if (link == DacLink.USB && role != send) {
            notice(if (role == null) "Set up Android in DAC It!" else "USB role differs from saved role")
            return true
        }
        val prior = saved()?.takeIf { it.options.link == link && it.send == send }
        val settings = LinkPreferences.load(context)
        val config = prior?.options ?: DacItOptions(link,
            prefs.getString("address.$link.$send", "").orEmpty(), preferences = settings,
            exclusive = settings.path == ReceiverPath.USB)
        if (!launchRoute(RouteChoice(config, send))) notice("Open DAC It! to confirm the connection")
        return true
    }

    private fun launchRoute(route: RouteChoice): Boolean {
        if (!idle() || disposed || !route.options.link.canRestoreStream()) return false
        var o = route.options
        if (o.link == DacLink.USB) {
            val usb = manager ?: return false
            if (usbEndpoint() != route.send) return false
            if (route.send) {
                val phone = usb.deviceList.values.singleOrNull(Bpa1UsbHost::isAccessory) ?: return false
                if (!usb.hasPermission(phone)) return false
                o = o.copy(device = phone)
            } else {
                val phone = usb.accessoryList?.singleOrNull() ?: return false
                if (!usb.hasPermission(phone)) return false
            }
        }
        return connect(route.copy(options = o))
    }
}
