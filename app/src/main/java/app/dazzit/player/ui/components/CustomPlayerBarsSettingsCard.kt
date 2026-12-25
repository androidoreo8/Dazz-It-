package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.BottomPlayerAction
import app.dazzit.player.core.BottomPlayerBarConfig
import app.dazzit.player.core.BottomPlayerBarStyle
import app.dazzit.player.core.CustomPlayerBarsPrefs
import app.dazzit.player.core.MiniplayerBarConfig
import app.dazzit.player.core.MiniplayerBarStyle
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.MonoSmStyle

/**
 * Independent customization cards for:
 * 1. Bottom Player UI (inside Now Playing)
 * 2. Miniplayer UI (persistent bar across Home / Library / Settings)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomPlayerBarsSettingsCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val colors = rememberHigColors()
    remember(ctx) { CustomPlayerBarsPrefs.ensureLoaded(ctx) }
    val bp by CustomPlayerBarsPrefs.bottomPlayer.collectAsState()
    val mp by CustomPlayerBarsPrefs.miniplayer.collectAsState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_custom_player_bars_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // --- 1. Bottom Player UI ---
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("CUSTOM BOTTOM PLAYER UI", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            HigButton(
                text = "Reset",
                style = HigButtonStyle.Plain,
                size = HigButtonSize.Small,
                onClick = { CustomPlayerBarsPrefs.saveBottomPlayer(ctx, BottomPlayerBarConfig()) },
            )
        }
        HigSegmentedControl(
            options = BottomPlayerBarStyle.entries.map { it.label },
            selectedIndex = bp.style.ordinal,
            onSelect = { idx ->
                CustomPlayerBarsPrefs.updateBottomPlayer(ctx) {
                    it.copy(style = BottomPlayerBarStyle.entries[idx])
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Bottom Player Theme", style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
        BarThemePicker(
            selected = bp.theme,
            onSelect = { theme -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(theme = theme) } },
        )
        Text(
            text = "Active Slots (${bp.slots.size}/5) — tap to toggle:",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryLabel,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BottomPlayerAction.entries.forEach { action ->
                val selected = bp.slots.contains(action)
                HigButton(
                    text = action.label,
                    style = if (selected) HigButtonStyle.Filled else HigButtonStyle.Gray,
                    size = HigButtonSize.Small,
                    onClick = {
                        CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { cur ->
                            val updated = if (cur.slots.contains(action)) {
                                if (cur.slots.size > 1) cur.slots - action else cur.slots
                            } else if (cur.slots.size < 5) {
                                cur.slots + action
                            } else {
                                cur.slots
                            }
                            cur.copy(slots = updated)
                        }
                    },
                )
            }
        }
        HigToggleRow(
            title = "Show Seekbar",
            checked = bp.showSeekbar,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(showSeekbar = on) } },
        )
        HigToggleRow(
            title = "Show Time Labels",
            checked = bp.showTimeLabels,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(showTimeLabels = on) } },
        )
        HigToggleRow(
            title = "Show Codec Badge",
            checked = bp.showCodecBadge,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(showCodecBadge = on) } },
        )

        // --- 2. Independent Miniplayer UI ---
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("CUSTOM MINIPLAYER UI", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            HigButton(
                text = "Reset",
                style = HigButtonStyle.Plain,
                size = HigButtonSize.Small,
                onClick = { CustomPlayerBarsPrefs.saveMiniplayer(ctx, MiniplayerBarConfig()) },
            )
        }
        HigSegmentedControl(
            options = MiniplayerBarStyle.entries.map { it.label },
            selectedIndex = mp.style.ordinal,
            onSelect = { idx ->
                CustomPlayerBarsPrefs.updateMiniplayer(ctx) {
                    it.copy(style = MiniplayerBarStyle.entries[idx])
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Miniplayer Theme", style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
        BarThemePicker(
            selected = mp.theme,
            onSelect = { theme -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(theme = theme) } },
        )
        HigToggleRow(
            title = "Show Artwork",
            checked = mp.showArtwork,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showArtwork = on) } },
        )
        HigToggleRow(
            title = "Show Artist Name",
            checked = mp.showArtist,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showArtist = on) } },
        )
        HigToggleRow(
            title = "Show Progress Bar",
            checked = mp.showProgressBar,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showProgressBar = on) } },
        )
        HigToggleRow(
            title = "Show Buffered Segment",
            checked = mp.showBufferedSegment,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showBufferedSegment = on) } },
        )
        HigToggleRow(
            title = "Show Next Button",
            checked = mp.showSkipNext,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showSkipNext = on) } },
        )
        HigToggleRow(
            title = "Show Favorite Button",
            checked = mp.showFavorite,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showFavorite = on) } },
        )
        HigToggleRow(
            title = "Show Output Status Dot",
            checked = mp.showOutputDot,
            onCheckedChange = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showOutputDot = on) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BarThemePicker(
    selected: app.dazzit.player.core.PlayerBarTheme,
    onSelect: (app.dazzit.player.core.PlayerBarTheme) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        app.dazzit.player.core.PlayerBarTheme.entries.forEach { theme ->
            HigButton(
                text = theme.label,
                style = if (selected == theme) HigButtonStyle.Filled else HigButtonStyle.Gray,
                size = HigButtonSize.Small,
                onClick = { onSelect(theme) },
            )
        }
    }
}
