package app.dazzit.player.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigToggleRow

@Composable
internal fun ExtraFeatureSettings(vm: DazzitViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    HigListSection(header = "Lock screen") {
        HigToggleRow(
            title = "Lockscreen player",
            subtitle = "Shows when you lock the screen while Dazz It! is open.",
            checked = state.settings.lockscreenPlayer,
            onCheckedChange = vm::setLockscreenPlayer,
            showDivider = false,
        )
    }
}

/** Level control for a DAC without a volume knob, remembered per DAC. */
@Composable
internal fun DacAppVolumeRow(vm: DazzitViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val dac = state.usbDacName ?: return
    HigToggleRow(
        title = "Use App Volume",
        subtitle = "For $dac, from the next song. Not bit-perfect.",
        checked = state.dacAppVolume,
        onCheckedChange = vm::setDacAppVolume,
        showDivider = false,
        modifier = Modifier.testTag("settings_dac_app_volume"),
    )
}
