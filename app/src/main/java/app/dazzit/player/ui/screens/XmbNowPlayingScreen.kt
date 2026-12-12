package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.R
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private data class XmbDockAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val statusText: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XmbNowPlayingScreen(
    uiState: DazzitUiState,
    onOpenAudioFile: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onNavigateProbe: () -> Unit,
    onNavigateSettings: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onStopAndReset: () -> Unit,
    onRestartTrack: () -> Unit,
    onCyclePlaybackMode: (Int) -> Unit,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleLyrics: () -> Unit,
    onDockIndexChange: (Int, String) -> Unit,
) {
    val activeTrack = uiState.activeTrack
    var showInfoSheet by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var showStatusPill by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.transientStatus) {
        if (uiState.transientStatus != null) {
            showStatusPill = true
            delay(2400)
            showStatusPill = false
        }
    }

    val dockItems = remember(activeTrack, uiState.eqEnabled, uiState.outputStatus) {
        listOf(
            XmbDockAction(
                id = "open",
                label = "Open File",
                icon = Icons.Outlined.FolderOpen,
                statusText = "Pick local FLAC, WAV, ALAC or MP3",
            ),
            XmbDockAction(
                id = "source",
                label = activeTrack?.codec?.name ?: "Source",
                icon = Icons.Outlined.Album,
                statusText = activeTrack?.let { "${it.codec.name} · ${it.format.formatted()}" }
                    ?: "No source loaded",
            ),
            XmbDockAction(
                id = "info",
                label = "Signal",
                icon = Icons.Outlined.Info,
                statusText = "Fidelity: ${uiState.outputStatus.name}",
            ),
            XmbDockAction(
                id = "lyrics",
                label = "Lyrics",
                icon = Icons.Outlined.Lyrics,
                statusText = if (uiState.showLyrics) "Synced Lyrics" else "Artwork View",
            ),
            XmbDockAction(
                id = "equalizer",
                label = "Equalizer",
                icon = Icons.Outlined.Tune,
                statusText = if (uiState.eqEnabled) "PEQ Active (${uiState.eqPreset.name})" else "PEQ Bypassed",
            ),
            XmbDockAction(
                id = "probe",
                label = "DAC Probe",
                icon = Icons.Outlined.Usb,
                statusText = "Audio & UAC2 USB Hardware Probe",
            ),
            XmbDockAction(
                id = "settings",
                label = "Settings",
                icon = Icons.Outlined.Settings,
                statusText = "Library UI: ${uiState.settings.libraryTheme.title}",
            ),
        )
    }

    fun executeDockAction(action: XmbDockAction) {
        when (action.id) {
            "open" -> onOpenAudioFile()
            "source" -> onNavigateLibrary()
            "info" -> showInfoSheet = true
            "lyrics" -> onToggleLyrics()
            "equalizer" -> onNavigateEq()
            "probe" -> onNavigateProbe()
            "settings" -> onNavigateSettings()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Atmospheric Sony XMB Silk-Wave Backdrop
        XmbSilkWaveBackdrop(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .align(Alignment.TopCenter),
            alpha = 0.22f,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // UPPER/MIDDLE: Artwork or Lyrics + Track Identity
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (!uiState.showLyrics) {
                    // Panel 1: Full-Bleed Seamless Track Artwork
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_dac_artwork_1797111307415),
                            contentDescription = activeTrack?.title ?: "Dazzit Audio Core artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Seamless vertical fade into surface
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.52f to MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
                                        1.0f to MaterialTheme.colorScheme.surface,
                                    )
                                )
                        )
                        XmbSilkWaveBackdrop(
                            modifier = Modifier.fillMaxSize(),
                            alpha = 0.26f,
                        )

                        // Top-right read-only Fidelity Pill + Top-left subtle brand mark
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "DAZZIT · XMB",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            )
                            FidelityStatusPill(
                                status = uiState.outputStatus,
                                onClick = { showInfoSheet = true },
                            )
                        }

                        // Subtle 2-line Synced Lyric / Signal Preview at bottom of artwork
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (activeTrack != null) {
                                    "${activeTrack.codec.name} · ${activeTrack.format.formatted()}"
                                } else {
                                    "Tap Open File or Home to load lossless audio"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = uiState.outputFacts?.let {
                                    "Output: ${it.deviceType.name} (${it.mixerBehaviorGranted.name})"
                                } ?: "Signals drift cleanly across the quiet path",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    // Panel 2: Full Synced Lyrics / Signal Path View
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "SYNCED LYRICS & SIGNAL",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FidelityStatusPill(
                                status = uiState.outputStatus,
                                onClick = { showInfoSheet = true },
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = activeTrack?.let { "Source: ${it.title} (${it.codec.name})" }
                                    ?: "Static hum fades behind the brushed aluminum",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = activeTrack?.let { "Format: ${it.format.formatted()}" }
                                    ?: "Signals drift across the quiet glass",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Fidelity Truth: ${uiState.outputStatus.name}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (uiState.eqEnabled) {
                                    "Parametric EQ: ${uiState.eqPreset.name} (${uiState.eqPreset.bands.count { it.enabled }} active bands)"
                                } else {
                                    "Parametric EQ: Bypassed (Bit-Safe)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Embedded LRC lyrics ready to bind when track carries synced tags",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }

            // Track Identity
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = activeTrack?.title ?: "No Track Loaded",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = activeTrack?.let { "${it.artist} — ${it.album}" }
                        ?: "Select a track from Library or Open Audio File",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            // LOWER STACK: Swiping XMB Dock -> Seekbar -> Bottom Transport Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // PSP Go-style 5-slot Swiping XMB Action Dock
                XmbSwipingDock(
                    items = dockItems,
                    selectedIndex = uiState.xmbDockIndex.coerceIn(0, dockItems.lastIndex),
                    onIndexChange = { newIdx ->
                        onDockIndexChange(newIdx, dockItems[newIdx].statusText)
                    },
                    onActivateCenter = { idx ->
                        executeDockAction(dockItems[idx])
                    },
                )

                // Center X-axis tap indicator & transient status pill
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(32.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    AnimatedVisibility(
                        visible = showStatusPill && uiState.transientStatus != null,
                        enter = fadeIn(tween(100)),
                        exit = fadeOut(tween(200)),
                    ) {
                        Text(
                            text = uiState.transientStatus.orEmpty(),
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Seekbar Zone (X-scrub + Y-volume HUD)
                SeekbarWithVolumeHud(
                    positionMs = uiState.positionMs,
                    durationMs = uiState.durationMs,
                    volume = uiState.volume,
                    seekbarStyle = uiState.settings.seekbarStyle,
                    trackSeed = activeTrack?.id?.hashCode() ?: 0,
                    showVolumeHud = showVolumeHud,
                    onSeekTo = onSeekTo,
                    onVolumeChange = onVolumeChange,
                    onVolumeHudVisibility = { showVolumeHud = it },
                )

                // Bottom Transport Row: Centered XMB Home + Right-Aligned Mode & Play/Pause Flick
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp, end = 4.dp),
                ) {
                    // Center: Sony XMB Home Icon -> Library
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(56.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onNavigateLibrary)
                            .testTag("home_nav_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Home,
                            contentDescription = "Open Library",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(34.dp),
                        )
                    }

                    // Right: Mode Flick & Play/Pause Flick
                    val latestSwipeUp by rememberUpdatedState(uiState.settings.playSwipeUpAction)
                    val latestSwipeDown by rememberUpdatedState(uiState.settings.playSwipeDownAction)
                    val latestModeSwipeLeft by rememberUpdatedState(uiState.settings.modeSwipeLeftAction)
                    val latestModeSwipeRight by rememberUpdatedState(uiState.settings.modeSwipeRightAction)
                    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
                    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)
                    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
                    val latestOnToggleLyrics by rememberUpdatedState(onToggleLyrics)
                    val latestOnStopAndReset by rememberUpdatedState(onStopAndReset)
                    val latestOnRestartTrack by rememberUpdatedState(onRestartTrack)
                    val latestOnNavigateLibrary by rememberUpdatedState(onNavigateLibrary)
                    val latestOnNavigateEq by rememberUpdatedState(onNavigateEq)
                    val latestOnNavigateProbe by rememberUpdatedState(onNavigateProbe)
                    val latestOnCycleMode by rememberUpdatedState(onCyclePlaybackMode)

                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Mode flick button (tap or flick up/down to cycle mode, optional left/right)
                        var modeDragX by remember { mutableFloatStateOf(0f) }
                        var modeDragY by remember { mutableFloatStateOf(0f) }
                        val modeIcon = when (uiState.playbackMode) {
                            PlaybackMode.SHUFFLE -> Icons.Outlined.Shuffle
                            PlaybackMode.REPEAT_ALL -> Icons.Outlined.Repeat
                            PlaybackMode.REPEAT_ONE -> Icons.Outlined.RepeatOne
                            PlaybackMode.SEQUENTIAL -> Icons.AutoMirrored.Outlined.QueueMusic
                        }
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { latestOnCycleMode(1) })
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = {
                                            modeDragX = 0f
                                            modeDragY = 0f
                                        },
                                        onDragCancel = {
                                            modeDragX = 0f
                                            modeDragY = 0f
                                        },
                                        onDrag = { change, drag ->
                                            change.consume()
                                            modeDragX += drag.x
                                            modeDragY += drag.y
                                        },
                                        onDragEnd = {
                                            if (abs(modeDragY) >= abs(modeDragX) && abs(modeDragY) > 28f) {
                                                latestOnCycleMode(if (modeDragY < 0f) 1 else -1)
                                            } else if (abs(modeDragX) > abs(modeDragY) && abs(modeDragX) > 36f) {
                                                val action = if (modeDragX < 0f) latestModeSwipeLeft else latestModeSwipeRight
                                                when (action) {
                                                    ModeSwipeAction.UNASSIGNED -> Unit
                                                    ModeSwipeAction.PREVIOUS_TRACK -> latestOnSkipPrevious()
                                                    ModeSwipeAction.NEXT_TRACK -> latestOnSkipNext()
                                                    ModeSwipeAction.TOGGLE_PLAY_PAUSE -> latestOnTogglePlayPause()
                                                    ModeSwipeAction.TOGGLE_LYRICS -> latestOnToggleLyrics()
                                                    ModeSwipeAction.STOP_AND_RESET -> latestOnStopAndReset()
                                                    ModeSwipeAction.RESTART_TRACK -> latestOnRestartTrack()
                                                    ModeSwipeAction.OPEN_LIBRARY -> latestOnNavigateLibrary()
                                                    ModeSwipeAction.OPEN_EQ -> latestOnNavigateEq()
                                                    ModeSwipeAction.OPEN_PROBE -> latestOnNavigateProbe()
                                                }
                                            }
                                            modeDragX = 0f
                                            modeDragY = 0f
                                        },
                                    )
                                }
                                .testTag("mode_flick_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = modeIcon,
                                contentDescription = "Playback mode: ${uiState.playbackMode.label}",
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        }

                        // Play/Pause flick button (tap play/pause, flick left/right prev/next, optional up/down)
                        var playDragX by remember { mutableFloatStateOf(0f) }
                        var playDragY by remember { mutableFloatStateOf(0f) }
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { latestOnTogglePlayPause() })
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = {
                                            playDragX = 0f
                                            playDragY = 0f
                                        },
                                        onDragCancel = {
                                            playDragX = 0f
                                            playDragY = 0f
                                        },
                                        onDrag = { change, drag ->
                                            change.consume()
                                            playDragX += drag.x
                                            playDragY += drag.y
                                        },
                                        onDragEnd = {
                                            if (abs(playDragX) >= abs(playDragY) && abs(playDragX) > 36f) {
                                                if (playDragX < 0f) latestOnSkipPrevious()
                                                else latestOnSkipNext()
                                            } else if (abs(playDragY) > abs(playDragX) && abs(playDragY) > 36f) {
                                                val action = if (playDragY < 0f) latestSwipeUp else latestSwipeDown
                                                when (action) {
                                                    PlaySwipeAction.UNASSIGNED -> Unit
                                                    PlaySwipeAction.TOGGLE_LYRICS -> latestOnToggleLyrics()
                                                    PlaySwipeAction.STOP_AND_RESET -> latestOnStopAndReset()
                                                    PlaySwipeAction.RESTART_TRACK -> latestOnRestartTrack()
                                                    PlaySwipeAction.OPEN_LIBRARY -> latestOnNavigateLibrary()
                                                    PlaySwipeAction.OPEN_EQ -> latestOnNavigateEq()
                                                    PlaySwipeAction.CYCLE_MODE -> latestOnCycleMode(1)
                                                }
                                            }
                                            playDragX = 0f
                                            playDragY = 0f
                                        },
                                    )
                                }
                                .testTag("play_flick_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showInfoSheet) {
        ModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            SignalPathInfoSheet(
                uiState = uiState,
                onOpenProbe = {
                    showInfoSheet = false
                    onNavigateProbe()
                },
                onOpenEq = {
                    showInfoSheet = false
                    onNavigateEq()
                },
            )
        }
    }
}

