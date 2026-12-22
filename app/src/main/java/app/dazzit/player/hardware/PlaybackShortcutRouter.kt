package app.dazzit.player.hardware

import android.app.Service
import android.content.Intent
import app.dazzit.player.MainActivity
import app.dazzit.player.ui.screens.PlayerControls

internal sealed interface ShortcutTarget {
    data object Like : ShortcutTarget
    data object CycleMode : ShortcutTarget
    data class OpenApp(val id: String) : ShortcutTarget
}

internal object PlaybackShortcutRouter {

    fun resolve(action: String, availableIds: List<String>): ShortcutTarget? {
        val matchedId = availableIds.firstOrNull { action == "dock.$it" } ?: return null
        return when (matchedId) {
            "like" -> ShortcutTarget.Like
            "playback_mode" -> ShortcutTarget.CycleMode
            else -> ShortcutTarget.OpenApp(matchedId)
        }
    }

    fun dispatch(service: Service, action: String) {
        val ids = PlayerControls.actions(service).map { it.id }
        when (val target = resolve(action, ids)) {
            null -> return
            ShortcutTarget.Like -> PlaybackOwner.player(service.application).toggleLikeTrack()
            ShortcutTarget.CycleMode -> PlaybackOwner.player(service.application).cyclePlaybackMode()
            is ShortcutTarget.OpenApp -> {
                PlayerControls.pending.value = target.id
                runCatching {
                    service.startActivity(
                        Intent(service, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    )
                }
            }
        }
    }
}
