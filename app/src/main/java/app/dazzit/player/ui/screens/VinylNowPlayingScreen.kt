package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.recordEdge
import app.dazzit.player.ui.components.rememberDeckLight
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import app.dazzit.player.ui.components.drawCustomizedVinylDisc
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

// Exact turntable reference geometry in platterRadius = 200 units:
// - Platter rim radius: 200
// - Pressed vinyl disc outer edge: 190
// - Outer playable lead-in groove edge (just inside beveled rim 185..190): 183.5
// - Inner run-out groove edge (just outside glossy deadwax 86 and paper label 64): 90.0
// - Tonearm gimbal pivot relative to platterCenter: (-0.54 * 200, +1.12 * 200) = (-108, +224)
// - Local stylus diamond tip from pivot at 0deg (SME collar +10,+190 + headshell -22deg to 0,+29): (+20.8636, +216.8883)
internal const val VINYL_PIVOT_REL_X_REF = -108f
internal const val VINYL_PIVOT_REL_Y_REF = 224f
internal const val VINYL_DISC_RADIUS_REF = 190f
internal const val VINYL_OUTER_GROOVE_RADIUS_REF = 183.5f
internal const val VINYL_INNER_GROOVE_RADIUS_REF = 90.0f
internal const val VINYL_PARKED_RADIUS_REF = 220.0f

private const val STYLUS_LOCAL_REF_X = 20.8636f
private const val STYLUS_LOCAL_REF_Y = 216.8883f
internal val VINYL_STYLUS_ANGULAR_OFFSET_DEG: Float =
    (atan2(STYLUS_LOCAL_REF_X.toDouble(), STYLUS_LOCAL_REF_Y.toDouble()) * 180.0 / PI).toFloat()

/**
 * Analytically solves the exact tonearm rotation angle (degrees, Compose clockwise convention)
 * that places the rendered stylus diamond tip at radial distance [grooveRadiusRef] (in 200-unit
 * platter-radius coordinates) from the platter center on the lower-right playable sweep arc.
 */
internal fun vinylArmAngleForGrooveRadius(grooveRadiusRef: Float): Float {
    val d = hypot(VINYL_PIVOT_REL_X_REF.toDouble(), VINYL_PIVOT_REL_Y_REF.toDouble())
    val l = hypot(STYLUS_LOCAL_REF_X.toDouble(), STYLUS_LOCAL_REF_Y.toDouble())
    val r = grooveRadiusRef.toDouble()
    val cosPsi = ((d * d + l * l - r * r) / (2.0 * d * l)).coerceIn(-1.0, 1.0)
    val psiDeg = acos(cosPsi) * 180.0 / PI
    val thetaPivotToCenterDeg = atan2(-VINYL_PIVOT_REL_Y_REF.toDouble(), -VINYL_PIVOT_REL_X_REF.toDouble()) * 180.0 / PI
    val alphaLocalStylusDeg = atan2(STYLUS_LOCAL_REF_Y.toDouble(), STYLUS_LOCAL_REF_X.toDouble()) * 180.0 / PI
    return (thetaPivotToCenterDeg + psiDeg - alphaLocalStylusDeg).toFloat()
}

internal val VINYL_ARM_ANGLE_OUTER: Float = vinylArmAngleForGrooveRadius(VINYL_OUTER_GROOVE_RADIUS_REF)
internal val VINYL_ARM_ANGLE_INNER: Float = vinylArmAngleForGrooveRadius(VINYL_INNER_GROOVE_RADIUS_REF)
internal val VINYL_ARM_ANGLE_PARKED: Float = vinylArmAngleForGrooveRadius(VINYL_PARKED_RADIUS_REF)
internal val VINYL_ARM_ANGLE_CLIP_RESIST: Float = VINYL_ARM_ANGLE_PARKED - 2.8f
internal val VINYL_ARM_PAUSE_THRESHOLD: Float = (VINYL_ARM_ANGLE_PARKED + VINYL_ARM_ANGLE_OUTER) * 0.5f
internal val VINYL_ARM_DRAG_MIN: Float = VINYL_ARM_ANGLE_INNER
internal val VINYL_ARM_DRAG_MAX: Float = VINYL_ARM_ANGLE_PARKED + 6f

internal fun vinylTonearmTargetAngleDeg(isPlaying: Boolean, progress: Float): Float {
    if (!isPlaying) return VINYL_ARM_ANGLE_PARKED
    val ratio = progress.coerceIn(0f, 1f)
    return VINYL_ARM_ANGLE_OUTER + ratio * (VINYL_ARM_ANGLE_INNER - VINYL_ARM_ANGLE_OUTER)
}

internal fun vinylAngleFromPivotOffset(dx: Float, dy: Float): Float {
    val raw = (atan2(-dx.toDouble(), dy.toDouble()) * 180.0 / PI).toFloat()
    return raw + VINYL_STYLUS_ANGULAR_OFFSET_DEG
}

internal fun vinylGrooveProgressFromAngle(angleDeg: Float): Float {
    return ((angleDeg - VINYL_ARM_ANGLE_OUTER) / (VINYL_ARM_ANGLE_INNER - VINYL_ARM_ANGLE_OUTER))
        .coerceIn(0f, 1f)
}

internal fun isVinylTonearmParkedAngle(angleDeg: Float): Boolean =
    angleDeg > VINYL_ARM_PAUSE_THRESHOLD

internal fun vinylStylusPositionOffset(
    pivot: Offset,
    platterRadiusPx: Float,
    armAngleDeg: Float,
): Offset {
    val scale = platterRadiusPx / 200f
    val lx = STYLUS_LOCAL_REF_X * scale
    val ly = STYLUS_LOCAL_REF_Y * scale
    val rad = armAngleDeg * PI.toFloat() / 180f
    val cosA = cos(rad)
    val sinA = sin(rad)
    return Offset(
        x = pivot.x + lx * cosA - ly * sinA,
        y = pivot.y + lx * sinA + ly * cosA,
    )
}

