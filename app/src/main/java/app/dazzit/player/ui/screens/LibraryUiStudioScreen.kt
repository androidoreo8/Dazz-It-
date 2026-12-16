package app.dazzit.player.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DoorSliding
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.VolumeOff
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.BookSpreadConfig
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.data.Wall3DOrientation
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dedicated Library UI Studio page accessible from Settings -> Library Interface.
 * Hosts live interactive previews for all 7 Library UIs, their full per-theme customization panels,
 * and Library UI sound controls.
 */
@Composable
fun LibraryUiStudioScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onSelectLibraryTheme: (LibraryTheme) -> Unit,
    onSelectDefaultLibraryStyle: (DefaultLibraryStyle) -> Unit,
    onUpdateArcConfig: (ArcLibraryConfig) -> Unit,
    onResetArcConfig: () -> Unit,
    onUpdateCardDeckConfig: (CardDeckConfig) -> Unit,
    onResetCardDeckConfig: () -> Unit,
    onUpdateClusterConfig: (ClusterConfig) -> Unit,
    onResetClusterConfig: () -> Unit,
    onUpdateDoorFlipConfig: (DoorFlipConfig) -> Unit,
    onResetDoorFlipConfig: () -> Unit,
    onUpdateWall3DConfig: (Wall3DConfig) -> Unit,
    onResetWall3DConfig: () -> Unit,
    onUpdateCoverFlowConfig: (CoverFlowConfig) -> Unit,
    onResetCoverFlowConfig: () -> Unit,
    onUpdateBookSpreadConfig: (BookSpreadConfig) -> Unit,
    onResetBookSpreadConfig: () -> Unit,
    onSetLibraryUiSoundsEnabled: (Boolean) -> Unit,
    onSetLibraryUiSoundChannel: (UiSoundOutputChannel) -> Unit,
    onSetUiSoundPreset: (UiSoundPreset) -> Unit,
    onSetMuteUiSoundsWhilePlaying: (Boolean) -> Unit,
) {
    val settings = uiState.settings
    val activeTheme = settings.libraryTheme
    val emitTick = LocalUiSoundTick.current
    var previewIndex by remember { mutableIntStateOf(0) }

    val resetActiveTheme: () -> Unit = {
        when (activeTheme) {
            LibraryTheme.DEFAULT -> onResetArcConfig()
            LibraryTheme.CARD_DECK -> onResetCardDeckConfig()
            LibraryTheme.CLUSTER -> onResetClusterConfig()
            LibraryTheme.DOOR_FLIP -> onResetDoorFlipConfig()
            LibraryTheme.WALL_3D -> onResetWall3DConfig()
            LibraryTheme.COVER_FLOW -> onResetCoverFlowConfig()
            LibraryTheme.PHYSICAL_BOOK -> onResetBookSpreadConfig()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.90f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("library_ui_studio_screen"),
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
                    modifier = Modifier.testTag("library_ui_studio_back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back to Settings",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Library UI Studio",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Live preview & layout tuning for ${activeTheme.title}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = resetActiveTheme,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_ui_studio_reset"),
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

            // Library Theme Selector Chips (all 7 Library UIs)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(LibraryTheme.entries, key = { it.name }) { theme ->
                    val selected = theme == activeTheme
                    val icon = when (theme) {
                        LibraryTheme.DEFAULT -> Icons.Outlined.Apps
                        LibraryTheme.CARD_DECK -> Icons.Outlined.Style
                        LibraryTheme.CLUSTER -> Icons.Outlined.GridView
                        LibraryTheme.DOOR_FLIP -> Icons.Outlined.DoorSliding
                        LibraryTheme.WALL_3D -> Icons.Outlined.ViewInAr
                        LibraryTheme.COVER_FLOW -> Icons.Outlined.ViewCarousel
                        LibraryTheme.PHYSICAL_BOOK -> Icons.Outlined.MenuBook
                    }
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onSelectLibraryTheme(theme)
                                emitTick()
                            }
                            .testTag("library_studio_theme_${theme.name.lowercase()}"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
                        },
                        border = BorderStroke(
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
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = theme.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Live Interactive Preview Card
                item(key = "library_preview") {
                    LibraryUiLivePreviewCard(
                        theme = activeTheme,
                        settings = settings,
                        previewIndex = previewIndex,
                        trackUri = (uiState.activeTrack ?: uiState.queue.firstOrNull())?.uri,
                        onCyclePreview = {
                            previewIndex = (previewIndex + 1) % 5
                            emitTick()
                        },
                    )
                }

                // Active Library UI Customization Panel (reuses shared panels from LibrarySettingsComponents)
                item(key = "library_custom_header") {
                    Text(
                        text = "${activeTheme.title} Customization",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                    )
                }

                item(key = "library_custom_panel") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.58f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when (activeTheme) {
                                LibraryTheme.DEFAULT -> ArcCustomizationPanel(
                                    selectedVariant = settings.defaultLibraryStyle,
                                    config = settings.arcConfig,
                                    onSelectVariant = { variant ->
                                        onSelectLibraryTheme(LibraryTheme.DEFAULT)
                                        onSelectDefaultLibraryStyle(variant)
                                    },
                                    onUpdateConfig = onUpdateArcConfig,
                                    onReset = onResetArcConfig,
                                )
                                LibraryTheme.CARD_DECK -> CardDeckCustomizationPanel(
                                    config = settings.cardDeckConfig,
                                    onUpdateConfig = onUpdateCardDeckConfig,
                                    onReset = onResetCardDeckConfig,
                                )
                                LibraryTheme.CLUSTER -> ClusterCustomizationPanel(
                                    config = settings.clusterConfig,
                                    onUpdateConfig = onUpdateClusterConfig,
                                    onReset = onResetClusterConfig,
                                )
                                LibraryTheme.DOOR_FLIP -> DoorFlipCustomizationPanel(
                                    config = settings.doorFlipConfig,
                                    onUpdateConfig = onUpdateDoorFlipConfig,
                                    onReset = onResetDoorFlipConfig,
                                )
                                LibraryTheme.WALL_3D -> Wall3DCustomizationPanel(
                                    config = settings.wall3DConfig,
                                    onUpdateConfig = onUpdateWall3DConfig,
                                    onReset = onResetWall3DConfig,
                                )
                                LibraryTheme.COVER_FLOW -> CoverFlowCustomizationPanel(
                                    config = settings.coverFlowConfig,
                                    onUpdateConfig = onUpdateCoverFlowConfig,
                                    onReset = onResetCoverFlowConfig,
                                )
                                LibraryTheme.PHYSICAL_BOOK -> BookSpreadCustomizationPanel(
                                    config = settings.bookSpreadConfig,
                                    onUpdateConfig = onUpdateBookSpreadConfig,
                                    onReset = onResetBookSpreadConfig,
                                )
                            }
                        }
                    }
                }

                // Library UI Sounds Section
                item(key = "library_sounds_section") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        Text(
                            text = "Library UI Sounds",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                        SettingsSwitchRow(
                            icon = Icons.Outlined.VolumeUp,
                            title = "Library UI Sounds",
                            checked = settings.libraryUiSoundsEnabled,
                            tag = "library_studio_sounds_toggle",
                            onToggle = onSetLibraryUiSoundsEnabled,
                        )
                        UiSoundOutputChannelRow(
                            title = "Library Sound Output",
                            selected = settings.libraryUiSoundChannel,
                            tagPrefix = "library_studio_sound_channel",
                            onSelect = onSetLibraryUiSoundChannel,
                        )
                        SettingsSwitchRow(
                            icon = Icons.Outlined.VolumeOff,
                            title = "Mute While Music Plays",
                            checked = settings.muteUiSoundsWhilePlaying,
                            tag = "library_studio_mute_playing_toggle",
                            onToggle = onSetMuteUiSoundsWhilePlaying,
                        )
                        UiSoundPreset.entries.forEach { preset ->
                            SelectableOptionCard(
                                icon = if (preset == UiSoundPreset.CUSTOM) Icons.Outlined.AudioFile else Icons.Outlined.VolumeUp,
                                title = preset.title,
                                badge = if (preset == UiSoundPreset.CUSTOM) settings.customUiSoundName else null,
                                selected = settings.uiSoundPreset == preset,
                                tag = "library_studio_preset_${preset.name.lowercase()}",
                                onClick = { onSetUiSoundPreset(preset) },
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
private fun LibraryUiLivePreviewCard(
    theme: LibraryTheme,
    settings: UserSettings,
    previewIndex: Int,
    trackUri: android.net.Uri?,
    onCyclePreview: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_studio_preview"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(206.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colorScheme.surfaceContainerLowest,
                                colorScheme.surfaceContainer,
                            ),
                        ),
                    )
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onCyclePreview)
                    .testTag("library_studio_preview_canvas"),
                contentAlignment = Alignment.Center,
            ) {
                when (theme) {
                    LibraryTheme.DEFAULT -> {
                        val cfg = settings.arcConfig
                        val style = settings.defaultLibraryStyle
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (cfg.showArcPath) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val curvePx = 42.dp.toPx() * cfg.curvature
                                    val path = Path().apply {
                                        when (style) {
                                            DefaultLibraryStyle.LEFT_ARC -> {
                                                moveTo(size.width * 0.28f, 16.dp.toPx())
                                                quadraticTo(size.width * 0.28f + curvePx, size.height * 0.5f, size.width * 0.28f, size.height - 16.dp.toPx())
                                            }
                                            DefaultLibraryStyle.TOP_ARC -> {
                                                moveTo(18.dp.toPx(), size.height * 0.30f)
                                                quadraticTo(size.width * 0.5f, size.height * 0.30f + curvePx, size.width - 18.dp.toPx(), size.height * 0.30f)
                                            }
                                            DefaultLibraryStyle.BOTTOM_ARC -> {
                                                moveTo(18.dp.toPx(), size.height * 0.72f)
                                                quadraticTo(size.width * 0.5f, size.height * 0.72f - curvePx, size.width - 18.dp.toPx(), size.height * 0.72f)
                                            }
                                            else -> {
                                                moveTo(size.width * 0.72f, 16.dp.toPx())
                                                quadraticTo(size.width * 0.72f - curvePx, size.height * 0.5f, size.width * 0.72f, size.height - 16.dp.toPx())
                                            }
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = colorScheme.primary.copy(alpha = if (cfg.showGlow) 0.55f else 0.25f),
                                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                                    )
                                }
                            }
                            Column(
                                verticalArrangement = Arrangement.spacedBy((6f * cfg.verticalSpacing).coerceIn(3f, 12f).dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                listOf(-1, 0, 1).forEach { slot ->
                                    val focused = slot == 0
                                    val bendSign = if (style == DefaultLibraryStyle.LEFT_ARC) -1f else 1f
                                    val xShift = if (focused) 0f else (18f * cfg.curvature * bendSign)
                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(xShift.roundToInt(), 0) }
                                            .width((150f * cfg.cardScale * if (focused) 1.08f else 0.88f).coerceIn(96f, 220f).dp)
                                            .height((38f * cfg.cardScale * if (focused) 1.12f else 0.9f).coerceIn(26f, 58f).dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (focused) colorScheme.primaryContainer else colorScheme.surfaceContainerHigh)
                                            .border(
                                                if (focused && cfg.showGlow) 1.5.dp else 1.dp,
                                                if (focused) colorScheme.primary else colorScheme.outlineVariant,
                                                RoundedCornerShape(12.dp),
                                            )
                                            .padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Text(
                                            text = "Track ${(previewIndex + slot + 5) % 5 + 1} · ${style.title}",
                                            style = MonoSmStyle,
                                            color = if (focused) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTheme.CARD_DECK -> {
                        val cfg = settings.cardDeckConfig
                        val layers = cfg.stackLayers.coerceIn(2, 6)
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            for (i in (layers - 1) downTo 0) {
                                val top = i == 0
                                val stepPx = (i * 8f * cfg.stackSpread).roundToInt()
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(stepPx, -stepPx / 2) }
                                        .size(
                                            width = (cfg.cardWidthDp * 0.36f).coerceIn(82f, 136f).dp,
                                            height = (cfg.cardHeightDp * 0.36f).coerceIn(104f, 166f).dp,
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (top) colorScheme.primaryContainer else colorScheme.surfaceContainerHighest)
                                        .border(
                                            if (top && cfg.showGlow) 1.5.dp else 1.dp,
                                            if (top) colorScheme.primary else colorScheme.outlineVariant,
                                            RoundedCornerShape(14.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (top) {
                                        StitchTrackArtwork(
                                            uri = trackUri,
                                            contentDescription = "Card deck top preview",
                                            maxDimPx = 220,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTheme.CLUSTER -> {
                        val cfg = settings.clusterConfig
                        val orbDp = (cfg.nodeSizeDp * 0.30f).coerceIn(24f, 52f).dp
                        val ringRadiusDp = (46f * cfg.hexSpacing).coerceIn(32f, 68f)
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            // Center focus orb
                            Box(
                                modifier = Modifier
                                    .size(orbDp * 1.18f)
                                    .clip(CircleShape)
                                    .background(colorScheme.primaryContainer)
                                    .border(if (cfg.showGlow) 2.dp else 1.dp, colorScheme.primary, CircleShape),
                            ) {
                                StitchTrackArtwork(
                                    uri = trackUri,
                                    contentDescription = "Cluster center orb",
                                    maxDimPx = 160,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            for (k in 0 until 6) {
                                val rad = Math.toRadians(k * 60.0 + previewIndex * 18.0)
                                val ox = with(density) { (cos(rad) * ringRadiusDp).dp.toPx() }.roundToInt()
                                val oy = with(density) { (sin(rad) * ringRadiusDp).dp.toPx() }.roundToInt()
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(ox, oy) }
                                        .size(orbDp)
                                        .alpha((1f - cfg.fisheyeStrength * 0.25f).coerceIn(0.4f, 1f))
                                        .clip(CircleShape)
                                        .background(colorScheme.surfaceContainerHighest)
                                        .border(1.dp, colorScheme.outlineVariant, CircleShape),
                                )
                            }
                        }
                    }

                    LibraryTheme.DOOR_FLIP -> {
                        val cfg = settings.doorFlipConfig
                        Row(
                            horizontalArrangement = Arrangement.spacedBy((4f + cfg.hallwayDepth * 2f).coerceIn(6f, 20f).dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(-1, 0, 1).forEach { slot ->
                                val focused = slot == 0
                                val doorW = (cfg.doorWidthDp * 0.22f).coerceIn(48f, 76f)
                                val doorH = (cfg.doorHeightDp * 0.26f).coerceIn(88f, 128f)
                                Box(
                                    modifier = Modifier
                                        .size(
                                            width = if (focused) doorW.dp else (doorW * 0.8f).dp,
                                            height = if (focused) doorH.dp else (doorH * 0.86f).dp,
                                        )
                                        .graphicsLayer {
                                            cameraDistance = 12f * density.density
                                            rotationY = slot * (22f * cfg.doorWeight).coerceIn(10f, 52f)
                                        }
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (focused) colorScheme.primaryContainer else colorScheme.surfaceContainerHigh)
                                        .border(
                                            if (focused && cfg.showHallwayLines) 1.5.dp else 1.dp,
                                            if (focused) colorScheme.primary else colorScheme.outlineVariant,
                                            RoundedCornerShape(10.dp),
                                        ),
                                ) {
                                    if (focused) {
                                        StitchTrackArtwork(
                                            uri = trackUri,
                                            contentDescription = "Door flip preview",
                                            maxDimPx = 200,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTheme.WALL_3D -> {
                        val cfg = settings.wall3DConfig
                        val previewRows = cfg.rows.coerceIn(2, 4)
                        val previewCols = cfg.columns.coerceIn(3, 5)
                        val tileDp = (cfg.tileSizeDp * 0.28f).coerceIn(20f, 36f).dp
                        Column(
                            modifier = Modifier.graphicsLayer {
                                cameraDistance = 14f * density.density
                                if (cfg.orientation == Wall3DOrientation.HORIZONTAL) {
                                    rotationY = cfg.restingSkewDeg.coerceIn(-28f, 28f)
                                } else {
                                    rotationX = cfg.restingSkewDeg.coerceIn(-28f, 28f)
                                }
                            },
                            verticalArrangement = Arrangement.spacedBy((4f * cfg.tileSpacing).coerceIn(3f, 9f).dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            repeat(previewRows) { r ->
                                Row(horizontalArrangement = Arrangement.spacedBy((4f * cfg.tileSpacing).coerceIn(3f, 9f).dp)) {
                                    repeat(previewCols) { c ->
                                        val isCenter = r == previewRows / 2 && c == previewCols / 2
                                        Box(
                                            modifier = Modifier
                                                .size(tileDp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isCenter) colorScheme.primaryContainer else colorScheme.surfaceContainerHighest)
                                                .border(
                                                    1.dp,
                                                    if (isCenter) colorScheme.primary else colorScheme.outlineVariant,
                                                    RoundedCornerShape(6.dp),
                                                ),
                                        )
                                    }
                                }
                            }
                            if (cfg.showFloorReflection) {
                                Box(
                                    modifier = Modifier
                                        .width(120.dp)
                                        .height(10.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(colorScheme.primary.copy(alpha = 0.26f), Color.Transparent),
                                            ),
                                        ),
                                )
                            }
                        }
                    }

                    LibraryTheme.COVER_FLOW -> {
                        val cfg = settings.coverFlowConfig
                        val cardDp = (cfg.coverSizeDp * 0.38f).coerceIn(70f, 118f).dp
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(((-18f) / cfg.sideSpacing.coerceAtLeast(0.65f)).dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(-1, 0, 1).forEach { slot ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (slot == 0) cardDp else cardDp * 0.78f)
                                            .graphicsLayer {
                                                cameraDistance = 12f * density.density
                                                rotationY = -slot * cfg.sideTiltDeg
                                            }
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (slot == 0) colorScheme.primaryContainer else colorScheme.surfaceContainerHighest)
                                            .border(
                                                if (slot == 0 && cfg.showGlow) 1.5.dp else 1.dp,
                                                if (slot == 0) colorScheme.primary else colorScheme.outlineVariant,
                                                RoundedCornerShape(10.dp),
                                            ),
                                    ) {
                                        if (slot == 0) {
                                            StitchTrackArtwork(
                                                uri = trackUri,
                                                contentDescription = "Library Cover Flow preview",
                                                maxDimPx = 200,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    if (cfg.showReflection) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .width(if (slot == 0) cardDp else cardDp * 0.78f)
                                                .height(14.dp)
                                                .alpha(cfg.reflectionAlpha)
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(colorScheme.primary.copy(alpha = 0.4f), Color.Transparent),
                                                    ),
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTheme.PHYSICAL_BOOK -> {
                        val cfg = settings.bookSpreadConfig
                        Row(
                            modifier = Modifier
                                .graphicsLayer {
                                    val s = (cfg.zoomDepth * 0.85f).coerceIn(0.88f, 1.12f)
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .background(colorScheme.surfaceContainerHighest)
                                .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                .padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 82.dp, height = 112.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colorScheme.primaryContainer),
                            ) {
                                StitchTrackArtwork(
                                    uri = trackUri,
                                    contentDescription = "Book spread left page",
                                    maxDimPx = 200,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .size(width = 88.dp, height = 112.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colorScheme.surfaceContainerLow)
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                repeat(4) { lineIdx ->
                                    Text(
                                        text = if (cfg.showTrackNumber) {
                                            "0${lineIdx + 1} · Track"
                                        } else {
                                            "Track ${lineIdx + 1}"
                                        },
                                        style = MonoSmStyle,
                                        color = if (lineIdx == previewIndex % 4) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${theme.title} · Tap preview to interact",
                    style = MonoSmStyle,
                    color = colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (settings.libraryUiSoundsEnabled) {
                        "SFX: ${settings.uiSoundPreset.title}"
                    } else {
                        "SFX: Off"
                    },
                    style = MonoSmStyle,
                    color = colorScheme.primary,
                )
            }
        }
    }
}
