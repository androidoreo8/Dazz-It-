package app.dazzit.player.data

internal fun directUsbAllowed(enabled: Boolean, saved: Boolean?) = enabled && saved != false

enum class UsbRelease(val label: String, val hint: String) {
    PAUSE("On pause", "Release after pause delay."),
    BACKGROUND("Paused outside app", "Count delay in background."),
    FOCUS("Another app", "Release on focus loss."),
    STOP("On stop", "Hold USB until stop."),
    NEVER("Never automatically", "Hold USB until manual release."),
}

enum class UsbPrompt(val label: String, val tag: String) {
    OPEN("Ask on open", "usb_ask_open"),
    CONNECT("Ask on connect", "usb_ask_connect"),
    PLAYBACK("Prompt only on playback", "usb_ask_playback");

    companion object {
        fun stored(value: String?, legacyOpen: Boolean?) =
            entries.find { it.name == value } ?: if (legacyOpen == false) PLAYBACK else OPEN
    }
}

data class UsbPolicy(
    val autoOpen: Boolean = false,
    val prompt: UsbPrompt = UsbPrompt.OPEN,
    val release: UsbRelease = UsbRelease.PAUSE,
    val delaySeconds: Int = 0,
) {
    fun launchOnAttach(exclusive: Boolean) = exclusive && autoOpen && prompt != UsbPrompt.PLAYBACK

    fun promptAtPlayback(exclusive: Boolean, visible: Boolean) = exclusive && visible && prompt == UsbPrompt.PLAYBACK

    fun promptBeforePlayback(exclusive: Boolean, attached: Boolean) = exclusive && when (prompt) {
        UsbPrompt.OPEN -> !attached
        UsbPrompt.CONNECT -> attached
        UsbPrompt.PLAYBACK -> false
    }

    fun releasePaused(pausedMs: Long, backgroundMs: Long?, focusLost: Boolean): Boolean {
        val delay = delaySeconds * 1000L
        return when (release) {
            UsbRelease.PAUSE -> pausedMs >= delay
            UsbRelease.BACKGROUND -> backgroundMs != null && minOf(pausedMs, backgroundMs) >= delay
            UsbRelease.FOCUS -> focusLost
            UsbRelease.STOP, UsbRelease.NEVER -> false
        }
    }
}