internal fun distancePointToSegment(p: Offset, a: Offset, b: Offset): Float {
    val abX = b.x - a.x
    val abY = b.y - a.y
    val lenSq = abX * abX + abY * abY
    if (lenSq <= 0.0001f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * abX + (p.y - a.y) * abY) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * abX
    val projY = a.y + t * abY
    return hypot(p.x - projX, p.y - projY)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun VinylNowPlayingScreen(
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
    val vinylCfg = uiState.settings.vinylPlayerConfig
    if (vinylCfg.deckVariation == app.dazzit.player.data.VinylDeckVariation.EDGE_ZOOMED) {
        VinylEdgeNowPlayingScreen(
            uiState = uiState,
            onOpenAudioFile = onOpenAudioFile,
            onMinimize = onMinimize,
            onNavigateHome = onNavigateHome,
            onNavigateLibrary = onNavigateLibrary,
            onNavigateEq = onNavigateEq,
            onNavigateProbe = onNavigateProbe,
            onNavigateSettings = onNavigateSettings,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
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
            sharedVisibilityScope = sharedVisibilityScope,
            onSheetDragDelta = onSheetDragDelta,
            onSheetDragEnd = onSheetDragEnd,
            onSheetDragCancel = onSheetDragCancel,
            onCommitMechanicalPlayback = onCommitMechanicalPlayback,
            onCancelMechanicalPlayback = onCancelMechanicalPlayback,
        )
        return
    }

    // Platter motor backlash kick on pause / resume transitions
    val motorKickDeg = remember { Animatable(0f) }
    var prevIsPlaying by remember { mutableStateOf(uiState.isPlaying) }
    var isSwapping by remember { mutableStateOf(false) }

    // 5.4s per revolution at 33.3 RPM (66.67 deg/sec), scaling cleanly to 45 RPM
    val basePlatterAngle = rememberContinuousSpinAngle(
        isPlaying = uiState.isPlaying && !isSwapping,
        degreesPerSecond = 66.67f * (vinylCfg.platterRpm / 33.3f),
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )
    val recordGrip = rememberRecordGrip(animateMotion, motion.clampedSpeed)
    val platterAngle = { basePlatterAngle.value + motorKickDeg.value + recordGrip.degrees }

    // Physical cueing & disc-swap state
    var isTonearmLifted by remember { mutableStateOf(false) }
    var armClipResistOverrideDeg by remember { mutableStateOf<Float?>(null) }
    var isArmSettling by remember { mutableStateOf(false) }
    var isEngagingPlay by remember { mutableStateOf(false) }
    var isEngagingSwingingOverGroove by remember { mutableStateOf(false) }
    var engageJob by remember { mutableStateOf<Job?>(null) }
    val swapCoord = rememberDeckSwapCoordinator(
        uiState, onSkipNext, onSkipPrevious, onTogglePlayPause, onCommitMechanicalPlayback, onCancelMechanicalPlayback,
        playOnDetach = { isEngagingPlay },
    )
    var swapJob by remember { mutableStateOf<Job?>(null) }
    var cueJob by remember { mutableStateOf<Job?>(null) }
    var armSettleJob by remember { mutableStateOf<Job?>(null) }
    var seatJob by remember { mutableStateOf<Job?>(null) }
    var suppressNextArmPlayChoreography by remember { mutableStateOf(false) }
    var isGrooveSeeking by remember { mutableStateOf(false) }
    var grooveSeekOscTick by remember { mutableIntStateOf(0) }
    var prevObservedPositionMs by remember { mutableLongStateOf(uiState.positionMs) }
    var isDraggingArm by remember { mutableStateOf(false) }

    // Disc drag / spindle-resist / swap transform state
    var isDiscHeld by remember { mutableStateOf(false) }
    var isDiscSwiping by remember { mutableStateOf(false) }
    var discTargetTxPx by remember { mutableFloatStateOf(0f) }
    var isSpindleSeatingResist by remember { mutableStateOf(false) }
    var suppressNextCueSfx by remember { mutableStateOf(false) }

    // Clean non-wrapping Animatables for vinyl lift/swap choreography
    val swapSlideRatio = remember { Animatable(0f) }
    val swapAlpha = remember { Animatable(1f) }
    val swapScale = remember { Animatable(1f) }
    val swapTiltDeg = remember { Animatable(0f) }

    val latestPositionMs by rememberUpdatedState(uiState.positionMs)
    val latestDurationForArm by rememberUpdatedState(uiState.durationMs)

    fun scheduleArmSettleClear(delayMs: Long) {
        armSettleJob?.cancel()
        isArmSettling = true
        armSettleJob = scope.launch {
            if (animateMotion && delayMs > 0L) delay(delayMs)
            isArmSettling = false
        }
    }

    fun scheduleSpindleSeatPulse(preDelayMs: Long, holdMs: Long) {
        seatJob?.cancel()
        seatJob = scope.launch {
            if (animateMotion && preDelayMs > 0L) delay(preDelayMs)
            isSpindleSeatingResist = true
            emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SEAT)
            if (animateMotion && holdMs > 0L) delay(holdMs)
            isSpindleSeatingResist = false
        }
    }

    // Play aged-motor backlash + authentic HTML lift-before-swing/clip-resist SFX when playback state flips
    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying != prevIsPlaying) {
            val nowPlaying = uiState.isPlaying
            prevIsPlaying = nowPlaying
            val skipSfx = suppressNextCueSfx || isSwapping
            val skipPlayChoreography = suppressNextArmPlayChoreography
            suppressNextCueSfx = false
            suppressNextArmPlayChoreography = false

            if (!skipSfx) {
                emitPlayerSfx(if (nowPlaying) PlayerUiSfx.MOTOR_RESUME else PlayerUiSfx.MOTOR_PAUSE)
            }

            if (!isSwapping && !isDraggingArm) {
                if (!nowPlaying) {
                    // Hold current groove angle while lifting, THEN swing to clip resist (-89°), THEN snap to park (-86°)
                    val holdPct = if (latestDurationForArm > 0L) {
                        (latestPositionMs.toFloat() / latestDurationForArm.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    armClipResistOverrideDeg = vinylTonearmTargetAngleDeg(isPlaying = true, progress = holdPct)
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                    isTonearmLifted = true
                    if (animateMotion) delay(140L)
                    armClipResistOverrideDeg = VINYL_ARM_ANGLE_CLIP_RESIST
                    if (animateMotion) delay(160L)
                    armClipResistOverrideDeg = null
                    isTonearmLifted = false
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_CLIP_SNAP)
                    scheduleArmSettleClear(260L)
                } else if (!skipPlayChoreography) {
                    // Fallback when started from outside UI (e.g. hardware headset button): run cue choreography
                    armClipResistOverrideDeg = VINYL_ARM_ANGLE_PARKED
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                    isTonearmLifted = true
                    if (animateMotion) delay(140L)
                    armClipResistOverrideDeg = null
                    if (animateMotion) delay(210L)
                    isTonearmLifted = false
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                    scheduleArmSettleClear(260L)
                }
            }

            if (animateMotion && vinylCfg.enableMotorBacklash) {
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

    // Repeat-One tonearm reset choreography: lift arm -> swing back to outer groove (-100°) -> drop while platter keeps spinning
    LaunchedEffect(uiState.positionMs, uiState.playbackMode, uiState.isPlaying) {
        val dur = uiState.durationMs
        if (uiState.playbackMode == app.dazzit.player.ui.PlaybackMode.REPEAT_ONE &&
            uiState.isPlaying &&
            !isSwapping &&
            dur > 4_000L &&
            prevObservedPositionMs > (dur * 0.85f).toLong() &&
            uiState.positionMs < (dur * 0.15f).toLong()
        ) {
            armClipResistOverrideDeg = VINYL_ARM_ANGLE_INNER
            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
            isTonearmLifted = true
            if (animateMotion) delay(170L)
            armClipResistOverrideDeg = VINYL_ARM_ANGLE_OUTER
            if (animateMotion) delay(260L)
            armClipResistOverrideDeg = null
            isTonearmLifted = false
            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
            scheduleArmSettleClear(240L)
        }
        prevObservedPositionMs = uiState.positionMs
    }

    LaunchedEffect(isGrooveSeeking, uiState.isPlaying, motion.enabled) {
        if (isGrooveSeeking && uiState.isPlaying && motion.enabled) {
            while (true) {
                grooveSeekOscTick = (grooveSeekOscTick + 1) % 4
                delay(42L)
            }
        } else {
            grooveSeekOscTick = 0
        }
    }

    val latestIsPlaying by rememberUpdatedState(uiState.isPlaying)
    val latestIsGatePending by rememberUpdatedState(uiState.isMechanicalGatePending)
    val latestGateToken by rememberUpdatedState(uiState.mechanicalGateToken)
    val latestDurationMs by rememberUpdatedState(uiState.durationMs)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnCommitMechanical by rememberUpdatedState(onCommitMechanicalPlayback)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    fun signalPlaybackStart() {
        suppressNextCueSfx = true
        suppressNextArmPlayChoreography = true
        emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
    }

    fun commitPlayAfterTonearmDrop(gateToken: Long? = null) {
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
        engageJob?.cancel()
        engageJob = null
        isEngagingPlay = false
        isEngagingSwingingOverGroove = false
        armClipResistOverrideDeg = null
        isTonearmLifted = false
        if (cancelGate && latestIsGatePending) {
            swapCoord.dropGate()
        }
    }

    fun startPlayWithTonearmDrop(gateToken: Long? = null) {
        if (isDraggingArm || isEngagingPlay || latestIsPlaying) return
        if (swapCoord.isSwapping) {
            swapCoord.requestResume(true)
            return
        }
        swapCoord.claimPlayback()
        if (!animateMotion) {
            isTonearmLifted = false
            armClipResistOverrideDeg = null
            isEngagingSwingingOverGroove = false
            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
            commitPlayAfterTonearmDrop(gateToken)
            return
        }
        cueJob?.cancel()
        engageJob?.cancel()
        isEngagingPlay = true
        engageJob = scope.launch {
            try {
                // Phase 1: lift vertically at parked rest (-86deg) before swinging onto vinyl
                armClipResistOverrideDeg = VINYL_ARM_ANGLE_PARKED
                isEngagingSwingingOverGroove = false
                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                isTonearmLifted = true
                delay(motion.duration(140).toLong())

                // Phase 2: swing over groove while still lifted & silent
                armClipResistOverrideDeg = null
                isEngagingSwingingOverGroove = true
                delay(motion.duration(210).toLong())

                // Phase 3: drop stylus onto vinyl groove BEFORE starting audio
                isTonearmLifted = false
                isArmSettling = true
                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                delay(motion.duration(140).toLong())

                // Phase 4: stylus is seated in groove -> commit audio playback cleanly
                isEngagingPlay = false
                isEngagingSwingingOverGroove = false
                commitPlayAfterTonearmDrop(gateToken)
                delay(motion.duration(120).toLong())
                isArmSettling = false
            } finally {
                isEngagingPlay = false
                isEngagingSwingingOverGroove = false
                if (!latestIsPlaying) {
                    armClipResistOverrideDeg = null
                    isTonearmLifted = false
                }
            }
        }
    }

    fun stopDeck() {
        if (swapCoord.cancel()) {
            swapJob?.cancel()
            isSwapping = false
            scope.launch {
                swapSlideRatio.snapTo(0f)
                swapAlpha.snapTo(1f)
                swapScale.snapTo(1f)
                swapTiltDeg.snapTo(0f)
            }
        }
        cueJob?.cancel()
        cancelEngagingPlay()
        isArmSettling = false
        isSpindleSeatingResist = false
        onStopAndReset()
    }

    fun togglePlaybackWithTonearm() {
        if (isDraggingArm) return
        if (swapCoord.handlePlayPress()) return
        if (isEngagingPlay) {
            cancelEngagingPlay()
            return
        }
        if (latestIsPlaying) {
            latestOnTogglePlayPause()
        } else {
            startPlayWithTonearmDrop(if (latestIsGatePending) latestGateToken else null)
        }
    }

    // Complete externally staged mechanical gate (from Home/Library/Miniplayer/Queue) via tonearm drop choreography
    var lastObservedTransitionId by remember { mutableStateOf(uiState.trackTransitionEvent.eventId) }
    LaunchedEffect(uiState.mechanicalGateToken, uiState.isMechanicalGatePending, lastObservedTransitionId,
        swapCoord.isSwapping, isEngagingPlay, isDraggingArm) {
        // The automatic swap owns this gate, including when motion finishes synchronously.
        if (uiState.trackTransitionEvent.eventId != lastObservedTransitionId &&
            uiState.trackTransitionEvent.reason == app.dazzit.player.ui.TrackTransitionReason.AUTO_ADVANCE
        ) return@LaunchedEffect
        if (uiState.isMechanicalGatePending && swapCoord.wantsGate(uiState.mechanicalGateToken) && !uiState.isPlaying && !swapCoord.isSwapping && !isDraggingArm && !isEngagingPlay) {
            startPlayWithTonearmDrop(uiState.mechanicalGateToken)
        }
    }

    fun swapVinyl(
        dir: Int,
        fromSwipe: Boolean = false,
        startTxRatio: Float = 0f,
        needsSpindleTug: Boolean = !fromSwipe,
        callSkipCallback: Boolean = true,
    ) {
        val playRequested = isEngagingPlay || !callSkipCallback
        cancelEngagingPlay(cancelGate = false)
        cueJob?.cancel()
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
        isDiscSwiping = false
        discTargetTxPx = 0f
        if (start.wasAlreadySwapping) {
            // The arm may have been on its way back; it waits at rest while another record lands.
            armClipResistOverrideDeg = null
            isEngagingSwingingOverGroove = false
            isTonearmLifted = false
            isArmSettling = false
            isSpindleSeatingResist = false
        }

        if (start.shouldPauseAudioNow) {
            suppressNextCueSfx = true
            swapCoord.pauseForSwap(latestOnTogglePlayPause)
        }

        if (!animateMotion) {
            try {
                if (!start.cancelOnly) {
                    emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SLIDE)
                    swapCoord.applyPendingSkips(start.generation)
                    emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SEAT)
                }
                if (swapCoord.resumeAfterSwap) {
                    emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                    swapCoord.commit(start.generation, ::signalPlaybackStart)
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    isSpindleSeatingResist = false
                    isSwapping = false
                }
            }
            return
        }

        swapJob = scope.launch {
            try {
                if (start.cancelOnly) {
                    // User reversed direction before leaving the platter: glide straight back from live pose.
                    val rSlide = launch { swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.85f, responseSeconds = 0.32f)) }
                    val rAlpha = launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                    val rTilt = launch { swapTiltDeg.animateTo(0f, motion.smoothSpringSpec()) }
                    val rScale = launch { swapScale.animateTo(1f, motion.microSpringSpec()) }
                    rSlide.join()
                    rAlpha.join()
                    rTilt.join()
                    rScale.join()
                    if (!swapCoord.isCurrent(start.generation)) return@launch
                    if (swapCoord.resumeAfterSwap) {
                        armClipResistOverrideDeg = VINYL_ARM_ANGLE_PARKED
                        isEngagingSwingingOverGroove = false
                        emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                        isTonearmLifted = true
                        delay(motion.duration(140).toLong())
                        armClipResistOverrideDeg = null
                        isEngagingSwingingOverGroove = true
                        delay(motion.duration(210).toLong())
                        isTonearmLifted = false
                        isArmSettling = true
                        emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                        delay(motion.duration(140).toLong())
                        isEngagingSwingingOverGroove = false
                        // Playing again ends the swap, so a skip from here on pauses the music like any other.
                        swapCoord.commit(start.generation, ::signalPlaybackStart)
                        scheduleArmSettleClear(motion.duration(120).toLong())
                    }
                    return@launch
                }

                if (!start.wasAlreadySwapping && start.shouldPauseAudioNow) {
                    emitPlayerSfx(PlayerUiSfx.MOTOR_PAUSE)
                    emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                    isTonearmLifted = true
                    delay(motion.duration(150).toLong())
                    armClipResistOverrideDeg = VINYL_ARM_ANGLE_CLIP_RESIST
                    delay(motion.duration(120).toLong())
                    armClipResistOverrideDeg = null
                    isTonearmLifted = false
                    emitPlayerSfx(PlayerUiSfx.VINYL_ARM_CLIP_SNAP)
                    delay(motion.duration(150).toLong())
                }

                if (!start.wasAlreadySwapping) {
                    if (fromSwipe) {
                        // Preserve smooth visual continuation from where the user released the lifted disc.
                        swapSlideRatio.snapTo(startTxRatio.coerceIn(-0.85f, 0.85f))
                        swapScale.snapTo(1.028f)
                        if (needsSpindleTug) {
                            emitPlayerSfx(PlayerUiSfx.VINYL_SPINDLE_TUG)
                        }
                    } else {
                        emitPlayerSfx(PlayerUiSfx.VINYL_SPINDLE_TUG)
                        swapScale.animateTo(1.028f, motion.microSpringSpec())
                        delay(motion.duration(30).toLong())
                    }
                }

                emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SLIDE)
                val outTarget = if (start.dir > 0) -1.18f else 1.18f
                val outTilt = if (start.dir > 0) -2.2f else 2.2f
                val exitSlide = launch { swapSlideRatio.animateTo(outTarget, motion.smoothSpringSpec()) }
                val exitAlpha = launch { swapAlpha.animateTo(0f, motion.microSpringSpec()) }
                val exitTilt = launch { swapTiltDeg.animateTo(outTilt, motion.smoothSpringSpec()) }
                exitSlide.join()
                exitAlpha.join()
                exitTilt.join()

                if (!swapCoord.isCurrent(start.generation)) return@launch
                swapCoord.applyPendingSkips(start.generation)
                swapSlideRatio.snapTo(if (start.dir > 0) 1.18f else -1.18f)
                swapTiltDeg.snapTo(if (start.dir > 0) 1.8f else -1.8f)
                swapAlpha.snapTo(0f)
                delay(32L)

                emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SLIDE)
                val enterSlide = launch { swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.85f, responseSeconds = 0.36f)) }
                val enterAlpha = launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                val enterTilt = launch { swapTiltDeg.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.85f, responseSeconds = 0.34f)) }
                val enterScale = launch { swapScale.animateTo(1.015f, motion.smoothSpringSpec()) }
                enterSlide.join()
                enterAlpha.join()
                enterTilt.join()
                enterScale.join()

                if (!swapCoord.isCurrent(start.generation)) return@launch
                isSpindleSeatingResist = true
                emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SEAT)
                swapScale.animateTo(1f, motion.microSpringSpec())
                isSpindleSeatingResist = false

                if (swapCoord.resumeAfterSwap) {
                    // Lift at park (140ms) -> swing over groove (210ms) -> drop onto groove (140ms) -> start audio!
                    armClipResistOverrideDeg = VINYL_ARM_ANGLE_PARKED
                    isEngagingSwingingOverGroove = false
                    emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                    isTonearmLifted = true
                    delay(motion.duration(140).toLong())
                    armClipResistOverrideDeg = null
                    isEngagingSwingingOverGroove = true
                    delay(motion.duration(210).toLong())
                    isTonearmLifted = false
                    isArmSettling = true
                    emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                    delay(motion.duration(140).toLong())
                    isEngagingSwingingOverGroove = false
                    // Playing again ends the swap, so a skip from here on pauses the music like any other.
                    swapCoord.commit(start.generation, ::signalPlaybackStart)
                    scheduleArmSettleClear(motion.duration(120).toLong())
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    swapSlideRatio.snapTo(0f)
                    swapAlpha.snapTo(1f)
                    swapScale.snapTo(1f)
                    swapTiltDeg.snapTo(0f)
                    armClipResistOverrideDeg = null
                    isEngagingSwingingOverGroove = false
                    isSpindleSeatingResist = false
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
                swapVinyl(1, fromSwipe = false, callSkipCallback = false)
            }
        }
    }

    AnalogNowPlayingShell(
        playRequested = swapCoord.intendedPlaying(uiState.isPlaying || isEngagingPlay),
        uiState = uiState,
        onOpenAudioFile = onOpenAudioFile,
        onMinimize = onMinimize,
        onNavigateHome = onNavigateHome,
        onNavigateLibrary = onNavigateLibrary,
        onNavigateEq = onNavigateEq,
        onNavigateProbe = onNavigateProbe,
        onNavigateSettings = onNavigateSettings,
        onTogglePlayPause = { togglePlaybackWithTonearm() },
        onSkipNext = { swapVinyl(1, fromSwipe = false) },
        onSkipPrevious = { swapVinyl(-1, fromSwipe = false) },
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
        onSeekScrubStep = { _, _ ->
            if (latestIsPlaying) {
                isGrooveSeeking = true
                emitPlayerSfx(PlayerUiSfx.VINYL_GROOVE_SEEK_TICK)
            }
        },
        onSeekScrubEnd = {
            isGrooveSeeking = false
        },
        immersiveDeck = true,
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
        val tonearmOverlayZMod = app.dazzit.player.ui.components.rememberPlayerOverlayZModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = sharedVisibilityScope,
            zIndex = 5f,
        )

        var draggedArmAngle by remember { mutableFloatStateOf(VINYL_ARM_ANGLE_PARKED) }
        var lastArmSeekMs by remember { mutableLongStateOf(-1L) }

        val targetArmDeg = armClipResistOverrideDeg ?: vinylTonearmTargetAngleDeg(
            isPlaying = uiState.isPlaying || isEngagingSwingingOverGroove,
            progress = progress,
        )
        // Single continuous Animatable prevents tonearm teleportation on finger lift/drop:
        // dragging snaps this Animatable directly to the finger's angle, and release animates
        // smoothly FROM that exact angle to targetArmDeg.
        val armAngleAnim = remember { Animatable(targetArmDeg) }
        LaunchedEffect(targetArmDeg, isDraggingArm, animateMotion) {
            if (isDraggingArm) return@LaunchedEffect
            if (abs(armAngleAnim.value - targetArmDeg) < 0.05f) {
                armAngleAnim.snapTo(targetArmDeg)
                return@LaunchedEffect
            }
            if (animateMotion) {
                armAngleAnim.animateTo(
                    targetValue = targetArmDeg,
                    animationSpec = spring(
                        dampingRatio = 0.84f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            } else {
                armAngleAnim.snapTo(targetArmDeg)
            }
        }
        val grooveStrainDeg = recordGrip.degrees * 0.08f
        val grooveSeekJitterDeg = when (grooveSeekOscTick) {
            1 -> -0.7f
            2 -> 0.85f
            3 -> -0.45f
            else -> 0f
        }
        val armSettleBounce by animateFloatAsState(
            targetValue = if (isArmSettling) 0.8f else 0f,
            animationSpec = if (motion.enabled) {
                spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium)
            } else {
                motion.tweenSpec(1)
            },
            label = "vinylArmSettleBounce",
        )
        val effectiveArmAngle = (if (isDraggingArm) draggedArmAngle else armAngleAnim.value) +
            grooveStrainDeg + grooveSeekJitterDeg + armSettleBounce
        val isStylusActive = if (isDraggingArm) !isVinylTonearmParkedAngle(draggedArmAngle) else uiState.isPlaying

        val armLiftScale by animateFloatAsState(
            targetValue = if (isTonearmLifted || isDraggingArm) 1.03f else 1f,
            animationSpec = motion.microSpringSpec(),
            label = "vinylArmLiftScale",
        )
        val armLiftProgress by animateFloatAsState(
            targetValue = if (isTonearmLifted || isDraggingArm) 1f else 0f,
            animationSpec = motion.tweenSpec(180),
            label = "vinylArmLiftShadow",
        )

        val latestArmAngle by rememberUpdatedState(effectiveArmAngle)
        val latestOnTapStage by rememberUpdatedState(onTapStage)

        val colorScheme = MaterialTheme.colorScheme
        val translucent = vinylCfg.recordFinish == app.dazzit.player.data.VinylRecordFinish.TRANSLUCENT
        val pressingTint = if (translucent && vinylCfg.translucentMatchesArtwork) {
            app.dazzit.player.ui.theme.rememberArtworkPalette(track?.uri, track?.coverUrl, track?.id).vibrant
        } else Color.White
        val density = LocalDensity.current
        val stage = LocalImmersiveStage.current
        var deckCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { deckCoords = it }
                .testTag("vinyl_turntable_stage"),
        ) {
            val stageW = constraints.maxWidth.toFloat()
            val stageH = constraints.maxHeight.toFloat()
            // Maximize platter radius dynamically while guaranteeing exact clearance for both
            // the platter rim (-1.0R..+1.0R) and the bottom-left counterweight/gimbal + open parked tonearm (+1.34R).
            val horizMarginPx = with(density) { 4.dp.toPx() }
            val vertMarginPx = with(density) { 8.dp.toPx() }
            val maxSafeRadiusPx = min(
                (stageW - horizMarginPx) * 0.49f,
                (stageH - vertMarginPx) / 2.12f,
            ).coerceIn(
                with(density) { 92.dp.toPx() },
                with(density) { 460.dp.toPx() },
            )
            val sizedRadiusPx = (maxSafeRadiusPx * vinylCfg.uiSize.coerceIn(0.50f, 1.0f))
                .coerceAtLeast(with(density) { 78.dp.toPx() })
            val effectiveScale = vinylCfg.uiScale.coerceIn(0.70f, (maxSafeRadiusPx / sizedRadiusPx).coerceIn(1.0f, 1.25f))
            val isEdgeZoomed = false
            val platterRadiusPx = (sizedRadiusPx * effectiveScale).coerceAtMost(maxSafeRadiusPx)
            val platterDiameterDp = with(density) { (platterRadiusPx * 2f).toDp() }
            val discDiameterDp = platterDiameterDp * (380f / 400f)
            val labelDiameterDp = discDiameterDp * (128f / 380f)

            val topMarginPx = ((stageH - platterRadiusPx * 2.12f) * 0.36f).coerceAtLeast(with(density) { 4.dp.toPx() })
            val platterCenter = Offset(
                x = if (isEdgeZoomed) {
                    // Keep the vinyl + left-side tonearm gimbal completely inside the viewport.
                    (stageW * 0.50f).coerceAtLeast(platterRadiusPx + with(density) { 12.dp.toPx() })
                } else {
                    stageW * 0.5f
                },
                y = topMarginPx + platterRadiusPx,
            )
            // Always use the exact reference pivot relative to platterCenter so
            // vinylArmAngleForGrooveRadius() places the stylus diamond tip DEAD-ON the
            // outer lead-in groove edge at progress = 0 and never swings off-screen!
            val pivot = Offset(
                x = platterCenter.x + (VINYL_PIVOT_REL_X_REF / 200f) * platterRadiusPx,
                y = (platterCenter.y + (VINYL_PIVOT_REL_Y_REF / 200f) * platterRadiusPx)
                    .coerceAtMost(stageH - with(density) { 28.dp.toPx() }),
            )
            val scale = platterRadiusPx / 200f
            val stylusTip = vinylStylusPositionOffset(
                pivot = pivot,
                platterRadiusPx = platterRadiusPx,
                armAngleDeg = effectiveArmAngle,
            )

            SideEffect {
                val coords = deckCoords
                if (stage != null && coords != null) {
                    stage.register(
                        ImmersiveTarget(
                            coords = coords,
                            outline = { vinylArmOutline(pivot, platterRadiusPx, effectiveArmAngle) },
                            hits = { at ->
                                val tip = vinylStylusPositionOffset(pivot, platterRadiusPx, latestArmAngle)
                                with(density) {
                                    hypot(at.x - tip.x, at.y - tip.y) <= 56.dp.toPx() ||
                                        hypot(at.x - pivot.x, at.y - pivot.y) <= 38.dp.toPx() ||
                                        distancePointToSegment(at, pivot, tip) <= 34.dp.toPx()
                                }
                            },
                            // The record is what gets placed; the arm's base hangs a little below it.
                            lyricsTop = maxOf(platterCenter.y + platterRadiusPx, pivot.y + 30f * scale) +
                                with(density) { 8.dp.toPx() },
                            machine = Rect(platterCenter, platterRadiusPx),
                        ),
                    )
                }
            }

            val discFollowTxPx by animateFloatAsState(
                targetValue = if (isDiscSwiping && !uiState.isPlaying) discTargetTxPx else 0f,
                animationSpec = if (isDiscSwiping && !uiState.isPlaying && motion.enabled) {
                    spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                } else {
                    motion.smoothSpringSpec()
                },
                label = "vinylDiscFollowTx",
            )
            val discLiftDp by animateDpAsState(
                targetValue = when {
                    isDiscHeld || (isDiscSwiping && !uiState.isPlaying) -> (-10).dp
                    isSpindleSeatingResist -> (-2).dp
                    else -> 0.dp
                },
                animationSpec = motion.smoothSpringSpec(),
                label = "vinylDiscLift",
            )
            val discInteractScale by animateFloatAsState(
                targetValue = when {
                    isDiscHeld || (isDiscSwiping && !uiState.isPlaying) -> 1.028f
                    isSpindleSeatingResist -> 1.006f
                    else -> 1f
                },
                animationSpec = motion.smoothSpringSpec(),
                label = "vinylDiscInteractScale",
            )

            // Bezel-Free Centered 12-inch Vinyl Disc Stage (or Edge-Zoomed variation shifted left)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (platterCenter.x - platterRadiusPx).roundToInt(),
                            y = (platterCenter.y - platterRadiusPx).roundToInt(),
                        )
                    }
                    .size(platterDiameterDp)
                    .recordEdge(),
                contentAlignment = Alignment.Center,
            ) {
                // Optional Strobe Rim Ticks (off by default to strictly match bezel-free HTML; customizable in Studio)
                if (vinylCfg.showStrobeTicks) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                        val outerR = size.minDimension * 0.5f
                        val tickOuter = outerR - 1.dp.toPx()
                        val tickInner = outerR - 5.dp.toPx()
                        val tickColor = colorScheme.onSurface.copy(alpha = 0.16f)
                        for (i in 0 until 72) {
                            rotate(i * 5f, pivot = c) {
                                drawLine(
                                    color = tickColor,
                                    start = Offset(c.x, c.y - tickOuter),
                                    end = Offset(c.x, c.y - tickInner),
                                    strokeWidth = 1.4.dp.toPx(),
                                    cap = StrokeCap.Butt,
                                )
                            }
                        }
                    }
                }

                // Bare Platter Chrome Spindle Pin (revealed when vinyl lifts off / swaps)
                Box(
                    modifier = Modifier
                        .size((16f * scale).dp.coerceIn(12.dp, 18.dp))
                        .shadow(4.dp, CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(colorScheme.surfaceContainerHighest)
                        .border(1.dp, colorScheme.outline, CircleShape),
                )

                // Interactive 12-inch Vinyl Disc Carrier (outer box carries lift/drag/swap + stationary specular sheen!)
                // Note: pointer events are routed cleanly from the unified top-layer turntable pointerInput below so the
                // full-size tonearm overlay never swallows paused horizontal disc swipes.
                val discDiameterPx = with(density) { discDiameterDp.toPx() }
                val combinedDiscScale = if (isSwapping) swapScale.value else discInteractScale

                Box(
                    modifier = Modifier
                        .size(discDiameterDp)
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
                                isDiscHeld || (isDiscSwiping && !uiState.isPlaying) -> {
                                    rotationX = 4f
                                    rotationY = (discFollowTxPx / discDiameterPx * 9f).coerceIn(-4.5f, 4.5f)
                                    rotationZ = (discFollowTxPx * 0.014f).coerceIn(-2f, 2f)
                                }
                            }
                        }
                        .shadow(
                            elevation = if (isDiscHeld || (isDiscSwiping && !uiState.isPlaying)) 22.dp else 18.dp,
                            shape = CircleShape,
                            clip = false,
                        )
                        .clip(CircleShape)
                        .testTag("vinyl_disc_surface"),
                    contentAlignment = Alignment.Center,
                ) {
                    // Rotating Pressed-PVC Vinyl Layer (grooves, quiet track gaps, deadwax & center label)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationZ = if (translucent && !vinylCfg.fullDiscArtwork) 0f else platterAngle() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (vinylCfg.fullDiscArtwork) {
                            app.dazzit.player.ui.components.PaintDropletArtworkSplashReveal(
                                transitionState = sharedCtx?.paintDropletState,
                                isCircular = true,
                                artworkAlpha = vinylCfg.artworkOpacity.coerceIn(0.10f, 1.0f),
                                modifier = Modifier
                                    .fillMaxSize()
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
                                    contentDescription = track?.title ?: "Full-disc vinyl artwork",
                                    maxDimPx = 640,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("vinyl_full_disc_artwork"),
                                )
                                app.dazzit.player.ui.components.ArtworkVideoLayer(circle = true)
                            }
                        }

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (vinylCfg.fullDiscArtwork) overlayZMod else Modifier),
                        ) {
                            val r = size.minDimension * 0.5f
                            val c = Offset(size.width * 0.5f, size.height * 0.5f)
                            val groovePitch = (2.4.dp.toPx()).coerceAtLeast(1.8f)
                            val labelR = r * (64f / 190f)
                            val deadwaxR = r * (86f / 190f)
                            val midTrackR = r * ((190f - 54f) / 190f)
                            val sheenGain = vinylCfg.grooveSheenIntensity

                            val isPictureDisc = vinylCfg.fullDiscArtwork ||
                                vinylCfg.recordFinish == app.dazzit.player.data.VinylRecordFinish.PICTURE_DISC
                            if (!isPictureDisc) {
                                val resolvedVinylBase = app.dazzit.player.ui.components.resolveVinylBaseColor(
                                    colorMode = vinylCfg.colorMode,
                                    customColorArgb = vinylCfg.customVinylColorArgb,
                                    albumAccent = colorScheme.primary,
                                    isFrostedDefault = false,
                                )
                                drawCustomizedVinylDisc(
                                    center = c,
                                    radius = r,
                                    labelRadius = labelR,
                                    finish = vinylCfg.recordFinish,
                                    baseColor = if (translucent) pressingTint else resolvedVinylBase,
                                    secondaryAccent = colorScheme.tertiary,
                                    platterAngleDeg = 0f,
                                    grooveSheenIntensity = sheenGain,
                                    drawGrooves = true,
                                )
                            } else {
                                // Picture-disc mode: subtle grooves + edge depth vignette over full artwork
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        0.0f to Color.Transparent,
                                        0.78f to Color.Black.copy(alpha = 0.08f),
                                        1.0f to Color.Black.copy(alpha = 0.34f),
                                        center = c,
                                        radius = r,
                                    ),
                                    radius = r,
                                    center = c,
                                )
                                var gr = r * 0.18f
                                var idx = 0
                                while (gr < r - 3.dp.toPx()) {
                                    drawCircle(
                                        color = if (idx % 2 == 0) {
                                            Color.White.copy(alpha = (0.075f * sheenGain).coerceIn(0f, 0.22f))
                                        } else {
                                            Color.Black.copy(alpha = 0.13f)
                                        },
                                        radius = gr,
                                        center = c,
                                        style = Stroke(width = 0.9.dp.toPx()),
                                    )
                                    gr += groovePitch * 1.3f
                                    idx++
                                }
                            }

                            if (!isPictureDisc) {
                                drawCircle(
                                    color = Color.Black.copy(alpha = 0.24f),
                                    radius = labelR + 1.5.dp.toPx(),
                                    center = c,
                                    style = Stroke(width = 3.dp.toPx()),
                                )
                            }
                            if (deckLight != null && !translucent) pressedSurface(Pressing.VINYL, c, deadwaxR, r * 0.965f, if (isPictureDisc) 0.35f else 1f, sheenGain, deckLight)
                            // Outer raised vinyl lip, mid-track band divider & deadwax groove ring
                            drawCircle(
                                color = colorScheme.onSurface.copy(alpha = 0.10f),
                                radius = r - 4.dp.toPx(),
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                            drawCircle(
                                color = colorScheme.onSurface.copy(alpha = 0.10f),
                                radius = midTrackR,
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                            drawCircle(
                                color = colorScheme.onSurface.copy(alpha = 0.10f),
                                radius = r * (80f / 190f),
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }

                        if (vinylCfg.fullDiscArtwork) {
                            // Picture disc retains crisp center chrome spindle pin
                            Box(
                                modifier = Modifier
                                    .then(overlayZMod)
                                    .size((16f * scale).dp.coerceIn(13.dp, 18.dp))
                                    .shadow(4.dp, CircleShape, clip = false)
                                    .clip(CircleShape)
                                    .background(colorScheme.surfaceContainerHighest)
                                    .border(1.dp, colorScheme.outline, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size((6f * scale).dp.coerceIn(5.dp, 7.dp))
                                        .clip(CircleShape)
                                        .background(colorScheme.onSurfaceVariant),
                                )
                            }
                        }
                    }

                    // Stationary Center Label Bounds Wrapper OUTSIDE rotating Box so live shared-element morph never inherits rotationZ
                    if (!vinylCfg.fullDiscArtwork) {
                        Box(
                            modifier = Modifier
                                .size(labelDiameterDp)
                                .shadow(8.dp, CircleShape, clip = false)
                                .clip(CircleShape)
                                .border(2.dp, colorScheme.outlineVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            app.dazzit.player.ui.components.PaintDropletArtworkSplashReveal(
                                transitionState = sharedCtx?.paintDropletState,
                                isCircular = true,
                                artworkAlpha = vinylCfg.artworkOpacity.coerceIn(0.10f, 1.0f),
                                modifier = Modifier
                                    .fillMaxSize()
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
                                    contentDescription = track?.title ?: "Vinyl record center label",
                                    maxDimPx = 420,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { rotationZ = platterAngle() },
                                )
                                app.dazzit.player.ui.components.ArtworkVideoLayer(Modifier.graphicsLayer { rotationZ = platterAngle() }, circle = true)
                            }
                            Box(
                                modifier = Modifier
                                    .then(overlayZMod)
                                    .size((16f * scale).dp.coerceIn(12.dp, 18.dp))
                                    .clip(CircleShape)
                                    .background(colorScheme.surfaceContainerHighest)
                                    .border(1.dp, colorScheme.outline, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size((6f * scale).dp.coerceIn(4.dp, 7.dp))
                                        .clip(CircleShape)
                                        .background(colorScheme.onSurfaceVariant),
                                )
                            }
                        }
                    }

                    // Stationary Anisotropic Specular Sheen (outside rotation layer so room light stays fixed!)
                    val sheenGain = vinylCfg.grooveSheenIntensity
                    if (sheenGain > 0.02f && !translucent) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val r = size.minDimension * 0.5f
                            val c = Offset(size.width * 0.5f, size.height * 0.5f)
                            val innerMaskR = if (vinylCfg.fullDiscArtwork) r * 0.14f else r * (65f / 190f)
                            val ringStrokeW = (r - innerMaskR).coerceAtLeast(1f)
                            val midRingR = innerMaskR + ringStrokeW * 0.5f
                            val g = sheenGain.coerceIn(0f, 1.6f)
                            rotate(24f, pivot = c) {
                                drawCircle(
                                    brush = Brush.sweepGradient(
                                        0.00f to Color.Transparent,
                                        0.04f to Color(0xFFDEF0F2).copy(alpha = (0.05f * g).coerceIn(0f, 0.25f)),
                                        0.072f to colorScheme.primary.copy(alpha = (0.16f * g).coerceIn(0f, 0.36f)),
                                        0.089f to Color.White.copy(alpha = (0.12f * g).coerceIn(0f, 0.30f)),
                                        0.122f to colorScheme.primary.copy(alpha = (0.06f * g).coerceIn(0f, 0.20f)),
                                        0.172f to Color.Transparent,
                                        0.300f to Color.White.copy(alpha = (0.035f * g).coerceIn(0f, 0.15f)),
                                        0.356f to Color.Transparent,
                                        0.544f to colorScheme.secondary.copy(alpha = (0.05f * g).coerceIn(0f, 0.20f)),
                                        0.589f to colorScheme.secondary.copy(alpha = (0.13f * g).coerceIn(0f, 0.30f)),
                                        0.608f to Color.White.copy(alpha = (0.09f * g).coerceIn(0f, 0.24f)),
                                        0.667f to Color.Transparent,
                                        0.811f to Color.White.copy(alpha = (0.03f * g).coerceIn(0f, 0.12f)),
                                        0.867f to Color.Transparent,
                                        1.00f to Color.Transparent,
                                        center = c,
                                    ),
                                    radius = midRingR,
                                    center = c,
                                    style = Stroke(width = ringStrokeW),
                                )
                            }
                        }
                    }
                }
            }

            // Bottom dark gradient fade removed so the vinyl disc stays unimpeded.

            // Bottom-Left Machined Gimbal Base, Dynamic Cast Shadow & Mirrored S-Shaped Metallic Tonearm
            // Also hosts the unified turntable gesture router so tonearm hits take priority while paused
            // horizontal swipes against the vinyl disc always lift, drag, and swap cleanly without being shadowed.
            Canvas(
                modifier = Modifier
                    .zIndex(2f)
                    .then(tonearmOverlayZMod)
                    .fillMaxSize()
                    .pointerInput(pivot, platterCenter, platterRadiusPx, vinylCfg.disableTonearmSeekbar) {
                        val stylusHitPx = 56.dp.toPx()
                        val pivotHitPx = 38.dp.toPx()
                        val wandHitPx = 34.dp.toPx()
                        val flickThresholdPx = 28.dp.toPx()
                        val touchSlopPx = viewConfiguration.touchSlop
                        val spindleClearancePx = 22.dp.toPx()
                        val swipeSwapThresholdPx = 45.dp.toPx()
                        val spindleTugThresholdPx = 42.dp.toPx()
                        val discRadiusPx = platterRadiusPx * (380f / 400f)
                        val discDiameterPxLocal = (discRadiusPx * 2f).coerceAtLeast(1f)

                        awaitEachGesture {
                            // ALWAYS suspend on awaitFirstDown first!
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (isSwapping) return@awaitEachGesture

                            val currentTip = vinylStylusPositionOffset(
                                pivot = pivot,
                                platterRadiusPx = platterRadiusPx,
                                armAngleDeg = latestArmAngle,
                            )
                            val hitsTonearm = !vinylCfg.disableTonearmSeekbar && (
                                hypot(down.position.x - currentTip.x, down.position.y - currentTip.y) <= stylusHitPx ||
                                    hypot(down.position.x - pivot.x, down.position.y - pivot.y) <= pivotHitPx ||
                                    distancePointToSegment(down.position, pivot, currentTip) <= wandHitPx
                                )

                            if (hitsTonearm) {
                                var movedPastSlop = false
                                var lastPos = down.position
                                var parkedNotified = false
                                lastArmSeekMs = -1L

                                isTonearmLifted = true

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break

                                        if (!change.pressed) {
                                            val taken = change.isConsumed
                                            change.consume()
                                            val dxTotal = lastPos.x - down.position.x
                                            isTonearmLifted = false

                                            // Only a real drag moves the needle. A tap, or a touch Android took away, does nothing.
                                            if (movedPastSlop && !taken) {
                                                val finalRatio = vinylGrooveProgressFromAngle(draggedArmAngle)
                                                val durationMs = latestDurationMs
                                                if (!isVinylTonearmParkedAngle(draggedArmAngle) && durationMs > 0L) {
                                                    val finalMs = (finalRatio * durationMs).roundToLong()
                                                    if (finalMs != lastArmSeekMs) {
                                                        latestOnSeekTo(finalMs)
                                                    }
                                                }
                                                val shouldPark =
                                                    (dxTotal > flickThresholdPx && isVinylTonearmParkedAngle(draggedArmAngle - 6f)) ||
                                                        isVinylTonearmParkedAngle(draggedArmAngle)

                                                if (shouldPark) {
                                                    if (isEngagingPlay) {
                                                        cancelEngagingPlay()
                                                    } else if (latestIsPlaying) {
                                                        suppressNextCueSfx = true
                                                        emitPlayerSfx(PlayerUiSfx.MOTOR_PAUSE)
                                                        latestOnTogglePlayPause()
                                                    } else if (latestIsGatePending) {
                                                        swapCoord.dropGate()
                                                    }
                                                    cueJob?.cancel()
                                                    cueJob = scope.launch {
                                                        armClipResistOverrideDeg = VINYL_ARM_ANGLE_CLIP_RESIST
                                                        if (animateMotion) delay(120L)
                                                        armClipResistOverrideDeg = null
                                                        emitPlayerSfx(PlayerUiSfx.VINYL_ARM_CLIP_SNAP)
                                                        scheduleArmSettleClear(240L)
                                                    }
                                                } else {
                                                    val needsAudioStart = !latestIsPlaying || latestIsGatePending
                                                    if (needsAudioStart) {
                                                        swapCoord.claimPlayback()
                                                        isArmSettling = true
                                                        isEngagingSwingingOverGroove = true
                                                        cueJob?.cancel()
                                                        cueJob = scope.launch {
                                                            if (animateMotion) delay(motion.duration(150).toLong())
                                                            isEngagingSwingingOverGroove = false
                                                            if (!isDraggingArm && !isSwapping && (!latestIsPlaying || latestIsGatePending)) {
                                                                commitPlayAfterTonearmDrop(
                                                                    if (latestIsGatePending) latestGateToken else null,
                                                                )
                                                            }
                                                            scheduleArmSettleClear(motion.duration(100).toLong())
                                                        }
                                                    } else {
                                                        scheduleArmSettleClear(240L)
                                                    }
                                                }
                                            }
                                            isDraggingArm = false
                                            break
                                        }

                                        lastPos = change.position
                                        val moveDist = hypot(
                                            change.position.x - down.position.x,
                                            change.position.y - down.position.y,
                                        )
                                        if (!movedPastSlop && moveDist >= touchSlopPx) {
                                            movedPastSlop = true
                                            cancelEngagingPlay()
                                            draggedArmAngle = armAngleAnim.value
                                            isDraggingArm = true
                                        }

                                        if (movedPastSlop) {
                                            change.consume()
                                            val rawDeg = vinylAngleFromPivotOffset(
                                                dx = change.position.x - pivot.x,
                                                dy = change.position.y - pivot.y,
                                            )
                                            val clamped = rawDeg.coerceIn(VINYL_ARM_DRAG_MIN, VINYL_ARM_DRAG_MAX)
                                            draggedArmAngle = clamped
                                            scope.launch { armAngleAnim.snapTo(clamped) }

                                            if (isVinylTonearmParkedAngle(clamped)) {
                                                if (latestIsPlaying && !parkedNotified) {
                                                    parkedNotified = true
                                                    suppressNextCueSfx = true
                                                    emitPlayerSfx(PlayerUiSfx.MOTOR_PAUSE)
                                                    latestOnTogglePlayPause()
                                                }
                                            } else {
                                                val ratio = vinylGrooveProgressFromAngle(clamped)
                                                val durationMs = latestDurationMs
                                                if (durationMs > 0L) {
                                                    val targetMs = (ratio * durationMs).roundToLong()
                                                    if (lastArmSeekMs < 0L || abs(targetMs - lastArmSeekMs) >= 120L) {
                                                        lastArmSeekMs = targetMs
                                                        latestOnSeekTo(targetMs)
                                                        emitPlayerSfx(PlayerUiSfx.VINYL_GROOVE_SEEK_TICK)
                                                    }
                                                }
                                                // Keep audio silent while arm is lifted and dragged; audio starts only on stylus drop release
                                            }
                                        }
                                    }
                                } finally {
                                    isTonearmLifted = false
                                    isDraggingArm = false
                                }
                                return@awaitEachGesture
                            }

                            // Otherwise check if the user touched anywhere on the 12-inch vinyl disc
                            val hitsDisc = hypot(
                                down.position.x - platterCenter.x,
                                down.position.y - platterCenter.y,
                            ) <= discRadiusPx * 1.08f
                            if (!hitsDisc || isDraggingArm) return@awaitEachGesture

                            val startX = down.position.x
                            val startY = down.position.y
                            var moved = false
                            var horizontalLocked = false
                            var dxTotal = 0f
                            var lastFollowTxPx = 0f

                            if (latestIsPlaying) {
                                emitPlayerSfx(PlayerUiSfx.VINYL_LOCKED_RESIST)
                            } else {
                                isDiscHeld = true
                                emitPlayerSfx(PlayerUiSfx.VINYL_DISC_LIFT)
                            }

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break

                                    if (!change.pressed) {
                                        val taken = change.isConsumed
                                        if (horizontalLocked || !moved) {
                                            change.consume()
                                        }
                                        isDiscHeld = false
                                        isDiscSwiping = false

                                        if (!moved) {
                                            if (!latestIsPlaying) {
                                                scheduleSpindleSeatPulse(preDelayMs = 220L, holdMs = 140L)
                                            }
                                            if (!taken) latestOnTapStage()
                                        } else if (latestIsPlaying) {
                                            if (abs(recordGrip.degrees) > 4f) {
                                                emitPlayerSfx(PlayerUiSfx.VINYL_LOCKED_RESIST)
                                            }
                                        } else if (!taken && horizontalLocked && abs(dxTotal) > swipeSwapThresholdPx) {
                                            val startRatio = lastFollowTxPx / discDiameterPxLocal
                                            val needsTug = abs(lastFollowTxPx) < spindleTugThresholdPx
                                            discTargetTxPx = 0f
                                            swapVinyl(
                                                dir = if (dxTotal < 0f) 1 else -1,
                                                fromSwipe = true,
                                                startTxRatio = startRatio,
                                                needsSpindleTug = needsTug,
                                            )
                                        } else {
                                            discTargetTxPx = 0f
                                            scheduleSpindleSeatPulse(preDelayMs = 280L, holdMs = 150L)
                                        }
                                        break
                                    }

                                    dxTotal = change.position.x - startX
                                    val dyTotal = change.position.y - startY
                                    val dist = hypot(dxTotal, dyTotal)
                                    if (!moved && dist > touchSlopPx) {
                                        moved = true
                                        // Allow vertical drag-to-minimize to pass through if strongly vertical
                                        if (abs(dxTotal) >= abs(dyTotal) * 0.72f) {
                                            horizontalLocked = true
                                            isDiscHeld = false
                                            isDiscSwiping = true
                                        } else if (latestIsPlaying) {
                                            // The sheet keeps this drag. The record only gives under the finger.
                                            isDiscHeld = false
                                        } else {
                                            isDiscHeld = false
                                            isDiscSwiping = false
                                            discTargetTxPx = 0f
                                            return@awaitEachGesture
                                        }
                                    }
                                    if (moved && latestIsPlaying) {
                                        recordGrip.pull(
                                            recordTurnDegrees(
                                                platterCenter, change.previousPosition, change.position, discRadiusPx * 0.3f,
                                            ),
                                        )
                                    }
                                    if (horizontalLocked) {
                                        change.consume()
                                        if (!latestIsPlaying) {
                                            val absDx = abs(dxTotal)
                                            val sgn = if (dxTotal < 0f) -1f else 1f
                                            val nextTx = if (absDx <= spindleClearancePx) {
                                                dxTotal * 0.42f
                                            } else {
                                                sgn * (spindleClearancePx * 0.42f + (absDx - spindleClearancePx) * 0.85f)
                                            }
                                            lastFollowTxPx = nextTx
                                            discTargetTxPx = nextTx
                                        }
                                    }
                                }
                            } finally {
                                isDiscHeld = false
                                isDiscSwiping = false
                                recordGrip.release()
                            }
                        }
                    },
            ) {
                // Bottom-Left Machined Gimbal Base & Anti-Skate Dial (matches #tonearm-zone 52px/40px/24px/8px)
                val baseR = 26f * scale
                drawCircle(
                    color = Color.Black.copy(alpha = 0.34f),
                    radius = baseR + 2f * scale,
                    center = Offset(pivot.x, pivot.y + 3f * scale),
                )
                drawCircle(
                    color = colorScheme.surfaceContainerHighest,
                    radius = baseR,
                    center = pivot,
                )
                drawCircle(
                    color = colorScheme.outline,
                    radius = baseR,
                    center = pivot,
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawCircle(
                    color = colorScheme.surfaceContainerHigh,
                    radius = 20f * scale,
                    center = pivot,
                )
                drawCircle(
                    color = colorScheme.outlineVariant,
                    radius = 20f * scale,
                    center = pivot,
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f),
                    ),
                )
                drawCircle(
                    color = colorScheme.surfaceContainerLow,
                    radius = 12f * scale,
                    center = pivot,
                )
                drawCircle(
                    color = colorScheme.primary.copy(alpha = 0.7f),
                    radius = 12f * scale,
                    center = pivot,
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawCircle(
                    color = colorScheme.secondary,
                    radius = 4f * scale,
                    center = pivot,
                )

                // Dynamic Cast Shadow Silhouette (separates smoothly from (2,4)dp to (11,18)dp when lifted)
                val shadowDx = (2f + 9f * armLiftProgress) * scale
                val shadowDy = (4f + 14f * armLiftProgress) * scale
                val shadowAlpha = 0.56f - 0.16f * armLiftProgress
                val shadowScale = scale * (1f - 0.04f * armLiftProgress)
                translate(left = shadowDx, top = shadowDy) {
                    rotate(effectiveArmAngle, pivot = pivot) {
                        drawTonearmGeometry(
                            pivot = pivot,
                            scale = shadowScale,
                            primaryAccent = colorScheme.primary,
                            secondaryAccent = colorScheme.secondary,
                            tertiaryAccent = colorScheme.tertiary,
                            isPlaying = isStylusActive,
                            shadowOnly = true,
                            shadowAlpha = shadowAlpha,
                            isStraight = vinylCfg.tonearmStyle == app.dazzit.player.data.VinylTonearmStyle.STYLE_2_EDGE_STRAIGHT,
                            tonearmFinish = vinylCfg.tonearmFinish,
                        )
                    }
                }

                // Articulated Brushed-Aluminum Mirrored S-Shaped Tonearm Assembly (subtle -4dp vertical lift on cue)
                translate(left = 0f, top = -4.dp.toPx() * armLiftProgress) {
                    rotate(effectiveArmAngle, pivot = pivot) {
                        drawTonearmGeometry(
                            pivot = pivot,
                            scale = scale * armLiftScale,
                            primaryAccent = colorScheme.primary,
                            secondaryAccent = colorScheme.secondary,
                            tertiaryAccent = colorScheme.tertiary,
                            isPlaying = isStylusActive,
                            shadowOnly = false,
                            isStraight = vinylCfg.tonearmStyle == app.dazzit.player.data.VinylTonearmStyle.STYLE_2_EDGE_STRAIGHT,
                            tonearmFinish = vinylCfg.tonearmFinish,
                        )
                    }
                }
            }

            // Accessible interactive handle overlay tracked cleanly to the headshell/stylus.
            // It never takes touches: the Canvas gesture handler owns the drag, and a tap does nothing.
            val touchSizeDp = 56.dp
            val touchHalfPx = with(density) { (touchSizeDp / 2).toPx() }
            val progressPct = (progress * 100f).roundToInt()
            Box(
                modifier = Modifier
                    .zIndex(3f)
                    .offset {
                        IntOffset(
                            x = (stylusTip.x - touchHalfPx).roundToInt().coerceIn(0, (stageW - touchHalfPx * 2).roundToInt().coerceAtLeast(0)),
                            y = (stylusTip.y - touchHalfPx).roundToInt().coerceIn(0, (stageH - touchHalfPx * 2).roundToInt().coerceAtLeast(0)),
                        )
                    }
                    .size(touchSizeDp)
                    .semantics {
                        contentDescription = if (vinylCfg.disableTonearmSeekbar) {
                            "Vinyl tonearm. Tonearm seekbar disabled"
                        } else {
                            "Vinyl tonearm seekbar. Drag onto record to seek or play, swing right to pause"
                        }
                        stateDescription = if (uiState.isPlaying) {
                            "Playing at $progressPct percent"
                        } else {
                            "Parked and paused"
                        }
                        onClick(label = "Toggle vinyl playback") {
                            togglePlaybackWithTonearm()
                            true
                        }
                    }
                    .testTag("vinyl_tonearm_assembly"),
            )
        }
    }
}

