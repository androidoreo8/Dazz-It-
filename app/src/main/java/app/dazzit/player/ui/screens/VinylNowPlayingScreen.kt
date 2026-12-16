package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

internal const val VINYL_ARM_ANGLE_PARKED = -86f
internal const val VINYL_ARM_ANGLE_CLIP_RESIST = -89f
internal const val VINYL_ARM_ANGLE_OUTER = -100f
internal const val VINYL_ARM_ANGLE_INNER = -134f
internal const val VINYL_ARM_PAUSE_THRESHOLD = -94f
internal const val VINYL_ARM_DRAG_MIN = -134f
internal const val VINYL_ARM_DRAG_MAX = -78f
internal const val VINYL_STYLUS_ANGULAR_OFFSET_DEG = 5.49f

// Local stylus offset in HTML 200px platter-radius reference units:
// SME collar (+10, +190) + headshell rotated -22deg to stylus (0, +29) = (+20.86, +216.89).
private const val STYLUS_LOCAL_REF_X = 20.86f
private const val STYLUS_LOCAL_REF_Y = 216.89f
private const val STYLUS_RADIUS_RATIO = 217.89f / 200f
private const val ARC_START_DEG = -15.49f
private const val ARC_SWEEP_DEG = -34f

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

private fun distancePointToSegment(p: Offset, a: Offset, b: Offset): Float {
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
    onToggleAutoRomanize: () -> Unit = {},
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
    val motion = LocalDazzitMotion.current
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val scope = rememberCoroutineScope()

    // Platter motor backlash kick on pause / resume transitions
    val motorKickDeg = remember { Animatable(0f) }
    var prevIsPlaying by remember { mutableStateOf(uiState.isPlaying) }
    var isSwapping by remember { mutableStateOf(false) }

    // 5.4s per revolution (66.67 deg/sec) matching vinyl turntable HTML feel
    val basePlatterAngle = rememberContinuousSpinAngle(
        isPlaying = uiState.isPlaying && !isSwapping,
        degreesPerSecond = 66.67f,
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )
    val platterAngle = basePlatterAngle + motorKickDeg.value

    // Physical cueing & disc-swap state
    var isTonearmLifted by remember { mutableStateOf(false) }
    var armClipResistOverrideDeg by remember { mutableStateOf<Float?>(null) }
    var isArmSettling by remember { mutableStateOf(false) }
    var isGrooveSeeking by remember { mutableStateOf(false) }
    var grooveSeekOscTick by remember { mutableIntStateOf(0) }
    var vinylHintText by remember { mutableStateOf<String?>(null) }
    var hintEpoch by remember { mutableIntStateOf(0) }

    // Disc drag / spindle-resist / swap transform state
    var isDiscHeld by remember { mutableStateOf(false) }
    var isDiscSwiping by remember { mutableStateOf(false) }
    var discTargetTxPx by remember { mutableFloatStateOf(0f) }
    var discLockedResistXPx by remember { mutableFloatStateOf(0f) }
    var isSpindleSeatingResist by remember { mutableStateOf(false) }
    var swapSlideOffsetRatio by remember { mutableFloatStateOf(0f) }
    var swapScaleOverride by remember { mutableFloatStateOf(1f) }
    var swapAlphaOverride by remember { mutableFloatStateOf(1f) }
    var suppressNextCueSfx by remember { mutableStateOf(false) }

    fun showVinylHint(msg: String) {
        vinylHintText = msg
        hintEpoch++
    }

    LaunchedEffect(hintEpoch) {
        if (vinylHintText != null) {
            delay(2000L)
            vinylHintText = null
        }
    }

    // Play aged-motor backlash + arm lift/drop/clip SFX when playback state flips
    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying != prevIsPlaying) {
            val nowPlaying = uiState.isPlaying
            prevIsPlaying = nowPlaying
            val skipSfx = suppressNextCueSfx || isSwapping
            suppressNextCueSfx = false

            if (!skipSfx) {
                emitPlayerSfx(if (nowPlaying) PlayerUiSfx.MOTOR_RESUME else PlayerUiSfx.MOTOR_PAUSE)
            }

            if (!isSwapping) {
                if (!nowPlaying) {
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                    isTonearmLifted = true
                    delay(140L)
                    armClipResistOverrideDeg = VINYL_ARM_ANGLE_CLIP_RESIST
                    delay(120L)
                    armClipResistOverrideDeg = null
                    isTonearmLifted = false
                    isArmSettling = true
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_CLIP_SNAP)
                    scope.launch {
                        delay(260L)
                        isArmSettling = false
                    }
                } else {
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                    isTonearmLifted = true
                    delay(240L)
                    isTonearmLifted = false
                    isArmSettling = true
                    if (!skipSfx) emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                    scope.launch {
                        delay(260L)
                        isArmSettling = false
                    }
                }
            }

            if (motion.enabled) {
                if (!nowPlaying) {
                    motorKickDeg.animateTo(motorKickDeg.value - 4.5f, tween(180, easing = FastOutSlowInEasing))
                    motorKickDeg.animateTo(motorKickDeg.value - 4.8f, tween(420, easing = FastOutSlowInEasing))
                } else {
                    motorKickDeg.animateTo(motorKickDeg.value - 3.8f, tween(220, easing = FastOutLinearInEasing))
                    motorKickDeg.animateTo(motorKickDeg.value + 1.5f, tween(340, easing = FastOutSlowInEasing))
                }
            }
        }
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
    val latestDurationMs by rememberUpdatedState(uiState.durationMs)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    fun swapVinyl(dir: Int, fromSwipe: Boolean = false) {
        if (isSwapping) return
        isSwapping = true
        val wasPlaying = latestIsPlaying
        showVinylHint(if (dir > 0) "Swapping · Next record" else "Swapping · Previous record")

        scope.launch {
            if (wasPlaying) {
                suppressNextCueSfx = true
                latestOnTogglePlayPause()
                emitPlayerSfx(PlayerUiSfx.MOTOR_PAUSE)
                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                isTonearmLifted = true
                delay(150L)
                armClipResistOverrideDeg = VINYL_ARM_ANGLE_CLIP_RESIST
                delay(120L)
                armClipResistOverrideDeg = null
                isTonearmLifted = false
                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_CLIP_SNAP)
                delay(150L)
            }

            emitPlayerSfx(PlayerUiSfx.VINYL_SPINDLE_TUG)
            swapScaleOverride = 1.045f
            delay(140L)

            emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SLIDE)
            swapSlideOffsetRatio = if (dir > 0) -1.28f else 1.28f
            swapAlphaOverride = 0.08f
            delay(300L)

            if (dir > 0) latestOnSkipNext() else latestOnSkipPrevious()
            swapSlideOffsetRatio = if (dir > 0) 1.28f else -1.28f
            delay(40L)

            emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SLIDE)
            swapSlideOffsetRatio = 0f
            swapAlphaOverride = 1f
            swapScaleOverride = 1.015f
            delay(320L)

            isSpindleSeatingResist = true
            emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SEAT)
            swapScaleOverride = 1f
            delay(160L)
            isSpindleSeatingResist = false

            if (wasPlaying) {
                delay(140L)
                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                isTonearmLifted = true
                delay(200L)
                suppressNextCueSfx = true
                latestOnTogglePlayPause()
                emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
                delay(140L)
                isTonearmLifted = false
                isArmSettling = true
                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                delay(240L)
                isArmSettling = false
                showVinylHint("Stylus lowered · Playing")
            } else {
                showVinylHint("Loaded · Paused")
            }
            isSwapping = false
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
        onTogglePlayPause = onTogglePlayPause,
        onSkipNext = { swapVinyl(1, fromSwipe = false) },
        onSkipPrevious = { swapVinyl(-1, fromSwipe = false) },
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
        onToggleAutoRomanize = onToggleAutoRomanize,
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
    ) { track, progress, onTapStage ->
        val artSharedMod = if (sharedCtx != null && sharedVisibilityScope != null) {
            with(sharedCtx.sharedTransitionScope) {
                Modifier.sharedElement(
                    sharedContentState = rememberSharedContentState(key = "player_artwork"),
                    animatedVisibilityScope = sharedVisibilityScope,
                    boundsTransform = { _, _ -> motion.smoothSpringSpec() },
                )
            }
        } else {
            Modifier
        }

        var isDraggingArm by remember { mutableStateOf(false) }
        var draggedArmAngle by remember { mutableFloatStateOf(VINYL_ARM_ANGLE_PARKED) }
        var lastArmSeekMs by remember { mutableLongStateOf(-1L) }

        val targetArmDeg = armClipResistOverrideDeg ?: vinylTonearmTargetAngleDeg(
            isPlaying = uiState.isPlaying,
            progress = progress,
        )
        val settledArmAngle by animateFloatAsState(
            targetValue = targetArmDeg,
            animationSpec = if (motion.enabled) {
                spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow,
                )
            } else {
                motion.tweenSpec(1)
            },
            label = "vinylTonearmAngle",
        )
        val grooveStrainDeg = discLockedResistXPx * 0.18f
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
        val effectiveArmAngle = (if (isDraggingArm) draggedArmAngle else settledArmAngle) +
            grooveStrainDeg + grooveSeekJitterDeg + armSettleBounce
        val isStylusActive = if (isDraggingArm) !isVinylTonearmParkedAngle(draggedArmAngle) else uiState.isPlaying

        val armLiftScale by animateFloatAsState(
            targetValue = if (isTonearmLifted || isDraggingArm) 1.032f else 1f,
            animationSpec = motion.microSpringSpec(),
            label = "vinylArmLiftScale",
        )

        val latestArmAngle by rememberUpdatedState(effectiveArmAngle)

        val colorScheme = MaterialTheme.colorScheme
        val density = LocalDensity.current

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .testTag("vinyl_turntable_stage"),
        ) {
            val stageW = constraints.maxWidth.toFloat()
            val stageH = constraints.maxHeight.toFloat()
            val platterRadiusPx = min(stageW * 0.49f, stageH / 2.36f)
                .coerceIn(
                    with(density) { 86.dp.toPx() },
                    with(density) { 210.dp.toPx() },
                )
            val platterDiameterDp = with(density) { (platterRadiusPx * 2f).toDp() }
            val discDiameterDp = platterDiameterDp * 0.95f
            val labelDiameterDp = discDiameterDp * (128f / 380f)

            val topMarginPx = ((stageH - platterRadiusPx * 2.34f) * 0.34f).coerceAtLeast(0f)
            val platterCenter = Offset(x = stageW * 0.5f, y = topMarginPx + platterRadiusPx)
            val pivot = Offset(
                x = platterCenter.x - 0.54f * platterRadiusPx,
                y = platterCenter.y + 1.12f * platterRadiusPx,
            )
            val scale = platterRadiusPx / 200f
            val stylusTip = vinylStylusPositionOffset(
                pivot = pivot,
                platterRadiusPx = platterRadiusPx,
                armAngleDeg = effectiveArmAngle,
            )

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
            val discScale by animateFloatAsState(
                targetValue = when {
                    isSwapping -> swapScaleOverride
                    isDiscHeld || (isDiscSwiping && !uiState.isPlaying) -> 1.028f
                    isSpindleSeatingResist -> 1.008f
                    else -> 1f
                },
                animationSpec = motion.smoothSpringSpec(),
                label = "vinylDiscScale",
            )
            val animatedSwapRatio by animateFloatAsState(
                targetValue = swapSlideOffsetRatio,
                animationSpec = motion.tweenSpec(250),
                label = "vinylSwapSlide",
            )
            val animatedSwapAlpha by animateFloatAsState(
                targetValue = swapAlphaOverride,
                animationSpec = motion.tweenSpec(210),
                label = "vinylSwapAlpha",
            )

            // Centered Full-Width Machined Aluminum Platter + Bare Spindle + 12" Spinning Vinyl Disc
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (platterCenter.x - platterRadiusPx).roundToInt(),
                            y = (platterCenter.y - platterRadiusPx).roundToInt(),
                        )
                    }
                    .size(platterDiameterDp)
                    .shadow(20.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(colorScheme.surfaceContainerLowest)
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.8f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                // Machined Platter Strobe Rim Ticks, Inner Rubber Mat & Bare Center Spindle Pin
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = Offset(size.width * 0.5f, size.height * 0.5f)
                    val outerR = size.minDimension * 0.5f
                    val tickOuter = outerR - 2.dp.toPx()
                    val tickInner = outerR - 5.5.dp.toPx()
                    val tickColor = colorScheme.onSurface.copy(alpha = 0.14f)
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

                    val innerWellR = outerR - 6.dp.toPx()
                    drawCircle(
                        color = colorScheme.surfaceContainerLowest,
                        radius = innerWellR,
                        center = c,
                    )
                    drawCircle(
                        color = colorScheme.outlineVariant.copy(alpha = 0.5f),
                        radius = innerWellR,
                        center = c,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    // Exposed turntable mat rings & chrome spindle underneath vinyl during swap/lift
                    drawCircle(
                        color = colorScheme.outlineVariant.copy(alpha = 0.25f),
                        radius = innerWellR * 0.52f,
                        center = c,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    drawCircle(
                        color = colorScheme.surfaceContainerHighest,
                        radius = (8f * scale).dp.toPx().coerceIn(6.dp.toPx(), 10.dp.toPx()),
                        center = c,
                    )
                    drawCircle(
                        color = colorScheme.onSurfaceVariant,
                        radius = (3.5f * scale).dp.toPx().coerceIn(2.5.dp.toPx(), 4.5.dp.toPx()),
                        center = c,
                    )
                }

                // Spinning & Direct-Manipulated 12-inch Vinyl Disc
                val spindleClearancePx = with(density) { 22.dp.toPx() }
                val swipeSwapThresholdPx = with(density) { 45.dp.toPx() }
                val resistMaxPx = with(density) { 14.dp.toPx() }
                val discDiameterPx = with(density) { discDiameterDp.toPx() }

                Box(
                    modifier = Modifier
                        .size(discDiameterDp)
                        .offset {
                            IntOffset(
                                x = (discFollowTxPx + discLockedResistXPx + animatedSwapRatio * discDiameterPx).roundToInt(),
                                y = with(density) { discLiftDp.toPx() }.roundToInt(),
                            )
                        }
                        .graphicsLayer {
                            scaleX = discScale
                            scaleY = discScale
                            alpha = animatedSwapAlpha
                            cameraDistance = 12f * density.density
                            if (isDiscHeld || (isDiscSwiping && !uiState.isPlaying)) {
                                rotationX = 4f
                                rotationY = (discFollowTxPx / discDiameterPx * 9f).coerceIn(-4.5f, 4.5f)
                            }
                            val extraTiltRot = when {
                                isDiscSwiping && uiState.isPlaying -> discLockedResistXPx * 0.08f
                                isDiscSwiping && !uiState.isPlaying -> (discFollowTxPx * 0.014f).coerceIn(-2f, 2f)
                                else -> 0f
                            }
                            rotationZ = platterAngle + extraTiltRot
                        }
                        .shadow(
                            elevation = if (isDiscHeld || (isDiscSwiping && !uiState.isPlaying)) 18.dp else 4.dp,
                            shape = CircleShape,
                            clip = false,
                        )
                        .clip(CircleShape)
                        .border(1.dp, colorScheme.outline.copy(alpha = 0.55f), CircleShape)
                        .pointerInput(isSwapping, isDraggingArm) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                if (isSwapping || isDraggingArm) return@awaitEachGesture
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startX = down.position.x
                                val startY = down.position.y
                                var moved = false
                                var dxTotal = 0f

                                if (latestIsPlaying) {
                                    emitPlayerSfx(PlayerUiSfx.VINYL_LOCKED_RESIST)
                                } else {
                                    isDiscHeld = true
                                    emitPlayerSfx(PlayerUiSfx.VINYL_DISC_LIFT)
                                }

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break

                                    if (!change.pressed) {
                                        change.consume()
                                        isDiscHeld = false
                                        isDiscSwiping = false
                                        discLockedResistXPx = 0f

                                        if (!moved) {
                                            if (!latestIsPlaying) {
                                                // Lower back onto spindle gently after lift
                                                scope.launch {
                                                    delay(260L)
                                                    isSpindleSeatingResist = true
                                                    emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SEAT)
                                                    delay(140L)
                                                    isSpindleSeatingResist = false
                                                }
                                            }
                                            onTapStage()
                                        } else if (latestIsPlaying) {
                                            if (abs(dxTotal) > with(density) { 12.dp.toPx() }) {
                                                emitPlayerSfx(PlayerUiSfx.VINYL_LOCKED_RESIST)
                                                showVinylHint("Lift tonearm to swap vinyl")
                                            }
                                        } else if (abs(dxTotal) > swipeSwapThresholdPx) {
                                            discTargetTxPx = 0f
                                            swapVinyl(if (dxTotal < 0f) 1 else -1, fromSwipe = true)
                                        } else {
                                            discTargetTxPx = 0f
                                            scope.launch {
                                                delay(340L)
                                                isSpindleSeatingResist = true
                                                emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SEAT)
                                                delay(160L)
                                                isSpindleSeatingResist = false
                                            }
                                        }
                                        break
                                    }

                                    dxTotal = change.position.x - startX
                                    val dyTotal = change.position.y - startY
                                    val dist = hypot(dxTotal, dyTotal)
                                    if (!moved && dist > touchSlop) {
                                        moved = true
                                        isDiscHeld = false
                                        isDiscSwiping = true
                                    }
                                    if (moved && abs(dxTotal) >= abs(dyTotal) * 0.75f) {
                                        change.consume()
                                        if (latestIsPlaying) {
                                            discLockedResistXPx = (dxTotal * 0.14f).coerceIn(-resistMaxPx, resistMaxPx)
                                        } else {
                                            val absDx = abs(dxTotal)
                                            val sgn = if (dxTotal < 0f) -1f else 1f
                                            discTargetTxPx = if (absDx <= spindleClearancePx) {
                                                dxTotal * 0.42f
                                            } else {
                                                sgn * (spindleClearancePx * 0.42f + (absDx - spindleClearancePx) * 0.85f)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        .testTag("vinyl_disc_surface"),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val r = size.minDimension * 0.5f
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                        val groovePitch = (3.6.dp.toPx()).coerceAtLeast(2.2f)
                        val labelR = r * (128f / 380f)
                        val deadwaxR = r * (160f / 380f)
                        val midTrackR = r * ((380f - 108f) / 380f)

                        // Deep vinyl base
                        drawCircle(color = Color(0xFF0A0E0F), radius = r, center = c)

                        // Subtle recessed inner band right around label/deadwax
                        drawCircle(
                            color = Color(0xFF101617).copy(alpha = 0.92f),
                            radius = deadwaxR,
                            center = c,
                        )

                        // Concentric micro-grooves across playable area
                        var gr = labelR + 4.dp.toPx()
                        var idx = 0
                        while (gr < r - 3.dp.toPx()) {
                            val isHighlight = idx % 2 == 0
                            drawCircle(
                                color = if (isHighlight) {
                                    Color.White.copy(alpha = 0.048f)
                                } else {
                                    Color(0xFF151A1B).copy(alpha = 0.94f)
                                },
                                radius = gr,
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                            gr += groovePitch
                            idx++
                        }

                        // Outer raised vinyl lip, mid-track divider, and deadwax ring
                        drawCircle(
                            color = colorScheme.onSurface.copy(alpha = 0.12f),
                            radius = r - 4.dp.toPx(),
                            center = c,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.10f),
                            radius = midTrackR,
                            center = c,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.10f),
                            radius = deadwaxR,
                            center = c,
                            style = Stroke(width = 1.dp.toPx()),
                        )

                        // Anisotropic XMB dual-lobe sheen rotating with vinyl
                        rotate(35f, pivot = c) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    0.00f to Color.Transparent,
                                    0.10f to colorScheme.primary.copy(alpha = 0.12f),
                                    0.21f to Color.Transparent,
                                    0.50f to Color.Transparent,
                                    0.60f to colorScheme.secondary.copy(alpha = 0.09f),
                                    0.71f to Color.Transparent,
                                    1.00f to Color.Transparent,
                                    center = c,
                                ),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = true,
                                topLeft = Offset(c.x - r, c.y - r),
                                size = Size(r * 2f, r * 2f),
                            )
                        }
                    }

                    // Rotating Center Album Label + Chrome Spindle
                    Box(
                        modifier = Modifier
                            .size(labelDiameterDp)
                            .then(artSharedMod)
                            .shadow(8.dp, CircleShape, clip = false)
                            .clip(CircleShape)
                            .border(2.dp, colorScheme.outlineVariant, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        StitchTrackArtwork(
                            uri = track?.uri,
                            contentDescription = track?.title ?: "Vinyl record center label",
                            maxDimPx = 420,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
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
            }

            // Subtle seamless vertical fade at bottom edge of platter above lyrics/track identity
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .align(Alignment.BottomCenter)
                    .zIndex(1f)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                colorScheme.surface.copy(alpha = 0.78f),
                                colorScheme.surface,
                            ),
                        ),
                    ),
            )

            // Transient Mechanical Cue / Lock Status Pill
            AnimatedVisibility(
                visible = vinylHintText != null,
                enter = if (motion.enabled) fadeIn(motion.tweenSpec(140)) else androidx.compose.animation.EnterTransition.None,
                exit = if (motion.enabled) fadeOut(motion.tweenSpec(220)) else androidx.compose.animation.ExitTransition.None,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .zIndex(4f),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colorScheme.surfaceContainerHigh.copy(alpha = 0.90f))
                        .border(1.dp, colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = vinylHintText.orEmpty(),
                        style = MonoSmStyle,
                        color = colorScheme.primary,
                    )
                }
            }

            // Tonearm Groove Seekbar Arc, Gimbal Base, and Mirrored S-Shaped Metallic Tonearm
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .pointerInput(pivot, platterRadiusPx) {
                        val stylusHitPx = 56.dp.toPx()
                        val pivotHitPx = 38.dp.toPx()
                        val wandHitPx = 34.dp.toPx()
                        val flickThresholdPx = 28.dp.toPx()
                        val touchSlopPx = viewConfiguration.touchSlop

                        awaitEachGesture {
                            if (isSwapping) return@awaitEachGesture
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val currentTip = vinylStylusPositionOffset(
                                pivot = pivot,
                                platterRadiusPx = platterRadiusPx,
                                armAngleDeg = latestArmAngle,
                            )
                            val hitsTonearm =
                                hypot(down.position.x - currentTip.x, down.position.y - currentTip.y) <= stylusHitPx ||
                                    hypot(down.position.x - pivot.x, down.position.y - pivot.y) <= pivotHitPx ||
                                    distancePointToSegment(down.position, pivot, currentTip) <= wandHitPx

                            if (!hitsTonearm) return@awaitEachGesture

                            var movedPastSlop = false
                            var lastPos = down.position
                            var wasPlayingAtStart = latestIsPlaying
                            var parkedNotified = false
                            var resumedNotified = false
                            lastArmSeekMs = -1L

                            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                            isTonearmLifted = true

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break

                                if (!change.pressed) {
                                    change.consume()
                                    val dxTotal = lastPos.x - down.position.x
                                    isTonearmLifted = false

                                    if (!movedPastSlop) {
                                        // Direct tap on tonearm headshell / gimbal toggles play/pause cleanly
                                        latestOnTogglePlayPause()
                                    } else {
                                        val finalRatio = vinylGrooveProgressFromAngle(draggedArmAngle)
                                        val durationMs = latestDurationMs
                                        if (!isVinylTonearmParkedAngle(draggedArmAngle) && durationMs > 0L) {
                                            val finalMs = (finalRatio * durationMs).roundToLong()
                                            if (finalMs != lastArmSeekMs) {
                                                latestOnSeekTo(finalMs)
                                            }
                                        }
                                        val shouldPark = (dxTotal > flickThresholdPx && isVinylTonearmParkedAngle(draggedArmAngle - 6f)) ||
                                            isVinylTonearmParkedAngle(draggedArmAngle)

                                        if (shouldPark) {
                                            if (latestIsPlaying) {
                                                suppressNextCueSfx = true
                                                emitPlayerSfx(PlayerUiSfx.MOTOR_PAUSE)
                                                latestOnTogglePlayPause()
                                            }
                                            scope.launch {
                                                armClipResistOverrideDeg = VINYL_ARM_ANGLE_CLIP_RESIST
                                                delay(120L)
                                                armClipResistOverrideDeg = null
                                                isArmSettling = true
                                                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_CLIP_SNAP)
                                                delay(240L)
                                                isArmSettling = false
                                            }
                                            showVinylHint("Tonearm parked · Paused")
                                        } else {
                                            if (!latestIsPlaying) {
                                                suppressNextCueSfx = true
                                                emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
                                                latestOnTogglePlayPause()
                                            }
                                            isArmSettling = true
                                            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                                            scope.launch {
                                                delay(240L)
                                                isArmSettling = false
                                            }
                                            showVinylHint("Stylus lowered · Playing")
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

                                    if (isVinylTonearmParkedAngle(clamped)) {
                                        if (latestIsPlaying && !parkedNotified) {
                                            parkedNotified = true
                                            resumedNotified = false
                                            suppressNextCueSfx = true
                                            emitPlayerSfx(PlayerUiSfx.MOTOR_PAUSE)
                                            latestOnTogglePlayPause()
                                            showVinylHint("Tonearm parked · Paused")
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
                                        if (!latestIsPlaying && (!wasPlayingAtStart || parkedNotified) && !resumedNotified) {
                                            resumedNotified = true
                                            parkedNotified = false
                                            suppressNextCueSfx = true
                                            emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
                                            latestOnTogglePlayPause()
                                            showVinylHint("Pulled onto groove · Playing")
                                        }
                                    }
                                }
                            }
                        }
                    },
            ) {
                val grooveArcR = platterRadiusPx * STYLUS_RADIUS_RATIO
                val arcTopLeft = Offset(pivot.x - grooveArcR, pivot.y - grooveArcR)
                val arcSize = Size(grooveArcR * 2f, grooveArcR * 2f)

                // Dashed Groove Seekbar Arc Guide (-100deg outer groove to -134deg inner groove)
                drawArc(
                    color = colorScheme.primary.copy(alpha = 0.65f),
                    startAngle = ARC_START_DEG,
                    sweepAngle = ARC_SWEEP_DEG,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f),
                    ),
                )

                // Subtle active progress arc up to current needle groove angle
                val grooveProgress = vinylGrooveProgressFromAngle(effectiveArmAngle)
                if (!isVinylTonearmParkedAngle(effectiveArmAngle) && grooveProgress > 0.01f) {
                    drawArc(
                        color = colorScheme.primary.copy(alpha = 0.85f),
                        startAngle = ARC_START_DEG,
                        sweepAngle = ARC_SWEEP_DEG * grooveProgress,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                    )
                }

                // Bottom-Left Machined Gimbal Base & Anti-Skate Dial
                val baseR = 26f * scale
                drawCircle(
                    color = Color.Black.copy(alpha = 0.32f),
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

                // Soft Drop Shadow under Rotating Tonearm Assembly (deepens when lifted)
                val shadowDx = if (isTonearmLifted || isDraggingArm) 4.5.dp.toPx() else 2.5.dp.toPx()
                val shadowDy = if (isTonearmLifted || isDraggingArm) 8.dp.toPx() else 4.5.dp.toPx()
                translate(left = shadowDx, top = shadowDy) {
                    rotate(effectiveArmAngle, pivot = pivot) {
                        drawTonearmGeometry(
                            pivot = pivot,
                            scale = scale * armLiftScale,
                            primaryAccent = colorScheme.primary,
                            secondaryAccent = colorScheme.secondary,
                            tertiaryAccent = colorScheme.tertiary,
                            isPlaying = isStylusActive,
                            shadowOnly = true,
                        )
                    }
                }

                // Articulated Brushed-Aluminum Mirrored S-Shaped Tonearm Assembly
                rotate(effectiveArmAngle, pivot = pivot) {
                    drawTonearmGeometry(
                        pivot = pivot,
                        scale = scale * armLiftScale,
                        primaryAccent = colorScheme.primary,
                        secondaryAccent = colorScheme.secondary,
                        tertiaryAccent = colorScheme.tertiary,
                        isPlaying = isStylusActive,
                        shadowOnly = false,
                    )
                }
            }

            // Accessible interactive handle overlay tracked cleanly to the headshell/stylus
            val touchSizeDp = 56.dp
            val touchHalfPx = with(density) { (touchSizeDp / 2).toPx() }
            val progressPct = (progress * 100f).roundToInt()
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (stylusTip.x - touchHalfPx).roundToInt().coerceIn(0, (stageW - touchHalfPx * 2).roundToInt().coerceAtLeast(0)),
                            y = (stylusTip.y - touchHalfPx).roundToInt().coerceIn(0, (stageH - touchHalfPx * 2).roundToInt().coerceAtLeast(0)),
                        )
                    }
                    .size(touchSizeDp)
                    .zIndex(3f)
                    .semantics {
                        contentDescription = "Vinyl tonearm seekbar. Drag onto record to seek or play, swing right to pause, tap to toggle playback"
                        stateDescription = if (uiState.isPlaying) {
                            "Playing at $progressPct percent"
                        } else {
                            "Parked and paused"
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onTogglePlayPause,
                    )
                    .testTag("vinyl_tonearm_assembly"),
            )
        }
    }
}

