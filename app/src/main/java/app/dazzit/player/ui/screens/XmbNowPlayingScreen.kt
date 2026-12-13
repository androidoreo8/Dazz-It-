package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.ShuffleOn
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.delay
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XmbNowPlayingScreen(
    uiState: DazzitUiState,
    onOpenAudioFile: () -> Unit,
    onMinimize: () -> Unit,
    onNavigateHome: () -> Unit,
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
    onDockIndexChange: (Int) -> Unit,
    onPivotSmartDj: () -> Unit = {},
    onSelectTrack: (LibraryTrack) -> Unit = {},
    onSetSmartDjVoice: (Boolean) -> Unit = {},
    onSetSmartTransitions: (Boolean) -> Unit = {},
    onLoadLrcFile: () -> Unit = {},
    onPlayFromUpNext: (Int) -> Unit = {},
    onRemoveFromUpNext: (Int) -> Unit = {},
    onMoveUpNext: (Int, Int) -> Unit = { _, _ -> },
    onClearUpNext: () -> Unit = {},
) {
    val activeTrack = uiState.activeTrack
    val settings = uiState.settings
    var showInfoSheet by remember { mutableStateOf(false) }
    var showSmartDjSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var interactionEpoch by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    var textVisible by remember { mutableStateOf(true) }

    val motion = LocalDazzitMotion.current

    LaunchedEffect(activeTrack?.id, uiState.showLyrics) {
        interactionEpoch++
    }

    // Auto-fade applies ONLY inside Player UI and ONLY while actively playing.
    LaunchedEffect(
        interactionEpoch,
        settings.controlsFadeSeconds,
        showInfoSheet,
        showSmartDjSheet,
        showQueueSheet,
        uiState.isPlaying,
    ) {
        controlsVisible = true
        if (uiState.isPlaying && settings.controlsFadeSeconds > 0 && !showInfoSheet && !showSmartDjSheet && !showQueueSheet) {
            delay(settings.controlsFadeSeconds * 1000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(
        interactionEpoch,
        settings.textFadeSeconds,
        showInfoSheet,
        showSmartDjSheet,
        showQueueSheet,
        uiState.isPlaying,
    ) {
        textVisible = true
        if (uiState.isPlaying && settings.textFadeSeconds > 0 && !showInfoSheet && !showSmartDjSheet && !showQueueSheet) {
            delay(settings.textFadeSeconds * 1000L)
            textVisible = false
        }
    }

    val fadedAlpha = if (settings.fadeGhostOpacity) 0.14f else 0f
    val topButtonsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeTopButtons) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "topButtonsAlpha",
    )
    val actionDockAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeActionDock) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "actionDockAlpha",
    )
    val seekbarAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeSeekbar) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "seekbarAlpha",
    )
    val bottomButtonsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeBottomButtons) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "bottomButtonsAlpha",
    )
    val textAlpha by animateFloatAsState(
        targetValue = if (textVisible) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "textAlpha",
    )

    val dockItems = remember {
        listOf(
            XmbDockAction(id = "open", label = "Open File", icon = Icons.Outlined.FolderOpen),
            XmbDockAction(id = "info", label = "Info", icon = Icons.Outlined.Info),
            XmbDockAction(id = "queue", label = "Queue", icon = Icons.AutoMirrored.Outlined.QueueMusic),
            XmbDockAction(id = "lyrics", label = "Lyrics", icon = Icons.Outlined.Lyrics),
            XmbDockAction(id = "equalizer", label = "Equalizer", icon = Icons.Outlined.Tune),
            XmbDockAction(id = "settings", label = "Settings", icon = Icons.Outlined.Settings),
        )
    }

    fun executeDockAction(action: XmbDockAction) {
        when (action.id) {
            "open" -> onOpenAudioFile()
            "info" -> showInfoSheet = true
            "queue" -> showQueueSheet = true
            "lyrics" -> onToggleLyrics()
            "equalizer" -> onNavigateEq()
            "settings" -> onNavigateSettings()
        }
    }

    val latestShowLyrics by rememberUpdatedState(uiState.showLyrics)
    val latestOnToggleLyrics by rememberUpdatedState(onToggleLyrics)
    val latestOnMinimize by rememberUpdatedState(onMinimize)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.changedToDownIgnoreConsumed() || it.positionChanged() }) {
                            interactionEpoch++
                        }
                    }
                }
            },
    ) {
        if (settings.showArtworkWaveOverlay) {
            XmbSilkWaveBackdrop(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .align(Alignment.TopCenter),
                alpha = 0.22f,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // UPPER/MIDDLE STAGE: Swipe UP opens lyrics, Swipe DOWN shrinks to miniplayer
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        var stageDragY = 0f
                        detectVerticalDragGestures(
                            onDragStart = { stageDragY = 0f },
                            onDragCancel = { stageDragY = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                stageDragY += dragAmount
                            },
                            onDragEnd = {
                                if (stageDragY < -48f && !latestShowLyrics) {
                                    latestOnToggleLyrics()
                                } else if (stageDragY > 48f) {
                                    latestOnMinimize()
                                }
                                stageDragY = 0f
                            },
                        )
                    },
            ) {
                AnimatedContent(
                    targetState = uiState.showLyrics,
                    transitionSpec = {
                        if (!motion.enabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (slideInVertically(motion.tweenSpec(340)) { if (targetState) it / 8 else -it / 8 } +
                                fadeIn(motion.tweenSpec(320))) togetherWith
                                (slideOutVertically(motion.tweenSpec(260)) { if (targetState) -it / 8 else it / 8 } +
                                    fadeOut(motion.tweenSpec(240)))
                        }
                    },
                    label = "playerStageTransition",
                ) { showingLyrics ->
                    if (!showingLyrics) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AnimatedContent(
                                targetState = activeTrack?.id,
                                transitionSpec = {
                                    if (!motion.enabled) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        (fadeIn(motion.tweenSpec(300)) + scaleIn(motion.tweenSpec(340), initialScale = 0.97f)) togetherWith
                                            fadeOut(motion.tweenSpec(220))
                                    }
                                },
                                label = "artworkCrossfade",
                            ) { _ ->
                                StitchTrackArtwork(
                                    uri = activeTrack?.uri,
                                    contentDescription = activeTrack?.title ?: "Track artwork",
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.0f to Color.Transparent,
                                            0.52f to MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
                                            1.0f to MaterialTheme.colorScheme.surface,
                                        ),
                                    ),
                            )
                            if (settings.showArtworkWaveOverlay) {
                                XmbSilkWaveBackdrop(
                                    modifier = Modifier.fillMaxSize(),
                                    alpha = 0.26f,
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .graphicsLayer { alpha = topButtonsAlpha },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .applePressScale(0.90f)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f))
                                        .clickable(onClick = onMinimize)
                                        .testTag("now_playing_top_minimize"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = "Minimize",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .applePressScale(0.90f)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f))
                                        .clickable { showInfoSheet = true }
                                        .testTag("now_playing_top_info"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = "File Info",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .graphicsLayer { alpha = textAlpha }
                                    .clickable { showInfoSheet = true }
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (activeTrack != null) {
                                        "${activeTrack.codec.name} · ${activeTrack.format.formatted()}"
                                    } else {
                                        "Open Audio Files"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = uiState.outputFacts?.let {
                                        "${it.deviceType.name} · ${it.mixerBehaviorGranted.name}"
                                    } ?: uiState.outputStatus.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    } else {
                        // Panel 2: Synced / Plain Lyrics View with tap-to-seek and .lrc picker
                        val trackLyrics = uiState.activeLyrics
                        val activeLineIdx = remember(trackLyrics, uiState.positionMs) {
                            trackLyrics?.let { LyricsResolver.activeLineIndex(it, uiState.positionMs) } ?: -1
                        }
                        val lyricsListState = rememberLazyListState()

                        LaunchedEffect(activeLineIdx, trackLyrics) {
                            if (activeLineIdx >= 0 && trackLyrics != null && activeLineIdx < trackLyrics.lines.size) {
                                val target = (activeLineIdx - 2).coerceAtLeast(0)
                                if (motion.enabled) {
                                    lyricsListState.animateScrollToItem(target)
                                } else {
                                    lyricsListState.scrollToItem(target)
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { alpha = topButtonsAlpha },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f))
                                        .clickable(onClick = onMinimize)
                                        .testTag("now_playing_lyrics_minimize"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = "Minimize",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (trackLyrics != null) {
                                        Text(
                                            text = trackLyrics.sourceLabel,
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = onLoadLrcFile,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f))
                                            .testTag("lyrics_load_lrc_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.UploadFile,
                                            contentDescription = "Load .lrc lyrics file",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    FidelityStatusPill(
                                        status = uiState.outputStatus,
                                        onClick = { showInfoSheet = true },
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    uiState.isLoadingLyrics -> {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(28.dp),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Text(
                                                text = "Loading lyrics...",
                                                style = MonoSmStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }

                                    trackLyrics == null || trackLyrics.lines.isEmpty() -> {
                                        Column(
                                            modifier = Modifier.padding(24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Text(
                                                text = activeTrack?.title ?: "No Track",
                                                style = MaterialTheme.typography.titleLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                textAlign = TextAlign.Center,
                                            )
                                            Text(
                                                text = if (activeTrack?.isReferenceTone == true) {
                                                    "1 kHz Reference Signal"
                                                } else {
                                                    "No lyrics found"
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                            )
                                            if (activeTrack != null && !activeTrack.isReferenceTone) {
                                                Row(
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                                                        .clickable(onClick = onLoadLrcFile)
                                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                                        .testTag("lyrics_empty_load_lrc"),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.UploadFile,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                    Text(
                                                        text = "Load .lrc",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    else -> {
                                        LazyColumn(
                                            state = lyricsListState,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("lyrics_list"),
                                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 28.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            itemsIndexed(trackLyrics.lines) { idx, line ->
                                                val isActive = idx == activeLineIdx
                                                val isPast = activeLineIdx >= 0 && idx < activeLineIdx
                                                val canSeek = line.timeMs != null
                                                val lineColor by animateColorAsState(
                                                    targetValue = when {
                                                        isActive -> MaterialTheme.colorScheme.primary
                                                        isPast -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                                        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                                    },
                                                    animationSpec = motion.tweenSpec(240),
                                                    label = "lyricColor_$idx",
                                                )
                                                val lineBg by animateColorAsState(
                                                    targetValue = if (isActive) {
                                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                    animationSpec = motion.tweenSpec(240),
                                                    label = "lyricBg_$idx",
                                                )
                                                Text(
                                                    text = line.text,
                                                    style = if (isActive) {
                                                        MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                                                    } else {
                                                        MaterialTheme.typography.titleMedium
                                                    },
                                                    color = lineColor,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .defaultMinSize(minHeight = 40.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(lineBg)
                                                        .clickable(enabled = canSeek) {
                                                            line.timeMs?.let(onSeekTo)
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                                        .testTag("lyric_line_$idx"),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Track Identity (fades with Text Fade)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = textAlpha }
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (uiState.smartDjActive) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                            .clickable { showSmartDjSheet = true }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .testTag("player_smart_dj_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = "Open Smart DJ",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Smart DJ · ${uiState.smartDjChapterTitle ?: "Live"}",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AnimatedContent(
                    targetState = activeTrack?.id,
                    transitionSpec = {
                        if (!motion.enabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (fadeIn(motion.tweenSpec(260)) + slideInVertically(motion.tweenSpec(260)) { it / 5 }) togetherWith
                                (fadeOut(motion.tweenSpec(180)) + slideOutVertically(motion.tweenSpec(180)) { -it / 5 })
                        }
                    },
                    label = "trackTitleTransition",
                ) { _ ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = activeTrack?.title ?: "No Track",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = activeTrack?.let { "${it.artist} — ${it.album}" } ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // LOWER STACK: Swiping XMB Dock -> Seekbar -> Bottom Transport Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Smooth exponential-momentum detached action dock (zero subtext underneath)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = actionDockAlpha },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    XmbSwipingDock(
                        items = dockItems,
                        selectedIndex = uiState.xmbDockIndex.coerceIn(0, dockItems.lastIndex),
                        onIndexChange = onDockIndexChange,
                        onActivateItem = { idx -> executeDockAction(dockItems[idx]) },
                    )

                    Box(
                        modifier = Modifier
                            .width(32.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }

                // Seekbar Zone
                Box(modifier = Modifier.graphicsLayer { alpha = seekbarAlpha }) {
                    SeekbarWithVolumeHud(
                        positionMs = uiState.positionMs,
                        durationMs = uiState.durationMs,
                        volume = uiState.volume,
                        seekbarStyle = settings.seekbarStyle,
                        showRemainingTime = settings.showRemainingTime,
                        trackSeed = activeTrack?.id?.hashCode() ?: 0,
                        showVolumeHud = showVolumeHud,
                        onSeekTo = onSeekTo,
                        onVolumeChange = onVolumeChange,
                        onVolumeHudVisibility = { showVolumeHud = it },
                    )
                }

                // Bottom Transport Row: Customizable Home/Library Nav + Mode & Play/Pause Flick
                val navTarget = settings.playerNavButtonTarget
                val latestSwipeUp by rememberUpdatedState(settings.playSwipeUpAction)
                val latestSwipeDown by rememberUpdatedState(settings.playSwipeDownAction)
                val latestModeSwipeLeft by rememberUpdatedState(settings.modeSwipeLeftAction)
                val latestModeSwipeRight by rememberUpdatedState(settings.modeSwipeRightAction)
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

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = bottomButtonsAlpha }
                        .padding(top = 4.dp, bottom = 4.dp, end = 4.dp),
                ) {
                    val hasRoomForCenter = maxWidth >= 316.dp
                    val navAlign = if (hasRoomForCenter) Alignment.Center else Alignment.CenterStart

                    // Center (or Start on narrow widths): Home or Library Nav Button
                    Box(
                        modifier = Modifier
                            .align(navAlign)
                            .zIndex(2f)
                            .size(56.dp)
                            .applePressScale(0.90f)
                            .clip(CircleShape)
                            .clickable {
                                if (navTarget == PlayerNavButtonTarget.HOME) {
                                    onNavigateHome()
                                } else {
                                    onNavigateLibrary()
                                }
                            }
                            .semantics {
                                contentDescription = if (navTarget == PlayerNavButtonTarget.HOME) {
                                    "Open Home"
                                } else {
                                    "Open Library"
                                }
                            }
                            .testTag("home_nav_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        StitchPrimaryNavIcon(
                            tab = if (navTarget == PlayerNavButtonTarget.HOME) {
                                PrimaryNavTab.HOME
                            } else {
                                PrimaryNavTab.LIBRARY
                            },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            strokeWidthDp = 1.8f,
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    // Right: Mode Flick & Play/Pause Flick
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        var modeDragX by remember { mutableFloatStateOf(0f) }
                        var modeDragY by remember { mutableFloatStateOf(0f) }
                        val modeIcon = when (uiState.playbackMode) {
                            PlaybackMode.SMART_SHUFFLE -> Icons.Outlined.ShuffleOn
                            PlaybackMode.SMART_DJ -> Icons.Outlined.AutoAwesome
                            PlaybackMode.SHUFFLE -> Icons.Outlined.Shuffle
                            PlaybackMode.REPEAT_ALL -> Icons.Outlined.Repeat
                            PlaybackMode.REPEAT_ONE -> Icons.Outlined.RepeatOne
                            PlaybackMode.SEQUENTIAL -> Icons.AutoMirrored.Outlined.QueueMusic
                        }
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .applePressScale(0.90f)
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
                            AnimatedContent(
                                targetState = modeIcon,
                                transitionSpec = {
                                    if (!motion.enabled) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        (scaleIn(motion.springSpec(0.8f, 520f), initialScale = 0.78f) + fadeIn(motion.tweenSpec(160))) togetherWith
                                            (scaleOut(motion.tweenSpec(120), targetScale = 0.78f) + fadeOut(motion.tweenSpec(120)))
                                    }
                                },
                                label = "modeIconTransition",
                            ) { icon ->
                                Icon(
                                    imageVector = icon,
                                    contentDescription = "Playback mode: ${uiState.playbackMode.label}",
                                    tint = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        }

                        var playDragX by remember { mutableFloatStateOf(0f) }
                        var playDragY by remember { mutableFloatStateOf(0f) }
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .applePressScale(0.90f)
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
                            AnimatedContent(
                                targetState = uiState.isPlaying,
                                transitionSpec = {
                                    if (!motion.enabled) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        (scaleIn(motion.springSpec(0.78f, 540f), initialScale = 0.72f) + fadeIn(motion.tweenSpec(160))) togetherWith
                                            (scaleOut(motion.tweenSpec(120), targetScale = 0.72f) + fadeOut(motion.tweenSpec(120)))
                                    }
                                },
                                label = "playIconTransition",
                            ) { playing ->
                                Icon(
                                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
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
            FileInfoSheet(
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

    if (showSmartDjSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSmartDjSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            SmartDjSheet(
                uiState = uiState,
                onPivotVibe = onPivotSmartDj,
                onSelectTrack = { track ->
                    showSmartDjSheet = false
                    onSelectTrack(track)
                },
                onToggleVoice = onSetSmartDjVoice,
                onToggleTransitions = onSetSmartTransitions,
            )
        }
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            QueueSheet(
                uiState = uiState,
                onPlayFromUpNext = { idx ->
                    showQueueSheet = false
                    onPlayFromUpNext(idx)
                },
                onMoveUpNext = onMoveUpNext,
                onRemoveFromUpNext = onRemoveFromUpNext,
                onClearUpNext = onClearUpNext,
            )
        }
    }
}
