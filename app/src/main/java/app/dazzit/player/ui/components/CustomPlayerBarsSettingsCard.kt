package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Verified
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
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.screens.SettingsGroup
import app.dazzit.player.ui.screens.SettingsSwitchRow
import app.dazzit.player.ui.hig.rememberHigColors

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
        SettingsGroup("Bottom player") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Style", modifier = Modifier.weight(1f), style = HigType.body, color = colors.label)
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
                Text("Bottom Player Theme", style = HigType.body, color = colors.label)
                BarThemePicker(
                    selected = bp.theme,
                    onSelect = { theme -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(theme = theme) } },
                )
                Text(
                    text = "Active Slots (${bp.slots.size}/5) — tap to toggle:",
                    style = HigType.body,
                    color = colors.label,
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
            }
            SettingsSwitchRow(
                icon = Icons.Outlined.LinearScale,
                tag = "settings_bp_show_seekbar",
                title = "Show Seekbar",
                checked = bp.showSeekbar,
                onToggle = { on -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(showSeekbar = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.Schedule,
                tag = "settings_bp_show_time_labels",
                title = "Show Time Labels",
                checked = bp.showTimeLabels,
                onToggle = { on -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(showTimeLabels = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.Verified,
                tag = "settings_bp_show_codec_badge",
                title = "Show Codec Badge",
                checked = bp.showCodecBadge,
                onToggle = { on -> CustomPlayerBarsPrefs.updateBottomPlayer(ctx) { it.copy(showCodecBadge = on) } },
            )
        }
        SettingsGroup("Miniplayer") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Style", modifier = Modifier.weight(1f), style = HigType.body, color = colors.label)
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
                Text("Miniplayer Theme", style = HigType.body, color = colors.label)
                BarThemePicker(
                    selected = mp.theme,
                    onSelect = { theme -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(theme = theme) } },
                )
            }
            SettingsSwitchRow(
                icon = Icons.Outlined.Album,
                tag = "settings_mp_show_artwork",
                title = "Show Artwork",
                checked = mp.showArtwork,
                onToggle = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showArtwork = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.Person,
                tag = "settings_mp_show_artist",
                title = "Show Artist Name",
                checked = mp.showArtist,
                onToggle = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showArtist = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.LinearScale,
                tag = "settings_mp_show_progress_bar",
                title = "Show Progress Bar",
                checked = mp.showProgressBar,
                onToggle = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showProgressBar = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.GraphicEq,
                tag = "settings_mp_show_buffered_segment",
                title = "Show Buffered Segment",
                checked = mp.showBufferedSegment,
                onToggle = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showBufferedSegment = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.SkipNext,
                tag = "settings_mp_show_skip_next",
                title = "Show Next Button",
                checked = mp.showSkipNext,
                onToggle = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showSkipNext = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.Favorite,
                tag = "settings_mp_show_favorite",
                title = "Show Favorite Button",
                checked = mp.showFavorite,
                onToggle = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showFavorite = on) } },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.Info,
                tag = "settings_mp_show_output_dot",
                title = "Show Output Status Dot",
                checked = mp.showOutputDot,
                onToggle = { on -> CustomPlayerBarsPrefs.updateMiniplayer(ctx) { it.copy(showOutputDot = on) } },
            )
        }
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
