package app.dazzit.player.ui.components

import app.dazzit.player.ui.StatusEvent
import app.dazzit.player.ui.YouTubeOffer

/**
 * A status message the user expanded to read. While pinned it stays on screen with no
 * timeout until the user collapses or dismisses it. Newer statuses wait underneath.
 * [offer] is the exact official-player action the user saw when expanding.
 */
internal class StatusPillPin private constructor(val event: StatusEvent) {
    val text get() = event.text
    val offer = event.offer?.takeIf { it.message == text }

    fun offerEnabled(current: StatusEvent?): Boolean = offer != null && current === event

    companion object {
        fun expand(event: StatusEvent?): StatusPillPin? =
            event?.takeIf { it.text.isNotBlank() }?.let { StatusPillPin(it) }
    }
}

/** The compact pill fades after the HUD delay. A pinned pill never times out. */
internal fun statusPillAutoDismissAllowed(status: String?, hudFadeSeconds: Int, pin: StatusPillPin?): Boolean =
    pin == null && status != null && hudFadeSeconds > 0

internal fun statusPillVisible(status: String?, pin: StatusPillPin?): Boolean = pin != null || !status.isNullOrBlank()

internal fun statusPillText(status: String?, pin: StatusPillPin?, last: String): String = pin?.text ?: status ?: last
