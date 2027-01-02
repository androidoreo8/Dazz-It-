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
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.runtime.State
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
import app.dazzit.player.dap.dapButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.onPlaced
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

internal val LocalPlayerControlsVisible = compositionLocalOf { true }

/**
 * Reflections turn at a fraction of the disc's speed (0.12, 0.35 and 0.45), so wrapping after one turn makes them
 * jump. After 100 turns every one of them is back where it started.
 */
internal const val SPIN_WRAP_DEGREES = 36_000f

/** Read the angle while drawing. Reading it in composition would rebuild the whole deck every frame. */
@Composable
internal fun rememberContinuousSpinAngle(
    isPlaying: Boolean,
    degreesPerSecond: Float,
    motionEnabled: Boolean,
    motionSpeed: Float,
): State<Float> {
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, degreesPerSecond, motionEnabled, motionSpeed) {
        if (!isPlaying || !motionEnabled) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    angle.floatValue = (angle.floatValue + degreesPerSecond * motionSpeed * dt) % SPIN_WRAP_DEGREES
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
    playRequested: Boolean = uiState.isPlaying,
    onStageSwipe: ((Int) -> Unit)? = null,
    fullScreenWhenControlsFade: Boolean = false,
    unclippedFullScreenStage: Boolean = false,
    /** Space kept free on both sides of the title when the deck reaches down beside it. */
    titleSideRoom: androidx.compose.ui.unit.Dp = 0.dp,
    /** The deck registers an [ImmersiveTarget]: once the controls fade, its machine takes the screen. */
    immersiveDeck: Boolean = false,
    /** The machine also takes the screen in landscape, beside the lyrics when there are any. */
    immersiveInLandscape: Boolean = false,
    /** Give a self-positioning deck the full drawing and touch area while it grows past the split. */
    expandSplitStage: Boolean = false,
    stageVisual: @Composable (
        track: LibraryTrack?,
        progress: Float,
        onTapStageForInfo: () -> Unit,
    ) -> Unit,
) {
    val activeTrack = uiState.activeTrack
    val settings = uiState.settings
    val tvMode = app.dazzit.player.ui.components.LocalTelevisionPlayer.current
    if (!tvMode && LocalStudioPreview.current == null) {
        val ksoCtx = androidx.compose.ui.platform.LocalContext.current
        val ksoRules = remember(ksoCtx) { app.dazzit.player.core.KeepScreenOnPrefs.load(ksoCtx) }
        app.dazzit.player.core.KeepScreenOnEffect(
            enabled = ksoRules.preventSleepInPlayer ||
                (uiState.showLyrics && ksoRules.preventSleepInLyricsFullscreen),
        )
    }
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

    val immersiveStage = remember { ImmersiveStage() }
    var touching by remember { mutableStateOf(false) }
    val immersiveEligible = !tvMode && immersiveDeck && activeTrack != null && !uiState.showLyrics &&
        (immersiveInLandscape || !adaptive.isLandscape && !adaptive.useSplitLandscapeLayout) &&
        settings.controlsFadeSeconds > 0 &&
        settings.fadeActionDock && settings.fadeSeekbar && settings.fadeBottomButtons
    val immersive = immersiveStage.active && immersiveEligible
    fun wakeFromImmersive() {
        immersiveStage.active = false
        controlsVisible = true
        interactionEpoch++
    }
    // Waits for the finger to lift, so a held gesture never has the deck move under it.
    LaunchedEffect(immersiveEligible, controlsVisible, touching) {
        if (!immersiveEligible) {
            if (immersiveStage.active) wakeFromImmersive()
        } else if (!controlsVisible && !touching) {
            immersiveStage.active = true
        }
    }

    LaunchedEffect(uiState.showLyrics) {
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
        // Only the deck's way out brings the controls back from the immersive view.
        if (immersiveStage.active) return@LaunchedEffect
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

    val tool = playerToolHandler(uiState, extraActions)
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
            "mixxit" -> showDixxitSheet = true
            "trip_playlist" -> onViewLocalMetadata?.invoke(LibraryCategory.PLAYLISTS, "")
            "dac_it", "sound_profile", "lyrics_style", "video", "quick_add", "metadata_editor" -> tool(actionId)
            "predazz" -> extraActions.onOpenPreDazz()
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
    // A lifted arm can pause the Edge Deck without changing the lyrics layout.
    val keepSideLyrics = isSplitLandscape && expandSplitStage && immersive
    val besideLyrics = (uiState.isPlaying || keepSideLyrics) && !uiState.activeLyrics?.lines.isNullOrEmpty()
    val sideLyrics = if (tvMode) isSplitLandscape && uiState.showLyrics
        else if (keepSideLyrics) besideLyrics else
        isSplitLandscape && !unclippedFullScreenStage && !fullScreenWhenControlsFade && uiState.showSideLyrics(controlsVisible)
    val lowerLyrics = !tvMode && !immersiveDeck && !isSplitLandscape && !unclippedFullScreenStage && !fullScreenWhenControlsFade && uiState.showLowerLyrics(controlsVisible)
    val isCompactVertical = adaptive.isShortWindow || adaptive.isTinyScreen || (adaptive.isLandscape && adaptive.heightDp < 460.dp)
    val progress = remember(uiState.positionMs, uiState.durationMs) {
        if (uiState.durationMs > 0L) (uiState.positionMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    }

    val hidden = if (immersiveDeck) Modifier.immersiveHidden(immersiveStage) else Modifier
    val captionOn = settings.showBottomLyricsCaption && !uiState.activeLyrics?.lines.isNullOrEmpty()
    val reserveCaption = settings.showBottomLyricsCaption && (!immersiveDeck || captionOn || uiState.isLoadingLyrics)
    val deckInsets = if (immersiveDeck && !uiState.showLyrics) Modifier.playerSideInsets() else Modifier
    immersiveStage.split = isSplitLandscape
    val readingLyrics by rememberUpdatedState(
        !controlsVisible && uiState.isPlaying && (uiState.showLyrics || sideLyrics || lowerLyrics),
    )
    // Back first returns the controls, then closes the player.
    if (!tvMode && LocalStudioPreview.current == null) {
        androidx.activity.compose.BackHandler(enabled = immersive || readingLyrics) {
            if (immersive) wakeFromImmersive() else interactionEpoch++
        }
    }

    CompositionLocalProvider(LocalImmersiveStage provides immersiveStage.takeIf { immersiveDeck }) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backdropTint)
            .onPlaced { immersiveStage.shell = it }
            .immersiveExit(immersiveStage, ::wakeFromImmersive)
            .pointerInput(Unit) {
                val lyrics = ReadingTouch(viewConfiguration.touchSlop, { readingLyrics }) { interactionEpoch++ }
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (lyrics.keeps(event)) continue
                        touching = event.changes.any { it.pressed }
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
            enabled = app.dazzit.player.ui.components.LocalArtworkVideo.current.attempt == null &&
                settings.spotifyCanvasEnabled && !uiState.showLyrics,
            modifier = Modifier.fillMaxSize(),
        )

        // Under the deck: these lyrics are only to read, so the deck's gestures come first.
        if (immersiveDeck && !isSplitLandscape) {
            val mounted by remember { derivedStateOf { immersiveStage.move.value > 0.01f } }
            if (captionOn && (immersive || mounted)) {
                SideLyrics(
                    uiState, onSeekTo,
                    Modifier.fillMaxSize().immersiveLyrics(immersiveStage).navigationBarsPadding(),
                )
            }
        }

        val stageSwipeGate = LocalStageHorizontalSwipeGate.current
        val stageContent: @Composable (Modifier) -> Unit = { stageMod ->
            Box(
                modifier = stageMod
                    .then(if (immersiveDeck) Modifier.immersiveMachine(immersiveStage) else Modifier)
                    .horizontalTrackSkipSwipe(
                        enabled = stageSwipeGate && !uiState.showLyrics,
                        onSkipPrevious = { onStageSwipe?.invoke(-1) ?: onSkipPrevious() },
                        onSkipNext = { onStageSwipe?.invoke(1) ?: onSkipNext() },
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
                    targetState = uiState.showLyrics && !tvMode,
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
                            if (!tvMode) Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .padding(horizontal = hPad, vertical = 6.dp)
                                    .zIndex(2f)
                                    .then(hidden),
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

                            val stageTopPad = when {
                                tvMode -> 0.dp
                                unclippedFullScreenStage -> 0.dp
                                fullScreenWhenControlsFade && !controlsVisible -> 0.dp
                                isSplitLandscape -> 12.dp
                                adaptive.isTinyScreen -> 28.dp
                                else -> 48.dp
                            }
                            val stageBottomPad = when {
                                tvMode -> 0.dp
                                unclippedFullScreenStage -> 0.dp
                                fullScreenWhenControlsFade && !controlsVisible -> 0.dp
                                adaptive.isTinyScreen && uiState.activeLyrics?.lines.isNullOrEmpty() -> 4.dp
                                reserveCaption && !isSplitLandscape -> 44.dp
                                else -> if (isSplitLandscape) 6.dp else 10.dp
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = stageTopPad, bottom = stageBottomPad)
                                    .then(
                                        when {
                                            unclippedFullScreenStage -> Modifier
                                            // A record larger than the column runs off the screen, not off a straight line.
                                            expandSplitStage -> Modifier.clipSides().shrinkToFit(220.dp)
                                            else -> Modifier.clipToBounds().shrinkToFit(220.dp)
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                FreeformEditableModule(id = FreeformModuleId.STAGE) {
                                    CompositionLocalProvider(LocalPlayerControlsVisible provides (controlsVisible && !tvMode)) {
                                        stageVisual(activeTrack, progress) { if (!immersiveStage.active) showInfoSheet = true }
                                    }
                                }
                            }

                            BottomLyricsCaptionStrip(
                                lyrics = uiState.activeLyrics,
                                positionMs = uiState.positionMs,
                                isLoading = uiState.isLoadingLyrics,
                                visible = !tvMode && !sideLyrics && !lowerLyrics && settings.showBottomLyricsCaption && !uiState.showLyrics && activeTrack != null,
                                autoRomanize = settings.autoRomanizeLyrics,
                                swapRomanizationAsMain = settings.swapRomanizationAsMain,
                                miniLyricsStyle = settings.miniLyricsStyle,
                                miniLayout = settings.lyricsBehavior.miniLayout,
                                lyricsOffsetMs = settings.lyricsOffsetMs,
                                trackTitle = activeTrack?.title.orEmpty(),
                                trackArtist = activeTrack?.artist.orEmpty(),
                                trackAlbum = activeTrack?.album.orEmpty(),
                                durationMs = uiState.durationMs,
                                onOpenFullLyrics = onToggleLyrics,
                                modifier = Modifier
                                    .align(if (isSplitLandscape) Alignment.Center else Alignment.BottomCenter)
                                    .padding(horizontal = hPad, vertical = 6.dp)
                                    .then(hidden),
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
                modifier = ctrlMod.then(hidden),
                verticalArrangement = if (isSplitLandscape) Arrangement.Center else Arrangement.Bottom,
            ) {
                FreeformEditableModule(id = FreeformModuleId.TITLE) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = textAlpha }
                        .padding(horizontal = maxOf(hPad, titleSideRoom), vertical = if (isCompactVertical) 2.dp else 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isCompactVertical) 2.dp else 4.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .dapButton { showInfoSheet = true }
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
                            // Less room here, so a long title scrolls past a few times instead of being cut short.
                            modifier = if (titleSideRoom > 0.dp && motion.enabled &&
                                !app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
                            ) Modifier.basicMarquee() else Modifier,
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
                            .onPlaced(immersiveStage::placeDock)
                            .wakeOnly(!controlsVisible && settings.fadeActionDock).graphicsLayer { alpha = actionDockAlpha },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XmbSwipingDock(
                            items = dockItems,
                            selectedIndex = uiState.xmbDockIndex.coerceIn(0, dockItems.lastIndex),
                            onIndexChange = onDockIndexChange,
                            onMore = { showMoreSheet = true },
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
                            mixStatus = uiState.automixStatus,
                            isPlaying = uiState.isPlaying,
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

                    FreeformEditableModule(id = FreeformModuleId.CONTROLS) {
                        PlayerTransportBar(
                            playRequested = playRequested,
                            uiState = uiState,
                            faded = !controlsVisible && settings.fadeBottomButtons,
                            barAlpha = { bottomButtonsAlpha },
                            isSplitLandscape = isSplitLandscape,
                            onNavigateHome = onNavigateHome,
                            onNavigateLibrary = onNavigateLibrary,
                            onNavigateEq = onNavigateEq,
                            onNavigateProbe = onNavigateProbe,
                            onNavigateSettings = onNavigateSettings,
                            onToggleLyrics = onToggleLyrics,
                            onStopAndReset = onStopAndReset,
                            onRestartTrack = onRestartTrack,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                            onCyclePlaybackMode = onCyclePlaybackMode,
                            onOpenQueue = { showQueueSheet = true },
                            onClearQueue = onClearUpNext,
                            onOpenMixer = { showDixxitSheet = true },
                            onOpenAbCompare = { showAbCompareSheet = true },
                        )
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
            targetValue = if (isSplitLandscape && !isImmersiveLyricsFullscreen) 0.5f else 1.0f,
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
                            onSkipPrevious = { onStageSwipe?.invoke(-1) ?: onSkipPrevious() },
                            onSkipNext = { onStageSwipe?.invoke(1) ?: onSkipNext() },
                        ),
                ) {
                    CompositionLocalProvider(LocalPlayerControlsVisible provides controlsVisible) {
                        stageVisual(activeTrack, progress) { if (!immersiveStage.active) showInfoSheet = true }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = hPad, vertical = 6.dp)
                        .zIndex(2f)
                        .then(hidden),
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
                                miniLayout = settings.lyricsBehavior.miniLayout,
                        lyricsOffsetMs = settings.lyricsOffsetMs,
                        trackTitle = activeTrack?.title.orEmpty(),
                        trackArtist = activeTrack?.artist.orEmpty(),
                        trackAlbum = activeTrack?.album.orEmpty(),
                        durationMs = uiState.durationMs,
                        onOpenFullLyrics = onToggleLyrics,
                        modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp).then(hidden),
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
                    .then(deckInsets)
                    .then(if (isImmersiveLyricsFullscreen || tvMode) Modifier else Modifier.navigationBarsPadding()),
            ) {
                val stageW = if (tvMode) {
                    if (sideLyrics) maxWidth * 0.5f else maxWidth
                } else maxWidth * stageWidthFraction
                val ctrlW = (maxWidth - stageW).coerceAtLeast(0.dp)
                stageContent(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(if (expandSplitStage && immersiveStage.spansBothColumns) maxWidth else stageW)
                        .fillMaxHeight(),
                )
                if (sideLyrics) {
                    SideLyrics(uiState, onSeekTo, Modifier.align(Alignment.CenterEnd).width(ctrlW).fillMaxHeight().statusBarsPadding())
                } else if (!tvMode && ctrlW > 4.dp) {
                    controlsColumnBlock(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .width(ctrlW)
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .graphicsLayer {
                                alpha = ((1f - stageWidthFraction) * 2f).coerceIn(0f, 1f)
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
                    .then(deckInsets)
                    .then(if (isImmersiveLyricsFullscreen) Modifier else Modifier.navigationBarsPadding()),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                stageContent(Modifier.weight(1f).fillMaxWidth())
                AnimatedVisibility(
                    visible = !isImmersiveLyricsFullscreen,
                    enter = fadeIn(motion.tweenSpec(280)) + expandVertically(motion.tweenSpec(300)),
                    exit = fadeOut(motion.tweenSpec(240)) + shrinkVertically(motion.tweenSpec(280)),
                ) {
                    LyricsTransportSlot(
                        uiState.showLyrics, isCompactVertical, stagePadsStatusBar = true, lowerLyrics = lowerLyrics,
                        lyrics = { SideLyrics(uiState, onSeekTo, it) }, controls = controlsColumnBlock,
                    )
                }
            }
        }

        if (immersiveDeck) {
            // In landscape the lyrics are the ones that take the controls' column.
            ImmersiveMotion(immersiveStage, immersive, if (isSplitLandscape) besideLyrics else captionOn)
            if (immersive) ImmersiveExitKey(::wakeFromImmersive)
            if (settings.hintHighlights) ImmersiveHint(immersiveStage)
        }

        // Beside the lyrics it would cover their own bar, which has a close button. Back still minimizes.
        if (!tvMode && !isImmersiveLyricsFullscreen && !immersive && !(isSplitLandscape && uiState.showLyrics)) {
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
            uiState = uiState,
            onDismiss = { showDixxitSheet = false },
        )
    }
}

/** A deck needs [minHeight] to draw whole. With less room it is drawn smaller instead of being cut off. */
private fun Modifier.shrinkToFit(minHeight: Dp): Modifier = layout { measurable, constraints ->
    val need = minHeight.roundToPx()
    val height = constraints.maxHeight
    if (height >= need || height <= 0 || !constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        val scale = height / need.toFloat()
        val placeable = measurable.measure(Constraints.fixed((constraints.maxWidth / scale).roundToInt(), need))
        layout(constraints.maxWidth, height) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** Keeps a wide stage off the controls beside it and leaves it open above and below. */
private fun Modifier.clipSides() = drawWithContent {
    val open = size.height
    clipRect(top = -open, bottom = size.height + open) { this@drawWithContent.drawContent() }
}
