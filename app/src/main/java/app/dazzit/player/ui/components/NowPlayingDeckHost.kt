package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.runtime.Composable
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.transportLocked
import app.dazzit.player.ui.withShownTrack
import app.dazzit.player.ui.screens.AppleMusicNowPlayingScreen
import app.dazzit.player.ui.screens.CassetteNowPlayingScreen
import app.dazzit.player.ui.screens.CdPlayerNowPlayingScreen
import app.dazzit.player.ui.screens.CdTrayNowPlayingScreen
import app.dazzit.player.ui.screens.CoverFlowNowPlayingScreen
import app.dazzit.player.ui.screens.DazuOsuVisualizerScreen
import app.dazzit.player.ui.screens.VinylNowPlayingScreen
import app.dazzit.player.ui.screens.XmbNowPlayingScreen

private val NeverCovered: () -> Boolean = { false }

/**
 * Single source of truth for dispatching the active [PlayerUiStyle] deck.
 * Replaces the two duplicated ~400-line `when (uiState.settings.playerUiStyle)` blocks
 * in `MainActivity.kt` (route host and shared-element overlay) while preserving every
 * deck's mechanical gate and `dazu!` drag-to-dismiss guard verbatim.
 */
@Composable
fun NowPlayingDeckHost(
    uiState: DazzitUiState,
    vm: DazzitViewModel,
    onOpenAudioFile: () -> Unit,
    onLoadLrcFile: () -> Unit,
    onMinimize: () -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onNavigateProbe: () -> Unit,
    onNavigateSettings: () -> Unit,
    onViewLocalMetadata: (LibraryCategory, String) -> Unit,
    sharedVisibilityScope: AnimatedVisibilityScope? = null,
    onSheetDragDelta: ((Float) -> Unit)? = null,
    onSheetDragEnd: ((Float) -> Unit)? = null,
    onSheetDragCancel: (() -> Unit)? = null,
) {
    // The mini player names a song before one is chosen, so the full player does too. Rhythm games keep their own start.
    val style = uiState.settings.playerUiStyle
    val uiState = if (style == PlayerUiStyle.DAZU_OSU || style == PlayerUiStyle.DAZHU_GD) uiState
        else uiState.withShownTrack()
    val stop: () -> Unit = { if (!vm.uiState.value.transportLocked) vm.stopAndReset() }
    val toggleAutoRomanize: () -> Unit = {
        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
    }

    // Emptying the queue waits for the unlock.
    val clearUpNext: () -> Unit = app.dazzit.player.ui.hig.LocalUnlockFirst.current ?: vm::clearUpNext
    val songClock = androidx.compose.runtime.remember(vm) {
        app.dazzit.player.hardware.SongClock(
            position = { vm.uiState.value.positionMs },
            durationMs = {
                vm.uiState.value.let { it.durationMs.takeIf { ms -> ms > 0 } ?: it.activeTrack?.durationMs ?: 0L }
            },
            speed = { vm.uiState.value.dspExtras().tuning432.playbackRatio.toFloat() },
        )
    }
    val allowFreeformEdit = style != PlayerUiStyle.DAZU_OSU && style != PlayerUiStyle.DAZHU_GD &&
        app.dazzit.player.ui.hig.LocalUnlockFirst.current == null
    androidx.compose.runtime.CompositionLocalProvider(
        app.dazzit.player.ui.screens.LocalToggleStopAfterTrack provides vm::toggleStopAfterTrack,
        app.dazzit.player.ui.screens.LocalSortQueueByHarmony provides vm::sortUpNextByAutomixHarmony,
        app.dazzit.player.ui.components.LocalPerTrackLyricsOffsetMs provides uiState.activeTrackLyricsOffsetMs,
        app.dazzit.player.ui.screens.LocalTransportLine provides
            androidx.compose.runtime.remember(style) { app.dazzit.player.ui.screens.TransportLine() },
        LocalPlayerCovers provides NeverCovered, // the player is the one in front
        LocalArtworkVideo provides PlayingArtworkVideo(
            uiState.artworkVideo?.takeIf { it.trackId == uiState.activeTrack?.id && uiState.settings.trackArtworkVideoEnabled },
            uiState.isPlaying && !uiState.showLyrics,
            songClock,
            artworkEnabled = uiState.settings.trackArtworkVideoEnabled,
        ),
    ) {
    app.dazzit.player.ui.theme.ProvideDazzitUiScale {
    ArtworkFullscreenHost(
        uiState, vm, onLoadLrcFile, onMinimize, onSheetDragDelta, onSheetDragEnd, onSheetDragCancel,
    ) {
    FreeformDeckEditHost(
        styleKey = style.name,
        enabled = allowFreeformEdit,
        showFloatingTrigger = false,
    ) {
        when (style) {
        PlayerUiStyle.COVERFLOW -> CoverFlowNowPlayingScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = { vm.togglePlayPause() },
            onSkipNext = { vm.skipNext() },
            onSkipPrevious = { vm.skipPrevious() },
            onStopAndReset = stop,
            onRestartTrack = vm::restartTrack,
            onCyclePlaybackMode = vm::cyclePlaybackMode,
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLyrics = vm::toggleLyrics,
            onDockIndexChange = vm::setXmbDockIndex,
            onPivotSmartDj = vm::pivotSmartDj,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onSetSmartDjVoice = vm::setSmartDjVoice,
            onSetSmartTransitions = vm::setSmartTransitions,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onToggleAutoRomanize = toggleAutoRomanize,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onViewLocalMetadata = onViewLocalMetadata,
            onPlayFromUpNext = vm::playFromUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onClearUpNext = clearUpNext,
            onToggleLikeTrack = vm::tapLikeTrack,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            sharedVisibilityScope = sharedVisibilityScope,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
        )

        PlayerUiStyle.CASSETTE -> CassetteNowPlayingScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
            onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
            onCancelMechanicalPlayback = vm::cancelMechanicalGate,
            onSkipNext = { vm.skipNext() },
            onSkipPrevious = { vm.skipPrevious() },
            onStopAndReset = stop,
            onRestartTrack = vm::restartTrack,
            onCyclePlaybackMode = vm::cyclePlaybackMode,
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLyrics = vm::toggleLyrics,
            onDockIndexChange = vm::setXmbDockIndex,
            onPivotSmartDj = vm::pivotSmartDj,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onSetSmartDjVoice = vm::setSmartDjVoice,
            onSetSmartTransitions = vm::setSmartTransitions,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onToggleAutoRomanize = toggleAutoRomanize,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onViewLocalMetadata = onViewLocalMetadata,
            onPlayFromUpNext = vm::playFromUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onClearUpNext = clearUpNext,
            onToggleLikeTrack = vm::tapLikeTrack,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            onRecordSimulationPosition = vm::recordCassetteSimulationPosition,
            onClearSimulationPosition = vm::clearCassetteSimulationPosition,
            sharedVisibilityScope = sharedVisibilityScope,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
        )

        PlayerUiStyle.VINYL -> VinylNowPlayingScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
            onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
            onCancelMechanicalPlayback = vm::cancelMechanicalGate,
            onSkipNext = { vm.skipNext() },
            onSkipPrevious = { vm.skipPrevious() },
            onStopAndReset = stop,
            onRestartTrack = vm::restartTrack,
            onCyclePlaybackMode = vm::cyclePlaybackMode,
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLyrics = vm::toggleLyrics,
            onDockIndexChange = vm::setXmbDockIndex,
            onPivotSmartDj = vm::pivotSmartDj,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onSetSmartDjVoice = vm::setSmartDjVoice,
            onSetSmartTransitions = vm::setSmartTransitions,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onToggleAutoRomanize = toggleAutoRomanize,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onViewLocalMetadata = onViewLocalMetadata,
            onPlayFromUpNext = vm::playFromUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onClearUpNext = clearUpNext,
            onToggleLikeTrack = vm::tapLikeTrack,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            sharedVisibilityScope = sharedVisibilityScope,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
        )

        PlayerUiStyle.APPLE_MUSIC -> AppleMusicNowPlayingScreen(
            uiState = uiState,
            onBack = onMinimize,
            onTogglePlay = { vm.togglePlayPause(bypassMechanicalGate = true) },
            onPrevious = { vm.skipPrevious() },
            onNext = { vm.skipNext() },
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLike = { vm.tapLikeTrack(uiState.activeTrack) },
            onOpenLyrics = vm::toggleLyrics,
            onOpenQueue = onNavigateLibrary,
            onShortcut = dazzleShortcutHandler(
                uiState, vm, onOpenAudioFile, onNavigateEq, onNavigateProbe, onNavigateSettings, onViewLocalMetadata,
            ),
            onPlayFromUpNext = vm::playFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onClearUpNext = clearUpNext,
            onToggleQueueAutoContinue = vm::setQueueAutoContinueEnabled,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onToggleAutoRomanize = toggleAutoRomanize,
        )

        PlayerUiStyle.CD_PLAYER -> CdPlayerNowPlayingScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
            onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
            onCancelMechanicalPlayback = vm::cancelMechanicalGate,
            onSkipNext = { vm.skipNext() },
            onSkipPrevious = { vm.skipPrevious() },
            onStopAndReset = stop,
            onRestartTrack = vm::restartTrack,
            onCyclePlaybackMode = vm::cyclePlaybackMode,
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLyrics = vm::toggleLyrics,
            onDockIndexChange = vm::setXmbDockIndex,
            onPivotSmartDj = vm::pivotSmartDj,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onSetSmartDjVoice = vm::setSmartDjVoice,
            onSetSmartTransitions = vm::setSmartTransitions,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onToggleAutoRomanize = toggleAutoRomanize,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onViewLocalMetadata = onViewLocalMetadata,
            onPlayFromUpNext = vm::playFromUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onClearUpNext = clearUpNext,
            onToggleLikeTrack = vm::tapLikeTrack,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            sharedVisibilityScope = sharedVisibilityScope,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
        )

        PlayerUiStyle.CD_TRAY -> CdTrayNowPlayingScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
            onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
            onCancelMechanicalPlayback = vm::cancelMechanicalGate,
            onSkipNext = { vm.skipNext() },
            onSkipPrevious = { vm.skipPrevious() },
            onStopAndReset = stop,
            onRestartTrack = vm::restartTrack,
            onCyclePlaybackMode = vm::cyclePlaybackMode,
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLyrics = vm::toggleLyrics,
            onDockIndexChange = vm::setXmbDockIndex,
            onPivotSmartDj = vm::pivotSmartDj,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onSetSmartDjVoice = vm::setSmartDjVoice,
            onSetSmartTransitions = vm::setSmartTransitions,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onToggleAutoRomanize = toggleAutoRomanize,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onViewLocalMetadata = onViewLocalMetadata,
            onPlayFromUpNext = vm::playFromUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onClearUpNext = clearUpNext,
            onToggleLikeTrack = vm::tapLikeTrack,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            sharedVisibilityScope = sharedVisibilityScope,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
        )

        PlayerUiStyle.DAZU_OSU -> DazuOsuVisualizerScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = { vm.togglePlayPause() },
            onSkipNext = { vm.skipNext() },
            onSkipPrevious = { vm.skipPrevious() },
            onStopAndReset = stop,
            onRestartTrack = vm::restartTrack,
            onCyclePlaybackMode = vm::cyclePlaybackMode,
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLyrics = vm::toggleLyrics,
            onDockIndexChange = vm::setXmbDockIndex,
            onPivotSmartDj = vm::pivotSmartDj,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onSetSmartDjVoice = vm::setSmartDjVoice,
            onSetSmartTransitions = vm::setSmartTransitions,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onToggleAutoRomanize = toggleAutoRomanize,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onViewLocalMetadata = onViewLocalMetadata,
            onPlayFromUpNext = vm::playFromUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onClearUpNext = clearUpNext,
            onToggleLikeTrack = vm::tapLikeTrack,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            onToggleInteractiveMode = { enabled ->
                vm.setDazuVisualizerConfig(uiState.settings.dazuVisualizerConfig.copy(interactiveMode = enabled))
            },
            onUpdateConfig = { nextCfg -> vm.setDazuVisualizerConfig(nextCfg) },
            sharedVisibilityScope = sharedVisibilityScope,
            // Disable swipe/drag-down minimize gestures inside dazu! so slider drags never close the player
            onSheetDragDelta = null,
            onSheetDragEnd = null,
            onSheetDragCancel = null,
        )

        PlayerUiStyle.DAZHU_GD, PlayerUiStyle.DEFAULT, PlayerUiStyle.SPECTRUM -> XmbNowPlayingScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = { vm.togglePlayPause() },
            onSkipNext = { vm.skipNext() },
            onSkipPrevious = { vm.skipPrevious() },
            onStopAndReset = stop,
            onRestartTrack = vm::restartTrack,
            onCyclePlaybackMode = vm::cyclePlaybackMode,
            onSeekTo = vm::seekTo,
            onVolumeChange = vm::setVolume,
            onToggleLyrics = vm::toggleLyrics,
            onDockIndexChange = vm::setXmbDockIndex,
            onPivotSmartDj = vm::pivotSmartDj,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onSetSmartDjVoice = vm::setSmartDjVoice,
            onSetSmartTransitions = vm::setSmartTransitions,
            onLoadLrcFile = onLoadLrcFile,
            onRefreshLyrics = vm::refreshLyricsForActiveTrack,
            onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
            onToggleAutoRomanize = toggleAutoRomanize,
            onAdjustLyricsOffsetMs = vm::setActiveTrackLyricsOffsetMs,
            onViewLocalMetadata = onViewLocalMetadata,
            onPlayFromUpNext = vm::playFromUpNext,
            onRemoveFromUpNext = vm::removeFromUpNext,
            onMoveUpNext = vm::moveUpNext,
            onClearUpNext = clearUpNext,
            onToggleLikeTrack = vm::tapLikeTrack,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            sharedVisibilityScope = sharedVisibilityScope,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
            hero = if (style == PlayerUiStyle.SPECTRUM) {
                { app.dazzit.player.ui.screens.SpectrumStage(uiState, it) }
            } else if (uiState.settings.defaultPlayerConfig.coverDrum) {
                { app.dazzit.player.ui.screens.CoverDrumStage(uiState, { vm.skipNext() }, { vm.skipPrevious() }, it) }
            } else {
                null
            },
        )
        }
    }
    }
    }
    }
}
