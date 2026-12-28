package app.dazzit.player.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
