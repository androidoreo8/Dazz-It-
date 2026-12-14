package app.dazzit.player.data

enum class UsbRelease(val label: String, val hint: String) {
    PAUSE("On pause", "Release after the pause delay."),
    BACKGROUND("Paused outside app", "Start the delay when paused in the background."),
    FOCUS("Another app", "Release when another app takes audio focus."),
    STOP("On stop", "Keep USB through pauses until playback stops."),
    NEVER("Never automatically", "Hold USB until manual release, disconnect or session end."),
}

data class UsbPolicy(
    val autoOpen: Boolean = false,
    val askOnOpen: Boolean = true,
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
