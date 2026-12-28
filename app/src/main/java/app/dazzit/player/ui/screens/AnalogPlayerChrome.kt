package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.ShuffleOn
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.ui.components.AmbientAlbumMeshBackdrop
import app.dazzit.player.ui.components.BottomLyricsCaptionStrip
import app.dazzit.player.ui.components.CanvasLyricsStage
import app.dazzit.player.ui.components.FidelityStatusWithCodecBadge
import app.dazzit.player.ui.components.FreeformEditableModule
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.SpotifyCanvasBackdrop
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import app.dazzit.player.ui.components.DixxitMixerSheet
import app.dazzit.player.ui.components.XmbAudioPipelineSheet
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.delay
import kotlin.math.abs

internal val LocalPlayerControlsVisible = compositionLocalOf { true }

@Composable
internal fun rememberContinuousSpinAngle(
    isPlaying: Boolean,
    degreesPerSecond: Float,
    motionEnabled: Boolean,
    motionSpeed: Float,
): Float {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, degreesPerSecond, motionEnabled, motionSpeed) {
        if (!isPlaying || !motionEnabled) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    angle = (angle + degreesPerSecond * motionSpeed * dt) % 360f
                }
                lastNs = frameNs
            }
        }
    }
    return angle
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun AnalogNowPlayingShell(
    uiState: DazzitUiState,
    backdropTint: Color = MaterialTheme.colorScheme.surface,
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
    onPivotSmartDj: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onSetSmartDjVoice: (Boolean) -> Unit,
    onSetSmartTransitions: (Boolean) -> Unit,
    onLoadLrcFile: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onSearchLyricsWithMetadata: ((String, String, String) -> Unit)? = null,
    onToggleAutoRomanize: () -> Unit,
    onAdjustLyricsOffsetMs: ((Int) -> Unit)? = null,
    onViewLocalMetadata: ((LibraryCategory, String) -> Unit)? = null,
    onPlayFromUpNext: (Int) -> Unit,
    onRemoveFromUpNext: (Int) -> Unit,
    onMoveUpNext: (Int, Int) -> Unit,
    onClearUpNext: () -> Unit,
    onToggleLikeTrack: (LibraryTrack?) -> Unit,
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit,
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit,
    onSheetDragDelta: ((Float) -> Unit)?,
    onSheetDragEnd: ((Float) -> Unit)?,
    onSheetDragCancel: (() -> Unit)?,
    onSeekScrubStep: ((targetMs: Long, deltaX: Float) -> Unit)? = null,
    onSeekScrubEnd: (() -> Unit)? = null,
    fullScreenWhenControlsFade: Boolean = false,
    unclippedFullScreenStage: Boolean = false,
    stageVisual: @Composable (
        track: LibraryTrack?,
        progress: Float,
        onTapStageForInfo: () -> Unit,
    ) -> Unit,
) {
    val activeTrack = uiState.activeTrack
    val settings = uiState.settings
    val ksoCtx = androidx.compose.ui.platform.LocalContext.current
    val ksoRules = remember(ksoCtx) { app.dazzit.player.core.KeepScreenOnPrefs.load(ksoCtx) }
    app.dazzit.player.core.KeepScreenOnEffect(
        enabled = ksoRules.preventSleepInPlayer ||
            (uiState.showLyrics && ksoRules.preventSleepInLyricsFullscreen),
    )
    var showInfoSheet by remember { mutableStateOf(false) }
    var showPipelineSheet by remember { mutableStateOf(false) }
    var showAbCompareSheet by remember { mutableStateOf(false) }
    var showSpeedPitchSheet by remember { mutableStateOf(false) }
    var showSmartDjSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showDixxitSheet by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var interactionEpoch by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    var textVisible by remember { mutableStateOf(true) }

    val motion = LocalDazzitMotion.current
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding

    LaunchedEffect(activeTrack?.id, uiState.showLyrics) {
        interactionEpoch++
    }

    LaunchedEffect(
        interactionEpoch,
        settings.controlsFadeSeconds,
        showInfoSheet,
        showPipelineSheet,
        showSpeedPitchSheet,
        showSmartDjSheet,
        showQueueSheet,
        showPlaylistSheet,
        uiState.isPlaying,
    ) {
        controlsVisible = true
        if (uiState.isPlaying && settings.controlsFadeSeconds > 0 && !showInfoSheet && !showPipelineSheet && !showSpeedPitchSheet && !showSmartDjSheet && !showQueueSheet && !showPlaylistSheet) {
            delay(settings.controlsFadeSeconds * 1000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(
        interactionEpoch,
        settings.textFadeSeconds,
        showInfoSheet,
        showPipelineSheet,
        showSpeedPitchSheet,
        showSmartDjSheet,
        showQueueSheet,
        showPlaylistSheet,
        uiState.isPlaying,
    ) {
        textVisible = true
        if (uiState.isPlaying && settings.textFadeSeconds > 0 && !showInfoSheet && !showPipelineSheet && !showSpeedPitchSheet && !showSmartDjSheet && !showQueueSheet && !showPlaylistSheet) {
            delay(settings.textFadeSeconds * 1000L)
            textVisible = false
        }
    }

    val fadedAlpha = if (settings.fadeGhostOpacity) 0.14f else 0f
    val actionDockAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeActionDock) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "analogDockAlpha",
    )
    val seekbarAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeSeekbar) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "analogSeekAlpha",
    )
    val bottomButtonsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeBottomButtons) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "analogBottomAlpha",
    )
    val textAlpha by animateFloatAsState(
        targetValue = if (textVisible) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(380),
        label = "analogTextAlpha",
    )

    val isLiked = activeTrack != null && activeTrack.id in settings.likedTrackIds
    val extraActions = LocalPlayerExtraActions.current
    var showMoreSheet by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    val dockItems = remember(settings.playerDockActionIds, isLiked, uiState.sleepTimerRemainingMinutes) {
        buildPlayerDockItems(
            actionIds = settings.playerDockActionIds,
            isLiked = isLiked,
            sleepTimerMinutes = uiState.sleepTimerRemainingMinutes,
        )
    }

    fun executeDockActionId(actionId: String) {
        when (actionId) {
            "info" -> showInfoSheet = true
            "ab_compare" -> showAbCompareSheet = true
            "speed_pitch" -> showSpeedPitchSheet = true
            "pipeline" -> showPipelineSheet = true
            "output" -> extraActions.onOpenOutputHub()
            "lyrics" -> onToggleLyrics()
            "equalizer" -> onNavigateEq()
            "queue" -> showQueueSheet = true
            "like" -> onToggleLikeTrack(activeTrack)
            "add_to_playlist" -> showPlaylistSheet = true
            "share" -> extraActions.onShareTrack(activeTrack)
            "start_radio" -> extraActions.onStartTrackRadio(activeTrack)
            "go_to_artist" -> activeTrack?.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                extraActions.onOpenArtist(artist)
            }
            "go_to_album" -> activeTrack?.let { t ->
                if (t.album.isNotBlank()) extraActions.onOpenAlbum(t.album, t.artist)
            }
            "play_next_queue" -> activeTrack?.let { extraActions.onPlayNext(it) }
            "open_file" -> onOpenAudioFile()
            "sleep_timer" -> showSleepTimerDialog = true
            "playback_mode" -> onCyclePlaybackMode(1)
            "smart_dj" -> showSmartDjSheet = true
            "dac_probe" -> onNavigateProbe()
            "dac_it" -> extraActions.onOpenDacIt()
            "settings" -> onNavigateSettings()
        }
    }

    HandleDockCommand { executeDockActionId(it) }
    val layoutPrefs = rememberPlayerControlLayoutPrefs()
    fun executeDockAction(action: XmbDockAction) = executeDockActionId(action.id)

    val latestShowLyrics by rememberUpdatedState(uiState.showLyrics)
    val latestOnToggleLyrics by rememberUpdatedState(onToggleLyrics)
    val latestOnMinimize by rememberUpdatedState(onMinimize)
    val latestDragDelta by rememberUpdatedState(onSheetDragDelta)
    val latestDragEnd by rememberUpdatedState(onSheetDragEnd)
    val latestDragCancel by rememberUpdatedState(onSheetDragCancel)
    val isImmersiveLyricsFullscreen = uiState.showLyrics && !controlsVisible && uiState.isPlaying
    val isSplitLandscape = adaptive.useSplitLandscapeLayout
    val isCompactVertical = adaptive.isTinyScreen || (adaptive.isLandscape && adaptive.heightDp < 460.dp)
    val progress = remember(uiState.positionMs, uiState.durationMs) {
        if (uiState.durationMs > 0L) (uiState.positionMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backdropTint)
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
        if (!PlayerControls.performance(androidx.compose.ui.platform.LocalContext.current).value) AmbientAlbumMeshBackdrop(
            trackUri = activeTrack?.uri,
            isPlaying = uiState.isPlaying,
            backdropStyle = settings.playerBackdropStyle,
            modifier = Modifier.fillMaxSize(),
        )
        SpotifyCanvasBackdrop(
            canvasUrl = uiState.activeSpotifyCanvasUrl,
            isPlaying = uiState.isPlaying,
            opacity = settings.spotifyCanvasOpacity,
            enabled = settings.spotifyCanvasEnabled && !uiState.showLyrics,
            modifier = Modifier.fillMaxSize(),
        )

        val stageSwipeGate = LocalStageHorizontalSwipeGate.current
        val stageContent: @Composable (Modifier) -> Unit = { stageMod ->
            Box(
                modifier = stageMod
                    .horizontalTrackSkipSwipe(
                        enabled = stageSwipeGate && !uiState.showLyrics,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                    )
                    .pointerInput(Unit) {
                        var stageDragY = 0f
                        var draggingDownSheet = false
                        val velocityTracker = VelocityTracker()
                        detectVerticalDragGestures(
                            onDragStart = {
                                stageDragY = 0f
                                draggingDownSheet = false
                                velocityTracker.resetTracking()
                            },
                            onDragCancel = {
                                stageDragY = 0f
                                if (draggingDownSheet) latestDragCancel?.invoke()
                                draggingDownSheet = false
                            },
                            onVerticalDrag = { change, dragAmount ->
                                if (settings.playerUiStyle == app.dazzit.player.data.PlayerUiStyle.DAZU_OSU || settings.playerUiStyle == app.dazzit.player.data.PlayerUiStyle.DAZHU_GD) return@detectVerticalDragGestures
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                stageDragY += dragAmount
                                if (stageDragY > 10f || draggingDownSheet) {
                                    draggingDownSheet = true
                                    latestDragDelta?.invoke(dragAmount)
                                }
                            },
                            onDragEnd = {
                                val vy = velocityTracker.calculateVelocity().y
                                if (draggingDownSheet && latestDragEnd != null) {
                                    latestDragEnd?.invoke(vy)
                                } else if (stageDragY > 48f) {
                                    latestOnMinimize()
                                }
                                stageDragY = 0f
                                draggingDownSheet = false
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
                            (slideInVertically(motion.smoothSpringSpec()) { if (targetState) it / 8 else -it / 8 } +
                                fadeIn(motion.microSpringSpec())) togetherWith
                                (slideOutVertically(motion.smoothSpringSpec()) { if (targetState) -it / 8 else it / 8 } +
                                    fadeOut(motion.microSpringSpec()))
                        }
                    },
                    label = "analogStageTransition",
                ) { showingLyrics ->
                    if (!showingLyrics) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding(),
                        ) {
                            // Top minimal Fidelity status badge (minimize moved to customizable bottom-left)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .padding(horizontal = hPad, vertical = 6.dp)
                                    .zIndex(2f),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.Top,
                            ) {
                                FidelityStatusWithCodecBadge(
                                    status = uiState.outputStatus,
                                    track = activeTrack,
                                    showCodecBadge = settings.showAudioCodecBadge,
                                    onClick = { showInfoSheet = true },
                                )
                            }
                            if (uiState.isPlaying) app.dazzit.player.ui.components.AutomixPhasePill(
                                status = uiState.automixStatus,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 8.dp)
                                    .zIndex(3f),
                            )

                            val stageTopPad = when {
                                unclippedFullScreenStage -> 0.dp
                                fullScreenWhenControlsFade && !controlsVisible -> 0.dp
                                isSplitLandscape -> 12.dp
                                else -> 48.dp
                            }
                            val stageBottomPad = when {
                                unclippedFullScreenStage -> 0.dp
                                fullScreenWhenControlsFade && !controlsVisible -> 0.dp
                                settings.showBottomLyricsCaption -> if (isSplitLandscape) 34.dp else 44.dp
                                else -> if (isSplitLandscape) 6.dp else 10.dp
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = stageTopPad, bottom = stageBottomPad)
                                    .then(if (unclippedFullScreenStage) Modifier else Modifier.clipToBounds()),
                                contentAlignment = Alignment.Center,
                            ) {
                                FreeformEditableModule(id = FreeformModuleId.STAGE) {
                                    CompositionLocalProvider(LocalPlayerControlsVisible provides controlsVisible) {
                                        stageVisual(activeTrack, progress) { showInfoSheet = true }
                                    }
                                }
                            }

                            BottomLyricsCaptionStrip(
                                lyrics = uiState.activeLyrics,
                                positionMs = uiState.positionMs,
                                isLoading = uiState.isLoadingLyrics,
                                visible = settings.showBottomLyricsCaption && !uiState.showLyrics && activeTrack != null,
                                autoRomanize = settings.autoRomanizeLyrics,
                                swapRomanizationAsMain = settings.swapRomanizationAsMain,
                                miniLyricsStyle = settings.miniLyricsStyle,
                                lyricsOffsetMs = settings.lyricsOffsetMs,
                                trackTitle = activeTrack?.title.orEmpty(),
                                trackArtist = activeTrack?.artist.orEmpty(),
                                trackAlbum = activeTrack?.album.orEmpty(),
                                durationMs = uiState.durationMs,
                                onOpenFullLyrics = onToggleLyrics,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = hPad, vertical = 6.dp),
                            )
                        }
                    } else {
                        CanvasLyricsStage(
                            track = activeTrack,
                            lyrics = uiState.activeLyrics,
                            positionMs = uiState.positionMs,
                            isLoading = uiState.isLoadingLyrics,
                            isPlaying = uiState.isPlaying,
                            controlsVisible = controlsVisible,
                            canvasBackdropEnabled = settings.lyricsCanvasBackdrop,
                            animationStyle = settings.lyricsAnimationStyle,
                            lyricsWindowStyle = settings.lyricsWindowStyle,
                            lyricsBehavior = settings.lyricsBehavior,
                            lyricsOffsetMs = settings.lyricsOffsetMs,
                            fontScale = settings.lyricsFontScale,
                            centerAligned = settings.lyricsCenterAligned,
                            autoRomanize = settings.autoRomanizeLyrics,
                            swapRomanizationAsMain = settings.swapRomanizationAsMain,
                            onSeekTo = onSeekTo,
                            onLoadLrcFile = onLoadLrcFile,
                            onRefreshLyrics = onRefreshLyrics,
                            lyricsLookupFailedToken = uiState.lyricsLookupFailedPromptToken,
                            onSearchLyricsWithMetadata = onSearchLyricsWithMetadata,
                            onCloseLyrics = onToggleLyrics,
                            onToggleAutoRomanize = onToggleAutoRomanize,
                            onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                            headerTrailing = {
                                FidelityStatusWithCodecBadge(
                                    status = uiState.outputStatus,
                                    track = activeTrack,
                                    showCodecBadge = settings.showAudioCodecBadge,
                                    onClick = { showInfoSheet = true },
                                )
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (isImmersiveLyricsFullscreen) Modifier else Modifier.statusBarsPadding()),
                        )
                    }
                }
            }
        }

        val controlsColumnBlock: @Composable (Modifier) -> Unit = { ctrlMod ->
            Column(
                modifier = ctrlMod,
                verticalArrangement = if (isSplitLandscape) Arrangement.Center else Arrangement.Bottom,
            ) {
                FreeformEditableModule(id = FreeformModuleId.TITLE) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = textAlpha }
                        .padding(horizontal = hPad, vertical = if (isCompactVertical) 2.dp else 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isCompactVertical) 2.dp else 4.dp),
                ) {
                    if (uiState.smartDjActive) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                                .clickable { showSmartDjSheet = true }
                                .padding(horizontal = 12.dp, vertical = 4.dp),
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
                                text = uiState.smartDjChapterTitle ?: "Live",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .pointerInput(activeTrack?.id) {
                                detectTapGestures(
                                    onTap = { showInfoSheet = true },
                                    onLongPress = { showMoreSheet = true },
                                )
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("player_title_artist_header"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (isCompactVertical) 2.dp else 4.dp),
                    ) {
                        Text(
                            text = activeTrack?.title ?: "No Track",
                            style = if (isCompactVertical) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = activeTrack?.let {
                                if (it.album.isNotBlank()) "${it.artist} — ${it.album}" else it.artist
                            } ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad)
                        .padding(
                            top = if (isCompactVertical) 4.dp else 6.dp,
                            bottom = if (isCompactVertical) 8.dp else 18.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isCompactVertical) 6.dp else 10.dp),
                ) {
                    FreeformEditableModule(id = FreeformModuleId.DOCK) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wakeOnly(!controlsVisible && settings.fadeActionDock).graphicsLayer { alpha = actionDockAlpha },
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
                    }

                    FreeformEditableModule(id = FreeformModuleId.PROGRESS) {
                    Box(modifier = Modifier.wakeOnly(!controlsVisible && settings.fadeSeekbar).graphicsLayer { alpha = seekbarAlpha }) {
                        SeekbarWithVolumeHud(
                            outroCueMs = uiState.automixStatus.outroCueMs,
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
                            onSeekScrubStep = onSeekScrubStep,
                            onSeekScrubEnd = onSeekScrubEnd,
                            seekbarFollowPlayhead = settings.seekbarFollowPlayhead,
                            bufferedFraction = if (uiState.streamBufferMs > 0 && uiState.durationMs > 0L) {
                                ((uiState.positionMs + uiState.streamBufferMs).toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f,
                        )
                    }
                    }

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
                    val latestPidazzIt by rememberUpdatedState(app.dazzit.player.ui.components.LocalPidazzItTrigger.current)
                    val latestOnCycleMode by rememberUpdatedState(onCyclePlaybackMode)

                    FreeformEditableModule(id = FreeformModuleId.CONTROLS) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wakeOnly(!controlsVisible && settings.fadeBottomButtons).graphicsLayer { alpha = bottomButtonsAlpha }
                            .padding(top = 4.dp, bottom = 4.dp + layoutPrefs.swipeBottomDp.dp, end = 4.dp),
                    ) {
                        val anchor = layoutPrefs.swipeAnchor
                        val space = maxWidth - adaptive.transportButtonSize - adaptive.playButtonSize - 16.dp
                        val gap = layoutPrefs.swipeEdgeDp.dp.coerceAtMost((space - adaptive.transportButtonSize).coerceAtLeast(0.dp))
                        val navAlign = when {
                            anchor == 0 -> Alignment.CenterEnd
                            anchor == 2 && maxWidth >= 316.dp + gap * 2 -> Alignment.Center
                            else -> Alignment.CenterStart
                        }
                        val buttonsAlign = when {
                            anchor == 0 -> Alignment.CenterStart
                            anchor == 1 && space >= adaptive.transportButtonSize * 2 -> Alignment.Center
                            else -> Alignment.CenterEnd
                        }
                        val navBtnSize = adaptive.transportButtonSize

                        val minimizeClearance = if (layoutPrefs.minAnchor == 0 && !isSplitLandscape && navAlign == Alignment.CenterStart) 56.dp else 0.dp
                        PlayerNavTargetButton(
                            target = navTarget,
                            onClick = {
                                executePlayerNavTarget(
                                    target = navTarget,
                                    onNavigateHome = onNavigateHome,
                                    onNavigateLibrary = onNavigateLibrary,
                                    onNavigateEq = onNavigateEq,
                                    onNavigateProbe = onNavigateProbe,
                                    onNavigateSettings = onNavigateSettings,
                                    extraActions = extraActions,
                                )
                            },
                            modifier = Modifier
                                .align(navAlign)
                                .padding(start = minimizeClearance)
                                .zIndex(2f),
                        )

                        Row(
                            modifier = Modifier.align(buttonsAlign).padding(start = if (anchor == 0) gap else 0.dp, end = if (anchor == 2) gap else 0.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) 8.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QueueFlickButton(
                                size = navBtnSize,
                                tapAction = settings.queueTapAction,
                                swipeUp = settings.queueSwipeUpAction,
                                swipeDown = settings.queueSwipeDownAction,
                                swipeLeft = settings.queueSwipeLeftAction,
                                swipeRight = settings.queueSwipeRightAction,
                                onOpenQueue = { showQueueSheet = true },
                                onClearQueue = onClearUpNext,
                                onCycleMode = { latestOnCycleMode(1) },
                                onSkipPrevious = latestOnSkipPrevious,
                                onSkipNext = latestOnSkipNext,
                                onToggleLyrics = latestOnToggleLyrics,
                                onOpenLibrary = latestOnNavigateLibrary,
                                onOpenEq = latestOnNavigateEq,
                                onOpenAbCompare = { showAbCompareSheet = true },
                            )
                            var modeDragX by remember { mutableFloatStateOf(0f) }
                            var modeDragY by remember { mutableFloatStateOf(0f) }
                            val modeOffsetX by animateFloatAsState(
                                targetValue = transportRubberBand(modeDragX, 26f),
                                animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
                                label = "modeFlickX",
                            )
                            val modeOffsetY by animateFloatAsState(
                                targetValue = transportRubberBand(modeDragY, 26f),
                                animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
                                label = "modeFlickY",
                            )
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
                                    .size(navBtnSize)
                                    .graphicsLayer {
                                        if (motion.enabled) {
                                            translationX = modeOffsetX
                                            translationY = modeOffsetY
                                        }
                                    }
                                    .applePressScale(0.92f)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    .pointerInput(settings.shuffleTapAction) {
                                        detectTapGestures(onTap = {
                                            emitPlayerSfx(PlayerUiSfx.UI_TICK)
                                            when (settings.shuffleTapAction) {
                                                app.dazzit.player.data.TransportTapAction.DEFAULT,
                                                app.dazzit.player.data.TransportTapAction.CYCLE_MODE -> latestOnCycleMode(1)
                                                app.dazzit.player.data.TransportTapAction.OPEN_QUEUE,
                                                app.dazzit.player.data.TransportTapAction.OPEN_HISTORY -> showQueueSheet = true
                                                app.dazzit.player.data.TransportTapAction.TOGGLE_LYRICS -> latestOnToggleLyrics()
                                                app.dazzit.player.data.TransportTapAction.OPEN_LIBRARY -> latestOnNavigateLibrary()
                                                app.dazzit.player.data.TransportTapAction.OPEN_EQ -> latestOnNavigateEq()
                                                app.dazzit.player.data.TransportTapAction.OPEN_AB_COMPARE -> showAbCompareSheet = true
                                                app.dazzit.player.data.TransportTapAction.NONE -> Unit
                                            }
                                        })
                                    }
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { modeDragX = 0f; modeDragY = 0f },
                                            onDragCancel = { modeDragX = 0f; modeDragY = 0f },
                                            onDrag = { change, drag ->
                                                change.consume()
                                                modeDragX += drag.x
                                                modeDragY += drag.y
                                            },
                                            onDragEnd = {
                                                if (abs(modeDragY) >= abs(modeDragX) && abs(modeDragY) > 28f) {
                                                    emitPlayerSfx(PlayerUiSfx.UI_TICK)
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
                                                        ModeSwipeAction.OPEN_DIXXIT -> showDixxitSheet = true
                                                        ModeSwipeAction.PIDAZZ_IT -> latestPidazzIt()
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

                            var playDragX by remember { mutableFloatStateOf(0f) }
                            var playDragY by remember { mutableFloatStateOf(0f) }
                            Box(
                                modifier = Modifier
                                    .size(adaptive.playButtonSize)
                                    .applePressScale(0.92f)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .pointerInput(Unit) { detectTapGestures(onTap = { latestOnTogglePlayPause() }) }
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { playDragX = 0f; playDragY = 0f },
                                            onDragCancel = { playDragX = 0f; playDragY = 0f },
                                            onDrag = { change, drag ->
                                                change.consume()
                                                playDragX += drag.x
                                                playDragY += drag.y
                                            },
                                            onDragEnd = {
                                                if (abs(playDragX) >= abs(playDragY) && abs(playDragX) > 36f) {
                                                    if (playDragX < 0f) latestOnSkipPrevious() else latestOnSkipNext()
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
                                                        PlaySwipeAction.OPEN_DIXXIT -> showDixxitSheet = true
                                                        PlaySwipeAction.PIDAZZ_IT -> latestPidazzIt()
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
                                    modifier = Modifier.size(if (adaptive.isTinyScreen) 24.dp else 28.dp),
                                )
                            }
                        }
                    }
                    }
                }
            }
        }

        val visualizerFullBleed = (fullScreenWhenControlsFade || unclippedFullScreenStage) && !uiState.showLyrics
        val expandOverlayAlpha by animateFloatAsState(
            targetValue = if (controlsVisible || !visualizerFullBleed || unclippedFullScreenStage) 1f else 0f,
            animationSpec = motion.tweenSpec(320),
            label = "analogOverlayFade",
        )
        val stageWidthFraction by animateFloatAsState(
            targetValue = if (isSplitLandscape && !isImmersiveLyricsFullscreen) 0.58f else 1.0f,
            animationSpec = motion.tweenSpec(320),
            label = "analogLandscapeStageFrac",
        )

        if (unclippedFullScreenStage && !uiState.showLyrics) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Full-screen unimpeded visual stage from y=0 to bottom edge (UI overlays allowed)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalTrackSkipSwipe(
                            enabled = stageSwipeGate && !uiState.showLyrics,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                        ),
                ) {
                    CompositionLocalProvider(LocalPlayerControlsVisible provides controlsVisible) {
                        stageVisual(activeTrack, progress) { showInfoSheet = true }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = hPad, vertical = 6.dp)
                        .zIndex(2f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.Top,
                ) {
                    FidelityStatusWithCodecBadge(
                        status = uiState.outputStatus,
                        track = activeTrack,
                        showCodecBadge = settings.showAudioCodecBadge,
                        onClick = { showInfoSheet = true },
                    )
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .widthIn(max = adaptive.contentMaxWidth)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BottomLyricsCaptionStrip(
                        lyrics = uiState.activeLyrics,
                        positionMs = uiState.positionMs,
                        isLoading = uiState.isLoadingLyrics,
                        visible = settings.showBottomLyricsCaption && activeTrack != null,
                        autoRomanize = settings.autoRomanizeLyrics,
                        swapRomanizationAsMain = settings.swapRomanizationAsMain,
                        miniLyricsStyle = settings.miniLyricsStyle,
                        lyricsOffsetMs = settings.lyricsOffsetMs,
                        trackTitle = activeTrack?.title.orEmpty(),
                        trackArtist = activeTrack?.artist.orEmpty(),
                        trackAlbum = activeTrack?.album.orEmpty(),
                        durationMs = uiState.durationMs,
                        onOpenFullLyrics = onToggleLyrics,
                        modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp),
                    )
                    controlsColumnBlock(Modifier.fillMaxWidth())
                }
            }
        } else if (visualizerFullBleed) {
            Box(modifier = Modifier.fillMaxSize()) {
                stageContent(Modifier.fillMaxSize())
                if (expandOverlayAlpha > 0.01f) {
                    controlsColumnBlock(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = adaptive.contentMaxWidth)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .wakeOnly(!controlsVisible)
                            .graphicsLayer { alpha = expandOverlayAlpha },
                    )
                }
            }
        } else if (isSplitLandscape) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.stageMaxWidth)
                    .align(Alignment.Center)
                    .then(if (isImmersiveLyricsFullscreen) Modifier else Modifier.navigationBarsPadding()),
            ) {
                val stageW = maxWidth * stageWidthFraction
                val ctrlW = (maxWidth - stageW).coerceAtLeast(0.dp)
                stageContent(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(stageW)
                        .fillMaxHeight(),
                )
                if (ctrlW > 4.dp) {
                    controlsColumnBlock(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .width(ctrlW)
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .graphicsLayer {
                                alpha = (1f - (stageWidthFraction - 0.58f) * 2.38f).coerceIn(0f, 1f)
                            },
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.Center)
                    .then(if (isImmersiveLyricsFullscreen) Modifier else Modifier.navigationBarsPadding()),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                stageContent(Modifier.weight(1f).fillMaxWidth())
                AnimatedVisibility(
                    visible = !isImmersiveLyricsFullscreen,
                    enter = fadeIn(motion.tweenSpec(280)) + expandVertically(motion.tweenSpec(300)),
                    exit = fadeOut(motion.tweenSpec(240)) + shrinkVertically(motion.tweenSpec(280)),
                ) {
                    controlsColumnBlock(Modifier.fillMaxWidth())
                }
            }
        }

        if (!isImmersiveLyricsFullscreen) {
            PlayerMinimizeButton(
                onMinimize = onMinimize,
                isLandscape = isSplitLandscape,
                avoidBottomConflictDp = 76.dp,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = if (isCompactVertical) 8.dp else 18.dp)
                    .graphicsLayer { alpha = bottomButtonsAlpha },
                testTag = "analog_player_minimize",
            )
        }
    }

    if (showInfoSheet) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showInfoSheet = false },
        ) {
            FileInfoSheet(
                uiState = uiState,
                onOpenProbe = { showInfoSheet = false; onNavigateProbe() },
                onOpenEq = { showInfoSheet = false; onNavigateEq() },
                onViewLocalMetadata = onViewLocalMetadata?.let { cb ->
                    { cat, query ->
                        showInfoSheet = false
                        cb(cat, query)
                    }
                },
                onDismiss = { showInfoSheet = false },
            )
        }
    }

    if (showSmartDjSheet) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showSmartDjSheet = false },
        ) {
            SmartDjSheet(
                uiState = uiState,
                onPivotVibe = onPivotSmartDj,
                onSelectTrack = { track -> showSmartDjSheet = false; onSelectTrack(track) },
                onToggleVoice = onSetSmartDjVoice,
                onToggleTransitions = onSetSmartTransitions,
            )
        }
    }

    if (showQueueSheet) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            QueueSheet(
                uiState = uiState,
                onPlayFromUpNext = { idx -> showQueueSheet = false; onPlayFromUpNext(idx) },
                onMoveUpNext = onMoveUpNext,
                onRemoveFromUpNext = onRemoveFromUpNext,
                onClearUpNext = onClearUpNext,
                onToggleAutoContinue = extraActions.onToggleQueueAutoContinue,
            )
        }
    }

    app.dazzit.player.ui.components.AbCompareSheetHost(
        visible = showAbCompareSheet,
        uiState = uiState,
        onDismiss = { showAbCompareSheet = false },
    )
    app.dazzit.player.ui.components.SpeedPitchSheetHost(
        visible = showSpeedPitchSheet,
        uiState = uiState,
        onDismiss = { showSpeedPitchSheet = false },
    )
    if (showPipelineSheet) {
        XmbAudioPipelineSheet(
            uiState = uiState,
            onDismiss = { showPipelineSheet = false },
            onOpenEq = onNavigateEq,
            onOpenProbe = onNavigateProbe,
        )
    }

    if (showPlaylistSheet) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showPlaylistSheet = false },
        ) {
            AddToPlaylistSheet(
                track = activeTrack,
                playlists = uiState.customPlaylists,
                onAddToPlaylist = onAddTrackToPlaylist,
                onCreatePlaylist = onCreatePlaylist,
                onDismiss = { showPlaylistSheet = false },
            )
        }
    }

    if (showMoreSheet) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showMoreSheet = false },
        ) {
            PlayerMoreActionsSheet(
                track = activeTrack,
                activeDockIds = settings.playerDockActionIds,
                isLiked = isLiked,
                sleepTimerMinutes = uiState.sleepTimerRemainingMinutes,
                onExecuteAction = { action -> executeDockActionId(action.id) },
                onDismiss = { showMoreSheet = false },
            )
        }
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            activeMinutes = uiState.sleepTimerRemainingMinutes,
            onSelectMinutes = extraActions.onSetSleepTimerMinutes,
            onDismiss = { showSleepTimerDialog = false },
        )
    }

    if (showDixxitSheet) {
        DixxitMixerSheet(
            song1 = activeTrack,
            song2 = uiState.upNextQueue.firstOrNull { it.id != activeTrack?.id } ?: uiState.queue.getOrNull(1),
            onDismiss = { showDixxitSheet = false },
        )
    }
}
