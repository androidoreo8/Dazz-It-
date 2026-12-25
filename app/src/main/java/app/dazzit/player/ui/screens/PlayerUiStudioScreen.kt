package app.dazzit.player.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.data.PlayerElementColorStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylDeckVariation
import app.dazzit.player.data.VinylEdgeDiscMaterial
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.data.CassetteShellStyle
import app.dazzit.player.data.DazhuVisualizerConfig
import app.dazzit.player.data.DazuVisualizerConfig
import app.dazzit.player.data.TapeAlbumCoverMode
import app.dazzit.player.data.TapeMagneticColor
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.data.VinylColorMode
import app.dazzit.player.data.VinylRecordFinish
import app.dazzit.player.data.VinylTonearmFinish
import app.dazzit.player.data.VisualizerBlurEffect
import app.dazzit.player.ui.components.ANALOG_CUSTOM_COLOR_SWATCHES
import app.dazzit.player.ui.components.computeRealisticTapePackState
import app.dazzit.player.ui.components.drawCustomizedTapeSpoolAndHexHub
import app.dazzit.player.ui.components.drawCustomizedVinylDisc
import app.dazzit.player.ui.components.resolveVinylBaseColor
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dedicated Player UI Studio page accessible from Settings -> Player UI.
 * Hosts live interactive previews, UI sound controls, and per-UI customization settings
 * for every Player UI (Default, Cover Flow, Cassette, Vinyl, Vinyl Edge, CD Player, CD Tray, dazu!, dazhu).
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
                items(PlayerUiStyle.entries, key = { it.name }) { style ->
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
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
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
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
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
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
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
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (activeStyle) {
                            PlayerUiStyle.DEFAULT -> {
                                val cfg = settings.defaultPlayerConfig
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Silk Wave Overlay",
                                    checked = cfg.showArtworkWaveOverlay,
                                    tag = "default_player_wave_toggle",
                                    onToggle = { onUpdateDefaultPlayerConfig(cfg.copy(showArtworkWaveOverlay = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.BlurOn,
                                    title = "Background Arc Guide",
                                    checked = cfg.showBackgroundArcGuide,
                                    tag = "player_studio_bg_arc_guide_toggle",
                                    onToggle = { onUpdateDefaultPlayerConfig(cfg.copy(showBackgroundArcGuide = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Tune,
                                    title = "Show Codec Badge",
                                    checked = cfg.showCodecBadge,
                                    tag = "default_player_badge_toggle",
                                    onToggle = { onUpdateDefaultPlayerConfig(cfg.copy(showCodecBadge = it)) },
                                )
                                StudioSliderCard(
                                    title = "Artwork Corner Radius",
                                    valueText = "${cfg.artworkCornerDp.roundToInt()} dp",
                                    value = cfg.artworkCornerDp,
                                    range = 0f..44f,
                                    tag = "default_player_corner_slider",
                                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(artworkCornerDp = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Size",
                                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                                    value = cfg.uiSize,
                                    range = 0.50f..1.0f,
                                    tag = "default_player_ui_size_slider",
                                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(uiSize = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Scale",
                                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                                    value = cfg.uiScale,
                                    range = 0.70f..1.15f,
                                    tag = "default_player_ui_scale_slider",
                                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(uiScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Artwork Scale",
                                    valueText = "${(cfg.artworkScale * 100f).roundToInt()}%",
                                    value = cfg.artworkScale,
                                    range = 0.65f..1.25f,
                                    tag = "default_player_scale_slider",
                                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(artworkScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Ambient Mesh Opacity",
                                    valueText = "${(cfg.ambientBackdropAlpha * 100f).roundToInt()}%",
                                    value = cfg.ambientBackdropAlpha,
                                    range = 0f..1f,
                                    tag = "default_player_ambient_slider",
                                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(ambientBackdropAlpha = it)) },
                                )
                                LiveBackdropSelectorRow(
                                    selected = settings.playerBackdropStyle,
                                    onSelect = { style ->
                                        onSetPlayerBackdropStyle(style)
                                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                                    },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.VolumeUp,
                                    title = "Default Player UI Sounds",
                                    checked = cfg.uiSoundsEnabled,
                                    tag = "player_studio_active_ui_sounds_toggle",
                                    onToggle = { onUpdateDefaultPlayerConfig(cfg.copy(uiSoundsEnabled = it)) },
                                )
                            }

                            PlayerUiStyle.COVERFLOW -> {
                                val cfg = settings.coverFlowPlayerConfig
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.BlurOn,
                                    title = "Floor Reflection",
                                    checked = cfg.showReflection,
                                    tag = "coverflow_player_reflection_toggle",
                                    onToggle = { onUpdateCoverFlowPlayerConfig(cfg.copy(showReflection = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Size",
                                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                                    value = cfg.uiSize,
                                    range = 0.50f..1.0f,
                                    tag = "coverflow_player_ui_size_slider",
                                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(uiSize = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Scale",
                                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                                    value = cfg.uiScale,
                                    range = 0.70f..1.15f,
                                    tag = "coverflow_player_ui_scale_slider",
                                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(uiScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Cover Size",
                                    valueText = "${cfg.coverSizeDp.roundToInt()} dp",
                                    value = cfg.coverSizeDp,
                                    range = 160f..360f,
                                    tag = "coverflow_player_size_slider",
                                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(coverSizeDp = it)) },
                                )
                                StudioSliderCard(
                                    title = "Side Cover Tilt",
                                    valueText = "${cfg.sideTiltDeg.roundToInt()}°",
                                    value = cfg.sideTiltDeg,
                                    range = 24f..74f,
                                    tag = "coverflow_player_tilt_slider",
                                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(sideTiltDeg = it)) },
                                )
                                StudioSliderCard(
                                    title = "Reflection Intensity",
                                    valueText = "${(cfg.reflectionAlpha * 100f).roundToInt()}%",
                                    value = cfg.reflectionAlpha,
                                    range = 0f..0.70f,
                                    tag = "coverflow_player_reflection_slider",
                                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(reflectionAlpha = it)) },
                                )
                                StudioSliderCard(
                                    title = "Ambient Backdrop",
                                    valueText = "${(cfg.ambientBackdropAlpha * 100f).roundToInt()}%",
                                    value = cfg.ambientBackdropAlpha,
                                    range = 0f..1f,
                                    tag = "coverflow_player_ambient_slider",
                                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(ambientBackdropAlpha = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.VolumeUp,
                                    title = "Cover Flow UI Sounds",
                                    checked = cfg.uiSoundsEnabled,
                                    tag = "player_studio_active_ui_sounds_toggle",
                                    onToggle = { onUpdateCoverFlowPlayerConfig(cfg.copy(uiSoundsEnabled = it)) },
                                )
                            }

                            PlayerUiStyle.CASSETTE -> {
                                val cfg = settings.cassettePlayerConfig
                                TapeDeckAppearanceCard(
                                    cfg = cfg,
                                    onUpdate = { next ->
                                        onUpdateCassettePlayerConfig(next)
                                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                                    },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Tune,
                                    title = "Walkman Piano Keys",
                                    checked = cfg.showWalkmanKeys,
                                    tag = "cassette_walkman_keys_toggle",
                                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(showWalkmanKeys = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Corner Micro-Screws",
                                    checked = cfg.showMicroScrews,
                                    tag = "cassette_micro_screws_toggle",
                                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(showMicroScrews = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Dual LED VU Meter",
                                    checked = cfg.showVuMeter,
                                    tag = "cassette_vu_meter_toggle",
                                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(showVuMeter = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Speed,
                                    title = "Motor Backlash Kick",
                                    checked = cfg.enableMotorBacklash,
                                    tag = "cassette_motor_backlash_toggle",
                                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(enableMotorBacklash = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.RestartAlt,
                                    title = "Simulation Mode",
                                    checked = cfg.simulationModeEnabled,
                                    tag = "cassette_simulation_mode_toggle",
                                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(simulationModeEnabled = it)) },
                                )
                                if (cfg.simulationModeEnabled) {
                                    StudioSliderCard(
                                        title = "Remembered Tape History",
                                        valueText = "${cfg.simulationHistoryLimit} songs",
                                        value = cfg.simulationHistoryLimit.toFloat(),
                                        range = 1f..50f,
                                        tag = "cassette_simulation_history_slider",
                                        onValueChange = {
                                            onUpdateCassettePlayerConfig(
                                                cfg.copy(simulationHistoryLimit = it.roundToInt().coerceIn(1, 50)),
                                            )
                                        },
                                    )
                                    SettingsSwitchRow(
                                        icon = Icons.Outlined.RestartAlt,
                                        title = "Auto-Rewind Remembered Tapes",
                                        checked = cfg.simulationAutoRewind,
                                        tag = "cassette_simulation_auto_rewind_toggle",
                                        onToggle = { onUpdateCassettePlayerConfig(cfg.copy(simulationAutoRewind = it)) },
                                    )
                                    if (cfg.simulationAutoRewind) {
                                        SettingsSwitchRow(
                                            icon = Icons.Filled.PlayArrow,
                                            title = "Auto-Play After Rewind",
                                            checked = cfg.simulationAutoPlayAfterRewind,
                                            tag = "cassette_simulation_auto_play_toggle",
                                            onToggle = {
                                                onUpdateCassettePlayerConfig(
                                                    cfg.copy(simulationAutoPlayAfterRewind = it),
                                                )
                                            },
                                        )
                                    }
                                }
                                StudioSliderCard(
                                    title = "Center Artwork Opacity",
                                    valueText = "${(cfg.windowArtOpacity * 100f).roundToInt()}%",
                                    value = cfg.windowArtOpacity,
                                    range = 0.10f..1.0f,
                                    tag = "cassette_window_art_slider",
                                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(windowArtOpacity = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Size",
                                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                                    value = cfg.uiSize,
                                    range = 0.50f..1.0f,
                                    tag = "cassette_player_ui_size_slider",
                                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(uiSize = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Scale",
                                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                                    value = cfg.uiScale,
                                    range = 0.70f..1.15f,
                                    tag = "cassette_player_ui_scale_slider",
                                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(uiScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Reel Spin Speed",
                                    valueText = String.format(Locale.US, "%.2fx", cfg.reelSpinSpeed),
                                    value = cfg.reelSpinSpeed,
                                    range = 0.55f..1.75f,
                                    tag = "cassette_reel_speed_slider",
                                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(reelSpinSpeed = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.VolumeUp,
                                    title = "Cassette UI Sounds",
                                    checked = cfg.uiSoundsEnabled,
                                    tag = "player_studio_active_ui_sounds_toggle",
                                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(uiSoundsEnabled = it)) },
                                )
                            }

                            PlayerUiStyle.VINYL -> {
                                val cfg = settings.vinylPlayerConfig
                                VinylAppearanceCard(
                                    cfg = cfg,
                                    onUpdate = { next ->
                                        onUpdateVinylPlayerConfig(next)
                                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                                    },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                                    title = "Full-Disc Artwork",
                                    checked = cfg.fullDiscArtwork,
                                    tag = "vinyl_full_disc_artwork_toggle",
                                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(fullDiscArtwork = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.TouchApp,
                                    title = "Disable Tonearm Seekbar",
                                    checked = cfg.disableTonearmSeekbar,
                                    tag = "vinyl_disable_tonearm_seekbar_toggle",
                                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(disableTonearmSeekbar = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Platter Strobe Rim Ticks",
                                    checked = cfg.showStrobeTicks,
                                    tag = "vinyl_strobe_ticks_toggle",
                                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(showStrobeTicks = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Speed,
                                    title = "Motor Backlash Kick",
                                    checked = cfg.enableMotorBacklash,
                                    tag = "vinyl_motor_backlash_toggle",
                                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(enableMotorBacklash = it)) },
                                )
                                StudioSliderCard(
                                    title = "Center Artwork Opacity",
                                    valueText = "${(cfg.artworkOpacity * 100f).roundToInt()}%",
                                    value = cfg.artworkOpacity,
                                    range = 0.10f..1.0f,
                                    tag = "vinyl_artwork_opacity_slider",
                                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(artworkOpacity = it)) },
                                )
                                StudioSliderCard(
                                    title = "Platter Speed",
                                    valueText = String.format(Locale.US, "%.1f RPM", cfg.platterRpm),
                                    value = cfg.platterRpm,
                                    range = 33.3f..45.0f,
                                    tag = "vinyl_rpm_slider",
                                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(platterRpm = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Size",
                                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                                    value = cfg.uiSize,
                                    range = 0.50f..1.0f,
                                    tag = "vinyl_player_ui_size_slider",
                                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(uiSize = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Scale",
                                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                                    value = cfg.uiScale,
                                    range = 0.70f..1.15f,
                                    tag = "vinyl_player_ui_scale_slider",
                                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(uiScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Groove Sheen Intensity",
                                    valueText = "${(cfg.grooveSheenIntensity * 100f).roundToInt()}%",
                                    value = cfg.grooveSheenIntensity,
                                    range = 0f..1.6f,
                                    tag = "vinyl_sheen_slider",
                                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(grooveSheenIntensity = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.VolumeUp,
                                    title = "Vinyl UI Sounds",
                                    checked = cfg.uiSoundsEnabled,
                                    tag = "player_studio_active_ui_sounds_toggle",
                                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(uiSoundsEnabled = it)) },
                                )
                            }

                            PlayerUiStyle.CD_PLAYER -> {
                                val cfg = settings.cdPlayerConfig
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                                    title = "Full-Disc Artwork",
                                    checked = cfg.fullDiscArtwork,
                                    tag = "cd_full_disc_artwork_toggle",
                                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(fullDiscArtwork = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Optical Laser Beam Glow",
                                    checked = cfg.showLaserBeam,
                                    tag = "cd_laser_beam_toggle",
                                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(showLaserBeam = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Tune,
                                    title = "Discman Lid Bezel Keys",
                                    checked = cfg.showDiscmanKeys,
                                    tag = "cd_discman_keys_toggle",
                                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(showDiscmanKeys = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Speed,
                                    title = "Spindle Motor Coast",
                                    checked = cfg.enableMotorBacklash,
                                    tag = "cd_motor_backlash_toggle",
                                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(enableMotorBacklash = it)) },
                                )
                                StudioSliderCard(
                                    title = "Center Artwork Opacity",
                                    valueText = "${(cfg.artworkOpacity * 100f).roundToInt()}%",
                                    value = cfg.artworkOpacity,
                                    range = 0.10f..1.0f,
                                    tag = "cd_artwork_opacity_slider",
                                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(artworkOpacity = it)) },
                                )
                                StudioSliderCard(
                                    title = "Holographic Sheen",
                                    valueText = "${(cfg.rainbowSheenIntensity * 100f).roundToInt()}%",
                                    value = cfg.rainbowSheenIntensity,
                                    range = 0f..1.6f,
                                    tag = "cd_rainbow_sheen_slider",
                                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(rainbowSheenIntensity = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Size",
                                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                                    value = cfg.uiSize,
                                    range = 0.50f..1.0f,
                                    tag = "cd_player_ui_size_slider",
                                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(uiSize = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Scale",
                                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                                    value = cfg.uiScale,
                                    range = 0.70f..1.15f,
                                    tag = "cd_player_ui_scale_slider",
                                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(uiScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Smoked Lid Tint",
                                    valueText = "${(cfg.lidTintAlpha * 100f).roundToInt()}%",
                                    value = cfg.lidTintAlpha,
                                    range = 0.06f..0.55f,
                                    tag = "cd_lid_tint_slider",
                                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(lidTintAlpha = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.VolumeUp,
                                    title = "CD Player UI Sounds",
                                    checked = cfg.uiSoundsEnabled,
                                    tag = "player_studio_active_ui_sounds_toggle",
                                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(uiSoundsEnabled = it)) },
                                )
                            }

                            PlayerUiStyle.CD_TRAY -> {
                                val cfg = settings.cdTrayPlayerConfig
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                                    title = "Full-Disc Artwork",
                                    checked = cfg.fullDiscArtwork,
                                    tag = "cd_tray_full_disc_artwork_toggle",
                                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(fullDiscArtwork = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Optical Laser Beam Glow",
                                    checked = cfg.showLaserBeam,
                                    tag = "cd_tray_laser_beam_toggle",
                                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(showLaserBeam = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.TouchApp,
                                    title = "Auto-Pan Camera on Eject",
                                    checked = cfg.autoPanOnTrayOpen,
                                    tag = "cd_tray_auto_pan_toggle",
                                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(autoPanOnTrayOpen = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Tune,
                                    title = "Front-Panel Deck Keys",
                                    checked = cfg.showDeckKeys,
                                    tag = "cd_tray_deck_keys_toggle",
                                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(showDeckKeys = it)) },
                                )
                                StudioSliderCard(
                                    title = "Center Artwork Opacity",
                                    valueText = "${(cfg.artworkOpacity * 100f).roundToInt()}%",
                                    value = cfg.artworkOpacity,
                                    range = 0.10f..1.0f,
                                    tag = "cd_tray_artwork_opacity_slider",
                                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(artworkOpacity = it)) },
                                )
                                StudioSliderCard(
                                    title = "Holographic Sheen",
                                    valueText = "${(cfg.rainbowSheenIntensity * 100f).roundToInt()}%",
                                    value = cfg.rainbowSheenIntensity,
                                    range = 0f..1.6f,
                                    tag = "cd_tray_rainbow_sheen_slider",
                                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(rainbowSheenIntensity = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Size",
                                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                                    value = cfg.uiSize,
                                    range = 0.50f..1.0f,
                                    tag = "cd_tray_ui_size_slider",
                                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(uiSize = it)) },
                                )
                                StudioSliderCard(
                                    title = "UI Scale",
                                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                                    value = cfg.uiScale,
                                    range = 0.70f..1.15f,
                                    tag = "cd_tray_ui_scale_slider",
                                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(uiScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Smoked Glass Tint",
                                    valueText = "${(cfg.glassTintAlpha * 100f).roundToInt()}%",
                                    value = cfg.glassTintAlpha,
                                    range = 0.06f..0.50f,
                                    tag = "cd_tray_glass_tint_slider",
                                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(glassTintAlpha = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.VolumeUp,
                                    title = "CD Tray UI Sounds",
                                    checked = cfg.uiSoundsEnabled,
                                    tag = "player_studio_active_ui_sounds_toggle",
                                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(uiSoundsEnabled = it)) },
                                )
                            }

                            PlayerUiStyle.DAZU_OSU -> {
                                val cfg = settings.dazuVisualizerConfig
                                val importCtx = androidx.compose.ui.platform.LocalContext.current
                                val beatmapPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                                ) { uri ->
                                    if (uri != null) {
                                        runCatching {
                                            val name = uri.lastPathSegment.orEmpty().lowercase()
                                            importCtx.contentResolver.openInputStream(uri)?.use { stream ->
                                                if (name.endsWith(".osz")) {
                                                    val maps = app.dazzit.player.core.OsuBeatmapImporter.parseOszArchive(stream)
                                                    maps.forEach { app.dazzit.player.core.ImportedOsuStore.save(importCtx, it) }
                                                    val first = maps.firstOrNull()
                                                    val msg = if (first != null) {
                                                        "Saved ${maps.size} map(s) for dazu!: ${first.title} (${first.objects.size} objects)"
                                                    } else "No beatmaps found in archive"
                                                    android.widget.Toast.makeText(importCtx, msg, android.widget.Toast.LENGTH_LONG).show()
                                                } else {
                                                    val text = stream.bufferedReader(Charsets.UTF_8).readText()
                                                    val map = app.dazzit.player.core.OsuBeatmapImporter.parseOsuText(text)
                                                    app.dazzit.player.core.ImportedOsuStore.save(importCtx, map)
                                                    android.widget.Toast.makeText(
                                                        importCtx,
                                                        "Saved for dazu!: ${map.title} [${map.version}] (${map.objects.size} objects)",
                                                        android.widget.Toast.LENGTH_LONG,
                                                    ).show()
                                                }
                                            }
                                        }.onFailure { err ->
                                            android.widget.Toast.makeText(
                                                importCtx,
                                                "Import failed: ${err.message}",
                                                android.widget.Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = { beatmapPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("dazu_import_beatmap_button"),
                                ) {
                                    Text("Import Beatmap (.osu / .osz)")
                                }
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.TouchApp,
                                    title = "Playable dazu! (Tap Circles)",
                                    checked = cfg.interactiveMode,
                                    tag = "dazu_interactive_mode_toggle",
                                    onToggle = {
                                        onUpdateDazuVisualizerConfig(
                                            cfg.copy(interactiveMode = it),
                                        )
                                    },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.FavoriteBorder,
                                    title = "Health Drain (HP)",
                                    checked = cfg.hpDrainEnabled,
                                    tag = "dazu_hp_drain_toggle",
                                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(hpDrainEnabled = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.FavoriteBorder,
                                    title = "Fail on 0% HP (Visual)",
                                    checked = cfg.failEnabled,
                                    tag = "dazu_fail_enabled_toggle",
                                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(failEnabled = it)) },
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Game Sounds",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    app.dazzit.player.ui.hig.HigSegmentedControl(
                                        options = app.dazzit.player.data.DazuFeedbackSoundMode.entries.map { it.label },
                                        selectedIndex = app.dazzit.player.data.DazuFeedbackSoundMode.entries.indexOf(cfg.soundMode).coerceAtLeast(0),
                                        onSelect = { idx ->
                                            val next = app.dazzit.player.data.DazuFeedbackSoundMode.entries.getOrNull(idx) ?: return@HigSegmentedControl
                                            onUpdateDazuVisualizerConfig(
                                                cfg.copy(
                                                    soundMode = next,
                                                    hitSoundsEnabled = next == app.dazzit.player.data.DazuFeedbackSoundMode.BOTH ||
                                                        next == app.dazzit.player.data.DazuFeedbackSoundMode.HIT_ONLY,
                                                ),
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("dazu_game_sounds_segmented"),
                                    )
                                }
                                StudioSliderCard(
                                    title = "Game Sounds Volume",
                                    valueText = "${(cfg.hitSoundVolume * 100f).roundToInt()}%",
                                    value = cfg.hitSoundVolume,
                                    range = 0f..1f,
                                    tag = "dazu_hit_sound_volume_slider",
                                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(hitSoundVolume = it)) },
                                )
                                StudioSegmentedChoiceRow(
                                    title = "Skin",
                                    options = app.dazzit.player.data.DazuSkin.entries.map { it.title },
                                    selectedIndex = cfg.skin.ordinal,
                                    tagPrefix = "dazu_skin",
                                    onSelect = { idx ->
                                        onUpdateDazuVisualizerConfig(
                                            cfg.copy(skin = app.dazzit.player.data.DazuSkin.entries[idx]),
                                        )
                                    },
                                )
                                StudioSegmentedChoiceRow(
                                    title = "Difficulty",
                                    options = app.dazzit.player.data.DazuDifficultyTier.entries.map { it.title },
                                    selectedIndex = cfg.difficultyTier.ordinal,
                                    tagPrefix = "dazu_diff",
                                    onSelect = { idx ->
                                        onUpdateDazuVisualizerConfig(
                                            cfg.copy(difficultyTier = app.dazzit.player.data.DazuDifficultyTier.entries[idx]),
                                        )
                                    },
                                )
                                StudioSegmentedChoiceRow(
                                    title = "Auto-Cursor Skill",
                                    options = app.dazzit.player.data.DazuProficiencyPreset.entries.map { it.shortLabel },
                                    selectedIndex = cfg.proficiencyPreset.ordinal,
                                    tagPrefix = "dazu_skill",
                                    onSelect = { idx ->
                                        onUpdateDazuVisualizerConfig(
                                            cfg.copy(proficiencyPreset = app.dazzit.player.data.DazuProficiencyPreset.entries[idx]),
                                        )
                                    },
                                )
                                VisualizerBlurControlsCard(
                                    title = "dazu!",
                                    autoBlurOnSongStart = cfg.autoBlurOnSongStart,
                                    blurStrengthDp = cfg.blurStrengthDp,
                                    blurEffect = cfg.blurEffect,
                                    dimAlpha = cfg.backgroundDimAlpha,
                                    tagPrefix = "dazu",
                                    onAutoBlurChange = { onUpdateDazuVisualizerConfig(cfg.copy(autoBlurOnSongStart = it)) },
                                    onBlurStrengthChange = { onUpdateDazuVisualizerConfig(cfg.copy(blurStrengthDp = it)) },
                                    onBlurEffectChange = { onUpdateDazuVisualizerConfig(cfg.copy(blurEffect = it)) },
                                    onDimAlphaChange = { onUpdateDazuVisualizerConfig(cfg.copy(backgroundDimAlpha = it)) },
                                )
                                StudioSliderCard(
                                    title = "Approach Speed (AR)",
                                    valueText = String.format(Locale.US, "%.2fx", cfg.approachSpeed),
                                    value = cfg.approachSpeed,
                                    range = 0.6f..1.6f,
                                    tag = "dazu_approach_speed_slider",
                                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(approachSpeed = it)) },
                                )
                                StudioSliderCard(
                                    title = "Circle Size",
                                    valueText = "${(cfg.circleScale * 100f).roundToInt()}%",
                                    value = cfg.circleScale,
                                    range = 0.7f..1.35f,
                                    tag = "dazu_circle_size_slider",
                                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(circleScale = it)) },
                                )
                                StudioSliderCard(
                                    title = "Note Density",
                                    valueText = "${(cfg.beatDensity * 100f).roundToInt()}%",
                                    value = cfg.beatDensity,
                                    range = 0.4f..1.5f,
                                    tag = "dazu_density_slider",
                                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(beatDensity = it)) },
                                )
                                StudioSliderCard(
                                    title = "Visual Offset (DAC / BT)",
                                    valueText = "${if (cfg.visualOffsetMs > 0) "+" else ""}${cfg.visualOffsetMs} ms",
                                    value = cfg.visualOffsetMs.toFloat(),
                                    range = -150f..150f,
                                    tag = "dazu_visual_offset_slider",
                                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(visualOffsetMs = it.roundToInt())) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Show Auto-Cursor Trail",
                                    checked = cfg.showCursorTrail,
                                    tag = "dazu_cursor_trail_toggle",
                                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(showCursorTrail = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Combo & Accuracy HUD",
                                    checked = cfg.showComboHud,
                                    tag = "dazu_combo_hud_toggle",
                                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(showComboHud = it)) },
                                )
                            }

                            PlayerUiStyle.DAZHU_GD -> {
                                val cfg = settings.dazhuVisualizerConfig
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.TouchApp,
                                    title = "Interactive Play Mode (Tap to Jump / Fly)",
                                    checked = cfg.interactiveMode,
                                    tag = "dazhu_interactive_mode_toggle",
                                    onToggle = { onUpdateDazhuVisualizerConfig(cfg.copy(interactiveMode = it)) },
                                )
                                VisualizerBlurControlsCard(
                                    title = "dazhu",
                                    autoBlurOnSongStart = cfg.autoBlurOnSongStart,
                                    blurStrengthDp = cfg.blurStrengthDp,
                                    blurEffect = cfg.blurEffect,
                                    dimAlpha = cfg.backgroundDimAlpha,
                                    tagPrefix = "dazhu",
                                    onAutoBlurChange = { onUpdateDazhuVisualizerConfig(cfg.copy(autoBlurOnSongStart = it)) },
                                    onBlurStrengthChange = { onUpdateDazhuVisualizerConfig(cfg.copy(blurStrengthDp = it)) },
                                    onBlurEffectChange = { onUpdateDazhuVisualizerConfig(cfg.copy(blurEffect = it)) },
                                    onDimAlphaChange = { onUpdateDazhuVisualizerConfig(cfg.copy(backgroundDimAlpha = it)) },
                                )
                                StudioSliderCard(
                                    title = "Scroll Speed",
                                    valueText = String.format(Locale.US, "%.2fx", cfg.scrollSpeed),
                                    value = cfg.scrollSpeed,
                                    range = 0.65f..1.65f,
                                    tag = "dazhu_scroll_speed_slider",
                                    onValueChange = { onUpdateDazhuVisualizerConfig(cfg.copy(scrollSpeed = it)) },
                                )
                                StudioSliderCard(
                                    title = "Obstacle Intensity",
                                    valueText = "${(cfg.obstacleDensity * 100f).roundToInt()}%",
                                    value = cfg.obstacleDensity,
                                    range = 0.4f..1.5f,
                                    tag = "dazhu_obstacle_density_slider",
                                    onValueChange = { onUpdateDazhuVisualizerConfig(cfg.copy(obstacleDensity = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Beat-Synced Ground & Grid Pulse",
                                    checked = cfg.showGroundPulse,
                                    tag = "dazhu_ground_pulse_toggle",
                                    onToggle = { onUpdateDazhuVisualizerConfig(cfg.copy(showGroundPulse = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Layers,
                                    title = "Mode Portals (Cube / Ship / Wave / UFO)",
                                    checked = cfg.enableModePortals,
                                    tag = "dazhu_mode_portals_toggle",
                                    onToggle = { onUpdateDazhuVisualizerConfig(cfg.copy(enableModePortals = it)) },
                                )
                                val dazhuCtx = androidx.compose.ui.platform.LocalContext.current
                                val dazhuCoursePicker = androidx.activity.compose.rememberLauncherForActivityResult(
                                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                                ) { uri ->
                                    if (uri != null) {
                                        runCatching {
                                            dazhuCtx.contentResolver.openInputStream(uri)?.use { stream ->
                                                val text = stream.bufferedReader(Charsets.UTF_8).readText()
                                                val title = uiState.activeTrack?.title ?: "default"
                                                val artist = uiState.activeTrack?.artist ?: ""
                                                val count = app.dazzit.player.core.DazhuCourseImporter.saveForTrack(dazhuCtx, title, artist, text)
                                                val msg = if (count > 0) {
                                                    "Saved $count dazhu elements for $title"
                                                } else "No valid dazhu elements found (.json or .csv)"
                                                android.widget.Toast.makeText(dazhuCtx, msg, android.widget.Toast.LENGTH_LONG).show()
                                            }
                                        }.onFailure { err ->
                                            android.widget.Toast.makeText(
                                                dazhuCtx,
                                                "Course import failed: ${err.message}",
                                                android.widget.Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                }
                                app.dazzit.player.ui.hig.HigButton(
                                    text = "Import dazhu Course (.json / .csv)",
                                    onClick = { dazhuCoursePicker.launch(arrayOf("*/*")) },
                                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                                    modifier = Modifier.fillMaxWidth().testTag("dazhu_import_course_button"),
                                )
                                app.dazzit.player.ui.hig.HigButton(
                                    text = "Export dazhu Course (.json)",
                                    onClick = {
                                        val title = uiState.activeTrack?.title ?: "default"
                                        val artist = uiState.activeTrack?.artist ?: ""
                                        val payload = """{"title":"$title","artist":"$artist","elements":[]}"""
                                        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "application/json"
                                            putExtra(android.content.Intent.EXTRA_SUBJECT, "dazhu Course · $title")
                                            putExtra(android.content.Intent.EXTRA_TEXT, payload)
                                        }
                                        dazhuCtx.startActivity(android.content.Intent.createChooser(intent, "Export dazhu Course"))
                                    },
                                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                                    modifier = Modifier.fillMaxWidth().testTag("dazhu_export_course_button"),
                                )
                            }

                            PlayerUiStyle.APPLE_MUSIC -> {
                                val cfg = settings.appleMusicPlayerConfig
                                StudioSliderCard(
                                    title = "Progressive Blur Dissolve",
                                    valueText = "${(cfg.blurDissolveHeightFraction * 100f).roundToInt()}%",
                                    value = cfg.blurDissolveHeightFraction,
                                    range = 0.14f..0.45f,
                                    tag = "apple_music_blur_slider",
                                    onValueChange = { onUpdateAppleMusicPlayerConfig(cfg.copy(blurDissolveHeightFraction = it)) },
                                )
                                StudioSliderCard(
                                    title = "Top Artwork Height Ratio",
                                    valueText = "${(cfg.artworkTopFraction * 100f).roundToInt()}%",
                                    value = cfg.artworkTopFraction,
                                    range = 0.42f..0.68f,
                                    tag = "apple_music_artwork_height_slider",
                                    onValueChange = { onUpdateAppleMusicPlayerConfig(cfg.copy(artworkTopFraction = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.VolumeUp,
                                    title = "Show Quick Volume Slider",
                                    checked = cfg.showQuickVolumeSlider,
                                    tag = "apple_music_volume_toggle",
                                    onToggle = { onUpdateAppleMusicPlayerConfig(cfg.copy(showQuickVolumeSlider = it)) },
                                )
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Show Lossless Badge",
                                    checked = cfg.showLosslessBadge,
                                    tag = "apple_music_lossless_badge_toggle",
                                    onToggle = { onUpdateAppleMusicPlayerConfig(cfg.copy(showLosslessBadge = it)) },
                                )
                                LiveBackdropSelectorRow(
                                    selected = settings.playerBackdropStyle,
                                    onSelect = { style ->
                                        onSetPlayerBackdropStyle(style)
                                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                                    },
                                )
                            }
                        }
                    }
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
                        androidx.compose.material3.Slider(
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

@Composable
private fun PlayerUiLivePreviewCard(
    style: PlayerUiStyle,
    settings: UserSettings,
    track: LibraryTrack?,
    isPlaying: Boolean,
    isMechanismOpen: Boolean,
    onTogglePlay: () -> Unit,
    onToggleMechanism: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val colorScheme = MaterialTheme.colorScheme
    val spinDeg = rememberContinuousSpinAngle(
        isPlaying = isPlaying && !isMechanismOpen,
        degreesPerSecond = when (style) {
            PlayerUiStyle.VINYL -> 66.67f * (settings.vinylPlayerConfig.platterRpm / 33.3f)
            PlayerUiStyle.CD_PLAYER, PlayerUiStyle.CD_TRAY -> 185f
            PlayerUiStyle.CASSETTE -> 96f * settings.cassettePlayerConfig.reelSpinSpeed
            else -> 0f
        },
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )
    val mechProgress by animateFloatAsState(
        targetValue = if (isMechanismOpen) 1f else 0f,
        animationSpec = motion.smoothSpringSpec(),
        label = "studioPreviewMech",
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("player_studio_preview"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        border = androidx.compose.foundation.BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live Preview Canvas Stage
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colorScheme.surfaceContainerLowest,
                                colorScheme.surfaceContainer,
                            ),
                        ),
                    )
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val previewStageScale = when (style) {
                    PlayerUiStyle.DEFAULT -> settings.defaultPlayerConfig.uiSize * settings.defaultPlayerConfig.uiScale
                    PlayerUiStyle.COVERFLOW -> settings.coverFlowPlayerConfig.uiSize * settings.coverFlowPlayerConfig.uiScale
                    PlayerUiStyle.CASSETTE -> settings.cassettePlayerConfig.uiSize * settings.cassettePlayerConfig.uiScale
                    PlayerUiStyle.VINYL -> settings.vinylPlayerConfig.uiSize * settings.vinylPlayerConfig.uiScale
                    PlayerUiStyle.CD_PLAYER -> settings.cdPlayerConfig.uiSize * settings.cdPlayerConfig.uiScale
                    PlayerUiStyle.CD_TRAY -> settings.cdTrayPlayerConfig.uiSize * settings.cdTrayPlayerConfig.uiScale
                    PlayerUiStyle.DAZU_OSU -> 1f
                    PlayerUiStyle.DAZHU_GD -> 1f
                    PlayerUiStyle.APPLE_MUSIC -> 1f
                }.coerceIn(0.55f, 1.15f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = previewStageScale
                            scaleY = previewStageScale
                        },
                    contentAlignment = Alignment.Center,
                ) {
                when (style) {
                    PlayerUiStyle.DEFAULT -> {
                        val cfg = settings.defaultPlayerConfig
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorScheme.primary.copy(alpha = cfg.ambientBackdropAlpha * 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size((134f * cfg.artworkScale).coerceIn(84f, 172f).dp)
                                    .clip(RoundedCornerShape(cfg.artworkCornerDp.dp))
                                    .border(1.5.dp, colorScheme.primary.copy(alpha = 0.55f), RoundedCornerShape(cfg.artworkCornerDp.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                StitchTrackArtwork(
                                    uri = track?.uri,
                                    contentDescription = "Default player preview",
                                    maxDimPx = 280,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (cfg.showArtworkWaveOverlay) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp)
                                            .align(Alignment.BottomCenter)
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, colorScheme.primary.copy(alpha = 0.35f)),
                                                ),
                                            ),
                                    )
                                }
                            }
                            if (cfg.showCodecBadge) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colorScheme.primaryContainer)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text("FLAC · 96k", style = MonoSmStyle, color = colorScheme.onPrimaryContainer)
                                }
                            }
                        }
                    }

                    PlayerUiStyle.COVERFLOW -> {
                        val cfg = settings.coverFlowPlayerConfig
                        val cardSize = (cfg.coverSizeDp * 0.42f).coerceIn(76f, 128f).dp
                        val density = LocalDensity.current
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorScheme.secondary.copy(alpha = cfg.ambientBackdropAlpha * 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy((-14).dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(-1, 0, 1).forEach { slot ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .size(if (slot == 0) cardSize else cardSize * 0.78f)
                                                .graphicsLayer {
                                                    cameraDistance = 12f * density.density
                                                    rotationY = -slot * cfg.sideTiltDeg
                                                    alpha = if (slot == 0) 1f else 0.72f
                                                }
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colorScheme.surfaceContainerHighest)
                                                .border(
                                                    1.dp,
                                                    if (slot == 0) colorScheme.primary else colorScheme.outlineVariant,
                                                    RoundedCornerShape(10.dp),
                                                ),
                                        ) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                contentDescription = "Cover Flow preview tile",
                                                maxDimPx = 220,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        if (cfg.showReflection) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .width(if (slot == 0) cardSize else cardSize * 0.78f)
                                                    .height(16.dp)
                                                    .graphicsLayer {
                                                        alpha = cfg.reflectionAlpha
                                                    }
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(
                                                        Brush.verticalGradient(
                                                            listOf(colorScheme.primary.copy(alpha = 0.45f), Color.Transparent),
                                                        ),
                                                    ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.CASSETTE -> {
                        val cfg = settings.cassettePlayerConfig
                        val density = LocalDensity.current
                        Column(
                            modifier = Modifier
                                .width(228.dp)
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            if (cfg.showWalkmanKeys) {
                                // Flush top-edge Walkman piano keys (no wrapper pill)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                        .height(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    listOf(1f, 1.35f, 1f, 1f, 1f).forEachIndexed { idx, weightVal ->
                                        val isPressed = (idx == 1 && isPlaying) || (idx == 4 && isMechanismOpen)
                                        Box(
                                            modifier = Modifier
                                                .weight(weightVal)
                                                .height(if (isPressed) 9.dp else 13.dp)
                                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                                .background(
                                                    when {
                                                        idx == 4 && isMechanismOpen -> colorScheme.tertiary
                                                        idx == 1 && isPlaying -> colorScheme.primary
                                                        else -> colorScheme.surfaceContainerHighest
                                                    },
                                                )
                                                .border(
                                                    0.8.dp,
                                                    colorScheme.outlineVariant,
                                                    RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                                                ),
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(132.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                // Recessed Walkman bay + pure-hardware cassette shell
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colorScheme.surfaceContainerLowest)
                                        .border(1.2.dp, colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                        .padding(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                translationY = -mechProgress * 6f
                                            }
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colorScheme.surfaceContainerHigh)
                                            .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                            .padding(6.dp),
                                    ) {
                                        if (cfg.windowArtOpacity > 0.01f) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                contentDescription = null,
                                                maxDimPx = 220,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .alpha(cfg.windowArtOpacity),
                                            )
                                        }
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            // Top 2/3 primary + 1/3 tertiary accent stripe + LED
                                            val stripeH = 3.dp.toPx()
                                            val stripeW = size.width * 0.80f
                                            drawRoundRect(
                                                color = colorScheme.primary,
                                                topLeft = Offset(8.dp.toPx(), 2.dp.toPx()),
                                                size = Size(stripeW * 0.66f, stripeH),
                                                cornerRadius = CornerRadius(stripeH * 0.5f),
                                            )
                                            drawRoundRect(
                                                color = colorScheme.tertiary,
                                                topLeft = Offset(8.dp.toPx() + stripeW * 0.68f, 2.dp.toPx()),
                                                size = Size(stripeW * 0.32f, stripeH),
                                                cornerRadius = CornerRadius(stripeH * 0.5f),
                                            )
                                            drawCircle(
                                                color = if (isPlaying) colorScheme.primary else colorScheme.outlineVariant,
                                                radius = 2.dp.toPx(),
                                                center = Offset(size.width - 10.dp.toPx(), 3.5.dp.toPx()),
                                            )
                                            if (cfg.showMicroScrews) {
                                                val ins = 4.dp.toPx()
                                                listOf(
                                                    Offset(ins, ins),
                                                    Offset(size.width - ins, ins),
                                                    Offset(ins, size.height - ins),
                                                    Offset(size.width - ins, size.height - ins),
                                                ).forEach { pt ->
                                                    drawCircle(colorScheme.outlineVariant, 2.dp.toPx(), pt)
                                                }
                                            }
                                            // Smoked acrylic center window + 8-spoke toothed hubs
                                            val winTop = size.height * 0.22f
                                            val winH = size.height * 0.52f
                                            drawRoundRect(
                                                color = Color(0xFF0A0F12).copy(alpha = 0.72f),
                                                topLeft = Offset(size.width * 0.08f, winTop),
                                                size = Size(size.width * 0.84f, winH),
                                                cornerRadius = CornerRadius(6.dp.toPx()),
                                            )
                                            val cL = Offset(size.width * 0.31f, winTop + winH * 0.5f)
                                            val cR = Offset(size.width * 0.69f, winTop + winH * 0.5f)
                                            val hubR = 12.dp.toPx()
                                            listOf(cL to spinDeg, cR to spinDeg * 1.15f).forEach { (c, ang) ->
                                                drawCircle(colorScheme.surfaceContainerLowest, hubR * 1.38f, c)
                                                drawCircle(colorScheme.onSurface.copy(alpha = 0.88f), hubR, c, style = Stroke(1.8.dp.toPx()))
                                                rotate(ang, pivot = c) {
                                                    for (i in 0 until 8) {
                                                        val rad = Math.toRadians(i * 45.0)
                                                        drawLine(
                                                            colorScheme.primary,
                                                            Offset((c.x + cos(rad) * hubR * 0.35f).toFloat(), (c.y + sin(rad) * hubR * 0.35f).toFloat()),
                                                            Offset((c.x + cos(rad) * hubR * 0.86f).toFloat(), (c.y + sin(rad) * hubR * 0.86f).toFloat()),
                                                            strokeWidth = 1.6.dp.toPx(),
                                                        )
                                                    }
                                                }
                                            }
                                            // Pure-hardware bottom trapezoid bridge
                                            drawRoundRect(
                                                color = colorScheme.surfaceContainerLowest.copy(alpha = 0.82f),
                                                topLeft = Offset(size.width * 0.18f, size.height * 0.80f),
                                                size = Size(size.width * 0.64f, size.height * 0.18f),
                                                cornerRadius = CornerRadius(3.dp.toPx()),
                                            )
                                        }
                                    }
                                }
                                // Bottom-hinged bezeled cassette door
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            cameraDistance = 12f * density.density
                                            transformOrigin = TransformOrigin(0.5f, 1.0f)
                                            rotationX = -mechProgress * 56f
                                            alpha = 1f - mechProgress * 0.38f
                                        }
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colorScheme.surface.copy(alpha = 0.16f))
                                        .border(
                                            1.dp,
                                            colorScheme.outlineVariant.copy(alpha = 0.55f),
                                            RoundedCornerShape(14.dp),
                                        ),
                                )
                            }
                            if (cfg.showVuMeter) {
                                Spacer(Modifier.height(5.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(colorScheme.surfaceContainer)
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text("VU", style = MonoSmStyle, color = colorScheme.primary)
                                    repeat(10) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(
                                                    if (isPlaying && idx < 7) colorScheme.secondary
                                                    else colorScheme.outlineVariant.copy(alpha = 0.35f),
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.VINYL -> {
                        val cfg = settings.vinylPlayerConfig
                        Box(
                            modifier = Modifier.size(182.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Bezel-free 12" vinyl disc directly on bare stage (optional strobe ticks)
                            if (cfg.showStrobeTicks) {
                                Canvas(modifier = Modifier.size(168.dp)) {
                                    val c = Offset(size.width * 0.5f, size.height * 0.5f)
                                    val r = size.minDimension * 0.5f
                                    for (i in 0 until 48) {
                                        rotate(i * 7.5f, pivot = c) {
                                            drawLine(
                                                colorScheme.onSurface.copy(alpha = 0.20f),
                                                Offset(c.x, c.y - r + 1.dp.toPx()),
                                                Offset(c.x, c.y - r + 4.dp.toPx()),
                                                strokeWidth = 1.dp.toPx(),
                                            )
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(156.dp)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                // Rotating pressed vinyl + center label
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { rotationZ = spinDeg }
                                        .clip(CircleShape)
                                        .background(Color(0xFF0B0F10)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (cfg.fullDiscArtwork) {
                                        StitchTrackArtwork(
                                            uri = track?.uri,
                                            contentDescription = "Full-disc vinyl preview",
                                            maxDimPx = 300,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .alpha(cfg.artworkOpacity.coerceIn(0.10f, 1.0f)),
                                        )
                                    }
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                                        val r = size.minDimension * 0.5f
                                        val sheen = cfg.grooveSheenIntensity
                                        var gr = r * 0.36f
                                        while (gr < r - 2.5.dp.toPx()) {
                                            drawCircle(
                                                Color.White.copy(alpha = (0.07f * sheen).coerceIn(0f, 0.25f)),
                                                radius = gr,
                                                center = c,
                                                style = Stroke(0.75.dp.toPx()),
                                            )
                                            gr += 3.5.dp.toPx()
                                        }
                                    }
                                    if (!cfg.fullDiscArtwork) {
                                        Box(
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(CircleShape)
                                                .border(1.5.dp, colorScheme.outlineVariant, CircleShape),
                                        ) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                contentDescription = "Vinyl label preview",
                                                maxDimPx = 180,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .alpha(cfg.artworkOpacity.coerceIn(0.10f, 1.0f)),
                                            )
                                        }
                                    }
                                }
                                // Stationary anisotropic specular sheen + chrome center spindle
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val sheen = cfg.grooveSheenIntensity
                                    drawCircle(
                                        brush = Brush.sweepGradient(
                                            0.0f to Color.Transparent,
                                            0.12f to Color.White.copy(alpha = (0.14f * sheen).coerceIn(0f, 0.28f)),
                                            0.26f to Color.Transparent,
                                            0.62f to Color.White.copy(alpha = (0.12f * sheen).coerceIn(0f, 0.24f)),
                                            0.78f to Color.Transparent,
                                            1.0f to Color.Transparent,
                                        ),
                                    )
                                    drawCircle(
                                        color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        style = Stroke(1.dp.toPx()),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.surfaceContainerHighest)
                                        .border(1.dp, colorScheme.outline, CircleShape),
                                )
                            }
                            // Bottom-left machined gimbal & S-tonearm (no dashed seekbar arc)
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val pivot = Offset(size.width * 0.16f, size.height * 0.86f)
                                val armR = size.minDimension * 0.50f
                                drawCircle(colorScheme.surfaceContainerHighest, 11.dp.toPx(), pivot)
                                drawCircle(colorScheme.outlineVariant, 11.dp.toPx(), pivot, style = Stroke(1.dp.toPx()))
                                drawCircle(colorScheme.primary, 4.dp.toPx(), pivot)
                                val tipAngle = if (isPlaying) -122f else -92f
                                rotate(tipAngle, pivot = pivot) {
                                    drawLine(
                                        color = Color(0xFFD4DCE0),
                                        start = pivot,
                                        end = Offset(pivot.x + 5.dp.toPx(), pivot.y + armR),
                                        strokeWidth = 3.dp.toPx(),
                                        cap = StrokeCap.Round,
                                    )
                                    drawRoundRect(
                                        color = Color(0xFF2B3438),
                                        topLeft = Offset(pivot.x + 1.dp.toPx(), pivot.y + armR - 4.dp.toPx()),
                                        size = Size(8.dp.toPx(), 13.dp.toPx()),
                                        cornerRadius = CornerRadius(2.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }

                    PlayerUiStyle.APPLE_MUSIC -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.verticalGradient(
                                        0f to colorScheme.primary.copy(alpha = 0.55f),
                                        0.62f to colorScheme.surfaceContainerHighest,
                                        1f to Color(0xFF0A0C12),
                                    ),
                                ),
                        ) {
                            StitchTrackArtwork(
                                uri = track?.uri,
                                contentDescription = "Dazzle style preview",
                                maxDimPx = 320,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(142.dp)
                                    .align(Alignment.TopCenter),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(100.dp)
                                    .align(Alignment.BottomCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.45f to Color(0xFF0B0D14).copy(alpha = 0.85f),
                                            1f to Color(0xFF07080C),
                                        ),
                                    ),
                                contentAlignment = Alignment.BottomStart,
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = track?.title ?: "Edge-to-Edge Artwork",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Progressive Blur · Ambient Backdrop",
                                        style = MonoSmStyle,
                                        color = Color.White.copy(alpha = 0.72f),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    PlayerUiStyle.CD_PLAYER -> {
                        val cfg = settings.cdPlayerConfig
                        val density = LocalDensity.current
                        Box(
                            modifier = Modifier.size(182.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Circular Discman chassis
                            Box(
                                modifier = Modifier
                                    .size(164.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.surfaceContainerHigh)
                                    .border(1.5.dp, colorScheme.outlineVariant, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(modifier = Modifier.size(138.dp)) {
                                    CompactDiscSurfaceContent(
                                        track = track,
                                        spinAngleDeg = spinDeg,
                                        fullDiscArtwork = cfg.fullDiscArtwork,
                                        rainbowSheenIntensity = cfg.rainbowSheenIntensity,
                                        artworkOpacity = cfg.artworkOpacity,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                // Stationary horizontal right-half optical laser sled glow
                                if (cfg.showLaserBeam && isPlaying && !isMechanismOpen) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val laserPos = Offset(size.width * 0.72f, size.height * 0.50f)
                                        drawCircle(
                                            color = colorScheme.primary.copy(alpha = 0.28f),
                                            radius = 9.dp.toPx(),
                                            center = laserPos,
                                        )
                                        drawCircle(
                                            color = colorScheme.primary,
                                            radius = 2.6.dp.toPx(),
                                            center = laserPos,
                                        )
                                    }
                                }
                                // Bottom-hinged circular smoked-glass lid (opens forward toward viewer)
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            cameraDistance = 12f * density.density
                                            transformOrigin = TransformOrigin(0.5f, 1.0f)
                                            rotationX = -mechProgress * 58f
                                            translationY = mechProgress * 6f
                                            alpha = 1f - mechProgress * 0.30f
                                        }
                                        .clip(CircleShape)
                                        .background(colorScheme.surface.copy(alpha = cfg.lidTintAlpha))
                                        .border(
                                            1.dp,
                                            colorScheme.outlineVariant.copy(alpha = 0.65f),
                                            CircleShape,
                                        ),
                                )
                            }
                            // Straddling bottom-edge pill console (#discman-keys)
                            if (cfg.showDiscmanKeys) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(y = (-2).dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colorScheme.surfaceContainerLowest)
                                        .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(999.dp))
                                        .padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                                ) {
                                    repeat(4) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .width(24.dp)
                                                .height(14.dp)
                                                .clip(
                                                    RoundedCornerShape(
                                                        topStart = if (idx == 0) 999.dp else 3.dp,
                                                        bottomStart = if (idx == 0) 999.dp else 3.dp,
                                                        topEnd = if (idx == 3) 999.dp else 3.dp,
                                                        bottomEnd = if (idx == 3) 999.dp else 3.dp,
                                                    ),
                                                )
                                                .background(
                                                    if (idx == 1 && isPlaying) colorScheme.primary
                                                    else colorScheme.surfaceContainerHighest,
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.CD_TRAY -> {
                        val cfg = settings.cdTrayPlayerConfig
                        val panY = if (cfg.autoPanOnTrayOpen) -mechProgress * 18f else 0f
                        Box(
                            modifier = Modifier
                                .size(width = 166.dp, height = 160.dp)
                                .graphicsLayer { translationY = panY },
                            contentAlignment = Alignment.Center,
                        ) {
                            // Hi-Fi Deck Chassis
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colorScheme.surfaceContainerHigh)
                                    .border(1.2.dp, colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                            )
                            // Extending Tray Carriage
                            Box(
                                modifier = Modifier
                                    .size(134.dp)
                                    .offset { IntOffset(0, (mechProgress * 56f).roundToInt()) }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colorScheme.surfaceContainer)
                                    .border(
                                        1.dp,
                                        colorScheme.outlineVariant.copy(alpha = if (isMechanismOpen) 0.85f else 0.45f),
                                        RoundedCornerShape(12.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(modifier = Modifier.size(116.dp)) {
                                    CompactDiscSurfaceContent(
                                        track = track,
                                        spinAngleDeg = spinDeg,
                                        fullDiscArtwork = cfg.fullDiscArtwork,
                                        rainbowSheenIntensity = cfg.rainbowSheenIntensity,
                                        artworkOpacity = cfg.artworkOpacity,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            // Fixed Smoked-Glass Top Window (clean: top-right LED + bottom dash + optional laser beam)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colorScheme.surface.copy(alpha = cfg.glassTintAlpha)),
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawCircle(
                                        color = if (isPlaying && !isMechanismOpen) colorScheme.primary else colorScheme.outlineVariant,
                                        radius = 2.5.dp.toPx(),
                                        center = Offset(size.width - 12.dp.toPx(), 12.dp.toPx()),
                                    )
                                    if (cfg.showLaserBeam && isPlaying && !isMechanismOpen) {
                                        val laserPos = Offset(size.width * 0.72f, size.height * 0.50f)
                                        drawCircle(
                                            color = colorScheme.primary.copy(alpha = 0.28f),
                                            radius = 8.dp.toPx(),
                                            center = laserPos,
                                        )
                                        drawCircle(
                                            color = colorScheme.primary,
                                            radius = 2.4.dp.toPx(),
                                            center = laserPos,
                                        )
                                    }
                                }
                            }
                            // Straddling bottom-edge pill console (#deck-keys)
                            if (cfg.showDeckKeys) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(y = 8.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colorScheme.surfaceContainerLowest)
                                        .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(999.dp))
                                        .padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                                ) {
                                    listOf(20.dp, 26.dp, 20.dp, 20.dp, 20.dp).forEachIndexed { idx, w ->
                                        Box(
                                            modifier = Modifier
                                                .width(w)
                                                .height(14.dp)
                                                .clip(
                                                    RoundedCornerShape(
                                                        topStart = if (idx == 0) 999.dp else 3.dp,
                                                        bottomStart = if (idx == 0) 999.dp else 3.dp,
                                                        topEnd = if (idx == 4) 999.dp else 3.dp,
                                                        bottomEnd = if (idx == 4) 999.dp else 3.dp,
                                                    ),
                                                )
                                                .background(
                                                    when {
                                                        idx == 4 && isMechanismOpen -> colorScheme.tertiary
                                                        idx == 1 && isPlaying -> colorScheme.primary
                                                        else -> colorScheme.surfaceContainerHighest
                                                    },
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.DAZU_OSU -> {
                        val cfg = settings.dazuVisualizerConfig
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF0A0D14)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val p1 = Offset(w * 0.28f, h * 0.62f)
                                val p2 = Offset(w * 0.54f, h * 0.34f)
                                val p3 = Offset(w * 0.76f, h * 0.60f)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.25f),
                                    start = p1,
                                    end = p2,
                                    strokeWidth = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                                )
                                drawLine(
                                    color = Color.White.copy(alpha = 0.25f),
                                    start = p2,
                                    end = p3,
                                    strokeWidth = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                                )
                                listOf(
                                    Triple(p1, Color(0xFFFF66AB), 1.0f),
                                    Triple(p2, Color(0xFF38BDF8), 1.45f),
                                    Triple(p3, Color(0xFFA855F7), 1.85f),
                                ).forEach { (pt, col, ringMult) ->
                                    val r = 20.dp.toPx() * cfg.circleScale
                                    drawCircle(col.copy(alpha = 0.32f), radius = r, center = pt)
                                    drawCircle(Color.White, radius = r, center = pt, style = Stroke(2.4.dp.toPx()))
                                    drawCircle(col.copy(alpha = 0.85f), radius = r * ringMult, center = pt, style = Stroke(2.dp.toPx()))
                                }
                            }
                            Text(
                                text = "dazu! · ${if (cfg.interactiveMode) "Playable" else "Visualizer"}",
                                style = MonoSmStyle,
                                color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp),
                            )
                        }
                    }

                    PlayerUiStyle.DAZHU_GD -> {
                        val cfg = settings.dazhuVisualizerConfig
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.verticalGradient(listOf(Color(0xFF0A1026), Color(0xFF141D3D))),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val groundY = h * 0.78f
                                drawLine(Color(0xFF38BDF8), Offset(0f, groundY), Offset(w, groundY), strokeWidth = 2.5.dp.toPx())
                                // Cube
                                val cubeSize = 24.dp.toPx()
                                drawRoundRect(
                                    color = Color(0xFF22D3EE),
                                    topLeft = Offset(w * 0.24f, groundY - cubeSize - 18.dp.toPx()),
                                    size = Size(cubeSize, cubeSize),
                                    cornerRadius = CornerRadius(4.dp.toPx()),
                                )
                                drawRoundRect(
                                    color = Color.White,
                                    topLeft = Offset(w * 0.24f, groundY - cubeSize - 18.dp.toPx()),
                                    size = Size(cubeSize, cubeSize),
                                    cornerRadius = CornerRadius(4.dp.toPx()),
                                    style = Stroke(1.8.dp.toPx()),
                                )
                                // Spikes
                                listOf(w * 0.56f, w * 0.65f).forEach { sx ->
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(sx, groundY)
                                        lineTo(sx + 11.dp.toPx(), groundY - 22.dp.toPx())
                                        lineTo(sx + 22.dp.toPx(), groundY)
                                        close()
                                    }
                                    drawPath(path, Color(0xFF0E1324))
                                    drawPath(path, Color(0xFFF472B6), style = Stroke(1.8.dp.toPx()))
                                }
                                // Jump orb
                                drawCircle(Color(0xFFFACC15), radius = 10.dp.toPx(), center = Offset(w * 0.44f, groundY - 46.dp.toPx()))
                                drawCircle(Color.White, radius = 14.dp.toPx(), center = Offset(w * 0.44f, groundY - 46.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                            }
                            Text(
                                text = "dazhu · ${if (cfg.interactiveMode) "Playable" else "Visualizer"}",
                                style = MonoSmStyle,
                                color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp),
                            )
                        }
                    }
                }
                }
            }

            // Quick Interactive Preview Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onTogglePlay)
                        .testTag("player_studio_preview_play"),
                    shape = RoundedCornerShape(12.dp),
                    color = colorScheme.primaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isPlaying) "Pause Preview" else "Play Preview",
                            style = MaterialTheme.typography.labelLarge,
                            color = colorScheme.onPrimaryContainer,
                        )
                    }
                }

                if (style == PlayerUiStyle.CD_PLAYER || style == PlayerUiStyle.CD_TRAY || style == PlayerUiStyle.CASSETTE) {
                    val mechLabel = when (style) {
                        PlayerUiStyle.CD_PLAYER -> if (isMechanismOpen) "Close Lid" else "Open Lid"
                        PlayerUiStyle.CD_TRAY -> if (isMechanismOpen) "Close Tray" else "Eject Tray"
                        else -> if (isMechanismOpen) "Latch Door" else "Open Door"
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onToggleMechanism)
                            .testTag("player_studio_preview_mech"),
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.surfaceContainerHighest,
                        border = androidx.compose.foundation.BorderStroke(1.dp, colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Eject,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = mechLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StudioSliderCard(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tag: String,
    onValueChange: (Float) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = valueText,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onValueChange,
                valueRange = range,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = title }
                    .testTag(tag),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerDockActionsCustomizerCard(
    activeIds: List<String>,
    onUpdateIds: (List<String>) -> Unit,
) {
    val normalizedIds = remember(activeIds) { PlayerDockAction.normalizeDockIds(activeIds) }
    val activeActions = remember(normalizedIds) {
        normalizedIds.mapNotNull { PlayerDockAction.byId(it) }
    }
    val availableActions = remember(normalizedIds) {
        PlayerDockAction.complementaryMoreActions(normalizedIds)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("player_studio_dock_customizer_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Swipe Bar Actions",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Hidden actions appear in long-press More.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = { onUpdateIds(PlayerDockAction.DEFAULT_IDS) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dock_action_reset"),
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

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                activeActions.forEachIndexed { index, action ->
                    val canMoveUp = index > 0
                    val canMoveDown = index < activeActions.lastIndex
                    val canRemove = activeActions.size > 1
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dock_action_active_${action.id}"),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(22.dp),
                            )
                            var remapMenuExpanded by remember(action.id, index) { mutableStateOf(false) }
                            Box(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { remapMenuExpanded = true }
                                        .padding(vertical = 8.dp)
                                        .testTag("dock_action_remap_${action.id}"),
                                )
                                app.dazzit.player.ui.hig.HigPopoverMenu(
                                    expanded = remapMenuExpanded,
                                    onDismissRequest = { remapMenuExpanded = false },
                                ) {
                                    PlayerDockAction.entries.forEach { candidate ->
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text(candidate.label) },
                                            onClick = {
                                                remapMenuExpanded = false
                                                val next = normalizedIds.toMutableList()
                                                val existingIdx = next.indexOf(candidate.id)
                                                if (existingIdx >= 0 && existingIdx != index) {
                                                    val old = next[index]
                                                    next[index] = candidate.id
                                                    next[existingIdx] = old
                                                } else {
                                                    next[index] = candidate.id
                                                }
                                                onUpdateIds(next)
                                            },
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (canMoveUp) {
                                        val next = normalizedIds.toMutableList()
                                        val item = next.removeAt(index)
                                        next.add(index - 1, item)
                                        onUpdateIds(next)
                                    }
                                },
                                enabled = canMoveUp,
                                modifier = Modifier.testTag("dock_action_up_${action.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowUpward,
                                    contentDescription = "Move ${action.label} up",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (canMoveDown) {
                                        val next = normalizedIds.toMutableList()
                                        val item = next.removeAt(index)
                                        next.add(index + 1, item)
                                        onUpdateIds(next)
                                    }
                                },
                                enabled = canMoveDown,
                                modifier = Modifier.testTag("dock_action_down_${action.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowDownward,
                                    contentDescription = "Move ${action.label} down",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (canRemove) {
                                        onUpdateIds(normalizedIds.filterNot { it == action.id })
                                    }
                                },
                                enabled = canRemove,
                                modifier = Modifier.testTag("dock_action_remove_${action.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = "Remove ${action.label}",
                                    tint = if (canRemove) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (availableActions.isNotEmpty()) {
                Text(
                    text = "Available",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    availableActions.forEach { action ->
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    onUpdateIds(normalizedIds + action.id)
                                }
                                .testTag("dock_action_add_${action.id}"),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Add ${action.label}",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveBackdropSelectorRow(
    selected: PlayerBackdropStyle,
    onSelect: (PlayerBackdropStyle) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.BlurOn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Live Backdrop",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayerBackdropStyle.entries.forEach { style ->
                val isSelected = style == selected
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(style) }
                        .testTag("player_backdrop_style_${style.name.lowercase()}"),
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = if (isSelected) {
                        androidx.compose.foundation.BorderStroke(
                            1.5.dp,
                            MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        null
                    },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = style.title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                        )
                        Text(
                            text = style.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudioSegmentedChoiceRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    tagPrefix: String,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelect(idx) }
                        .testTag("${tagPrefix}_$idx"),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}


