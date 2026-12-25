package app.dazzit.player.dap

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
 * Lightweight, zero-blur in-app Radial Quick Menu for DAP Center (hold).
 * Safe for weak DAP chipsets like the Surfans F20 Pro+ (MT6762 / PowerVR GE8320).
 */
@Composable
fun DapRadialQuickMenuOverlay(
    isNavMode: Boolean,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onToggleLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onSwitchMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible by DapRadialQuickMenuBus.visible.collectAsState()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.90f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable { DapRadialQuickMenuBus.dismiss() },
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(22.dp)
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 0.dp,
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .padding(horizontal = 20.dp)
                    .clip(shape)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), shape)
                    .testTag("dap_radial_quick_menu"),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (isNavMode) "DAP QUICK MENU · NAV" else "DAP QUICK MENU · MEDIA",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HigButton(
                            text = if (isPlaying) "Pause" else "Play",
                            style = HigButtonStyle.Filled,
                            size = HigButtonSize.Small,
                            onClick = { onPlayPause(); DapRadialQuickMenuBus.dismiss() },
                            modifier = Modifier.weight(1f),
                        )
                        HigButton(
                            text = "Like",
                            style = HigButtonStyle.Gray,
                            size = HigButtonSize.Small,
                            onClick = { onToggleLike(); DapRadialQuickMenuBus.dismiss() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HigButton(
                            text = "Lyrics",
                            style = HigButtonStyle.Gray,
                            size = HigButtonSize.Small,
                            onClick = { onToggleLyrics(); DapRadialQuickMenuBus.dismiss() },
                            modifier = Modifier.weight(1f),
                        )
                        HigButton(
                            text = "Queue",
                            style = HigButtonStyle.Gray,
                            size = HigButtonSize.Small,
                            onClick = { onOpenQueue(); DapRadialQuickMenuBus.dismiss() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HigButton(
                        text = if (isNavMode) "Switch to Media Mode" else "Switch to Nav Mode",
                        style = HigButtonStyle.Tinted,
                        size = HigButtonSize.Small,
                        onClick = { onSwitchMode(); DapRadialQuickMenuBus.dismiss() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val escapeCtx = androidx.compose.ui.platform.LocalContext.current
                    HigButton(
                        text = "Exit to Android Settings",
                        style = HigButtonStyle.Plain,
                        size = HigButtonSize.Small,
                        onClick = {
                            DapRadialQuickMenuBus.dismiss()
                            DapLauncherManager.openAndroidSettings(escapeCtx)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