@Composable
private fun XmbSwipingDock(
    items: List<XmbDockAction>,
    selectedIndex: Int,
    onIndexChange: (Int) -> Unit,
    onActivateCenter: (Int) -> Unit,
) {
    var accumDrag by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(items.size, selectedIndex) {
                detectHorizontalDragGestures(
                    onDragStart = { accumDrag = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        accumDrag += dragAmount
                        val stepPx = 72f
                        if (accumDrag <= -stepPx && selectedIndex < items.lastIndex) {
                            accumDrag = 0f
                            onIndexChange(selectedIndex + 1)
                        } else if (accumDrag >= stepPx && selectedIndex > 0) {
                            accumDrag = 0f
                            onIndexChange(selectedIndex - 1)
                        }
                    },
                    onDragEnd = { accumDrag = 0f },
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (slotOffset in -2..2) {
                val itemIdx = selectedIndex + slotOffset
                if (itemIdx in items.indices) {
                    val item = items[itemIdx]
                    val absOff = abs(slotOffset)
                    val targetAlpha = when (absOff) {
                        0 -> 1f
                        1 -> 0.50f
                        else -> 0.16f
                    }
                    val targetScale = when (absOff) {
                        0 -> 1.06f
                        1 -> 0.88f
                        else -> 0.74f
                    }
                    val animatedAlpha by animateFloatAsState(targetAlpha, tween(180), label = "slotAlpha")
                    val animatedScale by animateFloatAsState(targetScale, tween(180), label = "slotScale")

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .scale(animatedScale)
                            .alpha(animatedAlpha)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (slotOffset == 0) onActivateCenter(itemIdx)
                                else onIndexChange(itemIdx)
                            }
                            .padding(vertical = 6.dp)
                            .testTag("xmb_dock_${item.id}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (slotOffset == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(26.dp),
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (slotOffset == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SeekbarWithVolumeHud(
    positionMs: Long,
    durationMs: Long,
    volume: Float,
    seekbarStyle: SeekbarStyle,
    trackSeed: Int,
    showVolumeHud: Boolean,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeHudVisibility: (Boolean) -> Unit,
) {
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Box(modifier = Modifier.fillMaxWidth()) {
        // Floating Volume HUD above seekbar during Y-axis drag
        AnimatedVisibility(
            visible = showVolumeHud,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-42).dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.VolumeUp,
                    contentDescription = "Volume",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(volume.coerceIn(0f, 1f))
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                Text(
                    text = "${(volume * 100).roundToInt()}%",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (seekbarStyle == SeekbarStyle.CENTERED_WAVE) {
                CenteredPlayheadSeekbar(
                    progress = progress,
                    durationMs = durationMs,
                    volume = volume,
                    trackSeed = trackSeed,
                    onSeekTo = onSeekTo,
                    onVolumeChange = onVolumeChange,
                    onVolumeHudVisibility = onVolumeHudVisibility,
                )
            } else {
                ClassicLinearSeekbar(
                    progress = progress,
                    durationMs = durationMs,
                    volume = volume,
                    onSeekTo = onSeekTo,
                    onVolumeChange = onVolumeChange,
                    onVolumeHudVisibility = onVolumeHudVisibility,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDurationMs(positionMs),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = formatDurationMs(durationMs),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Poweramp-style centered-playhead seekbar:
 * the playhead needle stays fixed at horizontal center, and the waveform seekbar scrolls beneath it.
 */
@Composable
private fun CenteredPlayheadSeekbar(
    progress: Float,
    durationMs: Long,
    volume: Float,
    trackSeed: Int,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeHudVisibility: (Boolean) -> Unit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val trackBaseColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val surfaceColor = MaterialTheme.colorScheme.surface

    val barCount = 72
    val waveHeights = remember(trackSeed) {
        FloatArray(barCount) { i ->
            val a = kotlin.math.sin((i + 1) * 0.42 + (trackSeed % 17) * 0.3)
            val b = kotlin.math.cos((i + 3) * 0.87)
            (0.28f + 0.68f * kotlin.math.abs((a * 0.65 + b * 0.35).toFloat())).coerceIn(0.22f, 1.0f)
        }
    }

    val latestProgress by rememberUpdatedState(progress)
    val latestVolume by rememberUpdatedState(volume)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnVolumeChange by rememberUpdatedState(onVolumeChange)
    val latestOnVolumeHudVisibility by rememberUpdatedState(onVolumeHudVisibility)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val dur = latestDurationMs
                    if (size.width > 0 && dur > 0L) {
                        val centerX = size.width * 0.5f
                        val trackSpan = size.width * 1.1f
                        val startX = centerX - latestProgress * trackSpan
                        val tappedRatio = ((offset.x - startX) / trackSpan).coerceIn(0f, 1f)
                        latestOnSeekTo((tappedRatio * dur).toLong())
                    }
                }
            }
            .pointerInput(Unit) {
                var currentVol = latestVolume
                var dragProgress = latestProgress
                detectDragGestures(
                    onDragStart = {
                        currentVol = latestVolume
                        dragProgress = latestProgress
                    },
                    onDragEnd = { latestOnVolumeHudVisibility(false) },
                    onDragCancel = { latestOnVolumeHudVisibility(false) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val dur = latestDurationMs
                        if (abs(dragAmount.y) > abs(dragAmount.x) * 1.15f) {
                            latestOnVolumeHudVisibility(true)
                            currentVol = (currentVol - dragAmount.y / 260f).coerceIn(0f, 1f)
                            latestOnVolumeChange(currentVol)
                        } else if (size.width > 0 && dur > 0L) {
                            val trackSpan = size.width * 1.1f
                            // Dragging left pulls the waveform past the center needle (advancing forward)
                            dragProgress = (dragProgress - dragAmount.x / trackSpan).coerceIn(0f, 1f)
                            latestOnSeekTo((dragProgress * dur).toLong())
                        }
                    },
                )
            }
            .testTag("seekbar_zone_centered"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerX = w * 0.5f
            val centerY = h * 0.5f
            val trackSpan = w * 1.1f
            val startX = centerX - progress * trackSpan
            val barSlot = trackSpan / barCount.toFloat()
            val barWidth = (barSlot * 0.54f).coerceAtLeast(2.5f)
            val maxBarHeight = h * 0.72f

            // Subtle baseline across the moving span
            drawLine(
                color = trackBaseColor,
                start = Offset(startX, centerY),
                end = Offset(startX + trackSpan, centerY),
                strokeWidth = 2f,
            )

            // Waveform bars scrolling underneath the fixed center playhead
            for (i in 0 until barCount) {
                val barCenterX = startX + (i + 0.5f) * barSlot
                if (barCenterX < -barWidth || barCenterX > w + barWidth) continue
                val barH = maxBarHeight * waveHeights[i]
                val edgeDist = kotlin.math.abs(barCenterX - centerX) / (w * 0.5f)
                val edgeFade = (1f - (edgeDist - 0.72f).coerceAtLeast(0f) / 0.28f).coerceIn(0.18f, 1f)
                val isPlayed = barCenterX <= centerX
                drawRoundRect(
                    color = (if (isPlayed) primaryColor else unplayedColor).copy(alpha = edgeFade),
                    topLeft = Offset(barCenterX - barWidth * 0.5f, centerY - barH * 0.5f),
                    size = Size(barWidth, barH),
                    cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f),
                )
            }

            // Fixed center playhead needle
            drawLine(
                color = surfaceColor.copy(alpha = 0.75f),
                start = Offset(centerX, 2f),
                end = Offset(centerX, h - 2f),
                strokeWidth = 7f,
            )
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(centerX - 1.5.dp.toPx(), 1.dp.toPx()),
                size = Size(3.dp.toPx(), h - 2.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
        }
    }
}

@Composable
private fun ClassicLinearSeekbar(
    progress: Float,
    durationMs: Long,
    volume: Float,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeHudVisibility: (Boolean) -> Unit,
) {
    val latestVolume by rememberUpdatedState(volume)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnVolumeChange by rememberUpdatedState(onVolumeChange)
    val latestOnVolumeHudVisibility by rememberUpdatedState(onVolumeHudVisibility)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val dur = latestDurationMs
                    if (size.width > 0 && dur > 0L) {
                        val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestOnSeekTo((ratio * dur).toLong())
                    }
                }
            }
            .pointerInput(Unit) {
                var currentVol = latestVolume
                detectDragGestures(
                    onDragStart = { currentVol = latestVolume },
                    onDragEnd = { latestOnVolumeHudVisibility(false) },
                    onDragCancel = { latestOnVolumeHudVisibility(false) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val dur = latestDurationMs
                        if (abs(dragAmount.y) > abs(dragAmount.x) * 1.15f) {
                            latestOnVolumeHudVisibility(true)
                            currentVol = (currentVol - dragAmount.y / 260f).coerceIn(0f, 1f)
                            latestOnVolumeChange(currentVol)
                        } else if (size.width > 0 && dur > 0L) {
                            val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            latestOnSeekTo((ratio * dur).toLong())
                        }
                    },
                )
            }
            .testTag("seekbar_zone_linear"),
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidthPx = constraints.maxWidth.toFloat()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Box(
            modifier = Modifier
                .offset {
                    val x = (trackWidthPx * progress).roundToInt() - 7.dp.roundToPx()
                    IntOffset(x.coerceAtLeast(0), 0)
                }
                .size(14.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

@Composable
private fun SignalPathInfoSheet(
    uiState: DazzitUiState,
    onOpenProbe: () -> Unit,
    onOpenEq: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Fidelity Truth & Signal Path",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FidelityStatusPill(status = uiState.outputStatus)
        }

        InfoRow("Source", uiState.activeTrack?.let { "${it.title} (${it.codec.name})" } ?: "None loaded")
        InfoRow("Source Format", uiState.activeTrack?.format?.formatted() ?: "—")
        InfoRow("DSP / PEQ", if (uiState.eqEnabled) "Active (${uiState.eqPreset.name})" else "Bypassed (Zero alteration)")
        val facts: OutputFacts? = uiState.outputFacts
        InfoRow("Output Device", facts?.deviceType?.name ?: "Unprobed")
        InfoRow("Mixer Granted", facts?.mixerBehaviorGranted?.name ?: "DEFAULT")
        InfoRow("Verification", facts?.verification?.name ?: "ASSUMED")

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenEq),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = "Open Parametric EQ",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenProbe),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = "Open DAC Probe",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MonoMdStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
