package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.HigSlider
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.AppleMusicPlayerConfig
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.CdPlayerConfig
import app.dazzit.player.data.CdTrayPlayerConfig
import app.dazzit.player.data.CoverFlowPlayerConfig
import app.dazzit.player.data.DeclarativeThemePack
import app.dazzit.player.data.DefaultPlayerConfig
import app.dazzit.player.data.DisplayRefreshRateTarget
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.data.PlayerBackdropStyle
import app.dazzit.player.data.PlayerBackgroundStyle
import app.dazzit.player.data.PlayerElementColorStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.data.DazhuVisualizerConfig
import app.dazzit.player.data.DazuVisualizerConfig
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.resolveArtworkVideo
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle

/**
 * Dedicated Player UI Studio page accessible from Settings -> Player UI.
 * Hosts live interactive previews, UI sound controls, and per-UI customization settings
 * for every Player UI (Default, Cover Flow, Cassette, Vinyl, Vinyl Edge, CD Player, CD Tray, dazu!, Spectrum).
 */
@Composable
fun PlayerUiStudioScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onSelectPlayerUiStyle: (PlayerUiStyle) -> Unit,
    onSelectMiniplayerTransitionStyle: (MiniplayerTransitionStyle) -> Unit = {},
    onSelectSeekbarStyle: (SeekbarStyle) -> Unit,
    onSetPlayerUiSoundsEnabled: (Boolean) -> Unit,
    onSetPlayerUiSoundChannel: (UiSoundOutputChannel) -> Unit,
    onUpdateDefaultPlayerConfig: (DefaultPlayerConfig) -> Unit,
    onResetDefaultPlayerConfig: () -> Unit,
    onUpdateCoverFlowPlayerConfig: (CoverFlowPlayerConfig) -> Unit,
    onResetCoverFlowPlayerConfig: () -> Unit,
    onUpdateCassettePlayerConfig: (CassettePlayerConfig) -> Unit,
    onResetCassettePlayerConfig: () -> Unit,
    onUpdateVinylPlayerConfig: (VinylPlayerConfig) -> Unit,
    onResetVinylPlayerConfig: () -> Unit,
    onUpdateCdPlayerConfig: (CdPlayerConfig) -> Unit,
    onResetCdPlayerConfig: () -> Unit,
    onUpdateCdTrayPlayerConfig: (CdTrayPlayerConfig) -> Unit,
    onResetCdTrayPlayerConfig: () -> Unit,
    onUpdateDazuVisualizerConfig: (DazuVisualizerConfig) -> Unit = {},
    onResetDazuVisualizerConfig: () -> Unit = {},
    onUpdateDazhuVisualizerConfig: (DazhuVisualizerConfig) -> Unit = {},
    onResetDazhuVisualizerConfig: () -> Unit = {},
    onUpdateAppleMusicPlayerConfig: (AppleMusicPlayerConfig) -> Unit = {},
    onResetAppleMusicPlayerConfig: () -> Unit = {},
    onSetPlayerElementColorStyle: (PlayerElementColorStyle) -> Unit = {},
    onSetPlayerBackgroundStyle: (PlayerBackgroundStyle) -> Unit = {},
    onSetPlayerBackdropStyle: (PlayerBackdropStyle) -> Unit = {},
    onSetMiniLyricsStyle: (MiniLyricsStyle) -> Unit = {},
    onSetDisplayRefreshRateTarget: (DisplayRefreshRateTarget) -> Unit = {},
    onApplyDeclarativeThemePack: (DeclarativeThemePack) -> Unit = {},
    onRevertDeclarativeThemePack: () -> Unit = {},
    onSetPlayerDockActionIds: (List<String>) -> Unit = {},
    onSetPlayerDockButtonScale: (Float) -> Unit = {},
    onEditPlayerLayout: (PlayerUiStyle) -> Unit = {},
) {
    val settings = uiState.settings
    val activeStyle = settings.playerUiStyle
    val activeTrack = uiState.activeTrack ?: uiState.queue.firstOrNull()
    val emitPlayerSfx = LocalPlayerUiSfx.current

    var previewPlaying by remember { mutableStateOf(true) }
    var previewMechanismOpen by remember { mutableStateOf(false) }
    var showThemePackTab by remember { mutableStateOf(false) }

    val resetActiveStyle: () -> Unit = {
        when (activeStyle) {
            PlayerUiStyle.DEFAULT -> onResetDefaultPlayerConfig()
            PlayerUiStyle.COVERFLOW -> onResetCoverFlowPlayerConfig()
            PlayerUiStyle.CASSETTE -> onResetCassettePlayerConfig()
            PlayerUiStyle.VINYL -> onResetVinylPlayerConfig()
            PlayerUiStyle.CD_PLAYER -> onResetCdPlayerConfig()
            PlayerUiStyle.CD_TRAY -> onResetCdTrayPlayerConfig()
            PlayerUiStyle.DAZU_OSU -> onResetDazuVisualizerConfig()
            PlayerUiStyle.DAZHU_GD -> onResetDazhuVisualizerConfig()
            PlayerUiStyle.APPLE_MUSIC -> onResetAppleMusicPlayerConfig()
            PlayerUiStyle.SPECTRUM -> Unit
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.90f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("player_ui_studio_screen"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
        ) {
            // Top App Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("player_ui_studio_back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back to Settings",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Player UI Studio",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = activeStyle.title,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (activeStyle != PlayerUiStyle.DAZU_OSU && activeStyle != PlayerUiStyle.DAZHU_GD) {
                    TextButton(
                        onClick = { onEditPlayerLayout(activeStyle) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("player_ui_studio_edit_layout"),
                    ) {
                        Text("Edit Layout")
                    }
                }
                TextButton(
                    onClick = resetActiveStyle,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("player_ui_studio_reset"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Reset")
                }
            }

            // Style Switcher Pills (all 6 Player UIs)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(PlayerUiStyle.selectable, key = { it.name }) { style ->
                    val selected = !showThemePackTab && style == activeStyle
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                showThemePackTab = false
                                previewMechanismOpen = false
                                onSelectPlayerUiStyle(style)
                                emitPlayerSfx(PlayerUiSfx.UI_TICK)
                            }
                            .testTag("player_studio_style_${style.name.lowercase()}"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f)
                        },
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (style == PlayerUiStyle.COVERFLOW) Icons.Outlined.ViewCarousel else Icons.Outlined.Album,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = style.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                item(key = "theme_pack_tab") {
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                showThemePackTab = true
                                emitPlayerSfx(PlayerUiSfx.UI_TICK)
                            }
                            .testTag("player_studio_tab_theme_pack"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (showThemePackTab) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f)
                        },
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (showThemePackTab) 1.5.dp else 1.dp,
                            color = if (showThemePackTab) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = if (showThemePackTab) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Theme Pack",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (showThemePackTab) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Scrollable Preview + Customization Sections
            LazyColumn(
                state = androidx.compose.foundation.lazy.rememberLazyListState(
                    if (LocalSearchRow.current == "seekbar_style") 6 else 0,
                ),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showThemePackTab) {
                    item(key = "declarative_theme_pack_section_only") {
                        DeclarativeThemePackCard(
                            settings = settings,
                            onApplyThemePack = onApplyDeclarativeThemePack,
                            onRevertThemePack = onRevertDeclarativeThemePack,
                        )
                    }
                    item(key = "local_canvas_picker_card") {
                        val canvasCtx = androidx.compose.ui.platform.LocalContext.current
                        val canvasModel = playerModel()
                        val localCanvasLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                            contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                        ) { uri ->
                            val trackId = activeTrack?.id
                            if (uri != null && trackId != null) {
                                runCatching {
                                    canvasCtx.contentResolver.takePersistableUriPermission(
                                        uri,
                                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                    )
                                }
                                app.dazzit.player.core.AnimatedArtworkResolver.setLocalCanvasUri(canvasCtx, trackId, uri)
                                canvasModel.resolveArtworkVideo(canvasModel.uiState.value.activeTrack)
                                android.widget.Toast.makeText(
                                    canvasCtx,
                                    "Local Canvas attached to ${activeTrack.title}",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            } else if (trackId == null) {
                                android.widget.Toast.makeText(
                                    canvasCtx,
                                    "Play or select a song first",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "No-Login Local Canvas",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Attach a looping .mp4 or .gif background to the current song without logging into Spotify.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    androidx.compose.material3.OutlinedButton(
                                        onClick = { localCanvasLauncher.launch(arrayOf("video/mp4", "image/gif")) },
                                        modifier = Modifier.testTag("local_canvas_pick_button"),
                                    ) {
                                        Text("Pick .mp4 / .gif")
                                    }
                                    if (activeTrack != null) {
                                        androidx.compose.material3.TextButton(
                                            onClick = {
                                                app.dazzit.player.core.AnimatedArtworkResolver.setLocalCanvasUri(canvasCtx, activeTrack.id, null)
                                                canvasModel.resolveArtworkVideo(canvasModel.uiState.value.activeTrack)
                                                android.widget.Toast.makeText(canvasCtx, "Local Canvas cleared", android.widget.Toast.LENGTH_SHORT).show()
                                            },
                                        ) {
                                            Text("Clear")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    return@LazyColumn
                }
                // Live Interactive Player Preview Stage
                item(key = "preview_card") {
                    PlayerUiLivePreviewCard(
                        style = activeStyle,
                        settings = settings,
                        track = activeTrack,
                        isPlaying = previewPlaying,
                        isMechanismOpen = previewMechanismOpen,
                        onTogglePlay = {
                            previewPlaying = !previewPlaying
                            val cue = when (activeStyle) {
                                PlayerUiStyle.CD_PLAYER, PlayerUiStyle.CD_TRAY ->
                                    if (previewPlaying) PlayerUiSfx.CD_SPIN_UP else PlayerUiSfx.CD_SPIN_DOWN
                                PlayerUiStyle.VINYL ->
                                    if (previewPlaying) PlayerUiSfx.VINYL_ARM_DROP else PlayerUiSfx.VINYL_ARM_LIFT
                                PlayerUiStyle.CASSETTE ->
                                    if (previewPlaying) PlayerUiSfx.CASSETTE_KEY_PLAY else PlayerUiSfx.CASSETTE_KEY_STOP
                                else -> PlayerUiSfx.UI_TICK
                            }
                            emitPlayerSfx(cue)
                        },
                        onToggleMechanism = {
                            previewMechanismOpen = !previewMechanismOpen
                            val cue = when (activeStyle) {
                                PlayerUiStyle.CD_PLAYER ->
                                    if (previewMechanismOpen) PlayerUiSfx.CD_LID_OPEN else PlayerUiSfx.CD_LID_CLOSE
                                PlayerUiStyle.CD_TRAY ->
                                    if (previewMechanismOpen) PlayerUiSfx.CD_TRAY_OUT else PlayerUiSfx.CD_TRAY_IN
                                PlayerUiStyle.CASSETTE ->
                                    if (previewMechanismOpen) PlayerUiSfx.CASSETTE_DOOR_UNLATCH else PlayerUiSfx.CASSETTE_DOOR_LATCH
                                else -> PlayerUiSfx.UI_TICK
                            }
                            emitPlayerSfx(cue)
                        },
                    )
                }

                // Active Player UI Customization Settings
                item(key = "custom_header") {
                    Text(
                        text = "${activeStyle.title} Customization",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                    )
                }

                item(key = "custom_controls") {
                    PlayerUiStudioStyleControls(
                        uiState = uiState,
                        settings = settings,
                        activeStyle = activeStyle,
                        activeTrack = activeTrack,
                        emitPlayerSfx = emitPlayerSfx,
                        onUpdateDefaultPlayerConfig = onUpdateDefaultPlayerConfig,
                        onUpdateCoverFlowPlayerConfig = onUpdateCoverFlowPlayerConfig,
                        onUpdateCassettePlayerConfig = onUpdateCassettePlayerConfig,
                        onUpdateVinylPlayerConfig = onUpdateVinylPlayerConfig,
                        onUpdateCdPlayerConfig = onUpdateCdPlayerConfig,
                        onUpdateCdTrayPlayerConfig = onUpdateCdTrayPlayerConfig,
                        onUpdateDazuVisualizerConfig = onUpdateDazuVisualizerConfig,
                        onUpdateDazhuVisualizerConfig = onUpdateDazhuVisualizerConfig,
                        onUpdateAppleMusicPlayerConfig = onUpdateAppleMusicPlayerConfig,
                        onSetPlayerBackdropStyle = onSetPlayerBackdropStyle,
                    )
                }

                // Artwork Color Styling, Mini-Lyrics Look & High Refresh Rate (60 E85 Hz)
                item(key = "artwork_styling_display_section") {
                    ArtworkStylingAndDisplayCard(
                        settings = settings,
                        onSelectElementColorStyle = onSetPlayerElementColorStyle,
                        onSelectBackgroundStyle = onSetPlayerBackgroundStyle,
                        onSelectMiniLyricsStyle = onSetMiniLyricsStyle,
                        onSelectRefreshRate = onSetDisplayRefreshRateTarget,
                    )
                }

                // Swipe Bar Actions Customizer (shared across all Player UIs)
                item(key = "player_dock_customizer_section") {
                    PlayerDockActionsCustomizerCard(
                        activeIds = settings.playerDockActionIds,
                        onUpdateIds = { next ->
                            onSetPlayerDockActionIds(next)
                            emitPlayerSfx(PlayerUiSfx.UI_TICK)
                        },
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Bottom Button Size",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${(settings.playerDockButtonScale * 100).toInt()}%",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HigSlider(
                            value = settings.playerDockButtonScale,
                            onValueChange = { onSetPlayerDockButtonScale(it.coerceIn(0.75f, 1.40f)) },
                            valueRange = 0.75f..1.40f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_dock_button_scale_slider"),
                        )
                    }
                }

                // Global Player UI Sounds & Channel Section
                item(key = "player_controls") { PlayerControlOptions() }
        item(key = "player_sounds_section") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        Text(
                            text = "Miniplayer Open Transition",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                        MiniplayerTransitionStyle.entries.forEach { trStyle ->
                            SelectableOptionCard(
                                icon = if (trStyle == MiniplayerTransitionStyle.PAINT_DROPLET) {
                                    Icons.Outlined.AutoAwesome
                                } else {
                                    Icons.Outlined.Layers
                                },
                                title = trStyle.title,
                                badge = if (trStyle == MiniplayerTransitionStyle.PAINT_DROPLET) "~750ms" else "Behind",
                                selected = settings.miniplayerTransitionStyle == trStyle,
                                tag = "player_studio_transition_${trStyle.name.lowercase()}",
                                onClick = {
                                    onSelectMiniplayerTransitionStyle(trStyle)
                                    emitPlayerSfx(PlayerUiSfx.UI_TICK)
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Shared Player Sound & Seekbar",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                        SettingsSwitchRow(
                            icon = Icons.Outlined.VolumeUp,
                            title = "Player UI Sounds (Master)",
                            checked = settings.playerUiSoundsEnabled,
                            tag = "player_studio_sounds_master_toggle",
                            onToggle = onSetPlayerUiSoundsEnabled,
                        )
                        UiSoundOutputChannelRow(
                            title = "Player Sound Output",
                            selected = settings.playerUiSoundChannel,
                            tagPrefix = "player_studio_sound_channel",
                            onSelect = onSetPlayerUiSoundChannel,
                        )
                        Text("Seekbar", modifier = Modifier.searchTarget("seekbar_style"), style = MaterialTheme.typography.titleMedium)
                        SeekbarStyle.entries.forEach { sbStyle ->
                            SelectableOptionCard(
                                icon = when (sbStyle) {
                                    SeekbarStyle.CENTERED_WAVE -> Icons.Outlined.GraphicEq
                                    SeekbarStyle.DOT_MATRIX -> Icons.Outlined.BlurOn
                                    else -> Icons.Outlined.LinearScale
                                },
                                title = sbStyle.title,
                                badge = sbStyle.badge,
                                selected = settings.seekbarStyle == sbStyle,
                                tag = "player_studio_seekbar_${sbStyle.name.lowercase()}",
                                onClick = { onSelectSeekbarStyle(sbStyle) },
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}
