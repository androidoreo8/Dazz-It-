package app.dazzit.player.data

enum class UsbRelease(val label: String, val hint: String) {
    PAUSE("On pause", "Release after the pause delay."),
    BACKGROUND("Paused outside app", "Start the delay when paused in the background."),
    FOCUS("Another app", "Release when another app takes audio focus."),
    STOP("On stop", "Keep USB through pauses until playback stops."),
    NEVER("Never automatically", "Hold USB until manual release, disconnect or session end."),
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
