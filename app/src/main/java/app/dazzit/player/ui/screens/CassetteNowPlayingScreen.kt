package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.softBody
import app.dazzit.player.ui.components.rememberDeckLight
import app.dazzit.player.ui.components.mouldedShell
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.drawCustomizedTapeSpoolAndHexHub
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class CassetteSeekMode {
    NONE,
    FF,
    REW,
    STRAIN_FF,
    STRAIN_REW,
}

internal fun cassetteSeekModeFor(dir: Int, positionMs: Long, durationMs: Long): CassetteSeekMode {
    if (dir == 0) return CassetteSeekMode.NONE
    val boundaryToleranceMs = 50L
    val atEnd = dir > 0 && durationMs > 0L && positionMs >= (durationMs - boundaryToleranceMs).coerceAtLeast(0L)
    val atStart = dir < 0 && positionMs <= boundaryToleranceMs
    return when {
        atEnd -> CassetteSeekMode.STRAIN_FF
        atStart -> CassetteSeekMode.STRAIN_REW
        dir > 0 -> CassetteSeekMode.FF
        else -> CassetteSeekMode.REW
    }
}

internal fun cassetteSpoolRadiiFraction(progress: Float): Pair<Float, Float> {
    val ratio = progress.coerceIn(0f, 1f)
    val supply = 1f - ratio
    val takeUp = ratio
    return supply to takeUp
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun CassetteNowPlayingScreen(
    uiState: DazzitUiState,
    onOpenAudioFile: () -> Unit,
    onMinimize: () -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onNavigateProbe: () -> Unit,
    onNavigateSettings: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onCommitMechanicalPlayback: (Long?) -> Unit = {},
    onCancelMechanicalPlayback: () -> Unit = {},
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
    onRecordSimulationPosition: (String, Long) -> Unit = { _, _ -> },
    onClearSimulationPosition: (String) -> Unit = {},
) {
    val motion = LocalDazzitMotion.current
    val deepPerf = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val animateMotion = motion.enabled && !deepPerf
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val deckLight = rememberDeckLight(uiState.activeTrack)
    val scope = rememberCoroutineScope()
    val cassetteCfg = uiState.settings.cassettePlayerConfig

    // Mechanical Walkman deck state
    var isDoorOpen by remember { mutableStateOf(false) }
    var isDoorLatchHighlight by remember { mutableStateOf(false) }
    var isClosingDoor by remember { mutableStateOf(false) }
    var isEngagingPlay by remember { mutableStateOf(false) }
    var engagePlayJob by remember { mutableStateOf<Job?>(null) }
    var stopFlashJob by remember { mutableStateOf<Job?>(null) }
    var seatJob by remember { mutableStateOf<Job?>(null) }
    val doorCoord = remember { DeckDoorCoordinator(initialOpen = false) }
    val swapCoord = rememberDeckSwapCoordinator(
        uiState, onSkipNext, onSkipPrevious, onTogglePlayPause, onCommitMechanicalPlayback, onCancelMechanicalPlayback,
        playOnDetach = { isEngagingPlay || doorCoord.resumeOnClose },
    )
    var swapJob by remember { mutableStateOf<Job?>(null) }
    var doorJob by remember { mutableStateOf<Job?>(null) }
    var isSwapping by remember { mutableStateOf(false) }
    var isStopFlashing by remember { mutableStateOf(false) }
    var seekSpinDir by remember { mutableIntStateOf(0) }
    var heldSeekKeyDir by remember { mutableIntStateOf(0) }
    var isManualScrubbing by remember { mutableStateOf(false) }
    var lastManualScrubMs by remember { mutableLongStateOf(-1L) }
    var isRepeatRewinding by remember { mutableStateOf(false) }
    var isSimulationRewinding by remember { mutableStateOf(false) }
    var rewindJob by remember { mutableStateOf<Job?>(null) }
    var prevObservedPositionMs by remember { mutableLongStateOf(uiState.positionMs) }
    var localSimulationPositions by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var lastSimTrackId by remember { mutableStateOf(uiState.activeTrack?.id) }
    var lastSimTrackPosMs by remember { mutableLongStateOf(uiState.positionMs) }

    // Direct shell manipulation state
    var isShellHeld by remember { mutableStateOf(false) }
    var isShellDragging by remember { mutableStateOf(false) }
    var shellTargetTxPx by remember { mutableFloatStateOf(0f) }
    var shellLockedResistYPx by remember { mutableFloatStateOf(0f) }
    var isSeatingResist by remember { mutableStateOf(false) }

    // Smooth non-wrapping Animatables for cassette swap slide / alpha / scale / rotation
    val swapSlideRatio = remember { Animatable(0f) }
    val swapAlpha = remember { Animatable(1f) }
    val swapScale = remember { Animatable(1f) }
    val swapTiltDeg = remember { Animatable(0f) }

    // Door drag state
    var isDoorDragging by remember { mutableStateOf(false) }
    var doorDragAngleDeg by remember { mutableFloatStateOf(0f) }

    // Aged-motor backlash kick on spools
    val motorKickDeg = remember { Animatable(0f) }
    var suppressNextMotorSfx by remember { mutableStateOf(false) }
    var prevIsPlaying by remember { mutableStateOf(uiState.isPlaying) }

    // Play aged-motor backlash animation + SFX cleanly when playback transitions
    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying != prevIsPlaying) {
            val nowPlaying = uiState.isPlaying
            prevIsPlaying = nowPlaying
            if (!suppressNextMotorSfx && !isSwapping) {
                emitPlayerSfx(if (nowPlaying) PlayerUiSfx.MOTOR_RESUME else PlayerUiSfx.MOTOR_PAUSE)
            }
            suppressNextMotorSfx = false
            if (animateMotion && cassetteCfg.enableMotorBacklash) {
                val kickSpec = spring<Float>(
                    dampingRatio = 0.78f,
                    stiffness = app.dazzit.player.ui.theme.higSpringStiffness(0.26f, motion.clampedSpeed),
                )
                if (!nowPlaying) {
                    motorKickDeg.animateTo(motorKickDeg.value - 9.3f, kickSpec)
                } else {
                    motorKickDeg.animateTo(motorKickDeg.value - 2.3f, kickSpec)
                }
            }
        }
    }

    // Repeat-One tape auto-rewind pulse when track wraps back to start
    LaunchedEffect(uiState.positionMs, uiState.playbackMode) {
        val dur = uiState.durationMs
        if (uiState.playbackMode == PlaybackMode.REPEAT_ONE &&
            dur > 4_000L &&
            prevObservedPositionMs > (dur * 0.85f).toLong() &&
            uiState.positionMs < (dur * 0.15f).toLong() &&
            !isManualScrubbing
        ) {
            isRepeatRewinding = true
            emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
            delay(520L)
            isRepeatRewinding = false
        }
        prevObservedPositionMs = uiState.positionMs
    }

    // Cassette Simulation Mode: continuously track active tape position and clear entry once rewound to start
    LaunchedEffect(uiState.activeTrack?.id, uiState.positionMs, cassetteCfg.simulationModeEnabled, isSimulationRewinding) {
        val currentId = uiState.activeTrack?.id
        if (currentId != null && currentId == lastSimTrackId && !isSimulationRewinding) {
            lastSimTrackPosMs = uiState.positionMs
            if (cassetteCfg.simulationModeEnabled && uiState.positionMs <= 1_500L) {
                if (localSimulationPositions.containsKey(currentId) || uiState.cassetteSimulationPositionsMs.containsKey(currentId)) {
                    localSimulationPositions = app.dazzit.player.data.updateCassetteSimulationHistory(
                        existing = localSimulationPositions,
                        trackId = currentId,
                        positionMs = 0L,
                        maxEntries = cassetteCfg.simulationHistoryLimit,
                    )
                    onClearSimulationPosition(currentId)
                }
            }
        }
    }

    val latestIsPlayingLive by rememberUpdatedState(uiState.isPlaying)
    val latestIsGatePendingSim by rememberUpdatedState(uiState.isMechanicalGatePending)
    val latestGateTokenSim by rememberUpdatedState(uiState.mechanicalGateToken)
    val latestOnCommitSim by rememberUpdatedState(onCommitMechanicalPlayback)
    val latestOnCancelSim by rememberUpdatedState(onCancelMechanicalPlayback)
    var doorDetentAngleDeg by remember { mutableStateOf<Float?>(null) }

    // Cassette Simulation Mode: record outgoing tape position and restore/rewind remembered incoming tapes
    LaunchedEffect(
        uiState.activeTrack?.id,
        cassetteCfg.simulationModeEnabled,
        cassetteCfg.simulationHistoryLimit,
        cassetteCfg.simulationAutoRewind,
        cassetteCfg.simulationAutoPlayAfterRewind,
    ) {
        val newId = uiState.activeTrack?.id
        val prevId = lastSimTrackId
        if (prevId != null && prevId != newId && cassetteCfg.simulationModeEnabled) {
            localSimulationPositions = app.dazzit.player.data.updateCassetteSimulationHistory(
                existing = localSimulationPositions,
                trackId = prevId,
                positionMs = lastSimTrackPosMs,
                maxEntries = cassetteCfg.simulationHistoryLimit,
            )
            onRecordSimulationPosition(prevId, lastSimTrackPosMs)
        }
        lastSimTrackId = newId
        if (newId == null || !cassetteCfg.simulationModeEnabled) {
            lastSimTrackPosMs = uiState.positionMs
            return@LaunchedEffect
        }

        val rememberedMs = uiState.cassetteSimulationPositionsMs[newId]
            ?: localSimulationPositions[newId]
            ?: 0L
        if (rememberedMs <= 1_500L) {
            lastSimTrackPosMs = uiState.positionMs
            return@LaunchedEffect
        }

        // Restore the physical tape reel position where this cassette was previously stopped
        val dur = uiState.durationMs.takeIf { it > 0L } ?: (uiState.activeTrack?.durationMs ?: rememberedMs)
        val clampedSavedMs = rememberedMs.coerceIn(0L, dur.coerceAtLeast(rememberedMs))
        onSeekTo(clampedSavedMs)
        lastSimTrackPosMs = clampedSavedMs

        if (cassetteCfg.simulationAutoRewind) {
            var pausedForRewind = false
            if (latestIsPlayingLive) {
                pausedForRewind = true
                onTogglePlayPause()
                swapCoord.claimPlayback()
            }
            rewindJob = coroutineContext[Job]
            isSimulationRewinding = true
            try {
                if (!animateMotion) {
                    emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                    onSeekTo(0L)
                } else {
                    val steps = 16
                    val totalRewindMs = (620L + ((clampedSavedMs.toFloat() / dur.coerceAtLeast(1L)) * 420f).toLong())
                        .coerceIn(580L, 1100L)
                    val stepDelay = (totalRewindMs / steps).coerceAtLeast(24L)
                    for (step in 1..steps) {
                        val t = step.toFloat() / steps.toFloat()
                        val eased = 1f - (1f - t) * (1f - t)
                        val nextMs = (clampedSavedMs * (1f - eased)).toLong().coerceAtLeast(0L)
                        onSeekTo(nextMs)
                        if (step % 4 == 1) {
                            emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                        }
                        delay(stepDelay)
                    }
                    onSeekTo(0L)
                    emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                }
                localSimulationPositions = app.dazzit.player.data.updateCassetteSimulationHistory(
                    existing = localSimulationPositions,
                    trackId = newId,
                    positionMs = 0L,
                    maxEntries = cassetteCfg.simulationHistoryLimit,
                )
                onClearSimulationPosition(newId)
                lastSimTrackPosMs = 0L
            } finally {
                rewindJob = null
                isSimulationRewinding = false
            }
            if (cassetteCfg.simulationAutoPlayAfterRewind && !isDoorOpen && !isSwapping && !isClosingDoor) {
                if (latestIsGatePendingSim) {
                    suppressNextMotorSfx = true
                    emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
                    latestOnCommitSim(latestGateTokenSim)
                } else if (pausedForRewind && !latestIsPlayingLive && swapCoord.ownsPlayback()) {
                    onTogglePlayPause()
                }
            } else if (!cassetteCfg.simulationAutoPlayAfterRewind && latestIsGatePendingSim) {
                latestOnCancelSim()
            }
        } else {
            // Manual rewind mode: keep tape paused at remembered stop position so user rewinds with REW/scrub
            if (latestIsGatePendingSim) {
                latestOnCancelSim()
            }
            if (latestIsPlayingLive) {
                onTogglePlayPause()
            }
        }
    }

    val effectiveSeekDir = if (isRepeatRewinding || isSimulationRewinding) -1 else seekSpinDir
    val seekMode = cassetteSeekModeFor(effectiveSeekDir, uiState.positionMs, uiState.durationMs)
    val isStraining = seekMode == CassetteSeekMode.STRAIN_FF || seekMode == CassetteSeekMode.STRAIN_REW

    // Continuous authentic CC0 cassette seek-resist foley while straining at tape bounds (0:00 or end)
    LaunchedEffect(isStraining) {
        if (isStraining) {
            while (true) {
                emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_RESIST)
                delay(220L)
            }
        }
    }

    var strainShakeTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(isStraining, motion.enabled) {
        if (isStraining && motion.enabled) {
            while (true) {
                strainShakeTick = (strainShakeTick + 1) % 4
                delay(42L)
            }
        } else {
            strainShakeTick = 0
        }
    }

    // Reel rotation accumulator supporting normal play (3.2s/rev) + fast FF/REW (0.38s/rev).
    // When straining at tape start/end (STRAIN_FF / STRAIN_REW), reels RESIST and DO NOT SPIN —
    // instead they shudder with subtle motor torque tremor matching CSS @keyframes reel-strain-ff/rew.
    var leftReelAccumDeg by remember { mutableFloatStateOf(0f) }
    var rightReelAccumDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(
        uiState.isPlaying,
        seekMode,
        isManualScrubbing,
        isDoorOpen,
        isSwapping,
        motion.enabled,
        motion.speed,
        cassetteCfg.reelSpinSpeed,
    ) {
        if (!motion.enabled) return@LaunchedEffect
        val speedFactor = when {
            isStraining -> 0f
            isManualScrubbing -> 0f
            seekMode == CassetteSeekMode.FF -> 8.4f
            seekMode == CassetteSeekMode.REW -> -8.4f
            uiState.isPlaying && !isDoorOpen && !isSwapping -> cassetteCfg.reelSpinSpeed
            else -> 0f
        }
        if (speedFactor == 0f) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    val degPerSec = 112.5f // 360 / 3.2s = 112.5 deg/sec matching CSS reel-spin
                    leftReelAccumDeg = (leftReelAccumDeg + degPerSec * speedFactor * motion.speed * dt) % 360f
                    rightReelAccumDeg = (rightReelAccumDeg + degPerSec * speedFactor * motion.speed * dt) % 360f
                }
                lastNs = frameNs
            }
        }
    }

    val reelStrainDeg = when (seekMode) {
        CassetteSeekMode.STRAIN_FF -> when (strainShakeTick) {
            1 -> 4.0f
            2 -> -1.1f
            3 -> 2.9f
            else -> 0f
        }
        CassetteSeekMode.STRAIN_REW -> when (strainShakeTick) {
            1 -> -4.0f
            2 -> 1.1f
            3 -> -2.9f
            else -> 0f
        }
        else -> 0f
    }

    // Read only while drawing: a turning reel must not rebuild the whole deck every frame.
    val leftReelAngle = { leftReelAccumDeg + motorKickDeg.value + reelStrainDeg }
    val rightReelAngle = { rightReelAccumDeg + motorKickDeg.value + reelStrainDeg }

    // Smooth shell lift/drag/swap animations
    val shellFollowTxPx by animateFloatAsState(
        targetValue = if (isShellDragging && isDoorOpen) shellTargetTxPx else 0f,
        animationSpec = if (isShellDragging && isDoorOpen && motion.enabled) {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        } else {
            motion.smoothSpringSpec()
        },
        label = "cassetteShellTx",
    )

    val shellLiftDp by animateDpAsState(
        targetValue = when {
            isShellHeld || (isShellDragging && isDoorOpen) -> (-10).dp
            isSeatingResist -> (-3).dp
            else -> 0.dp
        },
        animationSpec = motion.smoothSpringSpec(),
        label = "cassetteShellLift",
    )

    val shellInteractScale by animateFloatAsState(
        targetValue = when {
            isShellHeld || (isShellDragging && isDoorOpen) -> 1.028f
            isSeatingResist -> 1.01f
            else -> 1f
        },
        animationSpec = motion.smoothSpringSpec(),
        label = "cassetteShellInteractScale",
    )

    val doorAngleDeg by animateFloatAsState(
        targetValue = when {
            isDoorDragging -> doorDragAngleDeg
            doorDetentAngleDeg != null -> doorDetentAngleDeg!!
            isDoorOpen -> -56f
            else -> 0f
        },
        animationSpec = if (isDoorDragging || !animateMotion) {
            androidx.compose.animation.core.snap()
        } else if (doorDetentAngleDeg != null) {
            motion.microSpringSpec()
        } else {
            spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "cassetteDoorAngle",
    )

    val headEngageOffsetDp by animateDpAsState(
        targetValue = if ((uiState.isPlaying || isEngagingPlay) && !isDoorOpen && !isSwapping) 0.dp else 10.dp,
        animationSpec = motion.smoothSpringSpec(),
        label = "cassetteHeadOffset",
    )

    // Updated-state references so pointerInput(Unit) NEVER restarts mid-gesture or spins on state changes
    val latestIsPlaying by rememberUpdatedState(uiState.isPlaying)
    val latestIsGatePending by rememberUpdatedState(uiState.isMechanicalGatePending)
    val latestGateToken by rememberUpdatedState(uiState.mechanicalGateToken)
    val latestIsSimRewinding by rememberUpdatedState(isSimulationRewinding)
    val latestPositionMs by rememberUpdatedState(uiState.positionMs)
    val latestDurationMs by rememberUpdatedState(uiState.durationMs)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnCommitMechanical by rememberUpdatedState(onCommitMechanicalPlayback)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    fun signalPlaybackStart() {
        suppressNextMotorSfx = true
        emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
    }

    fun commitCassettePlay(gateToken: Long? = null, respectGateCancellation: Boolean = false) {
        if (!swapCoord.ownsPlayback()) return
        if (respectGateCancellation && !latestIsGatePending) return
        signalPlaybackStart()
        val resolvedToken = gateToken ?: if (latestIsGatePending) latestGateToken else null
        if (resolvedToken != null) {
            latestOnCommitMechanical(resolvedToken)
        } else {
            latestOnTogglePlayPause()
        }
    }

    fun cancelSwapReturnToRest() {
        if (!swapCoord.cancel()) return
        swapJob?.cancel()
        swapJob = null
        isSwapping = false
        isSeatingResist = false
        // A swap may be unlatching or latching the door. Leave it where it is, free to open or close.
        if (doorCoord.isMoving) doorCoord.cancel(isDoorOpen)
        doorDetentAngleDeg = null
        isDoorLatchHighlight = false
        scope.launch {
            if (animateMotion) {
                launch { swapSlideRatio.animateTo(0f, motion.smoothSpringSpec()) }
                launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                launch { swapScale.animateTo(1f, motion.microSpringSpec()) }
                launch { swapTiltDeg.animateTo(0f, motion.smoothSpringSpec()) }
            } else {
                swapSlideRatio.snapTo(0f)
                swapAlpha.snapTo(1f)
                swapScale.snapTo(1f)
                swapTiltDeg.snapTo(0f)
            }
        }
    }

    fun scheduleStopFlash() {
        stopFlashJob?.cancel()
        isStopFlashing = true
        stopFlashJob = scope.launch {
            delay(160L)
            isStopFlashing = false
        }
    }

    fun scheduleSeatPulse() {
        seatJob?.cancel()
        seatJob = scope.launch {
            if (animateMotion) delay(240L)
            isSeatingResist = true
            emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SEAT)
            if (animateMotion) delay(150L)
            isSeatingResist = false
        }
    }

    fun cancelEngagingOrDoorClose(cancelGate: Boolean = true) {
        engagePlayJob?.cancel()
        engagePlayJob = null
        isEngagingPlay = false
        if (cancelGate && latestIsGatePending) {
            swapCoord.dropGate()
        }
    }

    fun startClosedEngageLeadIn(gateToken: Long? = null) {
        if (isDoorOpen || isClosingDoor || isEngagingPlay || latestIsPlaying) return
        if (swapCoord.isSwapping) {
            swapCoord.requestResume(true)
            return
        }
        swapCoord.claimPlayback()
        val fromGate = gateToken != null || latestIsGatePending
        if (!animateMotion) {
            if (!latestIsSimRewinding) {
                commitCassettePlay(gateToken, respectGateCancellation = fromGate)
            }
            return
        }
        engagePlayJob?.cancel()
        isEngagingPlay = true
        engagePlayJob = scope.launch {
            try {
                // Roller & capstan engage lead-in while tape door stays latched
                delay(motion.duration(150).toLong())
                while (latestIsSimRewinding) delay(40L)
                if (!isDoorOpen && !isClosingDoor && !swapCoord.isSwapping && !latestIsPlaying) {
                    commitCassettePlay(gateToken, respectGateCancellation = fromGate)
                }
            } finally {
                isEngagingPlay = false
            }
        }
    }

    fun openDoor() {
        cancelEngagingOrDoorClose()
        cancelSwapReturnToRest()
        if (isDoorOpen && !doorCoord.isMoving) return
        val myGen = doorCoord.requestOpen() ?: return
        doorJob?.cancel()
        isClosingDoor = false
        isDoorLatchHighlight = false
        if (latestIsPlaying) {
            latestOnTogglePlayPause()
        }
        emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_UNLATCH)
        if (!animateMotion) {
            doorDetentAngleDeg = null
            isDoorOpen = true
            doorCoord.finish(myGen)
            return
        }
        doorJob = scope.launch {
            try {
                // Match HTML .is-unlatching (-5deg 90ms) -> full open (-56deg)
                doorDetentAngleDeg = -5f
                delay(motion.duration(90).toLong())
                if (!doorCoord.isCurrent(myGen)) return@launch
                doorDetentAngleDeg = null
                isDoorOpen = true
            } finally {
                if (doorCoord.finish(myGen)) {
                    doorDetentAngleDeg = null
                }
            }
        }
    }

    fun closeDoor(resumeAfter: Boolean, gateToken: Long? = null) {
        // Closing to play keeps the song that is waiting to start; only the lead-in stops.
        engagePlayJob?.cancel()
        engagePlayJob = null
        isEngagingPlay = false
        cancelSwapReturnToRest()
        if (!isDoorOpen && !doorCoord.isMoving) return
        if (!resumeAfter && latestIsGatePending) {
            swapCoord.dropGate()
        }
        if (resumeAfter) swapCoord.claimPlayback()
        val myGen = doorCoord.requestClose(resumeAfter) ?: return
        doorJob?.cancel()
        val shouldCommitGate = resumeAfter && (gateToken != null || latestIsGatePending)
        if (!animateMotion) {
            emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
            doorDetentAngleDeg = null
            isDoorLatchHighlight = false
            isClosingDoor = false
            isDoorOpen = false
            doorCoord.finish(myGen)
            if (resumeAfter && !latestIsPlaying && !latestIsSimRewinding) {
                commitCassettePlay(gateToken, respectGateCancellation = shouldCommitGate)
            }
            return
        }
        isClosingDoor = true
        doorJob = scope.launch {
            try {
                // Match HTML 3-stage close: closing-resist (-7deg 210ms) -> latch-click (+1deg 110ms) -> latched (0deg)
                doorDetentAngleDeg = -7f
                delay(motion.duration(210).toLong())
                if (!doorCoord.isCurrent(myGen)) return@launch
                isDoorLatchHighlight = true
                doorDetentAngleDeg = 1f
                emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
                isDoorOpen = false
                delay(motion.duration(110).toLong())
                if (!doorCoord.isCurrent(myGen)) return@launch
                doorDetentAngleDeg = null
                isDoorLatchHighlight = false
                isClosingDoor = false
                if (doorCoord.resumeOnClose) {
                    while (latestIsSimRewinding) delay(40L)
                    if (doorCoord.isCurrent(myGen) && doorCoord.resumeOnClose && !isDoorOpen && !swapCoord.isSwapping && !latestIsPlaying) {
                        commitCassettePlay(gateToken, respectGateCancellation = shouldCommitGate)
                    }
                }
            } finally {
                if (doorCoord.finish(myGen)) {
                    doorDetentAngleDeg = null
                    isDoorLatchHighlight = false
                    isClosingDoor = false
                }
            }
        }
    }

    fun stopDeck() {
        rewindJob?.cancel()
        cancelSwapReturnToRest()
        doorCoord.cancel(isDoorOpen)
        doorJob?.cancel()
        isClosingDoor = false
        doorDetentAngleDeg = null
        isDoorLatchHighlight = false
        cancelEngagingOrDoorClose()
        onStopAndReset()
    }

    fun togglePlaybackWithDeck() {
        if (swapCoord.handlePlayPress()) return
        if (doorCoord.resumeOnClose) {
            doorCoord.cancelPlay()
            swapCoord.dropGate()
            return
        }
        if (isEngagingPlay) {
            cancelEngagingOrDoorClose()
            return
        }
        if (!latestIsPlaying) {
            emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_PLAY)
            if (isDoorOpen || doorCoord.isMoving) {
                closeDoor(resumeAfter = true, gateToken = if (latestIsGatePending) latestGateToken else null)
            } else {
                startClosedEngageLeadIn(gateToken = if (latestIsGatePending) latestGateToken else null)
            }
        } else {
            cancelEngagingOrDoorClose()
            emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
            scheduleStopFlash()
            latestOnTogglePlayPause()
        }
    }

    fun walkmanPlay() {
        if (swapCoord.isSwapping) swapCoord.handlePlayPress(playOnly = true) else togglePlaybackWithDeck()
    }

    // The parent stays mounted when lyrics replace the reel stage.
    val isOpenReel = cassetteCfg.deckLayout == CassetteDeckLayout.OPEN_REEL
    LaunchedEffect(isOpenReel, swapCoord.cancelReelMotion != null, swapCoord.reelSwap,
        uiState.mechanicalGateToken, uiState.isMechanicalGatePending) {
        if (isOpenReel) swapCoord.settleHiddenReel()
    }

    // A visible Open Reel owns its mount, thread and engage sequence.
    var lastObservedTransitionId by remember { mutableStateOf(uiState.trackTransitionEvent.eventId) }
    LaunchedEffect(uiState.mechanicalGateToken, uiState.isMechanicalGatePending, lastObservedTransitionId,
        swapCoord.isSwapping, isEngagingPlay, isClosingDoor, isDoorDragging, cassetteCfg.deckLayout) {
        // The automatic swap owns this gate, including when motion finishes synchronously.
        if (uiState.trackTransitionEvent.eventId != lastObservedTransitionId &&
            uiState.trackTransitionEvent.reason == app.dazzit.player.ui.TrackTransitionReason.AUTO_ADVANCE &&
            cassetteCfg.deckLayout != CassetteDeckLayout.PORTABLE_WALKMAN
        ) return@LaunchedEffect
        if (!isOpenReel &&
            uiState.isMechanicalGatePending && swapCoord.wantsGate(uiState.mechanicalGateToken) &&
            !uiState.isPlaying &&
            !swapCoord.isSwapping &&
            !isClosingDoor &&
            !isEngagingPlay &&
            !isDoorDragging
        ) {
            if (isDoorOpen) {
                closeDoor(resumeAfter = true, gateToken = uiState.mechanicalGateToken)
            } else {
                startClosedEngageLeadIn(gateToken = uiState.mechanicalGateToken)
            }
        }
    }

    suspend fun latchSwapDoor() {
        val closing = doorCoord.requestClose() ?: return
        delay(motion.duration(90).toLong())
        doorDetentAngleDeg = -7f
        delay(motion.duration(210).toLong())
        isDoorLatchHighlight = true
        doorDetentAngleDeg = 1f
        emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
        isDoorOpen = false
        delay(motion.duration(110).toLong())
        doorDetentAngleDeg = null
        isDoorLatchHighlight = false
        doorCoord.finish(closing)
    }

    fun swapCassette(dir: Int, fromSwipe: Boolean = false, callSkipCallback: Boolean = true) {
        if (callSkipCallback && swapCoord.staysPut(dir)) return
        val playRequested = isEngagingPlay || !callSkipCallback || doorCoord.resumeOnClose
        cancelEngagingOrDoorClose(cancelGate = false)
        doorJob?.cancel()
        doorCoord.cancel(isDoorOpen)
        doorDetentAngleDeg = null
        isDoorLatchHighlight = false
        isClosingDoor = false
        val start = swapCoord.requestSwap(
            dir = dir,
            currentlyPlaying = latestIsPlaying,
            playRequested = playRequested,
            callSkipCallback = callSkipCallback,
            fromSwipe = fromSwipe,
        )
        swapJob?.cancel()
        isSwapping = true
        isShellHeld = false
        isShellDragging = false
        shellTargetTxPx = 0f
        if (start.shouldPauseAudioNow) {
            swapCoord.pauseForSwap(latestOnTogglePlayPause)
        }

        if (!animateMotion) {
            try {
                if (!start.cancelOnly) {
                    if (!isDoorOpen) {
                        emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_UNLATCH)
                        isDoorOpen = true
                    }
                    emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SLIDE)
                    swapCoord.applyPendingSkips(start.generation)
                    emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SEAT)
                }
                if (!(fromSwipe && !swapCoord.resumeAfterSwap)) {
                    emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
                    isDoorOpen = false
                    if (swapCoord.resumeAfterSwap && !latestIsSimRewinding) {
                        swapCoord.commit(start.generation, ::signalPlaybackStart)
                    }
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    isSeatingResist = false
                    isDoorLatchHighlight = false
                    isSwapping = false
                }
            }
            return
        }

        swapJob = scope.launch {
            try {
                if (start.cancelOnly) {
                    val rSlide = launch { swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.32f)) }
                    val rAlpha = launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                    val rTilt = launch { swapTiltDeg.animateTo(0f, motion.smoothSpringSpec()) }
                    val rScale = launch { swapScale.animateTo(1f, motion.microSpringSpec()) }
                    rSlide.join()
                    rAlpha.join()
                    rTilt.join()
                    rScale.join()
                    if (!swapCoord.isCurrent(start.generation)) return@launch
                    // Close up after next then previous even when paused. Only a swipe leaves it open.
                    if (!fromSwipe || swapCoord.resumeAfterSwap) {
                        if (isDoorOpen) latchSwapDoor()
                        while (latestIsSimRewinding) delay(40L)
                        if (swapCoord.isCurrent(start.generation) && !isDoorOpen) {
                            swapCoord.commit(start.generation, ::signalPlaybackStart)
                        }
                    }
                    return@launch
                }

                if (!start.wasAlreadySwapping && !isDoorOpen) {
                    emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_UNLATCH)
                    doorDetentAngleDeg = -5f
                    delay(motion.duration(90).toLong())
                    doorDetentAngleDeg = null
                    isDoorOpen = true
                    delay(motion.duration(220).toLong())
                } else if (!isDoorOpen) {
                    doorDetentAngleDeg = null
                    isDoorOpen = true
                }

                if (!start.wasAlreadySwapping) {
                    if (!fromSwipe) {
                        emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_TUG)
                        swapScale.animateTo(1.032f, motion.microSpringSpec())
                        delay(motion.duration(40).toLong())
                    } else {
                        swapScale.snapTo(1.032f)
                    }
                }

                emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SLIDE)
                val outTarget = if (start.dir > 0) -1.22f else 1.22f
                val outTilt = if (start.dir > 0) -3f else 3f
                val exitJob = launch {
                    swapSlideRatio.animateTo(outTarget, motion.smoothSpringSpec())
                }
                val alphaOutJob = launch {
                    swapAlpha.animateTo(0f, motion.microSpringSpec())
                }
                val tiltOutJob = launch {
                    swapTiltDeg.animateTo(outTilt, motion.smoothSpringSpec())
                }
                exitJob.join()
                alphaOutJob.join()
                tiltOutJob.join()

                if (!swapCoord.isCurrent(start.generation)) return@launch
                swapCoord.applyPendingSkips(start.generation)
                swapSlideRatio.snapTo(if (start.dir > 0) 1.22f else -1.22f)
                swapTiltDeg.snapTo(if (start.dir > 0) 2.4f else -2.4f)
                swapAlpha.snapTo(0f)
                delay(32L)

                emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SLIDE)
                val enterSlideJob = launch {
                    swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.34f))
                }
                val enterAlphaJob = launch {
                    swapAlpha.animateTo(1f, motion.microSpringSpec())
                }
                val enterTiltJob = launch {
                    swapTiltDeg.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.32f))
                }
                val enterScaleJob = launch {
                    swapScale.animateTo(1.015f, motion.smoothSpringSpec())
                }
                enterSlideJob.join()
                enterAlphaJob.join()
                enterTiltJob.join()
                enterScaleJob.join()

                if (!swapCoord.isCurrent(start.generation)) return@launch
                isSeatingResist = true
                emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SEAT)
                swapScale.animateTo(1f, motion.microSpringSpec())
                isSeatingResist = false

                if (fromSwipe && !swapCoord.resumeAfterSwap) {
                    return@launch
                }

                // Full 3-stage mechanical door close & latch BEFORE committing audio playback
                latchSwapDoor()

                if (swapCoord.resumeAfterSwap) {
                    while (latestIsSimRewinding) delay(40L)
                    if (swapCoord.isCurrent(start.generation) && !isDoorOpen) {
                        swapCoord.commit(start.generation, ::signalPlaybackStart)
                    }
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    swapSlideRatio.snapTo(0f)
                    swapAlpha.snapTo(1f)
                    swapScale.snapTo(1f)
                    swapTiltDeg.snapTo(0f)
                    doorDetentAngleDeg = null
                    isSeatingResist = false
                    isDoorLatchHighlight = false
                    isSwapping = false
                }
            }
        }
    }

    // Continuous hold-to-seek coroutine when REW or FF Walkman key is pressed
    LaunchedEffect(heldSeekKeyDir) {
        if (heldSeekKeyDir == 0) {
            seekSpinDir = 0
            return@LaunchedEffect
        }
        val dir = heldSeekKeyDir
        emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_PLAY)
        while (true) {
            val dur = latestDurationMs
            val cur = latestPositionMs
            val nextMs = if (dur > 0L) (cur + dir * 3000L).coerceIn(0L, dur) else 0L
            seekSpinDir = dir
            val stepMode = cassetteSeekModeFor(dir, cur, dur)
            if (stepMode == CassetteSeekMode.FF || stepMode == CassetteSeekMode.REW) {
                if (nextMs != cur) {
                    latestOnSeekTo(nextMs)
                }
                emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
            }
            delay(80L)
        }
    }

    var openReelSwipeReady by remember { mutableStateOf(false) }
    var openReelPlayRequestToken by remember { mutableStateOf(0L) }
    var openReelReady by remember { mutableStateOf(true) }

    fun skipReel(dir: Int, swipe: Boolean) {
        cancelEngagingOrDoorClose(cancelGate = false)
        swapCoord.skipReel(dir, swipe, latestOnTogglePlayPause)
    }

    LaunchedEffect(uiState.trackTransitionEvent.eventId, cassetteCfg.deckLayout) {
        val ev = uiState.trackTransitionEvent
        if (ev.eventId != lastObservedTransitionId) {
            lastObservedTransitionId = ev.eventId
            if (ev.reason == app.dazzit.player.ui.TrackTransitionReason.AUTO_ADVANCE &&
                cassetteCfg.deckLayout != CassetteDeckLayout.OPEN_REEL &&
                cassetteCfg.deckLayout != CassetteDeckLayout.PORTABLE_WALKMAN
            ) {
                swapCassette(1, fromSwipe = false, callSkipCallback = false)
            }
        }
    }

    val adaptiveLayout = LocalDazzitAdaptive.current
    if (cassetteCfg.deckLayout == CassetteDeckLayout.PORTABLE_WALKMAN &&
        adaptiveLayout.isLandscape &&
        !uiState.showLyrics
    ) {
        val fullProgress = if (uiState.durationMs > 0L) {
            (uiState.positionMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
        PortableWalkmanCassetteDeck(
            playRequested = swapCoord.intendedPlaying(uiState.isPlaying || isEngagingPlay || doorCoord.resumeOnClose),
            uiState = uiState,
            cassetteCfg = cassetteCfg,
            leftReelDeg = { leftReelAccumDeg + motorKickDeg.value },
            rightReelDeg = { rightReelAccumDeg + motorKickDeg.value },
            progress = fullProgress,
            isFullscreenLandscape = true,
            onTogglePlayPause = ::walkmanPlay,
            swapping = swapCoord.isSwapping,
            onStopAndReset = ::stopDeck,
            onSkipPrevious = { swapCassette(-1, fromSwipe = false) },
            onSkipNext = { swapCassette(1, fromSwipe = false) },
            onSeekTo = onSeekTo,
            onVolumeChange = onVolumeChange,
            onNavigateSettings = onNavigateSettings,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onToggleLyrics = onToggleLyrics,
            onMinimize = onMinimize,
        )
        return
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalStageHorizontalSwipeGate provides (!isOpenReel || openReelSwipeReady),
    ) {
    AnalogNowPlayingShell(
        immersiveDeck = true,
        immersiveInLandscape = true,
        onStageSwipe = if (isOpenReel) { dir -> skipReel(dir, true) } else null,
        playRequested = swapCoord.intendedPlaying(uiState.isPlaying || isEngagingPlay || doorCoord.resumeOnClose),
        uiState = uiState,
        onOpenAudioFile = onOpenAudioFile,
        onMinimize = onMinimize,
        onNavigateHome = onNavigateHome,
        onNavigateLibrary = onNavigateLibrary,
        onNavigateEq = onNavigateEq,
        onNavigateProbe = onNavigateProbe,
        onNavigateSettings = onNavigateSettings,
        onTogglePlayPause = {
            if (isOpenReel && swapCoord.cancelReelMotion != null && !swapCoord.isSwapping && !uiState.isPlaying && !openReelReady) {
                openReelPlayRequestToken += 1L
            } else {
                togglePlaybackWithDeck()
            }
        },
        onSkipNext = {
            if (isOpenReel) {
                skipReel(1, false)
            } else {
                swapCassette(1, fromSwipe = false)
            }
        },
        onSkipPrevious = {
            if (isOpenReel) {
                skipReel(-1, false)
            } else {
                swapCassette(-1, fromSwipe = false)
            }
        },
        onStopAndReset = ::stopDeck,
        onRestartTrack = onRestartTrack,
        onCyclePlaybackMode = onCyclePlaybackMode,
        onSeekTo = onSeekTo,
        onVolumeChange = onVolumeChange,
        onToggleLyrics = onToggleLyrics,
        onDockIndexChange = onDockIndexChange,
        onPivotSmartDj = onPivotSmartDj,
        onSelectTrack = onSelectTrack,
        onSetSmartDjVoice = onSetSmartDjVoice,
        onSetSmartTransitions = onSetSmartTransitions,
        onLoadLrcFile = onLoadLrcFile,
        onRefreshLyrics = onRefreshLyrics,
        onSearchLyricsWithMetadata = onSearchLyricsWithMetadata,
        onToggleAutoRomanize = onToggleAutoRomanize,
        onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
        onViewLocalMetadata = onViewLocalMetadata,
        onPlayFromUpNext = onPlayFromUpNext,
        onRemoveFromUpNext = onRemoveFromUpNext,
        onMoveUpNext = onMoveUpNext,
        onClearUpNext = onClearUpNext,
        onToggleLikeTrack = onToggleLikeTrack,
        onAddTrackToPlaylist = onAddTrackToPlaylist,
        onCreatePlaylist = onCreatePlaylist,
        onSheetDragDelta = onSheetDragDelta,
        onSheetDragEnd = onSheetDragEnd,
        onSheetDragCancel = onSheetDragCancel,
        onSeekScrubStep = { targetMs, dx ->
            if (!isManualScrubbing) {
                isManualScrubbing = true
                lastManualScrubMs = latestPositionMs
                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_PLAY)
            }
            val prevMs = if (lastManualScrubMs >= 0L) lastManualScrubMs else latestPositionMs
            val deltaSec = (targetMs - prevMs) / 1000f
            lastManualScrubMs = targetMs
            val dir = when {
                dx > 0.5f || deltaSec > 0.01f -> 1
                dx < -0.5f || deltaSec < -0.01f -> -1
                targetMs >= latestDurationMs && latestDurationMs > 0L -> 1
                targetMs <= 0L -> -1
                else -> seekSpinDir
            }
            seekSpinDir = dir
            val mode = cassetteSeekModeFor(dir, targetMs, latestDurationMs)
            if (mode == CassetteSeekMode.FF || mode == CassetteSeekMode.REW) {
                if (abs(deltaSec) > 0.001f) {
                    val degDelta = (deltaSec * 14f).coerceIn(-48f, 48f)
                    leftReelAccumDeg = (leftReelAccumDeg + degDelta) % 360f
                    rightReelAccumDeg = (rightReelAccumDeg + degDelta) % 360f
                }
                emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
            }
        },
        onSeekScrubEnd = {
            if (isManualScrubbing) {
                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
            }
            isManualScrubbing = false
            lastManualScrubMs = -1L
            seekSpinDir = 0
        },
    ) { track, progress, onTapStage ->
        val artSharedMod = app.dazzit.player.ui.components.rememberPlayerArtworkSharedModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = sharedVisibilityScope,
        )
        val overlayZMod = app.dazzit.player.ui.components.rememberPlayerOverlayZModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = sharedVisibilityScope,
            zIndex = 4f,
        )

        val colorScheme = MaterialTheme.colorScheme
        val accent = colorScheme.primary
        val secondary = colorScheme.secondary
        val tertiary = colorScheme.tertiary
        val outline = colorScheme.outline
        val outlineVariant = colorScheme.outlineVariant
        val density = LocalDensity.current

        val strainJitterXDp = when (strainShakeTick) {
            1 -> (-0.85).dp
            2 -> 0.85.dp
            3 -> (-0.6).dp
            else -> 0.dp
        }
        val strainJitterYDp = when (strainShakeTick) {
            1, 3 -> 0.45.dp
            2 -> (-0.4).dp
            else -> 0.dp
        }
        val strainJitterRotDeg = when (strainShakeTick) {
            1 -> 0.20f
            2 -> -0.17f
            3 -> 0.14f
            else -> 0f
        }

        if (isOpenReel) {
            OpenReelDeckStage(
                uiState = uiState,
                progress = progress,
                seekSpinDir = seekSpinDir,
                strainOffsetX = with(density) { strainJitterXDp.toPx() },
                strainOffsetY = with(density) { strainJitterYDp.toPx() },
                strainRotDeg = strainJitterRotDeg,
                swapCoord = swapCoord,
                onSwipe = { skipReel(it, true) },
                onTapStageForInfo = onTapStage,
                onSwipeReadyChanged = { ready -> openReelSwipeReady = ready },
                playRequestToken = openReelPlayRequestToken,
                onReadinessChanged = { ready -> openReelReady = ready },
                onPlaybackReady = {
                    if (latestIsGatePending) {
                        latestOnCommitMechanical(latestGateToken)
                    } else if (!uiState.isPlaying) {
                        togglePlaybackWithDeck()
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            return@AnalogNowPlayingShell
        }

        if (cassetteCfg.deckLayout == CassetteDeckLayout.PORTABLE_WALKMAN) {
            PortableWalkmanCassetteDeck(
                playRequested = swapCoord.intendedPlaying(uiState.isPlaying || isEngagingPlay || doorCoord.resumeOnClose),
                uiState = uiState,
                cassetteCfg = cassetteCfg,
                leftReelDeg = { leftReelAccumDeg + motorKickDeg.value },
                rightReelDeg = { rightReelAccumDeg + motorKickDeg.value },
                progress = progress,
                isFullscreenLandscape = false,
                onTogglePlayPause = ::walkmanPlay,
                swapping = swapCoord.isSwapping,
                onStopAndReset = ::stopDeck,
                onSkipPrevious = { swapCassette(-1, fromSwipe = false) },
                onSkipNext = { swapCassette(1, fromSwipe = false) },
                onSeekTo = onSeekTo,
                onVolumeChange = onVolumeChange,
                onNavigateSettings = onNavigateSettings,
                onNavigateLibrary = onNavigateLibrary,
                onNavigateEq = onNavigateEq,
                onToggleLyrics = onToggleLyrics,
                onMinimize = onMinimize,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )
            return@AnalogNowPlayingShell
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Only the lower 24 dp of the 48 dp key row are painted.
            val keyRowHeight = if (cassetteCfg.showWalkmanKeys) 48.dp else 0.dp
            val keyClearance = keyRowHeight / 2
            val maxSafeDeckW = minOf(
                maxWidth - 4.dp,
                ((maxHeight - maxOf(keyRowHeight, 14.dp)).coerceAtLeast(120.dp)) * (358f / 238f),
            ).coerceAtLeast(180.dp)
            val sizedDeckW = (maxSafeDeckW * cassetteCfg.uiSize.coerceIn(0.50f, 1.0f)).coerceAtLeast(150.dp)
            val maxSafeScale = (maxSafeDeckW / sizedDeckW).coerceIn(1.0f, 1.15f)
            val stageVisualScale = cassetteCfg.uiScale.coerceIn(0.70f, maxSafeScale)
            Column(
                modifier = Modifier
                    .width(sizedDeckW)
                    .graphicsLayer {
                        scaleX = stageVisualScale
                        scaleY = stageVisualScale
                        translationY = -keyClearance.toPx() * stageVisualScale / 2f
                        rotationZ = strainJitterRotDeg
                    }
                    .offset(x = strainJitterXDp, y = strainJitterYDp)
                    .then(
                        immersiveDevice { size ->
                            val deck = Rect(0f, keyClearance.toPx(), size.width, size.height)
                            ImmersiveDevice(deck, { roundedRectOutline(deck, 18.dp.toPx()) })
                        },
                    )
                    .testTag("cassette_deck_stage"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Sony Walkman Top-Edge Flush Mechanical Piano Keys (REW, PLAY, FF, STOP, EJECT)
                if (cassetteCfg.showWalkmanKeys) {
                    Row(
                        modifier = Modifier
                            .zIndex(3f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        WalkmanHoldPianoKey(
                            icon = Icons.Filled.FastRewind,
                            contentDesc = "Rewind",
                            depressed = heldSeekKeyDir < 0 || seekSpinDir < 0,
                            activeTint = accent,
                            visualHeight = 22.dp,
                            tag = "cassette_key_rew",
                            enabled = !isDoorOpen,
                            onPressStart = { heldSeekKeyDir = -1 },
                            onPressEnd = {
                                if (heldSeekKeyDir < 0) {
                                    heldSeekKeyDir = 0
                                    emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        WalkmanTapPianoKey(
                            icon = Icons.Filled.PlayArrow,
                            contentDesc = "Play",
                            depressed = swapCoord.intendedPlaying((uiState.isPlaying || isEngagingPlay) && !isDoorOpen),
                            activeTint = accent,
                            visualHeight = 24.dp,
                            tag = "cassette_key_play",
                            onClick = {
                                if (swapCoord.isSwapping) {
                                    swapCoord.handlePlayPress(playOnly = true)
                                } else if (!doorCoord.resumeOnClose && ((!uiState.isPlaying && !isEngagingPlay) || isDoorOpen)) {
                                    togglePlaybackWithDeck()
                                }
                            },
                            modifier = Modifier.weight(1.35f),
                        )
                        WalkmanHoldPianoKey(
                            icon = Icons.Filled.FastForward,
                            contentDesc = "Fast Forward",
                            depressed = heldSeekKeyDir > 0 || seekSpinDir > 0,
                            activeTint = accent,
                            visualHeight = 22.dp,
                            tag = "cassette_key_ff",
                            enabled = !isDoorOpen,
                            onPressStart = { heldSeekKeyDir = 1 },
                            onPressEnd = {
                                if (heldSeekKeyDir > 0) {
                                    heldSeekKeyDir = 0
                                    emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        WalkmanTapPianoKey(
                            icon = Icons.Filled.Stop,
                            contentDesc = "Stop",
                            depressed = isStopFlashing,
                            activeTint = accent,
                            visualHeight = 22.dp,
                            tag = "cassette_key_stop",
                            onClick = {
                                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                scheduleStopFlash()
                                stopDeck()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        WalkmanTapPianoKey(
                            icon = Icons.Filled.Eject,
                            contentDesc = "Eject cassette door",
                            depressed = isDoorOpen,
                            activeTint = accent,
                            visualHeight = 22.dp,
                            tag = "cassette_key_eject",
                            onClick = {
                                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_EJECT)
                                val wantClose = doorCoord.shouldClose(isDoorOpen)
                                if (wantClose) {
                                    closeDoor(resumeAfter = false)
                                } else {
                                    openDoor()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Outer Deck Envelope (8dp bezel margin around 342x222 recessed bay for -inset-2 hinged door)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(358f / 238f),
                    contentAlignment = Alignment.Center,
                ) {
                    // Recessed Mechanical Cassette Bay (342x222 proportions) — always beneath #cassette-door (zIndex 35f)
                    BoxWithConstraints(
                        modifier = Modifier
                            .zIndex(10f)
                            .fillMaxSize()
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bayWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val swipeSwapThresholdPx = with(density) { 45.dp.toPx() }
                        val spindleClearancePx = with(density) { 22.dp.toPx() }
                        val lockResistMaxPx = with(density) { 7.dp.toPx() }

                        // Recessed Bay Backplate, Drive Spindles & Magnetic Read Head
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colorScheme.surfaceContainerLowest)
                                .softBody(12.dp)
                                .border(1.dp, outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(0.80f)
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // Twin Internal Drive Spindles
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 24.dp, end = 24.dp, top = 18.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    repeat(2) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(colorScheme.surfaceContainer)
                                                .border(1.dp, outlineVariant, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(colorScheme.surfaceContainerHighest)
                                                    .border(1.dp, outline, CircleShape),
                                            )
                                        }
                                    }
                                }

                                // Retractable Magnetic Tape Head & Pinch Rollers
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth(144f / 310f)
                                        .height(28.dp)
                                        .offset(y = headEngageOffsetDp)
                                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                        .background(colorScheme.surfaceContainerHigh)
                                        .border(
                                            1.dp,
                                            outline,
                                            RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
                                        )
                                        .padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceAround,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.surface)
                                            .border(1.dp, outline, CircleShape),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(width = 32.dp, height = 14.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(colorScheme.surfaceContainerHighest)
                                            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(3.dp)),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.surface)
                                            .border(1.dp, outline, CircleShape),
                                    )
                                }
                            }
                        }

                        // Interactive Translucent Type-IV Cassette Shell (matches #cassette-shell at z-index 12)
                        val combinedScale = if (isSwapping) swapScale.value else shellInteractScale
                        Box(
                            modifier = Modifier
                                .zIndex(12f)
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    val touchSlop = viewConfiguration.touchSlop
                                    awaitEachGesture {
                                        // ALWAYS suspend on awaitFirstDown first to prevent any main-thread busy spin!
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (isSwapping || isDoorDragging) return@awaitEachGesture

                                        val doorOpenAtDown = isDoorOpen
                                        val startX = down.position.x
                                        val startY = down.position.y
                                        var lastX = startX
                                        var startPosMs = latestPositionMs
                                        var moved = false
                                        var dxTotal = 0f
                                        var dyTotal = 0f

                                        if (doorOpenAtDown) {
                                            isShellHeld = true
                                            emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_LIFT)
                                        }

                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id }
                                                    ?: event.changes.firstOrNull()
                                                    ?: break

                                                if (!change.pressed) {
                                                    val taken = change.isConsumed
                                                    change.consume()
                                                    isShellHeld = false
                                                    isShellDragging = false
                                                    seekSpinDir = 0

                                                    if (!doorOpenAtDown) {
                                                        val wasLockedPull =
                                                            dyTotal < -with(density) { 12.dp.toPx() } && abs(dyTotal) > abs(dxTotal)
                                                        shellLockedResistYPx = 0f
                                                        if (wasLockedPull) {
                                                            emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LOCKED_RESIST)
                                                        }
                                                    } else if (!taken && abs(dxTotal) > swipeSwapThresholdPx) {
                                                        shellTargetTxPx = 0f
                                                        swapCassette(if (dxTotal < 0f) 1 else -1, fromSwipe = true)
                                                    } else {
                                                        shellTargetTxPx = 0f
                                                        scheduleSeatPulse()
                                                    }
                                                    break
                                                }

                                                dxTotal = change.position.x - startX
                                                dyTotal = change.position.y - startY
                                                val stepDx = change.position.x - lastX
                                                lastX = change.position.x
                                                val dist = hypot(dxTotal, dyTotal)

                                                if (!moved && dist > touchSlop) {
                                                    moved = true
                                                    startPosMs = latestPositionMs
                                                    if (doorOpenAtDown) {
                                                        isShellHeld = false
                                                        isShellDragging = true
                                                    }
                                                }

                                                if (moved) {
                                                    change.consume()
                                                    if (!doorOpenAtDown) {
                                                        if (dyTotal < -with(density) { 10.dp.toPx() } && abs(dyTotal) > abs(dxTotal)) {
                                                            shellLockedResistYPx = (dyTotal * 0.14f).coerceIn(-lockResistMaxPx, 0f)
                                                        } else if (abs(dxTotal) > touchSlop) {
                                                            val dur = latestDurationMs
                                                            if (dur > 0L) {
                                                                val deltaMs = ((dxTotal / (bayWidthPx * 0.72f)) * dur).toLong()
                                                                val nextMs = (startPosMs + deltaMs).coerceIn(0L, dur)
                                                                latestOnSeekTo(nextMs)
                                                                val scrubDir = when {
                                                                    stepDx > 0.5f -> 1
                                                                    stepDx < -0.5f -> -1
                                                                    nextMs >= dur && dxTotal > 0f -> 1
                                                                    nextMs <= 0L && dxTotal < 0f -> -1
                                                                    else -> seekSpinDir
                                                                }
                                                                seekSpinDir = scrubDir
                                                                if (cassetteSeekModeFor(scrubDir, nextMs, dur) in setOf(
                                                                        CassetteSeekMode.FF,
                                                                        CassetteSeekMode.REW,
                                                                    )
                                                                ) {
                                                                    emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                                                                }
                                                            }
                                                        }
                                                    } else {
                                                        val absDx = abs(dxTotal)
                                                        val sgn = if (dxTotal < 0f) -1f else 1f
                                                        shellTargetTxPx = if (absDx <= spindleClearancePx) {
                                                            dxTotal * 0.42f
                                                        } else {
                                                            sgn * (spindleClearancePx * 0.42f + (absDx - spindleClearancePx) * 0.85f)
                                                        }
                                                    }
                                                }
                                            }
                                        } finally {
                                            isShellHeld = false
                                            isShellDragging = false
                                            shellLockedResistYPx = 0f
                                            seekSpinDir = 0
                                        }
                                    }
                                }
                                .graphicsLayer {
                                    translationX = shellFollowTxPx + swapSlideRatio.value * bayWidthPx
                                    translationY = shellLockedResistYPx + with(density) { shellLiftDp.toPx() }
                                    scaleX = combinedScale
                                    scaleY = combinedScale
                                    alpha = swapAlpha.value
                                    cameraDistance = 12f * density.density
                                    when {
                                        isSwapping -> {
                                            rotationZ = swapTiltDeg.value
                                        }
                                        isShellHeld || (isShellDragging && isDoorOpen) -> {
                                            rotationX = 4f
                                            rotationY = (shellFollowTxPx / bayWidthPx * 10f).coerceIn(-4.5f, 4.5f)
                                            rotationZ = (shellFollowTxPx / bayWidthPx * 4f).coerceIn(-2f, 2f)
                                        }
                                        else -> {
                                            rotationZ = shellLockedResistYPx * 0.08f
                                        }
                                    }
                                }
                                .shadow(
                                    elevation = if (isShellHeld || isShellDragging || isDoorOpen) 18.dp else 12.dp,
                                    shape = RoundedCornerShape(12.dp),
                                    clip = false,
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when (cassetteCfg.shellStyle) {
                                        app.dazzit.player.data.CassetteShellStyle.SMOKED_ACRYLIC -> Brush.linearGradient(
                                            0.0f to colorScheme.surfaceContainerHigh,
                                            0.38f to colorScheme.surfaceContainerLow,
                                            1.0f to colorScheme.surfaceContainerLowest,
                                        )
                                        app.dazzit.player.data.CassetteShellStyle.CRYSTAL_CLEAR -> Brush.linearGradient(
                                            0.0f to Color(0xFFD8E4EE).copy(alpha = 0.24f),
                                            0.5f to Color(0xFF9FB4C4).copy(alpha = 0.16f),
                                            1.0f to Color(0xFF7B8FA0).copy(alpha = 0.22f),
                                        )
                                        app.dazzit.player.data.CassetteShellStyle.VINTAGE_CREAM -> Brush.linearGradient(
                                            0.0f to Color(0xFFE7DFCF),
                                            0.5f to Color(0xFFD8CEBC),
                                            1.0f to Color(0xFFC5BAA6),
                                        )
                                        app.dazzit.player.data.CassetteShellStyle.STUDIO_MATTE -> Brush.linearGradient(
                                            0.0f to Color(0xFF23262C),
                                            0.5f to Color(0xFF1A1D22),
                                            1.0f to Color(0xFF121418),
                                        )
                                    },
                                )
                                .mouldedShell(deckLight)
                                .border(
                                    1.dp,
                                    if (cassetteCfg.shellStyle == app.dazzit.player.data.CassetteShellStyle.CRYSTAL_CLEAR) {
                                        Color.White.copy(alpha = 0.45f)
                                    } else {
                                        outline.copy(alpha = 0.28f)
                                    },
                                    RoundedCornerShape(12.dp),
                                )
                                .padding(12.dp)
                                .semantics {
                                    contentDescription = if (isDoorOpen) {
                                        "Cassette cartridge. Drag horizontally to swap track"
                                    } else {
                                        "Cassette tape reels. Drag horizontally to scrub"
                                    }
                                }
                                .testTag("cassette_shell"),
                        ) {
                            // Full-cover album artwork across entire cassette shell when FULL_COVER is chosen
                            if (cassetteCfg.albumCoverMode == app.dazzit.player.data.TapeAlbumCoverMode.FULL_COVER) {
                                StitchTrackArtwork(
                                    uri = track?.uri,
                                    coverUrl = track?.coverUrl.orEmpty(),
                                    contentDescription = null,
                                    maxDimPx = 380,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .alpha((cassetteCfg.windowArtOpacity * 0.72f).coerceIn(0.12f, 0.82f)),
                                )
                                app.dazzit.player.ui.components.ArtworkVideoLayer(
                                    Modifier.clip(RoundedCornerShape(8.dp)),
                                    corner = 8.dp,
                                    opacity = (cassetteCfg.windowArtOpacity * 0.72f).coerceIn(0.12f, 0.82f),
                                )
                            }

                            // 4 Corner Precision Micro-Screws (exact 45 / -12 / 90 / 12 deg slots)
                            if (cassetteCfg.showMicroScrews) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val inset = 2.dp.toPx()
                                    val screwR = 4.5.dp.toPx()
                                    val corners = listOf(
                                        Offset(inset, inset) to 45f,
                                        Offset(size.width - inset, inset) to -12f,
                                        Offset(inset, size.height - inset) to 90f,
                                        Offset(size.width - inset, size.height - inset) to 12f,
                                    )
                                    corners.forEach { (center, angleDeg) ->
                                        drawCircle(colorScheme.surfaceContainerHighest, radius = screwR, center = center)
                                        drawCircle(
                                            color = outline,
                                            radius = screwR,
                                            center = center,
                                            style = Stroke(width = 1.dp.toPx()),
                                        )
                                        rotate(angleDeg, pivot = center) {
                                            drawLine(
                                                color = outline,
                                                start = Offset(center.x - screwR * 0.62f, center.y),
                                                end = Offset(center.x + screwR * 0.62f, center.y),
                                                strokeWidth = 1.dp.toPx(),
                                                cap = StrokeCap.Round,
                                            )
                                        }
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                // Printed Cassette Label Card (pure hardware aesthetic — zero text)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(142f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    colorScheme.surfaceContainerHigh.copy(
                                                        alpha = if (cassetteCfg.albumCoverMode == app.dazzit.player.data.TapeAlbumCoverMode.FULL_COVER) 0.36f else 0.96f,
                                                    ),
                                                    colorScheme.surfaceContainerLow.copy(
                                                        alpha = if (cassetteCfg.albumCoverMode == app.dazzit.player.data.TapeAlbumCoverMode.FULL_COVER) 0.42f else 0.98f,
                                                    ),
                                                ),
                                            ),
                                        )
                                        .border(1.dp, outlineVariant.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                                        .padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    // Top Hardware Accent Stripe (2/3 primary + 1/3 tertiary) & Status LED
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(4.dp)
                                                .clip(CircleShape),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(2f)
                                                    .fillMaxHeight()
                                                    .background(accent),
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                                    .background(tertiary),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(if (uiState.isPlaying && !isDoorOpen) accent else tertiary),
                                        )
                                    }

                                    // Smoked Acrylic Tape Window (Dynamic Spools, Hexagonal Toothed Hubs, 5 Scale Marks, Glare)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        colorScheme.surfaceContainerLowest.copy(alpha = 0.96f),
                                                        colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                                                    ),
                                                ),
                                            )
                                            .border(1.dp, outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(6.dp)),
                                    ) {
                                        val artWindowMod = when (cassetteCfg.albumCoverMode) {
                                            app.dazzit.player.data.TapeAlbumCoverMode.CENTER -> Modifier
                                                .fillMaxWidth(0.46f)
                                                .fillMaxHeight()
                                                .align(Alignment.Center)
                                            app.dazzit.player.data.TapeAlbumCoverMode.WHOLE_REEL,
                                            app.dazzit.player.data.TapeAlbumCoverMode.FULL_COVER,
                                            -> Modifier.fillMaxSize()
                                        }
                                        app.dazzit.player.ui.components.PaintDropletArtworkSplashReveal(
                                            transitionState = sharedCtx?.paintDropletState,
                                            isCircular = false,
                                            cornerRadius = 6.dp,
                                            artworkAlpha = cassetteCfg.windowArtOpacity.coerceIn(0.10f, 1.0f),
                                            modifier = artWindowMod
                                                .onGloballyPositioned { coords ->
                                                    if (coords.size.width > 0 && coords.size.height > 0) {
                                                        sharedCtx?.onPlayerArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                                                    }
                                                }
                                                .then(artSharedMod),
                                        ) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                coverUrl = track?.coverUrl.orEmpty(),
                                                contentDescription = null,
                                                maxDimPx = 320,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            if (cassetteCfg.albumCoverMode != app.dazzit.player.data.TapeAlbumCoverMode.FULL_COVER) {
                                                app.dazzit.player.ui.components.ArtworkVideoLayer(corner = 6.dp)
                                            }
                                        }

                                        Canvas(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .then(overlayZMod),
                                        ) {
                                            drawCassetteTapeWindow(
                                                config = cassetteCfg,
                                                progress = progress,
                                                leftAngle = leftReelAngle(),
                                                rightAngle = rightReelAngle(),
                                                accent = accent,
                                                outline = outline,
                                                outlineVariant = outlineVariant,
                                                textured = deckLight != null,
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(6.dp))

                                // Bottom Trapezoid Tape Head Bridge & Capstan Cutouts (pure hardware — zero text)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp),
                                    contentAlignment = Alignment.BottomCenter,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth(236f / 318f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        colorScheme.surfaceContainerLow,
                                                        colorScheme.surfaceContainerLowest,
                                                    ),
                                                ),
                                            )
                                            .border(
                                                1.dp,
                                                outlineVariant.copy(alpha = 0.8f),
                                                RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
                                            )
                                            .padding(horizontal = 18.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        // Left Guide Pin & Capstan Hole
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(colorScheme.surface)
                                                    .border(1.dp, outline, CircleShape),
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(colorScheme.surfaceContainerLowest)
                                                    .border(1.dp, outlineVariant, CircleShape),
                                            )
                                        }

                                        // Center Magnetic Tape Ribbon & Felt Pressure Pad
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(width = 48.dp, height = 8.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(colorScheme.surfaceContainerHigh)
                                                    .border(1.dp, outlineVariant, RoundedCornerShape(2.dp)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(width = 32.dp, height = 4.dp)
                                                        .clip(CircleShape)
                                                        .background(tertiary.copy(alpha = 0.8f)),
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(width = 64.dp, height = 4.dp)
                                                    .clip(CircleShape)
                                                    .background(outline),
                                            )
                                        }

                                        // Right Capstan Hole & Guide Pin
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(colorScheme.surfaceContainerLowest)
                                                    .border(1.dp, outlineVariant, CircleShape),
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(colorScheme.surface)
                                                    .border(1.dp, outline, CircleShape),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Animated Hinged Bezeled Cassette Door (#cassette-door) — ALWAYS stays on top (zIndex 35f)
                    val doorProgress = (abs(doorAngleDeg) / 56f).coerceIn(0f, 1f)
                    val doorSwipeSlopPx = with(density) { 5.dp.toPx() }
                    Box(
                        modifier = Modifier
                            .zIndex(35f)
                            .fillMaxSize()
                            .graphicsLayer {
                                cameraDistance = 14f * density.density
                                transformOrigin = TransformOrigin(0.5f, 1.0f)
                                rotationX = doorAngleDeg
                                translationY = (doorProgress * 8.dp.toPx()) + (shellLockedResistYPx * 0.35f)
                                alpha = 1f - doorProgress * 0.22f
                            }
                            .shadow(
                                elevation = if (isDoorOpen) 14.dp else 10.dp,
                                shape = RoundedCornerShape(16.dp),
                                clip = false,
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .border(2.dp, outline.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
                            .background(colorScheme.surfaceContainerHigh.copy(alpha = 0.35f))
                            .padding(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // Top Bezel Rail & Mechanical Spring Latch Catch
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 16.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(outline.copy(alpha = 0.6f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 64.dp, height = 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isDoorLatchHighlight) accent
                                            else colorScheme.surfaceContainerHighest,
                                        )
                                        .border(
                                            1.dp,
                                            if (isDoorLatchHighlight || isDoorOpen) accent else outline,
                                            CircleShape,
                                        ),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 16.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(outline.copy(alpha = 0.6f)),
                                )
                            }

                            // Recessed Clear Smoked-Glass Viewing Window Inside Bezel
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colorScheme.surfaceContainerLowest.copy(alpha = 0.10f))
                                    .border(1.dp, outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(8.dp)),
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            0.18f to Color.Transparent,
                                            0.28f to Color.White.copy(alpha = 0.05f),
                                            0.34f to accent.copy(alpha = 0.04f),
                                            0.44f to Color.Transparent,
                                            start = Offset(0f, 0f),
                                            end = Offset(size.width * 0.85f, size.height * 0.45f),
                                        ),
                                    )
                                }
                            }

                            // Bottom Bezel Rail & Hinge Pins
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 1.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 20.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(outline.copy(alpha = 0.8f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 32.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(outlineVariant.copy(alpha = 0.6f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 20.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(outline.copy(alpha = 0.8f)),
                                )
                            }
                        }
                    }

                    // Exact Foreshortened Door Hitbox Overlay (zIndex 36f):
                    // Closed = 100% door area; Open (-56 deg toward bottom hinge) = bottom 56% (cos 56° ≈ 0.56),
                    // leaving the upper 44% exposed cassette bay completely open for tape grab & swipe-to-swap.
                    val latchTapZonePx = with(density) { 44.dp.toPx() }
                    val lockResistDoorMaxPx = with(density) { 7.dp.toPx() }
                    Box(
                        modifier = Modifier
                            .zIndex(36f)
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .fillMaxHeight(if (isDoorOpen) 0.56f else 1.0f)
                            .pointerInput(Unit) {
                                val touchSlop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (isSwapping) return@awaitEachGesture

                                    val startOpen = isDoorOpen
                                    val startX = down.position.x
                                    val startY = down.position.y
                                    val boxWidthPx = size.width.toFloat().coerceAtLeast(1f)
                                    var lastX = startX
                                    var startPosMs = latestPositionMs
                                    var moved = false
                                    var isHorizontalScrub = false
                                    var dxTotal = 0f
                                    var dyTotal = 0f
                                    val baseAngle = if (startOpen) -56f else 0f
                                    doorDragAngleDeg = baseAngle

                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break

                                            if (!change.pressed) {
                                                val taken = change.isConsumed
                                                change.consume()
                                                val wasDoorDragging = isDoorDragging
                                                isDoorDragging = false
                                                shellLockedResistYPx = 0f
                                                seekSpinDir = 0

                                                if (taken) {
                                                    // Android took the touch away, so the door stays as it was.
                                                } else if (!moved) {
                                                    if (startOpen) {
                                                        closeDoor(
                                                            resumeAfter = latestIsGatePending,
                                                            gateToken = if (latestIsGatePending) latestGateToken else null,
                                                        )
                                                    } else if (startY <= latchTapZonePx && !latestIsPlaying) {
                                                        openDoor()
                                                    }
                                                } else if (!isHorizontalScrub) {
                                                    if (!startOpen && latestIsPlaying) {
                                                        emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LOCKED_RESIST)
                                                    } else if (wasDoorDragging && doorDragAngleDeg < -26f) {
                                                        if (!startOpen) openDoor()
                                                    } else if (wasDoorDragging) {
                                                        if (startOpen) {
                                                            closeDoor(
                                                                resumeAfter = latestIsGatePending,
                                                                gateToken = if (latestIsGatePending) latestGateToken else null,
                                                            )
                                                        }
                                                    }
                                                }
                                                break
                                            }

                                            dxTotal = change.position.x - startX
                                            dyTotal = change.position.y - startY
                                            val stepDx = change.position.x - lastX
                                            lastX = change.position.x
                                            val dist = hypot(dxTotal, dyTotal)

                                            if (!moved && dist > maxOf(doorSwipeSlopPx, touchSlop * 0.6f)) {
                                                moved = true
                                                startPosMs = latestPositionMs
                                                if (!startOpen && abs(dxTotal) > abs(dyTotal) * 1.15f) {
                                                    isHorizontalScrub = true
                                                } else if (!startOpen && latestIsPlaying) {
                                                    isDoorDragging = false
                                                } else {
                                                    isDoorDragging = true
                                                }
                                            }

                                            if (moved) {
                                                change.consume()
                                                if (isHorizontalScrub) {
                                                    val dur = latestDurationMs
                                                    if (dur > 0L) {
                                                        val deltaMs = ((dxTotal / (boxWidthPx * 0.72f)) * dur).toLong()
                                                        val nextMs = (startPosMs + deltaMs).coerceIn(0L, dur)
                                                        latestOnSeekTo(nextMs)
                                                        val scrubDir = when {
                                                            stepDx > 0.5f -> 1
                                                            stepDx < -0.5f -> -1
                                                            nextMs >= dur && dxTotal > 0f -> 1
                                                            nextMs <= 0L && dxTotal < 0f -> -1
                                                            else -> seekSpinDir
                                                        }
                                                        seekSpinDir = scrubDir
                                                        if (cassetteSeekModeFor(scrubDir, nextMs, dur) in setOf(
                                                                CassetteSeekMode.FF,
                                                                CassetteSeekMode.REW,
                                                            )
                                                        ) {
                                                            emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                                                        }
                                                    }
                                                } else if (!startOpen && latestIsPlaying) {
                                                    shellLockedResistYPx = (dyTotal * 0.14f).coerceIn(-lockResistDoorMaxPx, lockResistDoorMaxPx)
                                                } else if (isDoorDragging) {
                                                    // Dragging DOWN (dy > 0) opens closed door toward -56°; dragging UP (dy < 0) closes open door toward 0°
                                                    doorDragAngleDeg = (baseAngle - dyTotal * 0.45f).coerceIn(-62f, 2f)
                                                }
                                            }
                                        }
                                    } finally {
                                        isDoorDragging = false
                                        shellLockedResistYPx = 0f
                                        seekSpinDir = 0
                                    }
                                }
                            }
                            .semantics {
                                contentDescription = if (isDoorOpen) "Close cassette door" else "Open cassette door"
                                stateDescription = if (isDoorOpen) "Open" else "Latched"
                                onClick {
                                    val wantClose = doorCoord.shouldClose(isDoorOpen)
                                    if (wantClose) closeDoor(resumeAfter = false) else openDoor()
                                    true
                                }
                            }
                            .testTag("cassette_door_cover"),
                    )
                }

                // Optional Dual LED VU Meter (off by default to strictly match HTML; customizable in Player UI Studio)
                if (cassetteCfg.showVuMeter) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colorScheme.surfaceContainerHigh.copy(alpha = 0.78f))
                            .border(1.dp, outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onTapStage,
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("VU", style = MonoSmStyle, color = accent)
                        Canvas(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp),
                        ) {
                            val segs = 18
                            val gap = 3.dp.toPx()
                            val segW = ((size.width - gap * (segs - 1)) / segs).coerceAtLeast(2f)
                            val activeSegs = when {
                                isStraining -> segs - 1
                                uiState.isPlaying || effectiveSeekDir != 0 -> {
                                    val pulse = abs(sin(Math.toRadians((leftReelAngle() * 2.5).toDouble()))).toFloat()
                                    (8 + (pulse * 8f)).toInt().coerceIn(4, segs)
                                }
                                else -> 2
                            }
                            for (i in 0 until segs) {
                                val lit = i < activeSegs
                                val c = when {
                                    i >= 15 -> colorScheme.error
                                    i >= 11 -> tertiary
                                    else -> secondary
                                }
                                drawRoundRect(
                                    color = if (lit) c else c.copy(alpha = 0.16f),
                                    topLeft = Offset(i * (segW + gap), 0f),
                                    size = Size(segW, size.height),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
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

/**
 * Flush Sony Walkman Top-Edge Mechanical Piano Key (Tap) matching `.walkman-key`.
 * Outer Box preserves a full 48dp accessible touch target while rendering the crisp 22/24dp top-rounded key flush with the deck edge.
 */
@Composable
private fun WalkmanTapPianoKey(
    icon: ImageVector,
    contentDesc: String,
    depressed: Boolean,
    activeTint: Color,
    visualHeight: Dp,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val colorScheme = MaterialTheme.colorScheme
    val keyOffsetY by animateDpAsState(
        targetValue = if (depressed) 6.dp else 0.dp,
        animationSpec = motion.microSpringSpec(),
        label = "keyDepth_$tag",
    )
    val keyShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
    val bgBrush = if (depressed) {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerHigh,
                colorScheme.surfaceContainerLowest,
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerHighest,
                colorScheme.surfaceContainer,
                colorScheme.surfaceContainerLowest,
            ),
        )
    }
    val borderCol = if (depressed) activeTint.copy(alpha = 0.7f) else colorScheme.outline.copy(alpha = 0.7f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .then(immersiveButton())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = contentDesc
                stateDescription = if (depressed) "Depressed" else "Released"
            }
            .testTag(tag),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(visualHeight)
                .offset(y = keyOffsetY)
                .clip(keyShape)
                .background(bgBrush)
                .border(1.dp, borderCol, keyShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (depressed) activeTint else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

/**
 * Flush Sony Walkman Top-Edge Mechanical Piano Key (Press-and-Hold Seek) matching `#wk-rew` / `#wk-ff`.
 */
@Composable
private fun WalkmanHoldPianoKey(
    icon: ImageVector,
    contentDesc: String,
    depressed: Boolean,
    activeTint: Color,
    visualHeight: Dp,
    tag: String,
    enabled: Boolean,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val colorScheme = MaterialTheme.colorScheme
    val keyOffsetY by animateDpAsState(
        targetValue = if (depressed) 6.dp else 0.dp,
        animationSpec = motion.microSpringSpec(),
        label = "holdKeyDepth_$tag",
    )
    val latestEnabled by rememberUpdatedState(enabled)
    val latestStart by rememberUpdatedState(onPressStart)
    val latestEnd by rememberUpdatedState(onPressEnd)
    val keyShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
    val bgBrush = if (depressed) {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerHigh,
                colorScheme.surfaceContainerLowest,
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerHighest,
                colorScheme.surfaceContainer,
                colorScheme.surfaceContainerLowest,
            ),
        )
    }
    val borderCol = if (depressed) activeTint.copy(alpha = 0.7f) else colorScheme.outline.copy(alpha = 0.7f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .then(immersiveButton())
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture
                    down.consume()
                    latestStart()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                        }
                    } finally {
                        latestEnd()
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = contentDesc
                stateDescription = if (depressed) "Seeking" else "Idle"
            }
            .testTag(tag),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(visualHeight)
                .offset(y = keyOffsetY)
                .clip(keyShape)
                .background(bgBrush)
                .border(1.dp, borderCol, keyShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (depressed) activeTint else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

/** What shows through a cassette's window: reels, tape between them, scale marks and glare. Shared with the widgets. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCassetteTapeWindow(
    config: app.dazzit.player.data.CassettePlayerConfig,
    progress: Float,
    leftAngle: Float,
    rightAngle: Float,
    accent: Color,
    outline: Color,
    outlineVariant: Color,
    textured: Boolean,
) {
    val w = size.width
    val h = size.height
    // Subtle top radial cyan bloom matching .cassette-window
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = 0.08f), Color.Transparent),
            center = Offset(w * 0.5f, h * 0.25f),
            radius = w * 0.55f,
        ),
    )

    val leftCenter = Offset(w * 0.22f, h * 0.50f)
    val rightCenter = Offset(w * 0.78f, h * 0.50f)
    val hubR = (h * 0.21f).coerceIn(11.dp.toPx(), 17.dp.toPx())
    val maxSpoolR = (h * 0.45f).coerceAtLeast(hubR + 10.dp.toPx())
    val tapePack = app.dazzit.player.ui.components.computeRealisticTapePackState(progress)

    // True common-tangent connecting ribbon with smooth white -> splice -> oxide transition
    val ribbonCol = when (config.tapeColor) {
        app.dazzit.player.data.TapeMagneticColor.CLASSIC_BROWN -> Color(0xFF6B4226)
        app.dazzit.player.data.TapeMagneticColor.JET_BLACK -> Color(0xFF22252A)
        app.dazzit.player.data.TapeMagneticColor.CHROME_COBALT -> Color(0xFF2E4360)
        app.dazzit.player.data.TapeMagneticColor.METAL_SILVER -> Color(0xFF586472)
    }
    val leaderCol = Color(0xFFEDF3F8).copy(alpha = 0.86f)
    val spliceCol = Color(0xFFD6CFC4).copy(alpha = 0.88f)
    val supplyR = if (tapePack.supplyLeaderOnly || tapePack.supplyPackFraction <= 0.01f) {
        hubR + 1.9.dp.toPx()
    } else {
        hubR + 2.2.dp.toPx() + (maxSpoolR - hubR - 2.2.dp.toPx()).coerceAtLeast(0f) * tapePack.supplyPackFraction.coerceIn(0f, 1f)
    }
    val takeUpR = if (tapePack.takeUpLeaderOnly || tapePack.takeUpPackFraction <= 0.01f) {
        hubR + 1.9.dp.toPx()
    } else {
        hubR + 2.2.dp.toPx() + (maxSpoolR - hubR - 2.2.dp.toPx()).coerceAtLeast(0f) * tapePack.takeUpPackFraction.coerceIn(0f, 1f)
    }
    val (tanStart, tanEnd) = app.dazzit.player.ui.components.computeExternalCommonTangent(
        c1 = leftCenter,
        r1 = supplyR,
        c2 = rightCenter,
        r2 = takeUpR,
        bottomSide = true,
    )
    val leftBlend = tapePack.supplyLeaderBlend
    val rightBlend = tapePack.takeUpLeaderBlend
    val leftEdgeCol = when {
        leftBlend <= 0.01f -> ribbonCol.copy(alpha = 0.88f)
        leftBlend < 0.48f -> androidx.compose.ui.graphics.lerp(ribbonCol, spliceCol, leftBlend / 0.48f)
        else -> androidx.compose.ui.graphics.lerp(spliceCol, leaderCol, (leftBlend - 0.48f) / 0.52f)
    }
    val rightEdgeCol = when {
        rightBlend <= 0.01f -> ribbonCol.copy(alpha = 0.88f)
        rightBlend < 0.48f -> androidx.compose.ui.graphics.lerp(ribbonCol, spliceCol, rightBlend / 0.48f)
        else -> androidx.compose.ui.graphics.lerp(spliceCol, leaderCol, (rightBlend - 0.48f) / 0.52f)
    }
    drawLine(
        brush = Brush.linearGradient(
            0.0f to leftEdgeCol,
            0.38f to ribbonCol.copy(alpha = 0.86f),
            0.62f to ribbonCol.copy(alpha = 0.86f),
            1.0f to rightEdgeCol,
            start = tanStart,
            end = tanEnd,
        ),
        start = tanStart,
        end = tanEnd,
        strokeWidth = 1.65.dp.toPx(),
        cap = StrokeCap.Round,
    )

    drawCustomizedTapeSpoolAndHexHub(
        textureEnabled = textured,
        center = leftCenter,
        hubR = hubR,
        maxSpoolR = maxSpoolR,
        packFraction = tapePack.supplyPackFraction,
        leaderOnly = tapePack.supplyLeaderOnly,
        angleDeg = leftAngle,
        reelFinish = config.reelFinish,
        reelColorMode = config.reelColorMode,
        customReelColorArgb = config.customReelColorArgb,
        albumAccent = accent,
        tapeColor = config.tapeColor,
        outlineColor = outline,
        leaderBlend = tapePack.supplyLeaderBlend,
    )
    drawCustomizedTapeSpoolAndHexHub(
        textureEnabled = textured,
        center = rightCenter,
        hubR = hubR,
        maxSpoolR = maxSpoolR,
        packFraction = tapePack.takeUpPackFraction,
        leaderOnly = tapePack.takeUpLeaderOnly,
        angleDeg = rightAngle,
        reelFinish = config.reelFinish,
        reelColorMode = config.reelColorMode,
        customReelColorArgb = config.customReelColorArgb,
        albumAccent = accent,
        tapeColor = config.tapeColor,
        outlineColor = outline,
        leaderBlend = tapePack.takeUpLeaderBlend,
    )

    // Center 5 Vertical Tape Window Scale Marks (8/12/8/12/8 dp alternating)
    val tickWidth = 3.5.dp.toPx()
    val tickGap = 5.dp.toPx()
    val totalTicksW = 5 * tickWidth + 4 * tickGap
    val startX = (w - totalTicksW) * 0.5f
    val heights = listOf(8.dp.toPx(), 12.dp.toPx(), 8.dp.toPx(), 12.dp.toPx(), 8.dp.toPx())
    heights.forEachIndexed { idx, th ->
        val tx = startX + idx * (tickWidth + tickGap)
        drawRoundRect(
            color = if (idx % 2 == 1) accent.copy(alpha = 0.80f) else outlineVariant,
            topLeft = Offset(tx, (h - th) * 0.5f),
            size = Size(tickWidth, th),
            cornerRadius = CornerRadius(tickWidth * 0.5f, tickWidth * 0.5f),
        )
    }

    // Diagonal 118° Acrylic Glass Reflection Glare
    drawRect(
        brush = Brush.linearGradient(
            0.18f to Color.Transparent,
            0.28f to Color.White.copy(alpha = 0.06f),
            0.34f to accent.copy(alpha = 0.05f),
            0.44f to Color.Transparent,
            start = Offset(0f, 0f),
            end = Offset(w * 0.85f, h * 0.45f),
        ),
    )
}
