package app.dazzit.player.hardware

/** Separate Android release and usbfs CONNECT results. Neither proves a subsequent system route. */
internal inline fun releaseUsbInterface(
    release: () -> Boolean,
    reconnect: () -> Boolean,
    report: (Boolean, Boolean) -> Unit,
) {
    val released = runCatching(release).getOrDefault(false)
    val connected = runCatching(reconnect).getOrDefault(false)
    report(released, connected)
}
