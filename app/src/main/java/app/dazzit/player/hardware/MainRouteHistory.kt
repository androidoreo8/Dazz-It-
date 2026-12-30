package app.dazzit.player.hardware

/**
 * Removal callbacks may arrive after Android already routed playback elsewhere.
 * Keep missing ports until their removal arrives. Never use this history to
 * authorize Cue. USB host IDs and Android audio port IDs are separate namespaces.
 */
internal class MainRouteHistory {
    private var android = emptySet<Int>()
    private val pendingLoss = mutableSetOf<Int>()
    private var usb: Int? = null

    @Synchronized
    fun onDirectUsb(id: Int) {
        usb = id
        android = emptySet()
        pendingLoss.clear()
    }

    @Synchronized
    fun onAndroid(ports: Set<Int>, available: () -> Set<Int>, usbConnected: (Int) -> Boolean) {
        if (ports.isEmpty()) return
        if (usb?.let(usbConnected) == true) usb = null
        if (android == ports) return
        if (android.isNotEmpty()) pendingLoss.addAll(android - ports - available())
        android = ports
    }

    @Synchronized
    fun lostUsb(id: Int): Boolean {
        if (id != usb) return false
        usb = null
        return true
    }

    @Synchronized
    fun lostAndroid(removed: Set<Int>): Set<Int> {
        val lost = (android + pendingLoss).intersect(removed)
        android = android - removed
        pendingLoss.removeAll(removed)
        return lost
    }

    @Synchronized
    fun hasIdentity() = usb != null || android.isNotEmpty() || pendingLoss.isNotEmpty()
}

// A mixer preference belongs to one Android port. An attached DAC alone proves nothing.
internal fun confirmedMixerPort(negotiated: Int?, routed: Set<Int>): Int? =
    negotiated?.takeIf { it > 0 && routed.singleOrNull() == it }