/** The turned arm from counterweight to headshell, following [drawTonearmGeometry]. */
private fun vinylArmOutline(pivot: Offset, platterRadiusPx: Float, angleDeg: Float): FloatArray {
    val s = platterRadiusPx / 200f
    val rad = angleDeg * PI.toFloat() / 180f
    val cosA = cos(rad)
    val sinA = sin(rad)
    // x, y and radius in platter units, before the arm turns.
    val joints = floatArrayOf(
        0f, -40f, 14f,
        0f, 0f, 19f,
        0f, 20f, 8f,
        0f, 74f, 8f,
        -8f, 154f, 8f,
        10f, 190f, 9f,
        STYLUS_LOCAL_REF_X, STYLUS_LOCAL_REF_Y, 11f,
    )
    for (i in joints.indices step 3) {
        val x = joints[i] * s
        val y = joints[i + 1] * s
        joints[i] = pivot.x + x * cosA - y * sinA
        joints[i + 1] = pivot.y + x * sinA + y * cosA
        joints[i + 2] *= s
    }
    return capsuleOutline(joints)
}

internal fun DrawScope.drawTonearmGeometry(
    pivot: Offset,
    scale: Float,
    primaryAccent: Color,
    secondaryAccent: Color,
    tertiaryAccent: Color,
    isPlaying: Boolean,
    shadowOnly: Boolean,
    shadowAlpha: Float = 0.45f,
    isStraight: Boolean = false,
    tonearmFinish: app.dazzit.player.data.VinylTonearmFinish = app.dazzit.player.data.VinylTonearmFinish.BRUSHED_SILVER,
) {
    val px = pivot.x
    val py = pivot.y
    val s = scale
    val shadowColor = Color.Black.copy(alpha = shadowAlpha)

    val armTubePath = Path().apply {
        moveTo(px, py + 10f * s)
        if (isStraight) {
            lineTo(px + 10f * s, py + 190f * s)
        } else {
            lineTo(px, py + 74f * s)
            cubicTo(
                px, py + 106f * s,
                px - 13f * s, py + 128f * s,
                px - 8f * s, py + 154f * s,
            )
            cubicTo(
                px - 4f * s, py + 171f * s,
                px + 6f * s, py + 180f * s,
                px + 10f * s, py + 190f * s,
            )
        }
    }

    if (shadowOnly) {
        drawRoundRect(
            color = shadowColor,
            topLeft = Offset(px - 12f * s, py - 45f * s),
            size = Size(24f * s, 24f * s),
            cornerRadius = CornerRadius(3f * s, 3f * s),
        )
        drawRoundRect(
            color = shadowColor,
            topLeft = Offset(px - 10f * s, py - 10f * s),
            size = Size(20f * s, 20f * s),
            cornerRadius = CornerRadius(4f * s, 4f * s),
        )
        drawPath(
            path = armTubePath,
            color = shadowColor,
            style = Stroke(width = 6.5f * s, cap = StrokeCap.Round),
        )
        rotate(-22f, pivot = Offset(px + 10f * s, py + 190f * s)) {
            drawRoundRect(
                color = shadowColor,
                topLeft = Offset(px + 3f * s, py + 193f * s),
                size = Size(14f * s, 26f * s),
                cornerRadius = CornerRadius(3f * s, 3f * s),
            )
        }
        return
    }

    val armMetalColors = when (tonearmFinish) {
        app.dazzit.player.data.VinylTonearmFinish.MATTE_BLACK -> listOf(
            Color(0xFF14171A), Color(0xFF343A40), Color(0xFF212529), Color(0xFF0E1012),
        )
        app.dazzit.player.data.VinylTonearmFinish.CHAMPAGNE_GOLD -> listOf(
            Color(0xFF7B6334), Color(0xFFE8D19A), Color(0xFFBFA062), Color(0xFF5A4622),
        )
        app.dazzit.player.data.VinylTonearmFinish.BRUSHED_SILVER -> listOf(
            Color(0xFF4A5255), Color(0xFFD4DCE0), Color(0xFF8C979B), Color(0xFF2E3436),
        )
    }
    val armMetalBrush = Brush.horizontalGradient(
        0.00f to armMetalColors[0],
        0.35f to armMetalColors[1],
        0.65f to armMetalColors[2],
        1.00f to armMetalColors[3],
        startX = px - 12f * s,
        endX = px + 14f * s,
    )
    val counterweight = if (tonearmFinish == app.dazzit.player.data.VinylTonearmFinish.BRUSHED_SILVER) {
        listOf(Color(0xFF1E2325), Color(0xFF5B6569), Color(0xFF353B3E), Color(0xFF15191A))
    } else {
        armMetalColors
    }
    val counterweightBrush = Brush.horizontalGradient(
        0.00f to counterweight[0],
        0.40f to counterweight[1],
        0.75f to counterweight[2],
        1.00f to counterweight[3],
        startX = px - 12f * s,
        endX = px + 12f * s,
    )

    // Rear Stub Shaft
    drawRoundRect(
        brush = armMetalBrush,
        topLeft = Offset(px - 2.5f * s, py - 50f * s),
        size = Size(5f * s, 44f * s),
        cornerRadius = CornerRadius(2f * s, 2f * s),
    )

    // Knurled Counterweight & Tracking-Force Scale Ring
    drawRoundRect(
        brush = counterweightBrush,
        topLeft = Offset(px - 12f * s, py - 45f * s),
        size = Size(24f * s, 24f * s),
        cornerRadius = CornerRadius(3f * s, 3f * s),
    )
    drawRoundRect(
        color = armMetalColors[2],
        topLeft = Offset(px - 12f * s, py - 45f * s),
        size = Size(24f * s, 24f * s),
        cornerRadius = CornerRadius(3f * s, 3f * s),
        style = Stroke(width = 0.9f * s),
    )
    val knurlDash = PathEffect.dashPathEffect(floatArrayOf(2f * s, 2f * s), 0f)
    drawLine(
        color = armMetalColors[2],
        start = Offset(px - 11f * s, py - 39f * s),
        end = Offset(px + 11f * s, py - 39f * s),
        strokeWidth = 0.8f * s,
        pathEffect = knurlDash,
    )
    drawLine(
        color = armMetalColors[2],
        start = Offset(px - 11f * s, py - 35f * s),
        end = Offset(px + 11f * s, py - 35f * s),
        strokeWidth = 0.8f * s,
        pathEffect = knurlDash,
    )
    drawRoundRect(
        color = Color(0xFF171C1D),
        topLeft = Offset(px - 13f * s, py - 25f * s),
        size = Size(26f * s, 4.5f * s),
        cornerRadius = CornerRadius(1.5f * s, 1.5f * s),
    )
    drawRoundRect(
        color = primaryAccent.copy(alpha = 0.9f),
        topLeft = Offset(px - 13f * s, py - 25f * s),
        size = Size(26f * s, 4.5f * s),
        cornerRadius = CornerRadius(1.5f * s, 1.5f * s),
        style = Stroke(width = 0.8f * s),
    )

    // Gimbal Yoke & Bearing Housing
    drawRoundRect(
        color = Color(0xFF23292B),
        topLeft = Offset(px - 10f * s, py - 10f * s),
        size = Size(20f * s, 20f * s),
        cornerRadius = CornerRadius(4f * s, 4f * s),
    )
    drawRoundRect(
        color = armMetalColors[1],
        topLeft = Offset(px - 10f * s, py - 10f * s),
        size = Size(20f * s, 20f * s),
        cornerRadius = CornerRadius(4f * s, 4f * s),
        style = Stroke(width = 1f * s),
    )
    drawCircle(color = Color(0xFF121617), radius = 6f * s, center = pivot)
    drawCircle(
        color = secondaryAccent,
        radius = 6f * s,
        center = pivot,
        style = Stroke(width = 1.1f * s),
    )
    drawCircle(color = primaryAccent, radius = 2.2f * s, center = pivot)

    // Mirrored S-Shaped Brushed-Aluminum Tonearm Tube + Specular Highlight
    drawPath(
        path = armTubePath,
        brush = armMetalBrush,
        style = Stroke(width = 5.5f * s, cap = StrokeCap.Round),
    )
    val armHighlightPath = Path().apply {
        moveTo(px + 1f * s, py + 12f * s)
        if (isStraight) {
            lineTo(px + 11f * s, py + 190f * s)
        } else {
            lineTo(px + 1f * s, py + 74f * s)
            cubicTo(
                px + 1f * s, py + 106f * s,
                px - 12f * s, py + 128f * s,
                px - 7f * s, py + 154f * s,
            )
            cubicTo(
                px - 3f * s, py + 171f * s,
                px + 7f * s, py + 180f * s,
                px + 11f * s, py + 190f * s,
            )
        }
    }
    drawPath(
        path = armHighlightPath,
        color = armMetalColors[1].copy(alpha = 0.75f),
        style = Stroke(width = 1.1f * s, cap = StrokeCap.Round),
    )

    // SME-Style Headshell Locking Collar + Matte-Graphite Headshell + Finger Lift
    val collarCenter = Offset(px + 10f * s, py + 190f * s)
    rotate(-22f, pivot = collarCenter) {
        val cx = collarCenter.x
        val cy = collarCenter.y

        drawRoundRect(
            brush = armMetalBrush,
            topLeft = Offset(cx - 4f * s, cy - 3f * s),
            size = Size(8f * s, 6f * s),
            cornerRadius = CornerRadius(1.5f * s, 1.5f * s),
        )
        drawRoundRect(
            color = Color(0xFF171C1D),
            topLeft = Offset(cx - 4f * s, cy - 3f * s),
            size = Size(8f * s, 6f * s),
            cornerRadius = CornerRadius(1.5f * s, 1.5f * s),
            style = Stroke(width = 0.8f * s),
        )

        val fingerLiftPath = Path().apply {
            moveTo(cx - 6f * s, cy + 12f * s)
            cubicTo(
                cx - 16f * s, cy + 12f * s,
                cx - 18f * s, cy + 22f * s,
                cx - 14f * s, cy + 28f * s,
            )
        }
        drawPath(
            path = fingerLiftPath,
            color = armMetalColors[1],
            style = Stroke(width = 2.2f * s, cap = StrokeCap.Round),
        )

        val headshellOutline = if (isPlaying) primaryAccent else tertiaryAccent
        drawRoundRect(
            color = Color(0xFF1E2426),
            topLeft = Offset(cx - 7f * s, cy + 3f * s),
            size = Size(14f * s, 26f * s),
            cornerRadius = CornerRadius(3f * s, 3f * s),
        )
        drawRoundRect(
            color = headshellOutline,
            topLeft = Offset(cx - 7f * s, cy + 3f * s),
            size = Size(14f * s, 26f * s),
            cornerRadius = CornerRadius(3f * s, 3f * s),
            style = Stroke(width = 1.2f * s),
        )

        drawLine(
            color = Color(0xFF0B0F10),
            start = Offset(cx - 2.5f * s, cy + 8f * s),
            end = Offset(cx - 2.5f * s, cy + 18f * s),
            strokeWidth = 1.8f * s,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color(0xFF0B0F10),
            start = Offset(cx + 2.5f * s, cy + 8f * s),
            end = Offset(cx + 2.5f * s, cy + 18f * s),
            strokeWidth = 1.8f * s,
            cap = StrokeCap.Round,
        )

        drawRoundRect(
            color = Color(0xFF2E3538),
            topLeft = Offset(cx - 4.5f * s, cy + 23f * s),
            size = Size(9f * s, 8f * s),
            cornerRadius = CornerRadius(1.5f * s, 1.5f * s),
        )
        drawRoundRect(
            color = Color(0xFF8C979B),
            topLeft = Offset(cx - 4.5f * s, cy + 23f * s),
            size = Size(9f * s, 8f * s),
            cornerRadius = CornerRadius(1.5f * s, 1.5f * s),
            style = Stroke(width = 0.8f * s),
        )
        drawCircle(
            color = headshellOutline.copy(alpha = 0.35f),
            radius = 5f * s,
            center = Offset(cx, cy + 29f * s),
        )
        drawCircle(
            color = headshellOutline,
            radius = 2.4f * s,
            center = Offset(cx, cy + 29f * s),
        )
    }
}
