package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit

/**
 * User-configurable automatic pause/resume rules for Volume, Bluetooth, USB DAC,
 * Wired headset, and other media / audio-focus transitions.
 */
data class PlaybackAutoRules(
    val pauseOnVolumeZero: Boolean = false,
    val resumeOnVolumeUpFromZero: Boolean = false,
    val pauseOnBtDisconnect: Boolean = true,
    val resumeOnBtConnect: Boolean = false,
    val pauseOnDacDisconnect: Boolean = true,
    val resumeOnDacConnect: Boolean = false,
    val pauseOnWiredDisconnect: Boolean = true,
    val resumeOnWiredConnect: Boolean = false,
    val pauseOnOtherMediaStart: Boolean = true,
    val resumeOnOtherMediaStop: Boolean = true,
)

object PlaybackAutoRulesPrefs {
    private const val PREFS_NAME = "dazzit_playback_auto_rules"

    fun load(context: Context): PlaybackAutoRules {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return PlaybackAutoRules(
            pauseOnVolumeZero = p.getBoolean("pause_vol_zero", false),
            resumeOnVolumeUpFromZero = p.getBoolean("resume_vol_up", false),
            pauseOnBtDisconnect = p.getBoolean("pause_bt_disconnect", true),
            resumeOnBtConnect = p.getBoolean("resume_bt_connect", false),
            pauseOnDacDisconnect = p.getBoolean("pause_dac_disconnect", true),
            resumeOnDacConnect = p.getBoolean("resume_dac_connect", false),
            pauseOnWiredDisconnect = p.getBoolean("pause_wired_disconnect", true),
            resumeOnWiredConnect = p.getBoolean("resume_wired_connect", false),
            pauseOnOtherMediaStart = p.getBoolean("pause_other_media", true),
            resumeOnOtherMediaStop = p.getBoolean("resume_other_media_stop", true),
        )
    }

    fun save(context: Context, rules: PlaybackAutoRules) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean("pause_vol_zero", rules.pauseOnVolumeZero)
            putBoolean("resume_vol_up", rules.resumeOnVolumeUpFromZero)
            putBoolean("pause_bt_disconnect", rules.pauseOnBtDisconnect)
            putBoolean("resume_bt_connect", rules.resumeOnBtConnect)
            putBoolean("pause_dac_disconnect", rules.pauseOnDacDisconnect)
            putBoolean("resume_dac_connect", rules.resumeOnDacConnect)
            putBoolean("pause_wired_disconnect", rules.pauseOnWiredDisconnect)
            putBoolean("resume_wired_connect", rules.resumeOnWiredConnect)
            putBoolean("pause_other_media", rules.pauseOnOtherMediaStart)
            putBoolean("resume_other_media_stop", rules.resumeOnOtherMediaStop)
        }
    }
}
