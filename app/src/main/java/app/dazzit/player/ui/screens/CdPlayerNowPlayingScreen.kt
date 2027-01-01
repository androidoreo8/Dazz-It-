package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.softBody
import app.dazzit.player.ui.components.rememberDeckLight
import app.dazzit.player.ui.components.deckGrain
import app.dazzit.player.ui.components.Pressing
import app.dazzit.player.ui.components.pressedSurface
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive Portable Discman CD Player UI strictly aligned to CD_Player_a9b339e8.html.
 */
internal enum class CdSeekMode {
    NONE,
    FF,
    REW,
    STRAIN_FF,
    STRAIN_REW,
}

internal fun cdSeekModeFor(dir: Int, positionMs: Long, durationMs: Long): CdSeekMode {
    if (dir == 0) return CdSeekMode.NONE
    val boundaryToleranceMs = 50L
    val atEnd = dir > 0 && durationMs > 0L && positionMs >= (durationMs - boundaryToleranceMs).coerceAtLeast(0L)
    val atStart = dir < 0 && positionMs <= boundaryToleranceMs
    return when {
        atEnd -> CdSeekMode.STRAIN_FF
        atStart -> CdSeekMode.STRAIN_REW
        dir > 0 -> CdSeekMode.FF
        else -> CdSeekMode.REW
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun CdPlayerNowPlayingScreen(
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
    onCommitMechanicalPlayback: (Long?) -> Unit = {},
    onCancelMechanicalPlayback: () -> Unit = {},
) {
    val motion = LocalDazzitMotion.current
    val deepPerf = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val animateMotion = motion.enabled && !deepPerf
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val deckLight = rememberDeckLight(uiState.activeTrack)
    val scope = rememberCoroutineScope()
    val cdCfg = uiState.settings.cdPlayerConfig

    // Discman mechanical state
    var isLidOpen by remember { mutableStateOf(false) }
    var isLidLatchHighlight by remember { mutableStateOf(false) }
    var isSwapping by remember { mutableStateOf(false) }
    var isStopFlashing by remember { mutableStateOf(false) }
    var heldSeekKeyDir by remember { mutableIntStateOf(0) }

    // Lid drag & locked shake state
    var isLidDragging by remember { mutableStateOf(false) }
    var lidDragAngleDeg by remember { mutableFloatStateOf(0f) }
    val lidResistShake = remember { Animatable(0f) }

    // Disc manipulation & swap state
    var isDiscHeld by remember { mutableStateOf(false) }
    var isDiscDragging by remember { mutableStateOf(false) }
    var discTargetTxPx by remember { mutableFloatStateOf(0f) }
    var isSeatingResist by remember { mutableStateOf(false) }

    val swapSlideRatio = remember { Animatable(0f) }
    val swapAlpha = remember { Animatable(1f) }
    val swapScale = remember { Animatable(1f) }
    val swapTiltDeg = remember { Animatable(0f) }

    // Motor spin-up / spin-down coast kick & seek-boundary resistance state
    val motorKickDeg = remember { Animatable(0f) }
    var prevIsPlaying by remember { mutableStateOf(uiState.isPlaying) }
    var suppressNextSpinSfx by remember { mutableStateOf(false) }
    var scrubSeekDir by remember { mutableIntStateOf(0) }
    var lastScrubMs by remember { mutableLongStateOf(-1L) }

    val effectiveSeekDir = if (heldSeekKeyDir != 0) heldSeekKeyDir else scrubSeekDir
    val cdSeekMode = cdSeekModeFor(effectiveSeekDir, uiState.positionMs, uiState.durationMs)
    val isSeekStraining = cdSeekMode == CdSeekMode.STRAIN_FF || cdSeekMode == CdSeekMode.STRAIN_REW

    LaunchedEffect(isSeekStraining) {
        if (isSeekStraining) {
            while (true) {
                emitPlayerSfx(PlayerUiSfx.CD_SEEK_RESIST)
                delay(220L)
            }
        }
    }

    var strainShakeTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(isSeekStraining, motion.enabled) {
        if (isSeekStraining && motion.enabled) {
            while (true) {
                strainShakeTick = (strainShakeTick + 1) % 4
                delay(42L)
            }
        } else {
            strainShakeTick = 0
        }
    }

    val discStrainDeg = when (cdSeekMode) {
        CdSeekMode.STRAIN_FF -> when (strainShakeTick) {
            1 -> 1.9f
            2 -> -0.7f
            3 -> 1.4f
            else -> 0f
        }
        CdSeekMode.STRAIN_REW -> when (strainShakeTick) {
            1 -> -1.9f
            2 -> 0.7f
            3 -> -1.4f
            else -> 0f
        }
        else -> 0f
    }

    // 1.45s per revolution (~248.3 deg/sec) matching CSS cd-spin.
    // When resisting at seek boundary (0:00 or track end), disc HALTS spinning and shudders subtly.
    val spinDegPerSec = when {
        isSeekStraining -> 0f
        cdSeekMode == CdSeekMode.FF -> 1000f
        cdSeekMode == CdSeekMode.REW -> -1000f
        else -> 248.3f
    }
    val baseDiscAngle = rememberContinuousSpinAngle(
        isPlaying = !isSeekStraining && (uiState.isPlaying || cdSeekMode == CdSeekMode.FF || cdSeekMode == CdSeekMode.REW) && !isLidOpen && !isSwapping,
        degreesPerSecond = spinDegPerSec,
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )
    val discAngle = { baseDiscAngle.value + motorKickDeg.value + discStrainDeg }

    // Play optical motor spin-up / spin-down backlash on play state transitions
    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying != prevIsPlaying) {
            val nowPlaying = uiState.isPlaying
            prevIsPlaying = nowPlaying
            if (!suppressNextSpinSfx && !isSwapping) {
                emitPlayerSfx(if (nowPlaying) PlayerUiSfx.CD_SPIN_UP else PlayerUiSfx.CD_SPIN_DOWN)
            }
            suppressNextSpinSfx = false
            if (animateMotion && cdCfg.enableMotorBacklash) {
                val kickSpec = spring<Float>(
                    dampingRatio = 0.78f,
                    stiffness = app.dazzit.player.ui.theme.higSpringStiffness(0.24f, motion.clampedSpeed),
                )
                if (!nowPlaying) {
                    motorKickDeg.animateTo(motorKickDeg.value + 12f, kickSpec)
                } else {
                    motorKickDeg.animateTo(motorKickDeg.value + 13f, kickSpec)
                }
            }
        }
    }

    val latestIsPlaying by rememberUpdatedState(uiState.isPlaying)
    val latestIsGatePending by rememberUpdatedState(uiState.isMechanicalGatePending)
    val latestGateToken by rememberUpdatedState(uiState.mechanicalGateToken)
    val latestPositionMs by rememberUpdatedState(uiState.positionMs)
    val latestDurationMs by rememberUpdatedState(uiState.durationMs)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnCommitMechanical by rememberUpdatedState(onCommitMechanicalPlayback)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    var resistJob by remember { mutableStateOf<Job?>(null) }
    var stopFlashJob by remember { mutableStateOf<Job?>(null) }
    var seatJob by remember { mutableStateOf<Job?>(null) }
    var isEngagingPlay by remember { mutableStateOf(false) }
    val lidCoord = remember { DeckDoorCoordinator(initialOpen = false) }
    val swapCoord = rememberDeckSwapCoordinator(
        uiState, onSkipNext, onSkipPrevious, onTogglePlayPause, onCommitMechanicalPlayback, onCancelMechanicalPlayback,
        playOnDetach = { isEngagingPlay || lidCoord.resumeOnClose },
    )
    var swapJob by remember { mutableStateOf<Job?>(null) }
    var lidJob by remember { mutableStateOf<Job?>(null) }

    fun triggerLockedLidResist() {
        emitPlayerSfx(PlayerUiSfx.CD_LOCKED_RESIST)
        if (animateMotion) {
            resistJob?.cancel()
            resistJob = scope.launch {
                lidResistShake.knock(4f)
            }
        }
    }

    fun cancelSwapReturnToRest() {
        if (!swapCoord.cancel()) return
        swapJob?.cancel()
        swapJob = null
        isSwapping = false
        isSeatingResist = false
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
            if (animateMotion) delay(280L)
            isSeatingResist = true
            emitPlayerSfx(PlayerUiSfx.CD_DISC_SEAT)
            if (animateMotion) delay(140L)
            isSeatingResist = false
        }
    }

    var lidDetentAngleDeg by remember { mutableStateOf<Float?>(null) }
    var isClosingLid by remember { mutableStateOf(false) }
    var engagePlayJob by remember { mutableStateOf<Job?>(null) }

    fun signalPlaybackStart() {
        suppressNextSpinSfx = true
        emitPlayerSfx(PlayerUiSfx.CD_SPIN_UP)
    }

    fun commitCdPlay(gateToken: Long? = null) {
        if (!swapCoord.ownsPlayback()) return
        signalPlaybackStart()
        val resolvedToken = gateToken ?: if (latestIsGatePending) latestGateToken else null
        if (resolvedToken != null) {
            latestOnCommitMechanical(resolvedToken)
        } else {
            latestOnTogglePlayPause()
        }
    }

    fun cancelEngagingPlay(cancelGate: Boolean = true) {
        engagePlayJob?.cancel()
        engagePlayJob = null
        isEngagingPlay = false
        if (cancelGate && latestIsGatePending) {
            swapCoord.dropGate()
        }
    }

    fun startClosedSpinUpLeadIn(gateToken: Long? = null) {
        if (isLidOpen || isClosingLid || isEngagingPlay || latestIsPlaying) return
        if (swapCoord.isSwapping) {
            swapCoord.requestResume(true)
            return
        }
        swapCoord.claimPlayback()
        if (!animateMotion) {
            commitCdPlay(gateToken)
            return
        }
        engagePlayJob?.cancel()
        isEngagingPlay = true
        engagePlayJob = scope.launch {
            try {
                // Optical laser focus & spindle spin-up lead-in before audio commences
                delay(motion.duration(160).toLong())
                if (!isLidOpen && !isClosingLid && !swapCoord.isSwapping && !latestIsPlaying) {
                    commitCdPlay(gateToken)
                }
            } finally {
                isEngagingPlay = false
            }
        }
    }

    fun openLid(forcePause: Boolean = false) {
        cancelEngagingPlay()
        cancelSwapReturnToRest()
        if (isLidOpen && !lidCoord.isMoving) return
        if (latestIsPlaying && !forcePause) {
            triggerLockedLidResist()
            return
        }
        val myGen = lidCoord.requestOpen() ?: return
        lidJob?.cancel()
        isClosingLid = false
        isLidLatchHighlight = false
        if (latestIsPlaying && forcePause) {
            latestOnTogglePlayPause()
        }
        emitPlayerSfx(PlayerUiSfx.CD_LID_OPEN)
        if (!animateMotion) {
            lidDetentAngleDeg = null
            isLidOpen = true
            lidCoord.finish(myGen)
            return
        }
        lidJob = scope.launch {
            try {
                // Match HTML .is-unlatching (-5deg 85ms) -> full open (-58deg)
                lidDetentAngleDeg = -5f
                delay(motion.duration(85).toLong())
                if (!lidCoord.isCurrent(myGen)) return@launch
                lidDetentAngleDeg = null
                isLidOpen = true
            } finally {
                if (lidCoord.finish(myGen)) {
                    lidDetentAngleDeg = null
                }
            }
        }
    }

    fun closeLid(resumeAfter: Boolean, gateToken: Long? = null) {
        // Closing to play keeps the song that is waiting to start; only the lead-in stops.
        engagePlayJob?.cancel()
        engagePlayJob = null
        isEngagingPlay = false
        cancelSwapReturnToRest()
        if (!isLidOpen && !lidCoord.isMoving) return
        if (!resumeAfter && latestIsGatePending) {
            swapCoord.dropGate()
        }
        if (resumeAfter) swapCoord.claimPlayback()
        val myGen = lidCoord.requestClose(resumeAfter) ?: return
        lidJob?.cancel()
        if (!animateMotion) {
            emitPlayerSfx(PlayerUiSfx.CD_LID_CLOSE)
            lidDetentAngleDeg = null
            isLidLatchHighlight = false
            isClosingLid = false
            isLidOpen = false
            lidCoord.finish(myGen)
            if (resumeAfter && !latestIsPlaying) {
                commitCdPlay(gateToken)
            }
            return
        }
        isClosingLid = true
        lidJob = scope.launch {
            try {
                // Match HTML closing-resist (-7deg 190ms) -> latch-click (+1deg 110ms) -> latched (0deg) + focus lock
                lidDetentAngleDeg = -7f
                delay(motion.duration(190).toLong())
                if (!lidCoord.isCurrent(myGen)) return@launch
                isLidLatchHighlight = true
                lidDetentAngleDeg = 1f
                emitPlayerSfx(PlayerUiSfx.CD_LID_CLOSE)
                isLidOpen = false
                delay(motion.duration(110).toLong())
                if (!lidCoord.isCurrent(myGen)) return@launch
                lidDetentAngleDeg = null
                isLidLatchHighlight = false
                emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
                delay(motion.duration(90).toLong())
                if (!lidCoord.isCurrent(myGen)) return@launch
                isClosingLid = false
                if (lidCoord.resumeOnClose && !latestIsPlaying && !isLidOpen && !swapCoord.isSwapping) {
                    commitCdPlay(gateToken)
                }
            } finally {
                if (lidCoord.finish(myGen)) {
                    lidDetentAngleDeg = null
                    isLidLatchHighlight = false
                    isClosingLid = false
                }
            }
        }
    }

    fun stopDeck() {
        cancelSwapReturnToRest()
        lidCoord.cancel(isLidOpen)
        lidJob?.cancel()
        isClosingLid = false
        lidDetentAngleDeg = null
        isLidLatchHighlight = false
        cancelEngagingPlay()
        onStopAndReset()
    }

    fun togglePlaybackWithDiscman() {
        if (swapCoord.handlePlayPress()) return
        if (lidCoord.resumeOnClose) {
            lidCoord.cancelPlay()
            swapCoord.dropGate()
            return
        }
        if (isEngagingPlay) {
            cancelEngagingPlay()
            return
        }
        if (!latestIsPlaying) {
            emitPlayerSfx(PlayerUiSfx.CD_KEY_PLAY)
            if (isLidOpen || lidCoord.isMoving) {
                closeLid(resumeAfter = true, gateToken = if (latestIsGatePending) latestGateToken else null)
            } else {
                startClosedSpinUpLeadIn(gateToken = if (latestIsGatePending) latestGateToken else null)
            }
        } else {
            cancelEngagingPlay()
            emitPlayerSfx(PlayerUiSfx.CD_KEY_STOP)
            scheduleStopFlash()
            latestOnTogglePlayPause()
        }
    }

    // Complete externally staged mechanical gate (Home/Library/Miniplayer/Queue) via lid latch + spin-up
    var lastObservedTransitionId by remember { mutableStateOf(uiState.trackTransitionEvent.eventId) }
    LaunchedEffect(uiState.mechanicalGateToken, uiState.isMechanicalGatePending, lastObservedTransitionId,
        swapCoord.isSwapping, isEngagingPlay, isClosingLid, isLidDragging) {
        // The automatic swap owns this gate, including when motion finishes synchronously.
        if (uiState.trackTransitionEvent.eventId != lastObservedTransitionId &&
            uiState.trackTransitionEvent.reason == app.dazzit.player.ui.TrackTransitionReason.AUTO_ADVANCE
        ) return@LaunchedEffect
        if (uiState.isMechanicalGatePending && swapCoord.wantsGate(uiState.mechanicalGateToken) &&
            !uiState.isPlaying &&
            !swapCoord.isSwapping &&
            !isClosingLid &&
            !isEngagingPlay &&
            !isLidDragging
        ) {
            if (isLidOpen) {
                closeLid(resumeAfter = true, gateToken = uiState.mechanicalGateToken)
            } else {
                startClosedSpinUpLeadIn(gateToken = uiState.mechanicalGateToken)
            }
        }
    }

    fun swapCdDisc(dir: Int, fromSwipe: Boolean = false, callSkipCallback: Boolean = true) {
        if (callSkipCallback && swapCoord.staysPut(dir)) return
        val playRequested = isEngagingPlay || !callSkipCallback || lidCoord.resumeOnClose
        cancelEngagingPlay(cancelGate = false)
        lidJob?.cancel()
        lidCoord.cancel(isLidOpen)
        lidDetentAngleDeg = null
        isLidLatchHighlight = false
        isClosingLid = false
        val start = swapCoord.requestSwap(
            dir = dir,
            currentlyPlaying = latestIsPlaying,
            playRequested = playRequested,
            callSkipCallback = callSkipCallback,
            fromSwipe = fromSwipe,
        )
        swapJob?.cancel()
        isSwapping = true
        isDiscHeld = false
        isDiscDragging = false
        discTargetTxPx = 0f
        if (start.shouldPauseAudioNow) {
            swapCoord.pauseForSwap(latestOnTogglePlayPause)
        }

        if (!animateMotion) {
            try {
                if (!start.cancelOnly) {
                    if (!isLidOpen) {
                        emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                        emitPlayerSfx(PlayerUiSfx.CD_LID_OPEN)
                        isLidOpen = true
                    }
                    emitPlayerSfx(PlayerUiSfx.CD_DISC_SLIDE)
                    swapCoord.applyPendingSkips(start.generation)
                    emitPlayerSfx(PlayerUiSfx.CD_DISC_SEAT)
                }
                if (!(fromSwipe && !swapCoord.resumeAfterSwap)) {
                    emitPlayerSfx(PlayerUiSfx.CD_LID_CLOSE)
                    isLidOpen = false
                    emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
                    if (swapCoord.resumeAfterSwap) {
                        swapCoord.commit(start.generation, ::signalPlaybackStart)
                    }
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    isSeatingResist = false
                    isLidLatchHighlight = false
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
                        if (isLidOpen) {
                            delay(motion.duration(90).toLong())
                            lidDetentAngleDeg = -7f
                            delay(motion.duration(190).toLong())
                            isLidLatchHighlight = true
                            lidDetentAngleDeg = 1f
                            emitPlayerSfx(PlayerUiSfx.CD_LID_CLOSE)
                            isLidOpen = false
                            delay(motion.duration(110).toLong())
                            lidDetentAngleDeg = null
                            isLidLatchHighlight = false
                            emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
                            delay(motion.duration(90).toLong())
                        }
                        if (swapCoord.isCurrent(start.generation) && !isLidOpen) {
                            swapCoord.commit(start.generation, ::signalPlaybackStart)
                        }
                    }
                    return@launch
                }

                if (!start.wasAlreadySwapping && !isLidOpen) {
                    emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                    emitPlayerSfx(PlayerUiSfx.CD_LID_OPEN)
                    lidDetentAngleDeg = -5f
                    delay(motion.duration(85).toLong())
                    lidDetentAngleDeg = null
                    isLidOpen = true
                    delay(motion.duration(220).toLong())
                } else if (!isLidOpen) {
                    lidDetentAngleDeg = null
                    isLidOpen = true
                }
                if (!start.wasAlreadySwapping) {
                    if (!fromSwipe) {
                        emitPlayerSfx(PlayerUiSfx.CD_DISC_TUG)
                        swapScale.animateTo(1.036f, motion.microSpringSpec())
                        delay(motion.duration(30).toLong())
                    } else {
                        swapScale.snapTo(1.036f)
                    }
                }

                emitPlayerSfx(PlayerUiSfx.CD_DISC_SLIDE)
                val outTarget = if (start.dir > 0) -1.25f else 1.25f
                val outTilt = if (start.dir > 0) -6f else 6f
                val exitSlide = launch { swapSlideRatio.animateTo(outTarget, motion.smoothSpringSpec()) }
                val exitAlpha = launch { swapAlpha.animateTo(0f, motion.microSpringSpec()) }
                val exitTilt = launch { swapTiltDeg.animateTo(outTilt, motion.smoothSpringSpec()) }
                exitSlide.join()
                exitAlpha.join()
                exitTilt.join()

                if (!swapCoord.isCurrent(start.generation)) return@launch
                swapCoord.applyPendingSkips(start.generation)
                swapSlideRatio.snapTo(if (start.dir > 0) 1.25f else -1.25f)
                swapTiltDeg.snapTo(if (start.dir > 0) 5f else -5f)
                swapAlpha.snapTo(0f)
                delay(32L)

                emitPlayerSfx(PlayerUiSfx.CD_DISC_SLIDE)
                val enterSlide = launch { swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.36f)) }
                val enterAlpha = launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                val enterTilt = launch { swapTiltDeg.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.34f)) }
                val enterScale = launch { swapScale.animateTo(1.02f, motion.smoothSpringSpec()) }
                enterSlide.join()
                enterAlpha.join()
                enterTilt.join()
                enterScale.join()

                if (!swapCoord.isCurrent(start.generation)) return@launch
                isSeatingResist = true
                emitPlayerSfx(PlayerUiSfx.CD_DISC_SEAT)
                swapScale.animateTo(1f, motion.microSpringSpec())
                isSeatingResist = false

                if (fromSwipe && !swapCoord.resumeAfterSwap) {
                    return@launch
                }

                // Full 3-stage lid closing & latch + laser focus lock BEFORE starting audio playback
                delay(motion.duration(90).toLong())
                lidDetentAngleDeg = -7f
                delay(motion.duration(190).toLong())
                isLidLatchHighlight = true
                lidDetentAngleDeg = 1f
                emitPlayerSfx(PlayerUiSfx.CD_LID_CLOSE)
                isLidOpen = false
                delay(motion.duration(110).toLong())
                lidDetentAngleDeg = null
                isLidLatchHighlight = false
                emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
                delay(motion.duration(90).toLong())
                if (swapCoord.isCurrent(start.generation) && swapCoord.resumeAfterSwap && !isLidOpen) {
                    swapCoord.commit(start.generation, ::signalPlaybackStart)
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    swapSlideRatio.snapTo(0f)
                    swapAlpha.snapTo(1f)
                    swapScale.snapTo(1f)
                    swapTiltDeg.snapTo(0f)
                    lidDetentAngleDeg = null
                    isSeatingResist = false
                    isLidLatchHighlight = false
                    isSwapping = false
                }
            }
        }
    }

    LaunchedEffect(uiState.trackTransitionEvent.eventId) {
        val ev = uiState.trackTransitionEvent
        if (ev.eventId != lastObservedTransitionId) {
            lastObservedTransitionId = ev.eventId
            if (ev.reason == app.dazzit.player.ui.TrackTransitionReason.AUTO_ADVANCE) {
                swapCdDisc(1, fromSwipe = false, callSkipCallback = false)
            }
        }
    }

    // Hold-to-seek coroutine for REW / FF Discman keys
    LaunchedEffect(heldSeekKeyDir) {
        if (heldSeekKeyDir == 0) return@LaunchedEffect
        val dir = heldSeekKeyDir
        emitPlayerSfx(PlayerUiSfx.CD_KEY_PLAY)
        while (true) {
            val dur = latestDurationMs
            val cur = latestPositionMs
            val nextMs = if (dur > 0L) (cur + dir * 3000L).coerceIn(0L, dur) else 0L
            val stepMode = cdSeekModeFor(dir, cur, dur)
            if (stepMode == CdSeekMode.FF || stepMode == CdSeekMode.REW) {
                if (nextMs != cur) {
                    latestOnSeekTo(nextMs)
                }
                emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
            }
            delay(95L)
        }
    }

    AnalogNowPlayingShell(
        immersiveDeck = true,
        immersiveInLandscape = true,
        playRequested = swapCoord.intendedPlaying(uiState.isPlaying || isEngagingPlay || lidCoord.resumeOnClose),
        uiState = uiState,
        onOpenAudioFile = onOpenAudioFile,
        onMinimize = onMinimize,
        onNavigateHome = onNavigateHome,
        onNavigateLibrary = onNavigateLibrary,
        onNavigateEq = onNavigateEq,
        onNavigateProbe = onNavigateProbe,
        onNavigateSettings = onNavigateSettings,
        onTogglePlayPause = { togglePlaybackWithDiscman() },
        onSkipNext = { swapCdDisc(1, fromSwipe = false) },
        onSkipPrevious = { swapCdDisc(-1, fromSwipe = false) },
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
            val prevMs = if (lastScrubMs >= 0L) lastScrubMs else latestPositionMs
            val deltaMs = targetMs - prevMs
            lastScrubMs = targetMs
            val dir = when {
                dx > 0.5f || deltaMs > 10L -> 1
                dx < -0.5f || deltaMs < -10L -> -1
                targetMs >= latestDurationMs && latestDurationMs > 0L -> 1
                targetMs <= 0L -> -1
                else -> scrubSeekDir
            }
            scrubSeekDir = dir
            val mode = cdSeekModeFor(dir, targetMs, latestDurationMs)
            if (mode == CdSeekMode.FF || mode == CdSeekMode.REW) {
                emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
            }
        },
        onSeekScrubEnd = {
            scrubSeekDir = 0
            lastScrubMs = -1L
        },
    ) { track, progress, onTapStage ->
        val artSharedMod = app.dazzit.player.ui.components.rememberPlayerArtworkSharedModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = sharedVisibilityScope,
        )
        val discOverlayZMod = app.dazzit.player.ui.components.rememberPlayerOverlayZModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = sharedVisibilityScope,
            zIndex = 4f,
        )
        val lidOverlayZMod = app.dazzit.player.ui.components.rememberPlayerOverlayZModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = sharedVisibilityScope,
            zIndex = 5f,
        )

        val colorScheme = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val latestOnTapStage by rememberUpdatedState(onTapStage)

        // Bottom-hinged lid swings open forward to -58deg (matches .cd-lid.is-open strictly!)
        val lidAngleDeg by animateFloatAsState(
            targetValue = when {
                isLidDragging -> lidDragAngleDeg
                lidDetentAngleDeg != null -> lidDetentAngleDeg!!
                isLidOpen -> -58f
                else -> 0f
            },
            animationSpec = when {
                isLidDragging || !animateMotion -> androidx.compose.animation.core.snap()
                lidDetentAngleDeg != null -> motion.microSpringSpec()
                else -> spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            },
            label = "cdLidAngle",
        )
        val discFollowTxPx by animateFloatAsState(
            targetValue = if (isDiscDragging && isLidOpen) discTargetTxPx else 0f,
            animationSpec = if (isDiscDragging && isLidOpen && motion.enabled) {
                spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            } else {
                motion.smoothSpringSpec()
            },
            label = "cdDiscFollowTx",
        )
        val discLiftDp by animateDpAsState(
            targetValue = when {
                isDiscHeld || (isDiscDragging && isLidOpen) -> (-10).dp
                isSeatingResist -> (-3).dp
                else -> 0.dp
            },
            animationSpec = motion.smoothSpringSpec(),
            label = "cdDiscLift",
        )
        val discInteractScale by animateFloatAsState(
            targetValue = when {
                isDiscHeld || (isDiscDragging && isLidOpen) -> 1.036f
                isSeatingResist -> 1.01f
                else -> 1f
            },
            animationSpec = motion.smoothSpringSpec(),
            label = "cdDiscInteractScale",
        )
        val animatedLaserProgress by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = motion.tweenSpec(160),
            label = "cdLaserSledPos",
        )

        val strainJitterXPx = with(density) {
            when (strainShakeTick) {
                1 -> (-0.85).dp.toPx()
                2 -> 0.85.dp.toPx()
                3 -> (-0.6).dp.toPx()
                else -> 0f
            }
        }
        val strainJitterYPx = with(density) {
            when (strainShakeTick) {
                1, 3 -> 0.45.dp.toPx()
                2 -> (-0.4).dp.toPx()
                else -> 0f
            }
        }
        val strainJitterRotDeg = when (strainShakeTick) {
            1 -> 0.20f
            2 -> -0.17f
            3 -> 0.14f
            else -> 0f
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp)
                .testTag("cd_discman_stage"),
            contentAlignment = Alignment.Center,
        ) {
            val bottomKeyReservePx = with(density) { if (cdCfg.showDiscmanKeys) 24.dp.toPx() else 8.dp.toPx() }
            val maxSafeDiameterPx = min(
                (constraints.maxWidth.toFloat() - with(density) { 8.dp.toPx() }).coerceAtLeast(160f),
                (constraints.maxHeight.toFloat() - bottomKeyReservePx).coerceAtLeast(160f),
            )
            val maxSafeDiameterDp = with(density) { maxSafeDiameterPx.toDp() }.coerceAtLeast(160.dp)
            val chassisDiameterDp = (maxSafeDiameterDp * cdCfg.uiSize.coerceIn(0.50f, 1.0f)).coerceAtLeast(140.dp)
            val maxSafeScale = (maxSafeDiameterDp / chassisDiameterDp).coerceIn(1.0f, 1.15f)
            val stageVisualScale = cdCfg.uiScale.coerceIn(0.70f, maxSafeScale)
            val discDiameterDp = chassisDiameterDp * (236f / 296f)
            val discDiameterPx = with(density) { discDiameterDp.toPx() }.coerceAtLeast(1f)
            val swipeSwapThresholdPx = with(density) { 45.dp.toPx() }
            val spindleClearancePx = with(density) { 20.dp.toPx() }
            val lidDragSlopPx = with(density) { 5.dp.toPx() }

            // The 40 dp housing is centred in 48 dp keys offset 16 dp below the chassis.
            val keyOverhang = if (cdCfg.showDiscmanKeys) 12.dp else 0.dp
            Box(
                modifier = Modifier
                    .size(chassisDiameterDp)
                    .graphicsLayer {
                        scaleX = stageVisualScale
                        scaleY = stageVisualScale
                        translationX = lidResistShake.value + strainJitterXPx
                        translationY = strainJitterYPx - keyOverhang.toPx() * stageVisualScale / 2f
                        rotationZ = strainJitterRotDeg
                    }
                    .then(
                        immersiveDevice { size ->
                            val round = Rect(0f, 0f, size.width, size.height)
                            // The hinge keys hang below the body.
                            val keys = keyOverhang.toPx()
                            ImmersiveDevice(
                                Rect(0f, 0f, size.width, size.height + keys),
                                { roundedRectOutline(round, round.width / 2f) },
                            )
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Circular Metallic Chassis + Recessed Optical Laser Well
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .shadow(22.dp, CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                0.0f to colorScheme.surfaceContainerHigh,
                                0.6f to colorScheme.surfaceContainerLow,
                                1.0f to colorScheme.surfaceContainerLowest,
                            ),
                        )
                        .softBody(chassisDiameterDp / 2)
                        .border(1.dp, colorScheme.outline.copy(alpha = 0.28f), CircleShape)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Recessed Optical Laser Well (Horizontal Right-Half Rails & Sled + 3-Ball Center Hub)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    0.0f to colorScheme.surfaceContainerLowest,
                                    0.68f to colorScheme.surfaceContainerLow,
                                    1.0f to colorScheme.surfaceContainer,
                                ),
                            )
                            .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val c = Offset(w * 0.5f, h * 0.5f)

                            deckGrain(deckLight, recessed = true)
                            // Horizontal Twin Stainless Laser Guide Rails (RIGHT half: 61%..91% of well width)
                            val railStartX = w * 0.61f
                            val railEndX = w * 0.91f
                            val railHalfSpan = (12.dp.toPx()).coerceAtMost(h * 0.06f)
                            drawLine(
                                color = colorScheme.outline.copy(alpha = 0.6f),
                                start = Offset(railStartX, c.y - railHalfSpan),
                                end = Offset(railEndX, c.y - railHalfSpan),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = colorScheme.outline.copy(alpha = 0.6f),
                                start = Offset(railStartX, c.y + railHalfSpan),
                                end = Offset(railEndX, c.y + railHalfSpan),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )

                            // Animated Rectangular Optical Laser Sled & Lens
                            val sledW = 22.dp.toPx()
                            val sledH = 30.dp.toPx()
                            val sledX = railStartX + (railEndX - railStartX - sledW) * animatedLaserProgress
                            drawRoundRect(
                                color = colorScheme.surfaceContainerHighest,
                                topLeft = Offset(sledX, c.y - sledH * 0.5f),
                                size = Size(sledW, sledH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            )
                            drawRoundRect(
                                color = colorScheme.outline,
                                topLeft = Offset(sledX, c.y - sledH * 0.5f),
                                size = Size(sledW, sledH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                style = Stroke(width = 1.dp.toPx()),
                            )
                            val lensCenter = Offset(sledX + sledW * 0.5f, c.y)
                            if (cdCfg.showLaserBeam) {
                                val beamActive = uiState.isPlaying && !isLidOpen && !isSwapping
                                drawCircle(
                                    color = colorScheme.primary.copy(alpha = if (beamActive) 0.45f else 0.18f),
                                    radius = if (beamActive) 9.dp.toPx() else 6.dp.toPx(),
                                    center = lensCenter,
                                )
                            }
                            drawCircle(
                                color = colorScheme.primary.copy(alpha = 0.9f),
                                radius = 5.5.dp.toPx(),
                                center = lensCenter,
                            )
                            drawCircle(
                                color = colorScheme.onPrimary,
                                radius = 5.5.dp.toPx(),
                                center = lensCenter,
                                style = Stroke(width = 1.dp.toPx()),
                            )

                            // 3-Ball-Bearing Center Spindle Hub (44px outer, 14px inner dot)
                            val hubR = (w * (22f / 268f)).coerceIn(16.dp.toPx(), 23.dp.toPx())
                            drawCircle(colorScheme.surfaceContainerHigh, radius = hubR, center = c)
                            drawCircle(
                                color = colorScheme.outline,
                                radius = hubR,
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                            drawCircle(colorScheme.surfaceContainerLowest, radius = hubR * 0.32f, center = c)
                            drawCircle(
                                color = colorScheme.outlineVariant,
                                radius = hubR * 0.32f,
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }
                    }
                }

                // Interactive 120mm Compact Disc (direct child of chassis so it lifts & slides completely out!)
                val combinedDiscScale = if (isSwapping) swapScale.value else discInteractScale
                Box(
                    modifier = Modifier
                        .zIndex(if (isLidOpen) 2.5f else 1f)
                        .size(discDiameterDp)
                        .pointerInput(Unit) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                // ALWAYS suspend on awaitFirstDown first!
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (isSwapping || !isLidOpen) return@awaitEachGesture

                                val startX = down.position.x
                                val startY = down.position.y
                                var moved = false
                                var dxTotal = 0f

                                isDiscHeld = true
                                emitPlayerSfx(PlayerUiSfx.CD_DISC_LIFT)

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break

                                        if (!change.pressed) {
                                            val taken = change.isConsumed
                                            change.consume()
                                            isDiscHeld = false
                                            isDiscDragging = false
                                            if (!moved && !taken) {
                                                // Match HTML spec: tapping exposed CD while lid is open seats disc & closes lid (paused)
                                                closeLid(resumeAfter = false)
                                            } else if (!taken && abs(dxTotal) > swipeSwapThresholdPx) {
                                                discTargetTxPx = 0f
                                                swapCdDisc(if (dxTotal < 0f) 1 else -1, fromSwipe = true)
                                            } else {
                                                discTargetTxPx = 0f
                                                scheduleSeatPulse()
                                            }
                                            break
                                        }

                                        dxTotal = change.position.x - startX
                                        val dyTotal = change.position.y - startY
                                        if (!moved && hypot(dxTotal, dyTotal) > touchSlop) {
                                            moved = true
                                            isDiscHeld = false
                                            isDiscDragging = true
                                        }
                                        if (moved && abs(dxTotal) >= abs(dyTotal) * 0.7f) {
                                            change.consume()
                                            val absDx = abs(dxTotal)
                                            val sgn = if (dxTotal < 0f) -1f else 1f
                                            discTargetTxPx = if (absDx <= spindleClearancePx) {
                                                dxTotal * 0.42f
                                            } else {
                                                sgn * (spindleClearancePx * 0.42f + (absDx - spindleClearancePx) * 0.85f)
                                            }
                                        }
                                    }
                                } finally {
                                    isDiscHeld = false
                                    isDiscDragging = false
                                }
                            }
                        }
                        .graphicsLayer {
                            translationX = discFollowTxPx + swapSlideRatio.value * discDiameterPx
                            translationY = with(density) { discLiftDp.toPx() }
                            scaleX = combinedDiscScale
                            scaleY = combinedDiscScale
                            alpha = swapAlpha.value
                            cameraDistance = 12f * density.density
                            when {
                                isSwapping -> {
                                    rotationZ = swapTiltDeg.value
                                }
                                isDiscHeld || (isDiscDragging && isLidOpen) -> {
                                    rotationX = 4f
                                    rotationY = (discFollowTxPx / discDiameterPx * 10f).coerceIn(-5f, 5f)
                                    rotationZ = (discFollowTxPx * 0.015f).coerceIn(-2.5f, 2.5f)
                                }
                            }
                        }
                        .shadow(
                            elevation = if (isDiscHeld || isLidOpen) 18.dp else 10.dp,
                            shape = CircleShape,
                            clip = false,
                        )
                        .clip(CircleShape)
                        .testTag("cd_disc_surface"),
                    contentAlignment = Alignment.Center,
                ) {
                    CompactDiscSurfaceContent(
                        track = track,
                        spinAngleDeg = discAngle,
                        fullDiscArtwork = cdCfg.fullDiscArtwork,
                        rainbowSheenIntensity = cdCfg.rainbowSheenIntensity,
                        artworkOpacity = cdCfg.artworkOpacity,
                        artSharedMod = artSharedMod,
                        overlayZMod = discOverlayZMod,
                        paintDropletState = sharedCtx?.paintDropletState,
                        onArtworkBoundsChanged = sharedCtx?.onPlayerArtworkBoundsChanged,
                        fullDiscArtTag = "cd_full_disc_artwork",
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Stationary Horizontal Optical Laser Pickup Beam Overlay (above CD, tracks sled right-of-center)
                if (cdCfg.showLaserBeam && !isLidOpen && !isSwapping) {
                    Canvas(
                        modifier = Modifier
                            .zIndex(1.6f)
                            .fillMaxSize()
                            .padding(14.dp),
                    ) {
                        val w = size.width
                        val h = size.height
                        val beamStartX = w * 0.65f
                        val beamEndX = w * 0.87f
                        val bx = beamStartX + (beamEndX - beamStartX) * animatedLaserProgress
                        val beamCenter = Offset(bx, h * 0.5f)
                        val beamR = if (uiState.isPlaying) 14.dp.toPx() else 9.dp.toPx()
                        val beamGain = if (uiState.isPlaying) 1f else 0.45f
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.00f to Color(0xFFE1FCFF).copy(alpha = 0.92f * beamGain),
                                0.16f to colorScheme.primary.copy(alpha = 0.72f * beamGain),
                                0.42f to colorScheme.primary.copy(alpha = 0.28f * beamGain),
                                0.68f to colorScheme.primary.copy(alpha = 0.08f * beamGain),
                                1.00f to Color.Transparent,
                                center = beamCenter,
                                radius = beamR,
                            ),
                            radius = beamR,
                            center = beamCenter,
                        )
                    }
                }

                // Bottom-Hinged Circular Smoked-Glass Discman Lid + Integrated Hinge Bezel Keys (#cd-lid)
                val lidProgress = (abs(lidAngleDeg) / 58f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .zIndex(if (isLidOpen) 1.8f else 2f)
                        .then(lidOverlayZMod)
                        .fillMaxSize()
                        .graphicsLayer {
                            cameraDistance = 14f * density.density
                            transformOrigin = TransformOrigin(0.5f, 1.0f)
                            rotationX = lidAngleDeg
                            translationY = lidProgress * 10.dp.toPx()
                        },
                ) {
                    // Circular Smoked-Glass Lid Body
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .shadow(
                                elevation = if (isLidOpen) 18.dp else 12.dp,
                                shape = CircleShape,
                                clip = false,
                            )
                            .clip(CircleShape)
                            .background(colorScheme.surfaceContainerHigh.copy(alpha = cdCfg.lidTintAlpha.coerceIn(0.08f, 0.55f)))
                            .border(2.dp, colorScheme.outline.copy(alpha = 0.85f), CircleShape)
                            .then(
                                if (!isLidOpen) {
                                    Modifier.pointerInput(Unit) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            if (isLidOpen) return@awaitEachGesture
                                            val startY = down.position.y
                                            var moved = false
                                            lidDragAngleDeg = 0f

                                            try {
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id }
                                                        ?: event.changes.firstOrNull()
                                                        ?: break

                                                    if (!change.pressed) {
                                                        val taken = change.isConsumed
                                                        change.consume()
                                                        val wasDragging = isLidDragging
                                                        isLidDragging = false
                                                        if (!moved && !taken) {
                                                            if (!latestIsPlaying) {
                                                                emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                                                                openLid()
                                                            }
                                                        } else if (wasDragging && lidDragAngleDeg < -26f) {
                                                            openLid()
                                                        }
                                                        break
                                                    }

                                                    val dy = change.position.y - startY
                                                    if (!moved && abs(dy) > lidDragSlopPx) {
                                                        moved = true
                                                        if (latestIsPlaying) {
                                                            triggerLockedLidResist()
                                                        } else {
                                                            isLidDragging = true
                                                        }
                                                    }
                                                    if (isLidDragging) {
                                                        change.consume()
                                                        // Match HTML spec: dragging UP (dy < 0) peels bottom-hinged lid open toward -58°
                                                        lidDragAngleDeg = (dy * 0.45f).coerceIn(-62f, 2f)
                                                    }
                                                }
                                            } finally {
                                                isLidDragging = false
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .semantics {
                                contentDescription = if (isLidOpen) "Close CD lid" else "Open CD lid"
                                stateDescription = if (isLidOpen) "Open" else "Closed"
                                onClick(label = if (isLidOpen) "Close CD lid" else "Open CD lid") {
                                    if (isLidOpen) {
                                        closeLid(resumeAfter = true)
                                    } else if (latestIsPlaying) {
                                        triggerLockedLidResist()
                                    } else {
                                        emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                                        openLid()
                                    }
                                    true
                                }
                            }
                            .testTag("cd_lid_cover")
                            .padding(16.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // Top Latch Catch Pill (#lid-latch-pin)
                            Box(
                                modifier = Modifier
                                    .size(width = 56.dp, height = 6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isLidLatchHighlight) colorScheme.primary
                                        else colorScheme.surfaceContainerHighest,
                                    )
                                    .border(
                                        1.dp,
                                        if (isLidLatchHighlight || isLidOpen) colorScheme.primary else colorScheme.outline,
                                        CircleShape,
                                    ),
                            )

                            // Circular Smoked Viewing Window with 122° Glass Glare
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.surfaceContainerLowest.copy(alpha = 0.10f))
                                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.65f), CircleShape),
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            0.22f to Color.Transparent,
                                            0.31f to Color.White.copy(alpha = 0.09f),
                                            0.36f to colorScheme.primary.copy(alpha = 0.06f),
                                            0.46f to Color.Transparent,
                                            start = Offset(0f, 0f),
                                            end = Offset(size.width * 0.85f, size.height * 0.55f),
                                        ),
                                    )
                                }
                            }

                            // Bottom Hinge Dashes & Status LED (#cd-status-dot)
                            Row(
                                modifier = Modifier.padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 32.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.outline.copy(alpha = 0.8f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isLidOpen -> colorScheme.tertiary
                                                uiState.isPlaying -> colorScheme.primary
                                                else -> colorScheme.outline
                                            },
                                        ),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 32.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.outline.copy(alpha = 0.8f)),
                                )
                            }
                        }
                    }

                    // Integrated Sony Discman Hinge Bezel Pill Console (-bottom-4 left-9 right-9, tilts with lid!)
                    if (cdCfg.showDiscmanKeys) {
                        Box(
                            modifier = Modifier
                                .zIndex(3f)
                                .align(Alignment.BottomCenter)
                                .offset(y = 16.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Visual dark metallic pill console housing (40dp tall)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .shadow(14.dp, CircleShape, clip = false)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                colorScheme.surfaceContainerHigh,
                                                colorScheme.surfaceContainerLow,
                                                colorScheme.surfaceContainerLowest,
                                            ),
                                        ),
                                    )
                                    .border(1.dp, colorScheme.outline.copy(alpha = 0.35f), CircleShape),
                            )

                            // 4 Flush Metallic Keys (48dp invisible touch target height, 32dp crisp visual caps)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val leftCap = RoundedCornerShape(
                                    topStart = 999.dp,
                                    bottomStart = 999.dp,
                                    topEnd = 4.dp,
                                    bottomEnd = 4.dp,
                                )
                                val innerCap = RoundedCornerShape(4.dp)
                                val rightCap = RoundedCornerShape(
                                    topStart = 4.dp,
                                    bottomStart = 4.dp,
                                    topEnd = 999.dp,
                                    bottomEnd = 999.dp,
                                )

                                CdHoldKey(
                                    icon = Icons.Filled.FastRewind,
                                    label = "REW",
                                    active = heldSeekKeyDir < 0,
                                    enabled = !isLidOpen,
                                    shape = leftCap,
                                    tag = "cd_key_rew",
                                    onShortTap = { swapCdDisc(-1, fromSwipe = false) },
                                    onStart = { heldSeekKeyDir = -1 },
                                    onEnd = {
                                        if (heldSeekKeyDir < 0) {
                                            heldSeekKeyDir = 0
                                            emitPlayerSfx(PlayerUiSfx.CD_KEY_STOP)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                CdTapKey(
                                    icon = Icons.Filled.PlayArrow,
                                    label = "PLAY",
                                    active = swapCoord.intendedPlaying((uiState.isPlaying || isEngagingPlay) && !isLidOpen),
                                    shape = innerCap,
                                    tag = "cd_key_play",
                                    onClick = {
                                        if (swapCoord.isSwapping) {
                                            swapCoord.handlePlayPress(playOnly = true)
                                        } else if (!lidCoord.resumeOnClose && ((!uiState.isPlaying && !isEngagingPlay) || isLidOpen)) {
                                            togglePlaybackWithDiscman()
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                CdHoldKey(
                                    icon = Icons.Filled.FastForward,
                                    label = "FF",
                                    active = heldSeekKeyDir > 0,
                                    enabled = !isLidOpen,
                                    shape = innerCap,
                                    tag = "cd_key_ff",
                                    onShortTap = { swapCdDisc(1, fromSwipe = false) },
                                    onStart = { heldSeekKeyDir = 1 },
                                    onEnd = {
                                        if (heldSeekKeyDir > 0) {
                                            heldSeekKeyDir = 0
                                            emitPlayerSfx(PlayerUiSfx.CD_KEY_STOP)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                CdTapKey(
                                    icon = Icons.Filled.Stop,
                                    label = "STOP",
                                    active = isStopFlashing,
                                    shape = rightCap,
                                    tag = "cd_key_stop",
                                    onClick = {
                                        emitPlayerSfx(PlayerUiSfx.CD_KEY_STOP)
                                        scheduleStopFlash()
                                        stopDeck()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared 120mm Holographic Compact Disc visual surface matching `.cd-surface`, `.cd-rainbow`,
 * `.cd-microgrooves`, and printed inner artwork ring (`124/236`) + clear clamping ring (`64/236`)
 * + hollow center spindle bore (`32/236`). Reused by CD Player, CD Tray, and Player UI Studio.
 */
@Composable
internal fun CompactDiscSurfaceContent(
    track: LibraryTrack?,
    spinAngleDeg: () -> Float = { 0f },
    fullDiscArtwork: Boolean,
    rainbowSheenIntensity: Float,
    artworkOpacity: Float = 1.0f,
    artSharedMod: Modifier = Modifier,
    overlayZMod: Modifier = Modifier,
    paintDropletState: app.dazzit.player.ui.components.PaintDropletTransitionState? = null,
    onArtworkBoundsChanged: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    fullDiscArtTag: String? = null,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val discLight = rememberDeckLight(track)
    val clampedArtAlpha = artworkOpacity.coerceIn(0.10f, 1.0f)
    Box(
        modifier = modifier
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = spinAngleDeg() },
            contentAlignment = Alignment.Center,
        ) {
            if (fullDiscArtwork) {
                app.dazzit.player.ui.components.PaintDropletArtworkSplashReveal(
                    transitionState = paintDropletState,
                    isCircular = true,
                    artworkAlpha = clampedArtAlpha,
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            if (coords.size.width > 0 && coords.size.height > 0) {
                                onArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                            }
                        }
                        .then(artSharedMod),
                ) {
                    StitchTrackArtwork(
                        uri = track?.uri,
                        coverUrl = track?.coverUrl.orEmpty(),
                        contentDescription = track?.title ?: "Full-disc CD artwork",
                        maxDimPx = 640,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (fullDiscArtTag != null) Modifier.testTag(fullDiscArtTag) else Modifier),
                    )
                    app.dazzit.player.ui.components.ArtworkVideoLayer(circle = true)
                }
            }

        // Polycarbonate optical layer, conic rainbow diffraction sheen, concentric microgrooves
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(if (fullDiscArtwork) overlayZMod else Modifier),
        ) {
            drawCompactDiscOptics(
                primary = colorScheme.primary,
                secondary = colorScheme.secondary,
                tertiary = colorScheme.tertiary,
                light = discLight,
                fullDiscArtwork = fullDiscArtwork,
                rainbowSheenIntensity = rainbowSheenIntensity,
            )
        }

        }

        // Printed Artwork Ring Around Inner Hub (124/236 diameter when Full-Disc Artwork is off)
        // Wrapper stays unrotated so live shared-element morph glides cleanly while inner artwork spins.
        if (!fullDiscArtwork) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                val labelDp = maxWidth * (124f / 236f)
                Box(
                    modifier = Modifier
                        .size(labelDp)
                        .clip(CircleShape)
                        .border(1.dp, colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    app.dazzit.player.ui.components.PaintDropletArtworkSplashReveal(
                        transitionState = paintDropletState,
                        isCircular = true,
                        artworkAlpha = clampedArtAlpha,
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coords ->
                                if (coords.size.width > 0 && coords.size.height > 0) {
                                    onArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                                }
                            }
                            .then(artSharedMod),
                    ) {
                        StitchTrackArtwork(
                            uri = track?.uri,
                            coverUrl = track?.coverUrl.orEmpty(),
                            contentDescription = track?.title ?: "CD center label artwork",
                            maxDimPx = 420,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = spinAngleDeg() },
                        )
                        app.dazzit.player.ui.components.ArtworkVideoLayer(Modifier.graphicsLayer { rotationZ = spinAngleDeg() }, circle = true)
                    }
                }
            }
        }

        // Clear Inner Clamping Ring (64/236) & Center Spindle Hole (32/236) — always strictly above artwork!
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(overlayZMod),
            contentAlignment = Alignment.Center,
        ) {
            val clampDp = maxWidth * (64f / 236f)
            val boreDp = maxWidth * (32f / 236f)
            Box(
                modifier = Modifier
                    .size(clampDp)
                    .clip(CircleShape)
                    .background(colorScheme.surfaceContainerLowest.copy(alpha = 0.75f))
                    .border(1.dp, colorScheme.outline.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(boreDp)
                        .clip(CircleShape)
                        .background(colorScheme.surfaceContainerLowest)
                        .border(2.dp, colorScheme.outline, CircleShape),
                )
            }
        }
    }
}

/** Polycarbonate, rainbow and microgrooves of a disc. Shared with the home screen widgets. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCompactDiscOptics(
    primary: Color,
    secondary: Color,
    tertiary: Color,
    light: app.dazzit.player.ui.components.DeckLight?,
    fullDiscArtwork: Boolean,
    rainbowSheenIntensity: Float,
) {
    val c = Offset(size.width * 0.5f, size.height * 0.5f)
    val r = size.minDimension * 0.5f
    val sheen = rainbowSheenIntensity.coerceIn(0f, 1.6f)

    if (!fullDiscArtwork) {
        drawCircle(
            brush = Brush.radialGradient(
                0.000f to Color.Transparent,
                0.170f to Color.Transparent,
                0.175f to Color(0xFFD2E1E8).copy(alpha = 0.18f),
                0.230f to Color(0xFFA0B2BC).copy(alpha = 0.28f),
                0.240f to Color(0xFFEBF4F8).copy(alpha = 0.92f),
                0.550f to Color(0xFFCDDAE1).copy(alpha = 0.95f),
                0.960f to Color(0xFFB6C6CE).copy(alpha = 0.92f),
                0.990f to Color(0xFFF0F8FC).copy(alpha = 0.85f),
                1.000f to Color.Transparent,
                center = c,
                radius = r,
            ),
            radius = r,
            center = c,
        )
    }

    // Conic rainbow diffraction sheen (.cd-rainbow)
    if (sheen > 0.02f) {
        val baseGain = (if (fullDiscArtwork) 0.55f else 1.0f) * sheen
        rotate(20f, pivot = c) {
            drawCircle(
                brush = Brush.sweepGradient(
                    0.00f to primary.copy(alpha = (0.34f * baseGain).coerceIn(0f, 0.55f)),
                    0.106f to secondary.copy(alpha = (0.28f * baseGain).coerceIn(0f, 0.50f)),
                    0.211f to tertiary.copy(alpha = (0.24f * baseGain).coerceIn(0f, 0.45f)),
                    0.306f to Color.White.copy(alpha = (0.42f * baseGain).coerceIn(0f, 0.58f)),
                    0.431f to primary.copy(alpha = (0.16f * baseGain).coerceIn(0f, 0.35f)),
                    0.569f to secondary.copy(alpha = (0.32f * baseGain).coerceIn(0f, 0.50f)),
                    0.689f to tertiary.copy(alpha = (0.24f * baseGain).coerceIn(0f, 0.45f)),
                    0.819f to Color.White.copy(alpha = (0.45f * baseGain).coerceIn(0f, 0.60f)),
                    1.00f to primary.copy(alpha = (0.34f * baseGain).coerceIn(0f, 0.55f)),
                    center = c,
                ),
                radius = r,
                center = c,
            )
        }
    }

    if (light != null) pressedSurface(Pressing.OPTICAL, c, r * 0.53f, r * 0.987f, if (fullDiscArtwork) 0.28f else 1f, sheen, light)
    // Concentric optical microgroove rings (.cd-microgrooves)
    var tr = r * 0.28f
    val step = (3.dp.toPx()).coerceAtLeast(2.2f)
    var idx = 0
    while (tr < r - 2.dp.toPx()) {
        drawCircle(
            color = if (idx % 2 == 0) {
                Color.White.copy(alpha = if (fullDiscArtwork) 0.06f else 0.08f)
            } else {
                Color(0xFF0F1415).copy(alpha = 0.07f)
            },
            radius = tr,
            center = c,
            style = Stroke(width = 0.8.dp.toPx()),
        )
        tr += step
        idx++
    }

    // Crisp polycarbonate rim highlight
    drawCircle(
        color = Color.White.copy(alpha = 0.35f),
        radius = r - 0.5.dp.toPx(),
        center = c,
        style = Stroke(width = 1.dp.toPx()),
    )
}

/**
 * Flush metallic Discman / Hi-Fi Deck tap key matching `.discman-key` / `.deck-key`.
 * Outer Box maintains a full 48dp touch height while rendering the crisp 32dp flush metallic cap.
 */
@Composable
internal fun CdTapKey(
    icon: ImageVector,
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit,
    shape: Shape = RoundedCornerShape(4.dp),
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val accent = colorScheme.primary
    val bgBrush = if (active) {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerLow,
                colorScheme.surfaceContainerLowest,
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerHighest,
                colorScheme.surfaceContainer,
                colorScheme.surfaceContainerLow,
            ),
        )
    }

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
                contentDescription = "CD $label key"
                stateDescription = if (active) "Active" else "Idle"
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .graphicsLayer {
                    if (active) {
                        translationY = 1.5.dp.toPx()
                        scaleX = 0.97f
                        scaleY = 0.97f
                    }
                }
                .clip(shape)
                .background(bgBrush)
                .border(
                    1.dp,
                    if (active) accent.copy(alpha = 0.7f) else colorScheme.outline.copy(alpha = 0.5f),
                    shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) accent else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Flush metallic Discman / Hi-Fi Deck press-and-hold seek key matching `#cd-rew` / `#cd-ff`.
 */
@Composable
internal fun CdHoldKey(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean,
    tag: String,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onShortTap: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(4.dp),
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val accent = colorScheme.primary
    val latestEnabled by rememberUpdatedState(enabled)
    val latestStart by rememberUpdatedState(onStart)
    val latestEnd by rememberUpdatedState(onEnd)
    val latestShortTap by rememberUpdatedState(onShortTap)
    val keyScope = rememberCoroutineScope()

    val bgBrush = if (active) {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerLow,
                colorScheme.surfaceContainerLowest,
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                colorScheme.surfaceContainerHighest,
                colorScheme.surfaceContainer,
                colorScheme.surfaceContainerLow,
            ),
        )
    }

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
                    var taken = true
                    var holdActivated = false
                    val holdJob = keyScope.launch {
                        delay(220L)
                        holdActivated = true
                        latestStart()
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                taken = change.isConsumed
                                change.consume()
                                break
                            }
                        }
                    } finally {
                        holdJob.cancel()
                        if (holdActivated) {
                            latestEnd()
                        } else if (!taken) {
                            latestShortTap?.invoke()
                        }
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "CD $label key"
                stateDescription = if (active) "Seeking" else "Idle"
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .graphicsLayer {
                    if (active) {
                        translationY = 1.5.dp.toPx()
                        scaleX = 0.97f
                        scaleY = 0.97f
                    }
                }
                .clip(shape)
                .background(bgBrush)
                .border(
                    1.dp,
                    if (active) accent.copy(alpha = 0.7f) else colorScheme.outline.copy(alpha = 0.5f),
                    shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) accent else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}
