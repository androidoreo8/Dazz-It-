package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
 * Interactive Hi-Fi Motorized CD Tray Player UI strictly aligned to CD_Player_Tray_c4175409.html.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun CdTrayNowPlayingScreen(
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
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val scope = rememberCoroutineScope()
    val trayCfg = uiState.settings.cdTrayPlayerConfig

    // Motorized tray mechanical state
    var isTrayOpen by remember { mutableStateOf(false) }
    var isTrayMoving by remember { mutableStateOf(false) }
    var isSwapping by remember { mutableStateOf(false) }
    var isStopFlashing by remember { mutableStateOf(false) }
    var heldSeekKeyDir by remember { mutableIntStateOf(0) }
    var trayOpenedLaserPct by remember { mutableFloatStateOf(0f) }

    // Disc manipulation & swap state
    var isDiscHeld by remember { mutableStateOf(false) }
    var isDiscDragging by remember { mutableStateOf(false) }
    var discTargetTxPx by remember { mutableFloatStateOf(0f) }
    var isSeatingResist by remember { mutableStateOf(false) }

    val swapSlideRatio = remember { Animatable(0f) }
    val swapAlpha = remember { Animatable(1f) }
    val swapScale = remember { Animatable(1f) }
    val swapTiltDeg = remember { Animatable(0f) }

    // Motor coast & spin-up kick + seek-boundary resistance state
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

    // 1.45s/rev (~248.3 deg/sec) matching CSS cd-spin.
    // When resisting at seek boundary (0:00 or track end), disc HALTS spinning and shudders subtly.
    val spinDegPerSec = when {
        isSeekStraining -> 0f
        cdSeekMode == CdSeekMode.FF -> 1000f
        cdSeekMode == CdSeekMode.REW -> -1000f
        else -> 248.3f
    }
    val baseDiscAngle = rememberContinuousSpinAngle(
        isPlaying = !isSeekStraining && (uiState.isPlaying || cdSeekMode == CdSeekMode.FF || cdSeekMode == CdSeekMode.REW) && !isTrayOpen && !isTrayMoving && !isSwapping,
        degreesPerSecond = spinDegPerSec,
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )
    val discAngle = baseDiscAngle + motorKickDeg.value + discStrainDeg
    androidx.compose.runtime.SideEffect {
        sharedCtx?.onDiscAngleChanged?.invoke(discAngle)
    }

    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying != prevIsPlaying) {
            val nowPlaying = uiState.isPlaying
            prevIsPlaying = nowPlaying
            if (!suppressNextSpinSfx && !isSwapping) {
                emitPlayerSfx(if (nowPlaying) PlayerUiSfx.CD_SPIN_UP else PlayerUiSfx.CD_SPIN_DOWN)
            }
            suppressNextSpinSfx = false
            if (motion.enabled) {
                if (!nowPlaying) {
                    motorKickDeg.animateTo(motorKickDeg.value + 16f, tween(210, easing = FastOutSlowInEasing))
                    motorKickDeg.animateTo(motorKickDeg.value - 5f, tween(320, easing = FastOutSlowInEasing))
                } else {
                    motorKickDeg.animateTo(motorKickDeg.value - 3f, tween(130, easing = FastOutLinearInEasing))
                    motorKickDeg.animateTo(motorKickDeg.value + 14f, tween(260, easing = FastOutSlowInEasing))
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
    val latestOnCancelMechanical by rememberUpdatedState(onCancelMechanicalPlayback)
    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    var isLaserSeekingAfterClose by remember { mutableStateOf(false) }
    var laserSeekDurationMs by remember { mutableIntStateOf(180) }
    var isEngagingPlay by remember { mutableStateOf(false) }
    var engagePlayJob by remember { mutableStateOf<Job?>(null) }
    val glassResistShake = remember { Animatable(0f) }

    fun commitTrayPlay(gateToken: Long? = null) {
        suppressNextSpinSfx = true
        emitPlayerSfx(PlayerUiSfx.CD_SPIN_UP)
        val resolvedToken = gateToken ?: if (latestIsGatePending) latestGateToken else null
        if (resolvedToken != null) {
            latestOnCommitMechanical(resolvedToken)
        } else {
            latestOnTogglePlayPause()
        }
    }

    fun cancelEngagingPlay() {
        engagePlayJob?.cancel()
        engagePlayJob = null
        isEngagingPlay = false
        if (latestIsGatePending) {
            latestOnCancelMechanical()
        }
    }

    fun startClosedSpinUpLeadIn(gateToken: Long? = null) {
        if (isTrayOpen || isTrayMoving || isSwapping || isEngagingPlay || latestIsPlaying) return
        if (!motion.enabled) {
            commitTrayPlay(gateToken)
            return
        }
        engagePlayJob?.cancel()
        isEngagingPlay = true
        engagePlayJob = scope.launch {
            try {
                // Optical laser lock & spindle spin-up lead-in before audio commences
                delay(motion.duration(180).toLong())
                if (!isTrayOpen && !isTrayMoving && !isSwapping && !latestIsPlaying) {
                    commitTrayPlay(gateToken)
                }
            } finally {
                isEngagingPlay = false
            }
        }
    }

    fun openTray() {
        if (isTrayOpen || isTrayMoving || isSwapping) return
        cancelEngagingPlay()
        val wasPlaying = latestIsPlaying
        trayOpenedLaserPct = if (latestDurationMs > 0L) {
            (latestPositionMs.toFloat() / latestDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        if (wasPlaying) {
            latestOnTogglePlayPause()
        }
        if (!motion.enabled) {
            isTrayOpen = true
            isTrayMoving = false
            emitPlayerSfx(PlayerUiSfx.CD_TRAY_OUT)
            return
        }
        isTrayMoving = true
        scope.launch {
            try {
                // Match CD Tray HTML spec: pause spindle motor & settle backlash (~700ms) first, then slide tray open
                if (wasPlaying) {
                    delay(motion.duration(680).toLong())
                }
                isTrayOpen = true
                emitPlayerSfx(PlayerUiSfx.CD_TRAY_OUT)
                delay(motion.duration(460).toLong())
            } finally {
                isTrayMoving = false
            }
        }
    }

    fun closeTray(resumeAfter: Boolean, gateToken: Long? = null) {
        if (!isTrayOpen || isTrayMoving || isSwapping) return
        if (!resumeAfter && latestIsGatePending) {
            latestOnCancelMechanical()
        }
        isTrayMoving = true
        isTrayOpen = false
        emitPlayerSfx(PlayerUiSfx.CD_TRAY_IN)
        if (!motion.enabled) {
            isTrayMoving = false
            emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
            if (resumeAfter && !latestIsPlaying) {
                commitTrayPlay(gateToken)
            }
            return
        }
        scope.launch {
            try {
                delay(motion.duration(500).toLong())
                isTrayMoving = false
                // Match HTML spec: hold laser at trayOpenedLaserPct until tray docks, then animate radial sled travel
                val targetPct = if (latestDurationMs > 0L) {
                    (latestPositionMs.toFloat() / latestDurationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val deltaPct = abs(targetPct - trayOpenedLaserPct)
                if (deltaPct > 0.005f || resumeAfter) {
                    val seekMs = if (resumeAfter) {
                        (90f + deltaPct * 180f).toInt().coerceIn(90, 270)
                    } else {
                        (240f + deltaPct * 520f).toInt().coerceIn(240, 760)
                    }
                    laserSeekDurationMs = motion.duration(seekMs)
                    isLaserSeekingAfterClose = true
                    emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
                    delay(laserSeekDurationMs.toLong())
                    isLaserSeekingAfterClose = false
                    laserSeekDurationMs = 180
                }
                if (resumeAfter && !latestIsPlaying && !isTrayOpen && !isTrayMoving && !isSwapping) {
                    delay(motion.duration(90).toLong())
                    commitTrayPlay(gateToken)
                }
            } finally {
                isTrayMoving = false
                isLaserSeekingAfterClose = false
                laserSeekDurationMs = 180
            }
        }
    }

    fun togglePlaybackWithTrayDeck() {
        if (isSwapping || isTrayMoving) return
        if (isEngagingPlay) {
            cancelEngagingPlay()
            return
        }
        if (!latestIsPlaying) {
            emitPlayerSfx(PlayerUiSfx.CD_KEY_PLAY)
            if (isTrayOpen) {
                closeTray(resumeAfter = true, gateToken = if (latestIsGatePending) latestGateToken else null)
            } else {
                startClosedSpinUpLeadIn(gateToken = if (latestIsGatePending) latestGateToken else null)
            }
        } else {
            cancelEngagingPlay()
            emitPlayerSfx(PlayerUiSfx.CD_KEY_STOP)
            scope.launch {
                isStopFlashing = true
                delay(160L)
                isStopFlashing = false
            }
            latestOnTogglePlayPause()
        }
    }

    // Complete externally staged mechanical gate (Home/Library/Miniplayer/Queue) after tray retracts & laser locks
    // A queue transition has already selected the next track. Only animate the media.
    var lastMediaId by remember { mutableStateOf(uiState.activeTrack?.id) }
    LaunchedEffect(uiState.activeTrack?.id) {
        val id = uiState.activeTrack?.id ?: return@LaunchedEffect
        val changed = lastMediaId != null && lastMediaId != id
        lastMediaId = id
        if (changed && !isSwapping && motion.enabled) {
            try {
                emitPlayerSfx(PlayerUiSfx.CD_DISC_SLIDE)
                swapSlideRatio.animateTo(-1.25f, tween(260))
                swapSlideRatio.snapTo(1.25f)
                swapSlideRatio.animateTo(0f, tween(320))
                emitPlayerSfx(PlayerUiSfx.CD_DISC_SEAT)
            } finally {
                if (!isSwapping) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    swapSlideRatio.snapTo(0f)
                }
            }
        }
    }

    LaunchedEffect(uiState.mechanicalGateToken, uiState.isMechanicalGatePending) {
        if (uiState.isMechanicalGatePending &&
            !uiState.isPlaying &&
            !isSwapping &&
            !isTrayMoving &&
            !isEngagingPlay
        ) {
            if (isTrayOpen) {
                closeTray(resumeAfter = true, gateToken = uiState.mechanicalGateToken)
            } else {
                startClosedSpinUpLeadIn(gateToken = uiState.mechanicalGateToken)
            }
        }
    }

    fun swapTrayDisc(dir: Int, fromSwipe: Boolean = false) {
        if (isSwapping || isTrayMoving) return
        cancelEngagingPlay()
        isSwapping = true
        isDiscHeld = false
        isDiscDragging = false
        discTargetTxPx = 0f
        val wasPlaying = latestIsPlaying
        if (wasPlaying) {
            latestOnTogglePlayPause()
        }

        if (!motion.enabled) {
            try {
                if (!isTrayOpen) {
                    emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                    emitPlayerSfx(PlayerUiSfx.CD_TRAY_OUT)
                    isTrayOpen = true
                }
                emitPlayerSfx(PlayerUiSfx.CD_DISC_SLIDE)
                if (dir > 0) latestOnSkipNext() else latestOnSkipPrevious()
                emitPlayerSfx(PlayerUiSfx.CD_DISC_SEAT)
                if (!(fromSwipe && !wasPlaying)) {
                    emitPlayerSfx(PlayerUiSfx.CD_TRAY_IN)
                    isTrayOpen = false
                    emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
                    if (wasPlaying) {
                        commitTrayPlay(if (latestIsGatePending) latestGateToken else null)
                    } else if (latestIsGatePending) {
                        latestOnCancelMechanical()
                    }
                } else if (latestIsGatePending) {
                    latestOnCancelMechanical()
                }
            } finally {
                isSeatingResist = false
                isSwapping = false
            }
            return
        }

        scope.launch {
            try {
                if (!isTrayOpen) {
                    trayOpenedLaserPct = if (latestDurationMs > 0L) {
                        (latestPositionMs.toFloat() / latestDurationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    if (wasPlaying) {
                        delay(motion.duration(680).toLong())
                    }
                    emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                    emitPlayerSfx(PlayerUiSfx.CD_TRAY_OUT)
                    isTrayOpen = true
                    delay(motion.duration(440).toLong())
                }
                if (!fromSwipe) {
                    emitPlayerSfx(PlayerUiSfx.CD_DISC_TUG)
                    swapScale.animateTo(1.036f, tween(motion.duration(120), easing = FastOutSlowInEasing))
                    delay(motion.duration(30).toLong())
                } else {
                    swapScale.snapTo(1.036f)
                }

                emitPlayerSfx(PlayerUiSfx.CD_DISC_SLIDE)
                val outTarget = if (dir > 0) -1.25f else 1.25f
                val outTilt = if (dir > 0) -6f else 6f
                val exitSlide = launch { swapSlideRatio.animateTo(outTarget, tween(motion.duration(300), easing = FastOutLinearInEasing)) }
                val exitAlpha = launch { swapAlpha.animateTo(0f, tween(motion.duration(240), easing = FastOutLinearInEasing)) }
                val exitTilt = launch { swapTiltDeg.animateTo(outTilt, tween(motion.duration(260))) }
                exitSlide.join()
                exitAlpha.join()
                exitTilt.join()

                if (dir > 0) latestOnSkipNext() else latestOnSkipPrevious()
                trayOpenedLaserPct = 0.65f
                swapSlideRatio.snapTo(if (dir > 0) 1.25f else -1.25f)
                swapTiltDeg.snapTo(if (dir > 0) 5f else -5f)
                swapAlpha.snapTo(0f)
                delay(32L)

                emitPlayerSfx(PlayerUiSfx.CD_DISC_SLIDE)
                val enterSlide = launch { swapSlideRatio.animateTo(0f, tween(motion.duration(320), easing = FastOutSlowInEasing)) }
                val enterAlpha = launch { swapAlpha.animateTo(1f, tween(motion.duration(220), easing = FastOutSlowInEasing)) }
                val enterTilt = launch { swapTiltDeg.animateTo(0f, tween(motion.duration(300), easing = FastOutSlowInEasing)) }
                val enterScale = launch { swapScale.animateTo(1.02f, tween(motion.duration(300), easing = FastOutSlowInEasing)) }
                enterSlide.join()
                enterAlpha.join()
                enterTilt.join()
                enterScale.join()

                isSeatingResist = true
                emitPlayerSfx(PlayerUiSfx.CD_DISC_SEAT)
                swapScale.animateTo(1f, tween(motion.duration(150), easing = FastOutSlowInEasing))
                isSeatingResist = false

                if (fromSwipe && !wasPlaying) {
                    if (latestIsGatePending) latestOnCancelMechanical()
                    return@launch
                }

                // Full 500ms tray retraction + radial laser sled seek glow BEFORE committing audio
                delay(motion.duration(100).toLong())
                isTrayMoving = true
                emitPlayerSfx(PlayerUiSfx.CD_TRAY_IN)
                isTrayOpen = false
                delay(motion.duration(500).toLong())
                isTrayMoving = false
                laserSeekDurationMs = motion.duration(150)
                isLaserSeekingAfterClose = true
                emitPlayerSfx(PlayerUiSfx.CD_LASER_SEEK)
                delay(laserSeekDurationMs.toLong())
                isLaserSeekingAfterClose = false
                laserSeekDurationMs = 180
                if (wasPlaying && !isTrayOpen) {
                    delay(motion.duration(80).toLong())
                    commitTrayPlay(if (latestIsGatePending) latestGateToken else null)
                } else if (latestIsGatePending) {
                    latestOnCancelMechanical()
                }
            } finally {
                swapSlideRatio.snapTo(0f)
                swapAlpha.snapTo(1f)
                swapScale.snapTo(1f)
                swapTiltDeg.snapTo(0f)
                isTrayMoving = false
                isLaserSeekingAfterClose = false
                laserSeekDurationMs = 180
                isSeatingResist = false
                isSwapping = false
            }
        }
    }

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
        uiState = uiState,
        onOpenAudioFile = onOpenAudioFile,
        onMinimize = onMinimize,
        onNavigateHome = onNavigateHome,
        onNavigateLibrary = onNavigateLibrary,
        onNavigateEq = onNavigateEq,
        onNavigateProbe = onNavigateProbe,
        onNavigateSettings = onNavigateSettings,
        onTogglePlayPause = { togglePlaybackWithTrayDeck() },
        onSkipNext = { swapTrayDisc(1, fromSwipe = false) },
        onSkipPrevious = { swapTrayDisc(-1, fromSwipe = false) },
        onStopAndReset = onStopAndReset,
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
        val glassOverlayZMod = app.dazzit.player.ui.components.rememberPlayerOverlayZModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = sharedVisibilityScope,
            zIndex = 5f,
        )

        val colorScheme = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val latestOnTapStage by rememberUpdatedState(onTapStage)

        val trayOpenProgress by animateFloatAsState(
            targetValue = if (isTrayOpen) 1f else 0f,
            animationSpec = if (motion.enabled) {
                spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessLow)
            } else {
                motion.tweenSpec(1)
            },
            label = "cdTraySlideProgress",
        )
        val discFollowTxPx by animateFloatAsState(
            targetValue = if (isDiscDragging && isTrayOpen) discTargetTxPx else 0f,
            animationSpec = if (isDiscDragging && isTrayOpen && motion.enabled) {
                spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            } else {
                motion.smoothSpringSpec()
            },
            label = "cdTrayDiscFollowTx",
        )
        val discLiftDp by animateDpAsState(
            targetValue = when {
                isDiscHeld || (isDiscDragging && isTrayOpen) -> (-10).dp
                isSeatingResist -> (-3).dp
                else -> 0.dp
            },
            animationSpec = motion.smoothSpringSpec(),
            label = "cdTrayDiscLift",
        )
        val discInteractScale by animateFloatAsState(
            targetValue = when {
                isDiscHeld || (isDiscDragging && isTrayOpen) -> 1.036f
                isSeatingResist -> 1.01f
                else -> 1f
            },
            animationSpec = motion.smoothSpringSpec(),
            label = "cdTrayDiscInteractScale",
        )
        val targetLaserPct = if (isTrayOpen || isTrayMoving) trayOpenedLaserPct else progress.coerceIn(0f, 1f)
        val animatedLaserProgress by animateFloatAsState(
            targetValue = targetLaserPct,
            animationSpec = motion.tweenSpec(laserSeekDurationMs),
            label = "cdTrayLaserSled",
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
                .testTag("cd_tray_deck_stage"),
            contentAlignment = Alignment.Center,
        ) {
            val stageW = constraints.maxWidth.toFloat()
            val stageH = constraints.maxHeight.toFloat()
            val deckKeyReservePx = with(density) { if (trayCfg.showDeckKeys) 24.dp.toPx() else 8.dp.toPx() }
            val maxSafeDeckWPx = min(
                (stageW - with(density) { 8.dp.toPx() }).coerceAtLeast(160f),
                ((stageH - deckKeyReservePx).coerceAtLeast(160f)) * (308f / 296f),
            )
            val maxSafeDeckWDp = with(density) { maxSafeDeckWPx.toDp() }.coerceAtLeast(160.dp)
            val deckWidthDp = (maxSafeDeckWDp * trayCfg.uiSize.coerceIn(0.50f, 1.0f)).coerceAtLeast(140.dp)
            val maxSafeScale = (maxSafeDeckWDp / deckWidthDp).coerceIn(1.0f, 1.15f)
            val stageVisualScale = trayCfg.uiScale.coerceIn(0.70f, maxSafeScale)
            val deckHeightDp = deckWidthDp * (296f / 308f)
            val deckHeightPx = with(density) { deckHeightDp.toPx() }
            val trayExtendPx = deckHeightPx * (245f / 296f)
            // Synchronized camera focus pan keeps the extended tray & disc centered in reach zone
            val chassisPanY = if (trayCfg.autoPanOnTrayOpen) -trayOpenProgress * trayExtendPx * 0.76f else 0f
            val discDiameterDp = deckWidthDp * (236f / 308f)
            val discDiameterPx = with(density) { discDiameterDp.toPx() }.coerceAtLeast(1f)
            val swipeSwapThresholdPx = with(density) { 45.dp.toPx() }
            val spindleClearancePx = with(density) { 20.dp.toPx() }

            // Full-stage panned container so extended tray, disc, and bottom keys remain 100% inside hit-test bounds
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = stageVisualScale
                        scaleY = stageVisualScale
                        translationX = strainJitterXPx
                        translationY = chassisPanY + strainJitterYPx
                        rotationZ = strainJitterRotDeg
                    },
                contentAlignment = Alignment.Center,
            ) {
                // Base Hi-Fi Optical Chassis & Recessed Bay
                Box(
                    modifier = Modifier
                        .size(width = deckWidthDp, height = deckHeightDp)
                        .shadow(22.dp, RoundedCornerShape(16.dp), clip = false)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                0.0f to colorScheme.surfaceContainerHigh,
                                0.65f to colorScheme.surfaceContainerLow,
                                1.0f to colorScheme.surfaceContainerLowest,
                            ),
                        )
                        .border(1.dp, colorScheme.outline.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                ) {
                    // Recessed Optical Well (Left/Right Stainless Tray Rails + Horizontal Right-Half Laser Rails & Sled + Center Hub)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.radialGradient(
                                    0.0f to colorScheme.surfaceContainerLowest,
                                    0.72f to colorScheme.surfaceContainerLow,
                                    1.0f to colorScheme.surfaceContainer,
                                ),
                            ),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val c = Offset(w * 0.5f, h * 0.5f)
                            val railInset = 10.dp.toPx()

                            // Left & Right Vertical Stainless Tray Guide Rails
                            listOf(railInset, w - railInset).forEach { rx ->
                                drawLine(
                                    color = colorScheme.outline.copy(alpha = 0.30f),
                                    start = Offset(rx, 12.dp.toPx()),
                                    end = Offset(rx, h - 12.dp.toPx()),
                                    strokeWidth = 4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }

                            // Horizontal Twin Stainless Laser Guide Rails (RIGHT half: 61%..90% of bay width)
                            val railStartX = w * 0.61f
                            val railEndX = w * 0.90f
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

                            // Animated Optical Laser Sled & Lens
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
                            if (trayCfg.showLaserBeam) {
                                val beamActive = uiState.isPlaying && !isTrayOpen && !isTrayMoving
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

                            // Magnetic Center Spindle Hub (44px outer, 14px inner dot)
                            val hubR = (w * (22f / 284f)).coerceIn(16.dp.toPx(), 23.dp.toPx())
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

                // Motorized Sliding Disc Tray Carriage (slides out below front slot)
                Box(
                    modifier = Modifier
                        .zIndex(if (isTrayOpen || isDiscHeld || isDiscDragging || isSwapping) 4.2f else 1.5f)
                        .graphicsLayer {
                            translationY = trayOpenProgress * trayExtendPx
                        }
                        .size(width = deckWidthDp, height = deckHeightDp)
                        .padding(12.dp)
                        .testTag("cd_tray_carriage"),
                    contentAlignment = Alignment.Center,
                ) {
                    // Tray Frame Surface & Circular Disc Cradle Ring
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .shadow(
                                elevation = if (isTrayOpen) 20.dp else 8.dp,
                                shape = RoundedCornerShape(12.dp),
                                clip = false,
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                                        colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
                                    ),
                                ),
                            )
                            .border(
                                1.dp,
                                if (isTrayOpen) colorScheme.primary.copy(alpha = 0.38f) else colorScheme.outline.copy(alpha = 0.25f),
                                RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Circular Recessed Disc Cradle Ring on Tray
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(colorScheme.surfaceContainerLowest.copy(alpha = 0.35f))
                                .border(1.dp, colorScheme.outline.copy(alpha = 0.35f), CircleShape),
                        )
                    }

                    // Interactive 120mm Compact Disc (unclipped direct child of tray so it lifts & slides out horizontally!)
                    val combinedDiscScale = if (isSwapping) swapScale.value else discInteractScale
                    Box(
                        modifier = Modifier
                            .zIndex(2f)
                            .size(discDiameterDp)
                            .pointerInput(Unit) {
                                val touchSlop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    // ALWAYS suspend on awaitFirstDown first!
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (isSwapping || !isTrayOpen) return@awaitEachGesture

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
                                                change.consume()
                                                isDiscHeld = false
                                                isDiscDragging = false
                                                if (!moved) {
                                                    // Match HTML spec: tapping CD on extended tray retracts tray (paused)
                                                    closeTray(resumeAfter = false)
                                                } else if (abs(dxTotal) > swipeSwapThresholdPx) {
                                                    discTargetTxPx = 0f
                                                    swapTrayDisc(if (dxTotal < 0f) -1 else 1, fromSwipe = true)
                                                } else {
                                                    discTargetTxPx = 0f
                                                    scope.launch {
                                                        delay(280L)
                                                        isSeatingResist = true
                                                        emitPlayerSfx(PlayerUiSfx.CD_DISC_SEAT)
                                                        delay(140L)
                                                        isSeatingResist = false
                                                    }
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
                                    isDiscHeld || (isDiscDragging && isTrayOpen) -> {
                                        rotationX = 4f
                                        rotationY = (discFollowTxPx / discDiameterPx * 10f).coerceIn(-5f, 5f)
                                        rotationZ = (discFollowTxPx * 0.015f).coerceIn(-2.5f, 2.5f)
                                    }
                                }
                            }
                            .shadow(
                                elevation = if (isDiscHeld || isTrayOpen) 16.dp else 8.dp,
                                shape = CircleShape,
                                clip = false,
                            )
                            .clip(CircleShape)
                            .testTag("cd_tray_disc_surface"),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompactDiscSurfaceContent(
                            track = track,
                            spinAngleDeg = discAngle,
                            fullDiscArtwork = trayCfg.fullDiscArtwork,
                            rainbowSheenIntensity = trayCfg.rainbowSheenIntensity,
                            artworkOpacity = trayCfg.artworkOpacity,
                            artSharedMod = artSharedMod,
                            overlayZMod = discOverlayZMod,
                            paintDropletState = sharedCtx?.paintDropletState,
                            onArtworkBoundsChanged = sharedCtx?.onPlayerArtworkBoundsChanged,
                            fullDiscArtTag = "cd_tray_full_disc_artwork",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // Protruding Front Tray Bezel Lip (-bottom-1.5 inset-x-4 h-3 rounded-b-lg, 48dp invisible hit area)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .offset(y = 18.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .minimumInteractiveComponentSize()
                            .height(48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    if (!isSwapping && !isTrayMoving) {
                                        emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                                        if (isTrayOpen) {
                                            closeTray(resumeAfter = false)
                                        } else {
                                            openTray()
                                        }
                                    }
                                },
                            )
                            .semantics {
                                contentDescription = if (isTrayOpen) "Close CD tray" else "Open CD tray"
                                stateDescription = if (isTrayOpen) "Ejected" else "Closed"
                            }
                            .testTag("cd_tray_lip"),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .fillMaxWidth()
                                .height(12.dp)
                                .clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                                .background(colorScheme.surfaceContainerHigh)
                                .border(
                                    1.dp,
                                    colorScheme.outline.copy(alpha = 0.7f),
                                    RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 48.dp, height = 2.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.outline.copy(alpha = 0.7f)),
                            )
                        }
                    }
                }

                // Fixed Smoked-Glass Top Viewing Window (pure hardware: ONLY top-right status LED + bottom center dash!)
                // When closed: tap toggles play/pause; horizontal swipe triggers locked-resist feedback
                Box(
                    modifier = Modifier
                        .zIndex(3f)
                        .then(glassOverlayZMod)
                        .size(width = deckWidthDp, height = deckHeightDp)
                        .graphicsLayer { translationX = glassResistShake.value }
                        .padding(12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .then(
                            if (!isTrayOpen && !isTrayMoving) {
                                Modifier.pointerInput(Unit) {
                                    val slop = viewConfiguration.touchSlop
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (isTrayOpen || isTrayMoving || isSwapping) return@awaitEachGesture
                                        var moved = false
                                        var resisted = false
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break
                                            if (!change.pressed) {
                                                change.consume()
                                                if (!moved) {
                                                    togglePlaybackWithTrayDeck()
                                                }
                                                break
                                            }
                                            val dx = change.position.x - down.position.x
                                            val dy = change.position.y - down.position.y
                                            if (!moved && hypot(dx, dy) > slop) {
                                                moved = true
                                                if (abs(dx) >= abs(dy) && !resisted) {
                                                    resisted = true
                                                    change.consume()
                                                    emitPlayerSfx(PlayerUiSfx.CD_LOCKED_RESIST)
                                                    if (motion.enabled) {
                                                        scope.launch {
                                                            glassResistShake.animateTo(4f, tween(50))
                                                            glassResistShake.animateTo(-3.5f, tween(50))
                                                            glassResistShake.animateTo(2f, tween(45))
                                                            glassResistShake.animateTo(0f, tween(55))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                        .testTag("cd_tray_smoked_glass"),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            brush = Brush.linearGradient(
                                0.00f to Color.White.copy(alpha = (trayCfg.glassTintAlpha * 0.45f).coerceIn(0.03f, 0.24f)),
                                0.32f to Color.Transparent,
                                0.55f to colorScheme.primary.copy(alpha = 0.04f),
                                0.72f to Color.Transparent,
                                start = Offset(0f, 0f),
                                end = Offset(size.width * 0.9f, size.height * 0.7f),
                            ),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isTrayOpen -> colorScheme.tertiary
                                            uiState.isPlaying -> colorScheme.primary
                                            else -> colorScheme.outline
                                        },
                                    ),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 40.dp, height = 2.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.outline.copy(alpha = 0.4f)),
                            )
                        }
                    }
                }

                // Stationary Horizontal Optical Laser Pickup Beam Overlay (above smoked glass, scales up during radial seek!)
                if (trayCfg.showLaserBeam && !isTrayOpen && !isTrayMoving && !isSwapping) {
                    Canvas(
                        modifier = Modifier
                            .zIndex(3.5f)
                            .size(width = deckWidthDp, height = deckHeightDp)
                            .padding(14.dp),
                    ) {
                        val w = size.width
                        val h = size.height
                        val beamStartX = w * 0.65f
                        val beamEndX = w * 0.87f
                        val bx = beamStartX + (beamEndX - beamStartX) * animatedLaserProgress
                        val beamCenter = Offset(bx, h * 0.5f)
                        val beamR = when {
                            isLaserSeekingAfterClose -> 18.dp.toPx()
                            uiState.isPlaying -> 14.dp.toPx()
                            else -> 9.dp.toPx()
                        }
                        val beamGain = when {
                            isLaserSeekingAfterClose -> 1.15f
                            uiState.isPlaying -> 1f
                            else -> 0.45f
                        }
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

                // Integrated Front-Panel Mechanical Buttons Straddling Bottom Edge (-bottom-5 left-5 right-5)
                if (trayCfg.showDeckKeys) {
                    Box(
                        modifier = Modifier
                            .zIndex(5f)
                            .offset(y = deckHeightDp * 0.5f)
                            .width(deckWidthDp)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Visual metallic pill console lip (40dp tall)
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

                        // 5 Flush Metallic Keys (REW, PLAY 1.35x, FF, STOP, EJECT — icons only, 48dp touch height)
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
                                enabled = !isSwapping && !isTrayOpen,
                                shape = leftCap,
                                tag = "cd_tray_key_rew",
                                onShortTap = { swapTrayDisc(-1, fromSwipe = false) },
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
                                active = (uiState.isPlaying || isEngagingPlay) && !isTrayOpen && !isSwapping,
                                shape = innerCap,
                                tag = "cd_tray_key_play",
                                onClick = {
                                    if ((!uiState.isPlaying && !isEngagingPlay) || isTrayOpen) {
                                        togglePlaybackWithTrayDeck()
                                    }
                                },
                                modifier = Modifier.weight(1.35f),
                            )
                            CdHoldKey(
                                icon = Icons.Filled.FastForward,
                                label = "FF",
                                active = heldSeekKeyDir > 0,
                                enabled = !isSwapping && !isTrayOpen,
                                shape = innerCap,
                                tag = "cd_tray_key_ff",
                                onShortTap = { swapTrayDisc(1, fromSwipe = false) },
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
                                shape = innerCap,
                                tag = "cd_tray_key_stop",
                                onClick = {
                                    if (uiState.isPlaying || isEngagingPlay) {
                                        togglePlaybackWithTrayDeck()
                                    } else {
                                        emitPlayerSfx(PlayerUiSfx.CD_KEY_STOP)
                                        scope.launch {
                                            isStopFlashing = true
                                            delay(150L)
                                            isStopFlashing = false
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            CdTapKey(
                                icon = Icons.Filled.Eject,
                                label = "EJECT",
                                active = isTrayOpen,
                                shape = rightCap,
                                tag = "cd_tray_key_eject",
                                onClick = {
                                    if (!isSwapping && !isTrayMoving) {
                                        emitPlayerSfx(PlayerUiSfx.CD_KEY_OPEN)
                                        if (isTrayOpen) {
                                            closeTray(resumeAfter = false)
                                        } else {
                                            openTray()
                                        }
                                    }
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