private fun DrawScope.drawTonearmGeometry(
    pivot: Offset,
    scale: Float,
    primaryAccent: Color,
    secondaryAccent: Color,
    tertiaryAccent: Color,
    isPlaying: Boolean,
    shadowOnly: Boolean,
) {
    val px = pivot.x
    val py = pivot.y
    val s = scale
    val shadowColor = Color.Black.copy(alpha = 0.40f)

    // S-Tube path translated so pivot (36, 54) sits at (px, py)
    val armTubePath = Path().apply {
        moveTo(px, py + 10f * s)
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

    if (shadowOnly) {
        drawRoundRect(
            color = shadowColor,
            topLeft = Offset(px - 12f * s, py - 45f * s),
            size = Size(24f * s, 24f * s),
            cornerRadius = CornerRadius(3f * s, 3f * s),
        )
        drawPath(
            path = armTubePath,
            color = shadowColor,
            style = Stroke(width = 6f * s, cap = StrokeCap.Round),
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

    val armMetalBrush = Brush.horizontalGradient(
        0.00f to Color(0xFF4A5255),
        0.35f to Color(0xFFD4DCE0),
        0.65f to Color(0xFF8C979B),
        1.00f to Color(0xFF2E3436),
        startX = px - 12f * s,
        endX = px + 14f * s,
    )
    val counterweightBrush = Brush.horizontalGradient(
        0.00f to Color(0xFF1E2325),
        0.40f to Color(0xFF5B6569),
        0.75f to Color(0xFF353B3E),
        1.00f to Color(0xFF15191A),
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
        color = Color(0xFF6B7578),
        topLeft = Offset(px - 12f * s, py - 45f * s),
        size = Size(24f * s, 24f * s),
        cornerRadius = CornerRadius(3f * s, 3f * s),
        style = Stroke(width = 0.9f * s),
    )
    val knurlDash = PathEffect.dashPathEffect(floatArrayOf(2f * s, 2f * s), 0f)
    drawLine(
        color = Color(0xFF8C979B),
        start = Offset(px - 11f * s, py - 39f * s),
        end = Offset(px + 11f * s, py - 39f * s),
        strokeWidth = 0.8f * s,
        pathEffect = knurlDash,
    )
    drawLine(
        color = Color(0xFF8C979B),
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
        color = Color(0xFF7A8589),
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
    drawPath(
        path = armHighlightPath,
        color = Color(0xFFEEF4F6).copy(alpha = 0.65f),
        style = Stroke(width = 1.1f * s, cap = StrokeCap.Round),
    )

    // SME-Style Headshell Locking Collar + Matte-Graphite Headshell + Finger Lift
    val collarCenter = Offset(px + 10f * s, py + 190f * s)
    rotate(-22f, pivot = collarCenter) {
        val cx = collarCenter.x
        val cy = collarCenter.y

        // SME Locking Collar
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

        // Curved Metallic Finger Lift (Left-Thumb Grab Target)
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
            color = Color(0xFFD4DCE0),
            style = Stroke(width = 2.2f * s, cap = StrokeCap.Round),
        )

        // Matte-Graphite Headshell Body & Active/Parked Rim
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

        // Weight-Reduction Slots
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

        // Phono Cartridge & Glowing Stylus LED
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
