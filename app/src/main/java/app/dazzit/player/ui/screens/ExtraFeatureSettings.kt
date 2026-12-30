package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType

@Composable
internal fun ExtraFeatureSettings(vm: DazzitViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    SettingsGroup("Lock screen") {
        SettingsSwitchRow(
            icon = Icons.Outlined.Lock,
            title = "Lockscreen player",
            checked = state.settings.lockscreenPlayer,
            tag = "settings_lockscreen_player",
            onToggle = vm::setLockscreenPlayer,
        )
    }
}

/** Level control for a DAC without a volume knob, remembered per DAC. */
@Composable
internal fun DacAppVolumeRow(vm: DazzitViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val dac = state.usbDacName ?: return
    SettingsSwitchRow(
        icon = Icons.Outlined.VolumeUp,
        title = "Use App Volume",
        checked = state.dacAppVolume,
        tag = "settings_dac_app_volume",
        onToggle = vm::setDacAppVolume,
    )
    Text(
        when {
            state.outputFacts?.mixerBehaviorGranted == app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT &&
                state.usbHardwareVolumeRange != null && state.usbHardwareMuted -> "DAC muted"
            state.outputFacts?.mixerBehaviorGranted == app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT &&
                state.outputFacts?.volumeMode == app.dazzit.player.core.VolumeMode.HARDWARE &&
                state.usbHardwareVolumeRange != null -> "DAC volume · %.2f dB".format(state.usbHardwareVolumeDb)
            state.outputFacts?.mixerBehaviorGranted == app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT &&
                state.outputFacts?.volumeMode == app.dazzit.player.core.VolumeMode.SOFTWARE -> "App volume · PCM adjusted"
            state.dacAppVolume -> "App volume for $dac from the next playback."
            else -> "Uses the DAC’s volume control when available, otherwise app volume."
        },
        Modifier.padding(start = 50.dp, end = HigSpacing.x2),
        style = HigType.footnote,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
