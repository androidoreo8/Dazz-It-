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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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
    /** Drawn where the cover would be. Everything else on the player stays the same. */
    hero: (@Composable (Modifier) -> Unit)? = null,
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
    var showMoreSheet by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    val interaction = remember { PlayerInteraction() }
    val unobscuredPlayback = uiState.isPlaying && !showInfoSheet && !showPipelineSheet && !showSpeedPitchSheet &&
        !showSmartDjSheet && !showQueueSheet && !showPlaylistSheet && !showAbCompareSheet &&
        !showDixxitSheet && !showMoreSheet && !showSleepTimerDialog
    val controlsVisible = rememberPlayerVisibility(
        interaction, activeTrack?.id, uiState.showLyrics, unobscuredPlayback, settings.controlsFadeSeconds,
    )
    val textVisible = rememberPlayerVisibility(
        interaction, activeTrack?.id, uiState.showLyrics, unobscuredPlayback, settings.textFadeSeconds,
    )

    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding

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
    val sharedCtx = LocalSharedPlayerTransition.current
    val isSharedTransitionActive = sharedCtx?.sharedTransitionScope?.isTransitionActive == true
    var heroRevealStarted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        heroRevealStarted = true
    }

    val isImmersiveLyricsFullscreen = !tvMode && uiState.showLyrics && !controlsVisible && uiState.isPlaying
    val readingLyrics = !tvMode && uiState.readingLyrics(controlsVisible, adaptive.useSplitLandscapeLayout)
    androidx.compose.runtime.SideEffect { interaction.reading = readingLyrics }
    if (!tvMode && LocalStudioPreview.current == null) {
        androidx.activity.compose.BackHandler(enabled = readingLyrics, onBack = interaction::wake)
    }
    val artworkScale by animateFloatAsState(
        targetValue = if (uiState.isPlaying || !heroRevealStarted || isSharedTransitionActive) 1.0f else 0.85f,
        animationSpec = motion.smoothSpringSpec(),
        label = "xmbArtworkPlayScale",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .observePlayerInteraction(interaction),
    ) {
        val defaultCfg = settings.defaultPlayerConfig
        val perfActive = PlayerControls.performance(androidx.compose.ui.platform.LocalContext.current).value ||
            app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
        val isSplitLandscape = adaptive.useSplitLandscapeLayout
        val sideLyrics = if (tvMode) isSplitLandscape && uiState.showLyrics
            else isSplitLandscape && uiState.showSideLyrics(controlsVisible)
        val lowerLyrics = !tvMode && !isSplitLandscape && uiState.showLowerLyrics(controlsVisible)
        val showBleedArtwork = defaultCfg.showArtworkBleed && !isSplitLandscape && hero == null
        val deckInsets = if (uiState.showLyrics) Modifier else Modifier.playerSideInsets()
        Box(Modifier.fillMaxSize().dropletMask(sharedCtx?.paintDropletState, fullStage = true)) {
            if (!perfActive) AmbientAlbumMeshBackdrop(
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
                isPlaying = unobscuredPlayback,
                opacity = settings.spotifyCanvasOpacity,
                enabled = app.dazzit.player.ui.components.LocalArtworkVideo.current.attempt == null &&
                settings.spotifyCanvasEnabled && !settings.canvasOnNowPlayingPoster && !uiState.showLyrics && !perfActive,
                modifier = Modifier.fillMaxSize(),
            )
            if (defaultCfg.showArtworkWaveOverlay && settings.playerUiStyle != app.dazzit.player.data.PlayerUiStyle.SPECTRUM) {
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
        val isCompactVertical = adaptive.isShortWindow || adaptive.isTinyScreen || (adaptive.isLandscape && adaptive.heightDp < 460.dp)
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
                    label = "playerStageTransition",
                ) { showingLyrics ->
                    if (!showingLyrics) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // The mini lyrics sit under a hero, never on it. Keep the tallest line's room for the song.
                            var captionPx by remember(activeTrack?.id) { mutableIntStateOf(0) }
                            val heroBottom by animateDpAsState(
                                if (hero == null) 0.dp else with(LocalDensity.current) { captionPx.toDp() } + 8.dp,
                                motion.smoothSpringSpec(),
                                label = "heroBottom",
                            )
                            val artworkSharedModifier = app.dazzit.player.ui.components.rememberPlayerArtworkSharedModifier(
                                sharedCtx = sharedCtx,
                                animatedVisibilityScope = sharedVisibilityScope,
                            )

                            // Full-bleed edge-to-edge gradient artwork (sharedBounds starts opaque at 1.0f scale matching
                            // the miniplayer tile, then blends cleanly into the translucent gradient and resting scale)
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (hero == null && !showBleedArtwork) Modifier.statusBarsPadding() else Modifier)
                                    .clipToBounds()
                                    .then(artworkSharedModifier)
                                    .clickable { showInfoSheet = true }
                                    .testTag("now_playing_hero_artwork"),
                                contentAlignment = Alignment.Center,
                            ) {
                                val stageFraction = if (hero != null) 1f else if (tvMode) 0.86f else defaultCfg.uiSize.coerceIn(0.50f, 1.0f)
                                val stageW = if (tvMode && hero == null) minOf(maxWidth, maxHeight) * stageFraction else maxWidth * stageFraction
                                val stageH = if (tvMode && hero == null) minOf(maxWidth, maxHeight) * stageFraction else maxHeight * stageFraction
                                FreeformEditableModule(id = FreeformModuleId.STAGE) {
                                    PaintDropletArtworkSplashReveal(
                                        transitionState = sharedCtx?.paintDropletState,
                                        isCircular = false,
                                        cornerRadius = if (hero != null) 0.dp else defaultCfg.artworkCornerDp.dp,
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
                                                val effectiveScale = if (hero != null) 1f else artworkScale * defaultCfg.artworkScale * defaultCfg.uiScale
                                                scaleX = effectiveScale
                                                scaleY = effectiveScale
                                            },
                                    ) {
                                        if (hero != null) {
                                            hero(
                                                Modifier
                                                    .fillMaxSize()
                                                    .then(if (tvMode) Modifier.padding(16.dp) else Modifier.statusBarsPadding()
                                                        .padding(start = hPad, end = hPad, top = 52.dp, bottom = heroBottom)),
                                            )
                                        } else if (!showBleedArtwork) {
                                            AnimatedContent(
                                                targetState = activeTrack,
                                                contentKey = { it?.id },
                                                transitionSpec = {
                                                    if (!motion.enabled || perfActive) {
                                                        EnterTransition.None togetherWith ExitTransition.None
                                                    } else {
                                                        fadeIn(motion.microSpringSpec()) togetherWith
                                                            fadeOut(motion.microSpringSpec())
                                                    }
                                                },
                                                label = "artworkCrossfade",
                                            ) { artwork ->
                                                StitchTrackArtwork(
                                                    uri = artwork?.uri,
                                                    contentDescription = artwork?.title ?: "Track artwork",
                                                    maxDimPx = 0,
                                                    coverUrl = artwork?.coverUrl.orEmpty(),
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                        }
                                        // Keep one poster video outside the outgoing/incoming artwork pair.
                                        if (hero != null) {
                                            // The hero draws its own video layer.
                                        } else if (app.dazzit.player.ui.components.LocalArtworkVideo.current.attempt != null) {
                                            if (!showBleedArtwork) {
                                                app.dazzit.player.ui.components.ArtworkVideoLayer(corner = defaultCfg.artworkCornerDp.dp)
                                            }
                                        } else if (settings.canvasOnNowPlayingPoster && !perfActive) {
                                            SpotifyCanvasBackdrop(
                                                canvasUrl = uiState.activeSpotifyCanvasUrl,
                                                isPlaying = unobscuredPlayback,
                                                opacity = settings.spotifyCanvasOpacity.coerceAtLeast(0.75f),
                                                enabled = !uiState.showLyrics,
                                                fadeBottom = !adaptive.isLandscape,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .testTag("now_playing_poster_canvas"),
                                            )
                                        }
                                    }
                                }

                            }

                            // Single background XmbSilkWaveBackdrop renders behind all UI elements at root level.

                            if (!tvMode) FidelityStatusWithCodecBadge(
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


                            // Subtle 2-line synced lyric preview anchored cleanly in the gradient fade
                            Box(
                                Modifier
                                    .align(if (isSplitLandscape && hero == null) Alignment.Center else Alignment.BottomCenter)
                                    .onSizeChanged { captionPx = if (it.height == 0) 0 else maxOf(captionPx, it.height) },
                                contentAlignment = Alignment.Center,
                            ) {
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
                                    modifier = Modifier.padding(horizontal = hPad, vertical = 10.dp),
                                )
                            }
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

                // Seekbar Zone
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
                        seekbarFollowPlayhead = settings.seekbarFollowPlayhead,
                        bufferedFraction = if (uiState.streamBufferMs > 0 && uiState.durationMs > 0L) {
                            ((uiState.positionMs + uiState.streamBufferMs).toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f,
                    )
                }
                }

                FreeformEditableModule(id = FreeformModuleId.CONTROLS) {
                    PlayerTransportBar(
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

        if (isSplitLandscape) {
            val stageWidthFraction by animateFloatAsState(
                targetValue = if (!isImmersiveLyricsFullscreen) 0.5f else 1.0f,
                animationSpec = motion.tweenSpec(320),
                label = "xmbLandscapeStageFrac",
            )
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
                        .width(stageW)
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
                    LyricsTransportSlot(
                        uiState.showLyrics, isCompactVertical, stagePadsStatusBar = true, lowerLyrics = lowerLyrics,
                        lyrics = { SideLyrics(uiState, onSeekTo, it) }, controls = controlsColumnBlock,
                    )
                }
            }
        }

        if (!tvMode && !isImmersiveLyricsFullscreen) {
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
            uiState = uiState,
            onDismiss = { showDixxitSheet = false },
        )
    }
}
