package app.dazzit.player.ui.components

import androidx.compose.runtime.mutableStateOf
import app.dazzit.player.ui.YouTubeOffer

/**
 * A status message the user expanded to read. While pinned it stays on screen with no
 * timeout until the user collapses or dismisses it. Newer statuses wait underneath.
 * [offer] is the exact official-player action the user saw when expanding.
 */
internal data class StatusPillPin(val text: String, val offer: YouTubeOffer?) {

    /** The action still targets the same track only while that exact offer is current. */
    fun offerEnabled(currentOffer: YouTubeOffer?): Boolean = offer != null && currentOffer === offer

    /** Dismiss clears the shared status only when it is still this message; a newer one stays queued. */
    fun dismissClearsStatus(currentStatus: String?): Boolean = currentStatus == text

    companion object {
        /** Expanding pins the visible message. Blank or missing text cannot be pinned. */
        fun expand(status: String?, currentOffer: YouTubeOffer?): StatusPillPin? =
            status?.takeIf { it.isNotBlank() }?.let { StatusPillPin(it, currentOffer?.takeIf { o -> o.message == it }) }
    }
}

/** The compact pill fades after the HUD delay. A pinned pill never times out. */
internal fun statusPillAutoDismissAllowed(status: String?, hudFadeSeconds: Int, pin: StatusPillPin?): Boolean =
    pin == null && status != null && hudFadeSeconds > 0

internal fun statusPillVisible(status: String?, pin: StatusPillPin?): Boolean = pin != null || !status.isNullOrBlank()

internal fun statusPillText(status: String?, pin: StatusPillPin?, last: String): String = pin?.text ?: status ?: last

/** Shared by the HUD timer and the pill so a timer from before expansion cannot clear it. Process lifetime only. */
internal val statusPillPinState = mutableStateOf<StatusPillPin?>(null)
