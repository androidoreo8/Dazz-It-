package app.dazzit.player

import android.app.Activity
import android.media.AudioManager
import android.view.KeyEvent
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.CustomVolumeHudBus

/** The focused player owns cast and exclusive USB volume before Android's media stream. */
internal class PlayerVolumeKeys(private val activity: Activity, private val player: DazzitViewModel) {
    fun releaseVolumeEdge(event: KeyEvent) {
        if (event.action == KeyEvent.ACTION_UP) direction(event)?.let { CustomVolumeHudBus.releaseKey(it) }
    }

    private fun direction(event: KeyEvent) = when (event.keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> 1
        KeyEvent.KEYCODE_VOLUME_DOWN -> -1
        else -> null
    }

    fun speakerVolumeKey(event: KeyEvent): Boolean {
        val direction = direction(event) ?: return false
        if (!player.cast.active || player.cast.state.value.volume == null) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (activity.hasWindowFocus()) CustomVolumeHudBus.pressKey(direction)
            player.cast.adjustVolume(4 * direction) { level -> CustomVolumeHudBus.show(level / 100f) }
        }
        return true
    }

    fun volumeKey(event: KeyEvent): Boolean {
        val direction = direction(event) ?: return false
        if (speakerVolumeKey(event)) return true
        val usb = player.directMain?.get()?.isNativeTransportActive == true
        if (!usb && !AudioUiEnhancementPrefs.ensureLoaded(activity).customVolumeHudEnabled) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            val level = if (usb) {
                (player.uiState.value.volume + 0.02f * direction).coerceIn(0f, 1f).also { player.setVolume(it) }
            } else {
                val am = activity.getSystemService(AudioManager::class.java) ?: return false
                val step = if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max).toFloat() / max
            }
            CustomVolumeHudBus.pressKey(direction)
            CustomVolumeHudBus.show(level, direction)
        }
        return true
    }
}
