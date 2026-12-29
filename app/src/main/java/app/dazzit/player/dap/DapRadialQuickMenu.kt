package app.dazzit.player.dap

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigOverlayDialog
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object DapRadialQuickMenuBus {
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun toggle() {
        _visible.value = !_visible.value
    }

    fun dismiss() {
        _visible.value = false
    }
}

/**
 * In-app quick menu for the DAP center button.
 */
@Composable
fun DapRadialQuickMenuOverlay(
    navigationMode: () -> Boolean,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onToggleLyrics: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOrder: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onSwitchMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible by DapRadialQuickMenuBus.visible.collectAsState()
    if (!visible) return
    val isNavMode = navigationMode()
    val context = LocalContext.current
    val close = DapRadialQuickMenuBus::dismiss
    // A real dialog keeps focus out of the player, even when opened over another sheet.
    CompositionLocalProvider(LocalDapMenu provides true) {
        HigOverlayDialog(onDismissRequest = close, modifier = modifier.testTag("dap_radial_quick_menu")) {
            val scroll = rememberScrollState()
            Column(
                Modifier.padding(16.dp).dapScroll(scroll).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(if (isNavMode) "Navigation" else "Media", style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary)
                @Composable
                fun RowScope.key(label: String, action: () -> Unit) {
                    HigButton(
                        text = label,
                        onClick = { close(); action() },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        style = HigButtonStyle.Gray,
                        size = HigButtonSize.Small,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    key(if (isPlaying) "Pause" else "Play", onPlayPause)
                    key("Like", onToggleLike)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    key("Previous", onPrevious)
                    key("Next", onNext)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    key("Lyrics", onToggleLyrics)
                    key("Queue", onOpenQueue)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    key("Order", onOrder)
                    key("Settings") { DapLauncherManager.openAndroidSettings(context) }
                }
                HigButton(
                    text = if (isNavMode) "Switch to Media" else "Switch to Navigation",
                    onClick = { close(); onSwitchMode() },
                    style = HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
