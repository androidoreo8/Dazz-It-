package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.ShuffleOn
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackMode
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.ui.components.AmbientAlbumMeshBackdrop
import app.dazzit.player.ui.components.BottomLyricsCaptionStrip
import app.dazzit.player.ui.components.CanvasLyricsStage
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.FidelityStatusWithCodecBadge
import app.dazzit.player.ui.components.FreeformEditableModule
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.PaintDropletArtworkSplashReveal
import app.dazzit.player.ui.components.dropletMask
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.SpotifyCanvasBackdrop
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.DixxitMixerSheet
import app.dazzit.player.ui.components.XmbAudioPipelineSheet
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.delay
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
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
    onRefreshLyrics: () -> Unit = {},
    onSearchLyricsWithMetadata: ((String, String, String) -> Unit)? = null,
    onToggleAutoRomanize: () -> Unit = {},
    onAdjustLyricsOffsetMs: ((Int) -> Unit)? = null,
    onViewLocalMetadata: ((LibraryCategory, String) -> Unit)? = null,
    onPlayFromUpNext: (Int) -> Unit = {},
    onRemoveFromUpNext: (Int) -> Unit = {},
    onMoveUpNext: (Int, Int) -> Unit = { _, _ -> },
    onClearUpNext: () -> Unit = {},
    onToggleLikeTrack: (LibraryTrack?) -> Unit = {},
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit = { _, _ -> },
    sharedVisibilityScope: AnimatedVisibilityScope? = null,
    onSheetDragDelta: ((Float) -> Unit)? = null,
    onSheetDragEnd: ((Float) -> Unit)? = null,
    onSheetDragCancel: (() -> Unit)? = null,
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
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding

    LaunchedEffect(activeTrack?.id, uiState.showLyrics) {
        interactionEpoch++
    }

    // Auto-fade applies ONLY inside Player UI and ONLY while actively playing.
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
    val sharedCtx = LocalSharedPlayerTransition.current
    val isSharedTransitionActive = sharedCtx?.sharedTransitionScope?.isTransitionActive == true
    var heroRevealStarted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        heroRevealStarted = true
    }

    val isImmersiveLyricsFullscreen = uiState.showLyrics && !controlsVisible && uiState.isPlaying
    val artworkScale by animateFloatAsState(
        targetValue = if (uiState.isPlaying || !heroRevealStarted || isSharedTransitionActive) 1.0f else 0.85f,
        animationSpec = motion.smoothSpringSpec(),
        label = "xmbArtworkPlayScale",
    )
    val gradientBlend by animateFloatAsState(
        targetValue = if (heroRevealStarted) 1f else 0f,
        animationSpec = if (motion.enabled) motion.tweenSpec(340) else motion.tweenSpec(0),
        label = "xmbHeroGradientBlend",
    )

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
        val defaultCfg = settings.defaultPlayerConfig
        val perfActive = PlayerControls.performance(androidx.compose.ui.platform.LocalContext.current).value ||
            app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
        val isSplitLandscape = adaptive.useSplitLandscapeLayout
        val showBleedArtwork = defaultCfg.showArtworkBleed && !isSplitLandscape
        Box(Modifier.fillMaxSize().dropletMask(sharedCtx?.paintDropletState, fullStage = true)) {
            if (!PlayerControls.performance(androidx.compose.ui.platform.LocalContext.current).value) AmbientAlbumMeshBackdrop(
                trackUri = activeTrack?.uri,
                isPlaying = uiState.isPlaying,
                backdropStyle = settings.playerBackdropStyle,
                coverUrl = activeTrack?.coverUrl,
                fallbackKey = activeTrack?.id,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = defaultCfg.ambientBackdropAlpha },
            )
            SpotifyCanvasBackdrop(
                canvasUrl = uiState.activeSpotifyCanvasUrl,
                isPlaying = uiState.isPlaying,
                opacity = settings.spotifyCanvasOpacity,
                enabled = settings.spotifyCanvasEnabled && !uiState.showLyrics,
                modifier = Modifier.fillMaxSize(),
            )
            if (defaultCfg.showArtworkWaveOverlay) {
                XmbSilkWaveBackdrop(
                    modifier = Modifier.fillMaxSize(),
                    alpha = 0.28f,
                )
            }
            if (showBleedArtwork && !uiState.showLyrics) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val bleedHeight = maxHeight * if (maxWidth > maxHeight) 0.68f else 0.58f
                    DazzleArtworkBleed(
                        artworkUri = activeTrack?.uri,
                        coverUrl = activeTrack?.coverUrl,
                        contentDescription = activeTrack?.title ?: "Track artwork",
                        artHeight = bleedHeight,
                        featherFraction = 0.36f,
                        washAlpha = defaultCfg.ambientBackdropAlpha.coerceIn(0.25f, 1.0f),
                        isPerformance = perfActive,
                    )
                }
            }

        }
        val isCompactVertical = adaptive.isTinyScreen || (adaptive.isLandscape && adaptive.heightDp < 460.dp)
        val stageContent: @Composable (Modifier) -> Unit = { stageMod ->
            Box(
                modifier = stageMod
                    .horizontalTrackSkipSwipe(
                        enabled = !uiState.showLyrics,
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
                                if (draggingDownSheet) {
                                    latestDragCancel?.invoke()
                                }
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
                                } else if (stageDragY < -48f && !latestShowLyrics) {
                                    latestOnToggleLyrics()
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
                    label = "playerStageTransition",
                ) { showingLyrics ->
                    if (!showingLyrics) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            val artworkSharedModifier = app.dazzit.player.ui.components.rememberPlayerArtworkSharedModifier(
                                sharedCtx = sharedCtx,
                                animatedVisibilityScope = sharedVisibilityScope,
                            )

                            // Full-bleed edge-to-edge gradient artwork (sharedBounds starts opaque at 1.0f scale matching
                            // the miniplayer tile, then blends cleanly into the translucent gradient and resting scale)
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clipToBounds()
                                    .then(artworkSharedModifier)
                                    .clickable { showInfoSheet = true }
                                    .testTag("now_playing_hero_artwork"),
                                contentAlignment = Alignment.Center,
                            ) {
                                val stageW = maxWidth * defaultCfg.uiSize.coerceIn(0.50f, 1.0f)
                                val stageH = maxHeight * defaultCfg.uiSize.coerceIn(0.50f, 1.0f)
                                FreeformEditableModule(id = FreeformModuleId.STAGE) {
                                    PaintDropletArtworkSplashReveal(
                                        transitionState = sharedCtx?.paintDropletState,
                                        isCircular = false,
                                        cornerRadius = defaultCfg.artworkCornerDp.dp,
                                        artworkAlpha = 1f,
                                        modifier = Modifier
                                            .size(width = stageW, height = stageH)
                                            .onGloballyPositioned { coords ->
                                                val rect = coords.boundsInRoot()
                                                if (rect.width > 1f && rect.height > 1f) {
                                                    sharedCtx?.onPlayerArtworkBoundsChanged(rect)
                                                }
                                            }
                                            .graphicsLayer {
                                                val effectiveScale = artworkScale * defaultCfg.artworkScale * defaultCfg.uiScale
                                                scaleX = effectiveScale
                                                scaleY = effectiveScale
                                            },
                                    ) {
                                        AnimatedContent(
                                            targetState = activeTrack?.id,
                                            transitionSpec = {
                                                if (!motion.enabled) {
                                                    EnterTransition.None togetherWith ExitTransition.None
                                                } else {
                                                    fadeIn(motion.microSpringSpec()) togetherWith
                                                        fadeOut(motion.microSpringSpec())
                                                }
                                            },
                                            label = "artworkCrossfade",
                                        ) { _ ->
                                            Box(modifier = Modifier.fillMaxSize()) {
                                                if (!showBleedArtwork) {
                                                    StitchTrackArtwork(
                                                        uri = activeTrack?.uri,
                                                        contentDescription = activeTrack?.title ?: "Track artwork",
                                                        maxDimPx = 0,
                                                        coverUrl = activeTrack?.coverUrl.orEmpty(),
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                                if (settings.canvasOnNowPlayingPoster && !uiState.activeSpotifyCanvasUrl.isNullOrBlank()) {
                                                    SpotifyCanvasBackdrop(
                                                        canvasUrl = uiState.activeSpotifyCanvasUrl,
                                                        isPlaying = uiState.isPlaying,
                                                        opacity = settings.spotifyCanvasOpacity.coerceAtLeast(0.75f),
                                                        enabled = !uiState.showLyrics,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .testTag("now_playing_poster_canvas"),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                            }

                            // Single background XmbSilkWaveBackdrop renders behind all UI elements at root level.

                            FidelityStatusWithCodecBadge(
                                status = uiState.outputStatus,
                                track = activeTrack,
                                showCodecBadge = settings.showAudioCodecBadge && defaultCfg.showCodecBadge,
                                playCount = activeTrack?.id?.let { uiState.playCountsById[it] },
                                onClick = { showInfoSheet = true },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .statusBarsPadding()
                                    .padding(horizontal = hPad, vertical = 10.dp)
                                    .wakeOnly(!controlsVisible && settings.fadeActionDock).graphicsLayer { alpha = actionDockAlpha },
                            )

                            if (uiState.isPlaying) app.dazzit.player.ui.components.AutomixPhasePill(
                                status = uiState.automixStatus,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = if (uiState.activeLyrics != null) 78.dp else 20.dp),
                            )

                            // Subtle 2-line synced lyric preview anchored cleanly in the gradient fade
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
                                    .padding(horizontal = hPad, vertical = 10.dp),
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
                                    showCodecBadge = settings.showAudioCodecBadge && defaultCfg.showCodecBadge,
                                    playCount = activeTrack?.id?.let { uiState.playCountsById[it] },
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
                // Track Identity (fades with Text Fade)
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
                                text = uiState.smartDjChapterTitle ?: "Live",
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
                            verticalArrangement = Arrangement.spacedBy(2.dp),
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
                }

                // LOWER STACK: Swiping XMB Dock -> Seekbar -> Bottom Transport Row
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad)
                        .padding(
                            top = if (isCompactVertical) 4.dp else 6.dp,
                            bottom = if (isCompactVertical) 8.dp else 20.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isCompactVertical) 6.dp else 10.dp),
                ) {

                // Smooth exponential-momentum detached action dock (zero subtext underneath)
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

                // Seekbar Zone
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
                        seekbarFollowPlayhead = settings.seekbarFollowPlayhead,
                        bufferedFraction = if (uiState.streamBufferMs > 0 && uiState.durationMs > 0L) {
                            ((uiState.positionMs + uiState.streamBufferMs).toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f,
                    )
                }
                }

                // Bottom Transport Row: Customizable Home/Library Nav + Mode & Play/Pause Flick
                val emitPlayerSfx = LocalPlayerUiSfx.current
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
                    val navBtnSize = adaptive.transportButtonSize
                    val rowSpacing = if (adaptive.isTinyScreen) 8.dp else 12.dp
                    val rightGroupWidth = navBtnSize * 2 + adaptive.playButtonSize + rowSpacing * 2
                    val space = maxWidth - navBtnSize - adaptive.playButtonSize - 16.dp
                    val gap = layoutPrefs.swipeEdgeDp.dp.coerceAtMost((space - navBtnSize).coerceAtLeast(0.dp))
                    val fitsSideBySide = maxWidth >= rightGroupWidth + navBtnSize + 8.dp
                    val canCenterNavWithoutOverlap = maxWidth >= (rightGroupWidth + gap) * 2 + navBtnSize + 16.dp
                    val navAlign = when {
                        anchor == 0 -> Alignment.CenterEnd
                        anchor == 2 && canCenterNavWithoutOverlap -> Alignment.Center
                        else -> Alignment.CenterStart
                    }
                    val buttonsAlign = when {
                        anchor == 0 -> Alignment.CenterStart
                        anchor == 1 && fitsSideBySide && maxWidth >= rightGroupWidth + navBtnSize * 2 + 16.dp -> Alignment.Center
                        else -> Alignment.CenterEnd
                    }

                    val minimizeClearance = if (layoutPrefs.minAnchor == 0 && !isSplitLandscape && navAlign == Alignment.CenterStart) 56.dp else 0.dp
                    val showNavButton = fitsSideBySide
                    if (showNavButton) {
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
                    }

                    // Right: Queue Flick, Mode Flick & Play/Pause Flick
                    Row(
                        modifier = Modifier
                            .align(buttonsAlign)
                            .padding(
                                start = if (anchor == 0 && fitsSideBySide) gap else 0.dp,
                                end = if (anchor == 2 && fitsSideBySide) gap else 0.dp,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(rowSpacing),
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
                            AnimatedContent(
                                targetState = modeIcon,
                                transitionSpec = {
                                    if (!motion.enabled) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        (scaleIn(motion.microSpringSpec(), initialScale = 0.78f) + fadeIn(motion.microSpringSpec())) togetherWith
                                            (scaleOut(motion.microSpringSpec(), targetScale = 0.78f) + fadeOut(motion.microSpringSpec()))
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
                                .size(adaptive.playButtonSize)
                                .applePressScale(0.92f)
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
                            AnimatedContent(
                                targetState = uiState.isPlaying,
                                transitionSpec = {
                                    if (!motion.enabled) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        (scaleIn(motion.microSpringSpec(), initialScale = 0.72f) + fadeIn(motion.microSpringSpec())) togetherWith
                                            (scaleOut(motion.microSpringSpec(), targetScale = 0.72f) + fadeOut(motion.microSpringSpec()))
                                    }
                                },
                                label = "playIconTransition",
                            ) { playing ->
                                Icon(
                                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play",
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
        }

        if (isSplitLandscape) {
            val stageWidthFraction by animateFloatAsState(
                targetValue = if (!isImmersiveLyricsFullscreen) 0.58f else 1.0f,
                animationSpec = motion.tweenSpec(320),
                label = "xmbLandscapeStageFrac",
            )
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
                stageContent(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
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
                testTag = "xmb_player_minimize",
            )
        }
    }

    if (showInfoSheet) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showInfoSheet = false },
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
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
