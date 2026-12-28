package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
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
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.ShuffleOn
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.LibraryScrollMode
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
import app.dazzit.player.ui.components.AmbientAlbumMeshBackdrop
import app.dazzit.player.ui.components.BottomLyricsCaptionStrip
import app.dazzit.player.ui.components.CanvasLyricsStage
import app.dazzit.player.ui.components.CoverFlowCarousel
import app.dazzit.player.ui.components.FidelityStatusWithCodecBadge
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.PaintDropletArtworkSplashReveal
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.SpotifyCanvasBackdrop
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import app.dazzit.player.ui.components.DixxitMixerSheet
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.ui.components.FreeformEditableModule
import app.dazzit.player.ui.components.XmbAudioPipelineSheet
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/**
 * Second Music Player UI inspired by dark Cover Flow showcase with mirrored floor reflections.
 * Adapts to mini DAPs, compact phones, landscape 2-pane, and wide tablets.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun CoverFlowNowPlayingScreen(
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
    onDockIndexChange: (Int) -> Unit = {},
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
    val activeTrack = uiState.activeTrack ?: uiState.queue.firstOrNull()
    val settings = uiState.settings
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current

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
    val topButtonsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeTopButtons) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(360),
        label = "cfTopAlpha",
    )
    val actionDockAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeActionDock) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(360),
        label = "cfDockAlpha",
    )
    val seekbarAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeSeekbar) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(360),
        label = "cfSeekAlpha",
    )
    val bottomButtonsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || !settings.fadeBottomButtons) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(360),
        label = "cfBottomAlpha",
    )
    val textAlpha by animateFloatAsState(
        targetValue = if (textVisible) 1f else fadedAlpha,
        animationSpec = motion.tweenSpec(360),
        label = "cfTextAlpha",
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
    fun executeDockAction(action: XmbDockAction) = executeDockActionId(action.id)

    val carouselItems = remember(uiState.queue, activeTrack?.id) {
        val list = if (uiState.queue.isNotEmpty()) uiState.queue else listOfNotNull(activeTrack)
        list.map { track ->
            val rateKhz = if (track.format.sampleRate % 1000 == 0) {
                "${track.format.sampleRate / 1000}"
            } else {
                String.format(Locale.US, "%.1f", track.format.sampleRate / 1000f)
            }
            LibraryBrowserItem(
                id = track.id,
                title = track.title,
                subtitle = track.artist,
                codecLabel = "${track.codec.name} ${track.format.bitDepth}/$rateKhz",
                isHiRes = track.codec.isLossless() && (track.format.sampleRate >= 48_000 || track.format.bitDepth >= 24),
                durationLabel = "${track.durationMs / 1000}s",
                bitrateLabel = "${track.bitrateKbps}kbps",
                letter = track.title.firstOrNull()?.uppercaseChar() ?: '#',
                primaryTrack = track,
                tracks = listOf(track),
            )
        }
    }
    val activeCarouselIdx = remember(carouselItems, activeTrack?.id) {
        val found = carouselItems.indexOfFirst { it.id == activeTrack?.id }
        if (found >= 0) found else 0
    }

    val latestShowLyrics by rememberUpdatedState(uiState.showLyrics)
    val latestOnToggleLyrics by rememberUpdatedState(onToggleLyrics)
    val latestOnMinimize by rememberUpdatedState(onMinimize)
    val latestDragDelta by rememberUpdatedState(onSheetDragDelta)
    val latestDragEnd by rememberUpdatedState(onSheetDragEnd)
    val latestDragCancel by rememberUpdatedState(onSheetDragCancel)
    val sharedCtx = LocalSharedPlayerTransition.current

    val isImmersiveLyricsFullscreen = uiState.showLyrics && !controlsVisible && uiState.isPlaying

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
            }
            .testTag("coverflow_player_screen"),
    ) {
        val cfPlayerCfg = settings.coverFlowPlayerConfig
        if (!PlayerControls.performance(androidx.compose.ui.platform.LocalContext.current).value) AmbientAlbumMeshBackdrop(
            trackUri = activeTrack?.uri,
            isPlaying = uiState.isPlaying,
            backdropStyle = settings.playerBackdropStyle,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = cfPlayerCfg.ambientBackdropAlpha },
        )
        SpotifyCanvasBackdrop(
            canvasUrl = uiState.activeSpotifyCanvasUrl,
            isPlaying = uiState.isPlaying,
            opacity = settings.spotifyCanvasOpacity,
            enabled = settings.spotifyCanvasEnabled && !uiState.showLyrics,
            modifier = Modifier.fillMaxSize(),
        )
        // Backdrop scrim removed so ambient artwork and theme colors remain unobstructed.
        val layoutPrefs = rememberPlayerControlLayoutPrefs()
        val useSplit = adaptive.useSplitLandscapeLayout

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.stageMaxWidth)
                .align(Alignment.Center)
                .then(
                    if (isImmersiveLyricsFullscreen) Modifier
                    else Modifier.statusBarsPadding().navigationBarsPadding(),
                ),
        ) {
            // Minimal dark top action bar (minimize moved to customizable bottom-left)
            AnimatedVisibility(
                visible = !isImmersiveLyricsFullscreen,
                enter = fadeIn(motion.tweenSpec(260)) + expandVertically(motion.tweenSpec(280)),
                exit = fadeOut(motion.tweenSpec(220)) + shrinkVertically(motion.tweenSpec(260)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = adaptive.horizontalPadding, vertical = if (adaptive.isTinyScreen) 4.dp else 8.dp)
                        .graphicsLayer { alpha = topButtonsAlpha },
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        FidelityStatusWithCodecBadge(
                            status = uiState.outputStatus,
                            track = activeTrack,
                            showCodecBadge = settings.showAudioCodecBadge,
                            onClick = { showInfoSheet = true },
                        )
                        if (uiState.isPlaying) app.dazzit.player.ui.components.AutomixPhasePill(
                            status = uiState.automixStatus,
                        )
                        if (!adaptive.isTinyScreen) {
                            IconButton(
                                onClick = onNavigateSettings,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .testTag("cf_settings_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = "Settings",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (useSplit) {
                val stageWidthFraction by animateFloatAsState(
                    targetValue = if (!isImmersiveLyricsFullscreen) 0.58f else 1.0f,
                    animationSpec = motion.tweenSpec(320),
                    label = "cfLandscapeStageFrac",
                )
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val stageW = maxWidth * stageWidthFraction
                    val ctrlW = (maxWidth - stageW).coerceAtLeast(0.dp)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(stageW)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                var dragY = 0f
                                var draggingDown = false
                                val velocityTracker = VelocityTracker()
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        dragY = 0f
                                        draggingDown = false
                                        velocityTracker.resetTracking()
                                    },
                                    onDragCancel = {
                                        dragY = 0f
                                        if (draggingDown) latestDragCancel?.invoke()
                                        draggingDown = false
                                    },
                                    onVerticalDrag = { c, d ->
                                        if (settings.playerUiStyle == app.dazzit.player.data.PlayerUiStyle.DAZU_OSU || settings.playerUiStyle == app.dazzit.player.data.PlayerUiStyle.DAZHU_GD) return@detectVerticalDragGestures
                                        c.consume()
                                        velocityTracker.addPosition(c.uptimeMillis, c.position)
                                        dragY += d
                                        if (dragY > 10f || draggingDown) {
                                            draggingDown = true
                                            latestDragDelta?.invoke(d)
                                        }
                                    },
                                    onDragEnd = {
                                        val vy = velocityTracker.calculateVelocity().y
                                        if (draggingDown && latestDragEnd != null) {
                                            latestDragEnd?.invoke(vy)
                                        } else if (dragY < -48f && !latestShowLyrics) latestOnToggleLyrics()
                                        else if (dragY > 48f) latestOnMinimize()
                                        dragY = 0f
                                        draggingDown = false
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        CoverFlowStageBody(
                            uiState = uiState,
                            carouselItems = carouselItems,
                            activeIdx = activeCarouselIdx,
                            controlsVisible = controlsVisible,
                            onSelectTrack = onSelectTrack,
                            onTogglePlayPause = onTogglePlayPause,
                            onSeekTo = onSeekTo,
                            onLoadLrcFile = onLoadLrcFile,
                            onRefreshLyrics = onRefreshLyrics,
                            onSearchLyricsWithMetadata = onSearchLyricsWithMetadata,
                            onCloseLyrics = onToggleLyrics,
                            onToggleAutoRomanize = onToggleAutoRomanize,
                            onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                            onOpenInfo = { showInfoSheet = true },
                            onOpenAudioFile = onOpenAudioFile,
                        )
                    }

                    if (ctrlW > 4.dp) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(ctrlW)
                            .fillMaxHeight()
                            .padding(horizontal = adaptive.horizontalPadding)
                            .graphicsLayer {
                                alpha = (1f - (stageWidthFraction - 0.58f) * 2.38f).coerceIn(0f, 1f)
                            },
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CoverFlowTrackHeader(
                            activeTrack = activeTrack,
                            smartDjActive = uiState.smartDjActive,
                            smartDjTitle = uiState.smartDjChapterTitle,
                            textAlpha = textAlpha,
                            onOpenSmartDj = { showSmartDjSheet = true },
                            onOpenInfo = { showInfoSheet = true },
                            onLongPressHeader = { showMoreSheet = true },
                        )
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
                        )
                        FreeformEditableModule(id = FreeformModuleId.DOCK) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wakeOnly(!controlsVisible && settings.fadeActionDock).graphicsLayer { alpha = actionDockAlpha },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                seekbarFollowPlayhead = settings.seekbarFollowPlayhead,
                                bufferedFraction = if (uiState.streamBufferMs > 0 && uiState.durationMs > 0L) {
                                    ((uiState.positionMs + uiState.streamBufferMs).toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f,
                            )
                        }
                        }
                        FreeformEditableModule(id = FreeformModuleId.CONTROLS) {
                        CoverFlowTransportBar(
                            uiState = uiState,
                            alpha = bottomButtonsAlpha,
                            faded = !controlsVisible && settings.fadeBottomButtons,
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
                            onOpenDixxit = { showDixxitSheet = true },
                        )
                        }
                    }
                    }
                }
            } else {
                // Portrait / Tiny DAP vertical layout
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedVisibility(
                        visible = !isImmersiveLyricsFullscreen,
                        enter = fadeIn(motion.tweenSpec(260)) + expandVertically(motion.tweenSpec(280)),
                        exit = fadeOut(motion.tweenSpec(220)) + shrinkVertically(motion.tweenSpec(260)),
                    ) {
                        CoverFlowTrackHeader(
                            activeTrack = activeTrack,
                            smartDjActive = uiState.smartDjActive,
                            smartDjTitle = uiState.smartDjChapterTitle,
                            textAlpha = textAlpha,
                            onOpenSmartDj = { showSmartDjSheet = true },
                            onOpenInfo = { showInfoSheet = true },
                            onLongPressHeader = { showMoreSheet = true },
                        )
                    }

                    val artSharedMod = app.dazzit.player.ui.components.rememberPlayerArtworkSharedModifier(
                        sharedCtx = sharedCtx,
                        animatedVisibilityScope = sharedVisibilityScope,
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(artSharedMod)
                            .pointerInput(Unit) {
                                var dragY = 0f
                                var draggingDown = false
                                val velocityTracker = VelocityTracker()
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        dragY = 0f
                                        draggingDown = false
                                        velocityTracker.resetTracking()
                                    },
                                    onDragCancel = {
                                        dragY = 0f
                                        if (draggingDown) latestDragCancel?.invoke()
                                        draggingDown = false
                                    },
                                    onVerticalDrag = { c, d ->
                                        if (settings.playerUiStyle == app.dazzit.player.data.PlayerUiStyle.DAZU_OSU || settings.playerUiStyle == app.dazzit.player.data.PlayerUiStyle.DAZHU_GD) return@detectVerticalDragGestures
                                        c.consume()
                                        velocityTracker.addPosition(c.uptimeMillis, c.position)
                                        dragY += d
                                        if (dragY > 10f || draggingDown) {
                                            draggingDown = true
                                            latestDragDelta?.invoke(d)
                                        }
                                    },
                                    onDragEnd = {
                                        val vy = velocityTracker.calculateVelocity().y
                                        if (draggingDown && latestDragEnd != null) {
                                            latestDragEnd?.invoke(vy)
                                        } else if (dragY < -48f && !latestShowLyrics) latestOnToggleLyrics()
                                        else if (dragY > 48f) latestOnMinimize()
                                        dragY = 0f
                                        draggingDown = false
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        CoverFlowStageBody(
                            uiState = uiState,
                            carouselItems = carouselItems,
                            activeIdx = activeCarouselIdx,
                            controlsVisible = controlsVisible,
                            onSelectTrack = onSelectTrack,
                            onTogglePlayPause = onTogglePlayPause,
                            onSeekTo = onSeekTo,
                            onLoadLrcFile = onLoadLrcFile,
                            onRefreshLyrics = onRefreshLyrics,
                            onSearchLyricsWithMetadata = onSearchLyricsWithMetadata,
                            onCloseLyrics = onToggleLyrics,
                            onToggleAutoRomanize = onToggleAutoRomanize,
                            onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                            onOpenInfo = { showInfoSheet = true },
                            onOpenAudioFile = onOpenAudioFile,
                        )
                    }

                    AnimatedVisibility(
                        visible = !isImmersiveLyricsFullscreen,
                        enter = fadeIn(motion.microSpringSpec()) + expandVertically(motion.smoothSpringSpec()),
                        exit = fadeOut(motion.microSpringSpec()) + shrinkVertically(motion.smoothSpringSpec()),
                    ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = adaptive.horizontalPadding)
                            .padding(bottom = if (adaptive.isTinyScreen) 8.dp else 18.dp),
                        verticalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) 6.dp else 10.dp),
                    ) {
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
                        )
                        FreeformEditableModule(id = FreeformModuleId.DOCK) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wakeOnly(!controlsVisible && settings.fadeActionDock).graphicsLayer { alpha = actionDockAlpha },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                seekbarFollowPlayhead = settings.seekbarFollowPlayhead,
                                bufferedFraction = if (uiState.streamBufferMs > 0 && uiState.durationMs > 0L) {
                                    ((uiState.positionMs + uiState.streamBufferMs).toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f,
                            )
                        }
                        }
                        FreeformEditableModule(id = FreeformModuleId.CONTROLS) {
                        CoverFlowTransportBar(
                            uiState = uiState,
                            alpha = bottomButtonsAlpha,
                            faded = !controlsVisible && settings.fadeBottomButtons,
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
                            onOpenDixxit = { showDixxitSheet = true },
                        )
                        }
                    }
                    }
                }
            }
        }
        if (!isImmersiveLyricsFullscreen) {
            PlayerMinimizeButton(
                onMinimize = onMinimize,
                isLandscape = useSplit,
                avoidBottomConflictDp = 76.dp,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = if (adaptive.isTinyScreen) 8.dp else 18.dp)
                    .graphicsLayer { alpha = bottomButtonsAlpha },
                testTag = "cf_minimize_button",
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

    if (showDixxitSheet) {
        DixxitMixerSheet(
            song1 = activeTrack,
            song2 = uiState.upNextQueue.firstOrNull { it.id != activeTrack?.id } ?: uiState.queue.getOrNull(1),
            onDismiss = { showDixxitSheet = false },
        )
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
                onSelectTrack = onSelectTrack,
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
                onPlayFromUpNext = onPlayFromUpNext,
                onMoveUpNext = onMoveUpNext,
                onRemoveFromUpNext = onRemoveFromUpNext,
                onClearUpNext = onClearUpNext,
                onToggleAutoContinue = extraActions.onToggleQueueAutoContinue,
            )
        }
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
}

@Composable
private fun CoverFlowStageBody(
    uiState: DazzitUiState,
    carouselItems: List<LibraryBrowserItem>,
    activeIdx: Int,
    controlsVisible: Boolean,
    onSelectTrack: (LibraryTrack) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onLoadLrcFile: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onSearchLyricsWithMetadata: ((String, String, String) -> Unit)? = null,
    onCloseLyrics: () -> Unit,
    onToggleAutoRomanize: () -> Unit,
    onAdjustLyricsOffsetMs: ((Int) -> Unit)? = null,
    onOpenInfo: () -> Unit,
    onOpenAudioFile: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val settings = uiState.settings
    val sharedCtx = LocalSharedPlayerTransition.current

    AnimatedContent(
        targetState = uiState.showLyrics,
        transitionSpec = {
            if (!motion.enabled) EnterTransition.None togetherWith ExitTransition.None
            else {
                (slideInVertically(motion.tweenSpec(320)) { if (targetState) it / 8 else -it / 8 } +
                    fadeIn(motion.tweenSpec(280))) togetherWith
                    (slideOutVertically(motion.tweenSpec(240)) { if (targetState) -it / 8 else it / 8 } +
                        fadeOut(motion.tweenSpec(220)))
            }
        },
        label = "cfStageBody",
    ) { showingLyrics ->
        if (!showingLyrics) {
            if (carouselItems.isEmpty()) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenAudioFile)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "No Track Loaded",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Open audio file",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                val cfPlayerCfg = settings.coverFlowPlayerConfig
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds(),
                    contentAlignment = Alignment.Center,
                ) {
                    val reflectionFactor = if (cfPlayerCfg.showReflection) 1.24f else 1.04f
                    val maxSafeCoverDp = minOf(
                        maxWidth.value,
                        (maxHeight - 8.dp).value / reflectionFactor,
                    ).coerceIn(148f, 440f)
                    val baseCoverDp = maxSafeCoverDp
                    val effectiveCoverDp = (baseCoverDp * cfPlayerCfg.uiSize.coerceIn(0.50f, 1.0f))
                        .coerceIn(120f, maxSafeCoverDp)

                    // Invisible target-bounds anchor centered on the hero Cover Flow disc/sleeve so
                    // Paint Droplet Morph lands directly on the active album cover.
                    Box(
                        modifier = Modifier
                            .size(effectiveCoverDp.dp)
                            .onGloballyPositioned { coords ->
                                val rect = coords.boundsInRoot()
                                if (rect.width > 1f && rect.height > 1f) {
                                    sharedCtx?.onPlayerArtworkBoundsChanged(rect)
                                }
                            },
                    )

                    PaintDropletArtworkSplashReveal(
                        transitionState = sharedCtx?.paintDropletState,
                        isCircular = false,
                        cornerRadius = 16.dp,
                        artworkAlpha = 1f,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CoverFlowCarousel(
                            items = carouselItems,
                            activeIndex = activeIdx,
                            config = settings.coverFlowConfig.copy(
                                coverSizeDp = effectiveCoverDp,
                                sideTiltDeg = cfPlayerCfg.sideTiltDeg,
                                reflectionAlpha = cfPlayerCfg.reflectionAlpha,
                                showReflection = cfPlayerCfg.showReflection,
                            ),
                            scrollMode = settings.libraryScrollMode,
                            onActiveIndexChange = { nextIdx ->
                                carouselItems.getOrNull(nextIdx)?.primaryTrack?.let { onSelectTrack(it) }
                            },
                            onItemClick = { clickedIdx, item ->
                                if (clickedIdx == activeIdx) {
                                    onTogglePlayPause()
                                } else {
                                    onSelectTrack(item.primaryTrack)
                                }
                            },
                            itemTagPrefix = "cf_player_cover",
                            enableUiSoundTick = false,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = cfPlayerCfg.uiScale
                                    scaleY = cfPlayerCfg.uiScale
                                },
                        )
                    }
                }
            }
        } else {
            CanvasLyricsStage(
                track = uiState.activeTrack ?: uiState.queue.firstOrNull(),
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
                onCloseLyrics = onCloseLyrics,
                onToggleAutoRomanize = onToggleAutoRomanize,
                onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                headerTrailing = {
                    FidelityStatusWithCodecBadge(
                        status = uiState.outputStatus,
                        track = uiState.activeTrack ?: uiState.queue.firstOrNull(),
                        showCodecBadge = settings.showAudioCodecBadge,
                        onClick = onOpenInfo,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CoverFlowTrackHeader(
    activeTrack: LibraryTrack?,
    smartDjActive: Boolean,
    smartDjTitle: String?,
    textAlpha: Float,
    onOpenSmartDj: () -> Unit,
    onOpenInfo: () -> Unit,
    onLongPressHeader: () -> Unit = {},
) {
    val adaptive = LocalDazzitAdaptive.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = textAlpha }
            .padding(horizontal = adaptive.horizontalPadding, vertical = if (adaptive.isTinyScreen) 2.dp else 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (smartDjActive) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                    .clickable(onClick = onOpenSmartDj)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                Text(
                    text = smartDjTitle ?: "Live",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(activeTrack?.id) {
                    detectTapGestures(
                        onTap = { onOpenInfo() },
                        onLongPress = { onLongPressHeader() },
                    )
                }
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .testTag("player_title_artist_header"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = activeTrack?.title ?: "No Track",
                style = if (adaptive.isTinyScreen) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                text = activeTrack?.artist ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (activeTrack != null && !adaptive.isTinyScreen) {
                Text(
                    text = "${activeTrack.codec.name} · ${activeTrack.format.formatted()}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CoverFlowTransportBar(
    uiState: DazzitUiState,
    alpha: Float,
    faded: Boolean,
    onNavigateHome: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onNavigateProbe: () -> Unit,
    onNavigateSettings: () -> Unit,
    onToggleLyrics: () -> Unit,
    onStopAndReset: () -> Unit,
    onRestartTrack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onCyclePlaybackMode: (Int) -> Unit,
    onOpenDixxit: () -> Unit = {},
) {
    val adaptive = LocalDazzitAdaptive.current
    val motion = LocalDazzitMotion.current
    val settings = uiState.settings
    val navTarget = settings.playerNavButtonTarget
    val extraActions = LocalPlayerExtraActions.current
    val layoutPrefs = rememberPlayerControlLayoutPrefs()
    val emitPlayerSfx = LocalPlayerUiSfx.current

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
    val latestDixxit by rememberUpdatedState(onOpenDixxit)
    val latestPidazzIt by rememberUpdatedState(app.dazzit.player.ui.components.LocalPidazzItTrigger.current)

    // Matches Default (XmbNowPlayingScreen) bottom UI identically: Nav target + Mode/Play flick buttons
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .wakeOnly(faded)
            .graphicsLayer { this.alpha = alpha }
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
                .zIndex(2f),
        )

        Row(
            modifier = Modifier
                .align(buttonsAlign)
                .padding(start = if (anchor == 0) gap else 0.dp, end = if (anchor == 2) gap else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                                app.dazzit.player.data.TransportTapAction.TOGGLE_LYRICS -> latestOnToggleLyrics()
                                app.dazzit.player.data.TransportTapAction.OPEN_LIBRARY -> latestOnNavigateLibrary()
                                app.dazzit.player.data.TransportTapAction.OPEN_EQ -> latestOnNavigateEq()
                                app.dazzit.player.data.TransportTapAction.OPEN_QUEUE,
                                app.dazzit.player.data.TransportTapAction.OPEN_HISTORY,
                                app.dazzit.player.data.TransportTapAction.OPEN_AB_COMPARE -> latestOnCycleMode(1)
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
                                        ModeSwipeAction.OPEN_DIXXIT -> latestDixxit()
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
                                // Left swipe = forward skip (next), right swipe = reverse skip (previous)
                                if (abs(playDragX) >= abs(playDragY) && abs(playDragX) > 36f) {
                                    if (playDragX < 0f) latestOnSkipNext() else latestOnSkipPrevious()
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
                                        PlaySwipeAction.OPEN_DIXXIT -> latestDixxit()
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
                            (scaleIn(motion.microSpringSpec(), initialScale = 0.72f) +
                                fadeIn(motion.microSpringSpec())) togetherWith
                                (scaleOut(motion.microSpringSpec(), targetScale = 0.72f) +
                                    fadeOut(motion.microSpringSpec()))
                        }
                    },
                    label = "cfPlayIconMorph",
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
