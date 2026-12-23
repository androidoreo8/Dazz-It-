package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.PlaybackAutoRulesPrefs
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.rememberHigColors

/**
 * Clean grouped Settings card exposing all 10 automatic pause/resume rules
 * (Volume 0% / >0%, Bluetooth, USB DAC, Wired headset, and Other Media / Audio Focus).
 */
@Composable
internal fun PlaybackAutoRulesCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = rememberHigColors()
    var rules by remember { mutableStateOf(PlaybackAutoRulesPrefs.load(context)) }

    fun update(next: app.dazzit.player.core.PlaybackAutoRules) {
        rules = next
        PlaybackAutoRulesPrefs.save(context, next)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(ContinuousRoundedShape(HigRadius.group))
            .background(colors.secondaryGroupedBackground)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SettingsSwitchRow(Icons.Outlined.VolumeOff, "Pause at 0% Volume", rules.pauseOnVolumeZero, "auto_pause_vol_zero") {
            update(rules.copy(pauseOnVolumeZero = it))
        }
        SettingsSwitchRow(Icons.Outlined.VolumeUp, "Resume Above 0% Volume", rules.resumeOnVolumeUpFromZero, "auto_resume_vol_up") {
            update(rules.copy(resumeOnVolumeUpFromZero = it))
        }
        SettingsSwitchRow(Icons.Outlined.Bluetooth, "Pause on BT Disconnect", rules.pauseOnBtDisconnect, "auto_pause_bt_dc") {
            update(rules.copy(pauseOnBtDisconnect = it))
        }
        SettingsSwitchRow(Icons.Outlined.Bluetooth, "Resume on BT Connect", rules.resumeOnBtConnect, "auto_resume_bt_conn") {
            update(rules.copy(resumeOnBtConnect = it))
        }
        SettingsSwitchRow(Icons.Outlined.Usb, "Pause on USB DAC Unplug", rules.pauseOnDacDisconnect, "auto_pause_dac_dc") {
            update(rules.copy(pauseOnDacDisconnect = it))
        }
        SettingsSwitchRow(Icons.Outlined.Usb, "Resume on USB DAC Connect", rules.resumeOnDacConnect, "auto_resume_dac_conn") {
            update(rules.copy(resumeOnDacConnect = it))
        }
        SettingsSwitchRow(Icons.Outlined.Headphones, "Pause on Wired Unplug", rules.pauseOnWiredDisconnect, "auto_pause_wired_dc") {
            update(rules.copy(pauseOnWiredDisconnect = it))
        }
        SettingsSwitchRow(Icons.Outlined.Headphones, "Resume on Wired Connect", rules.resumeOnWiredConnect, "auto_resume_wired_conn") {
            update(rules.copy(resumeOnWiredConnect = it))
        }
        SettingsSwitchRow(Icons.Outlined.PlayCircleOutline, "Pause for Other Media", rules.pauseOnOtherMediaStart, "auto_pause_other_media") {
            update(rules.copy(pauseOnOtherMediaStart = it))
        }
        SettingsSwitchRow(Icons.Outlined.PlayCircleOutline, "Resume After Other Media", rules.resumeOnOtherMediaStop, "auto_resume_other_media") {
            update(rules.copy(resumeOnOtherMediaStop = it))
        }
    }
}
