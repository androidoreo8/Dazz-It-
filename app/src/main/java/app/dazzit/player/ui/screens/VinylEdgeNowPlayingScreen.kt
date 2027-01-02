package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.recordEdge
import app.dazzit.player.ui.components.rememberDeckLight
import app.dazzit.player.ui.components.Pressing
import app.dazzit.player.ui.components.pressedSurface
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.util.lerp
import app.dazzit.player.data.VinylEdgeDiscMaterial
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.drawCustomizedVinylDisc
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

// Angles in degrees measured clockwise from straight-down (+Y) around the top-right gimbal pivot.
// Positive angles rotate the tonearm further down-left across the cropped vinyl platter.
internal const val EDGE_ARM_PARKED_DEG = 10f

/** How far the stylus sits beside the arm tube, as a fraction of the record radius. */
private const val EDGE_TIP_OFFSET = 14f / 165f
internal const val EDGE_ARM_OUTER_DEG = 21f
internal const val EDGE_ARM_INNER_DEG = 46f
internal const val EDGE_ARM_PAUSE_THRESHOLD_DEG = 15.5f

internal fun solveEdgeTonearmAngleDeg(
    pivot: Offset,
    discCenter: Offset,
    armLengthPx: Float,
    targetRadiusPx: Float,
): Float? {
    val dx = discCenter.x - pivot.x
    val dy = discCenter.y - pivot.y
    val d = hypot(dx, dy)
    if (d < 1f || d > armLengthPx + targetRadiusPx || d < abs(armLengthPx - targetRadiusPx)) {
        return null
    }
    val a = (armLengthPx * armLengthPx - targetRadiusPx * targetRadiusPx + d * d) / (2f * d)
    val hSq = (armLengthPx * armLengthPx - a * a).coerceAtLeast(0f)
    val h = kotlin.math.sqrt(hSq)
    val mx = pivot.x + a * (dx / d)
    val my = pivot.y + a * (dy / d)
    // Choose the upper-right intersection so the bottom-right tonearm sweeps cleanly up-left across the groove arc
    val ix1 = mx + h * (-dy / d)
    val iy1 = my + h * (dx / d)
    val ix2 = mx - h * (-dy / d)
    val iy2 = my - h * (dx / d)
    val (tx, ty) = if (iy1 <= iy2) ix1 to iy1 else ix2 to iy2
    // Clockwise angle from straight-down (+Y) axis
    val rad = kotlin.math.atan2(pivot.x - tx, ty - pivot.y)
    return (rad * (180.0 / PI)).toFloat()
}

internal fun edgeTonearmTargetAngleDeg(isPlaying: Boolean, progress: Float): Float {
    if (!isPlaying) return EDGE_ARM_PARKED_DEG
    val p = progress.coerceIn(0f, 1f)
    return EDGE_ARM_OUTER_DEG + p * (EDGE_ARM_INNER_DEG - EDGE_ARM_OUTER_DEG)
}

/**
 * Maps a touch point along the wide invisible seek bar beneath the tonearm (spanning one full
 * vinyl radius) into track progress `[0f..1f]`, where right = outer lead-in groove (0%)
 * and left = inner run-out groove (100%).
 */
internal fun edgeSeekProgressFromTouchX(
    touchX: Float,
    seekBarRightX: Float,
    vinylRadiusPx: Float,
): Float {
    val span = vinylRadiusPx.coerceAtLeast(1f)
    val leftX = seekBarRightX - span
    return ((seekBarRightX - touchX) / span).coerceIn(0f, 1f)
}

internal fun isPointInEdgeInvisibleSeekBar(
    point: Offset,
    seekBarLeftX: Float,
    seekBarRightX: Float,
    seekBarTopY: Float,
    seekBarBottomY: Float,
): Boolean {
    return point.x in seekBarLeftX..seekBarRightX && point.y in seekBarTopY..seekBarBottomY
}

internal fun edgeStylusTipOffset(
    pivot: Offset,
    armLengthPx: Float,
    angleDeg: Float,
): Offset {
    val rad = angleDeg * (PI / 180.0)
    // At 0 deg the arm points straight down (+Y); positive angle swings down-left (-X, +Y)
    val dx = (-sin(rad) * armLengthPx).toFloat()
    val dy = (cos(rad) * armLengthPx).toFloat()
    return Offset(pivot.x + dx, pivot.y + dy)
}

internal data class EdgeTonearmGeometry(
    val discRadiusPx: Float,
    val discCenter: Offset,
    val labelRadiusPx: Float,
    val pivot: Offset,
    val rOuterGroove: Float,
    val rInnerGroove: Float,
    val effectiveArmLenPx: Float,
    val outerAngleDeg: Float,
    val innerAngleDeg: Float,
    val parkedAngleDeg: Float,
)

internal fun edgeArmScale(discRadiusDp: Float): Float = (discRadiusDp / 165f).coerceIn(1.12f, 1.6f)

/** Side margin that keeps a centred title clear of the arm's base plate in portrait. */
internal fun edgeTitleSideRoomDp(widthDp: Float, heightDp: Float): Float {
    val g = computeEdgeTonearmGeometry(widthDp, heightDp)
    val plateLeft = g.pivot.x - 23f * edgeArmScale(g.discRadiusPx)
    return (widthDp - plateLeft + 4f).coerceIn(0f, widthDp * 0.3f)
}

/**
 * Pure geometry solver for the Vinyl Edge Deck:
 * - Portrait: oversized left-cropped disc filling from y = 0 down to ~84% of height (capped so the
 *   left crop stays ~35% on taller phones) with the right rim at 76% of screen width.
 * - Landscape: cropped disc anchored on the left to leave room on the right for split controls.
 * - Tonearm: Edge Deck's bottom-right gimbal mount scaled mathematically relative to the disc
 *   center and radius so the stylus tracks outer -> inner grooves cleanly from 0% to 100%.
 * [maxPivotY] keeps the base above the buttons in portrait, unless that would put it in the record's middle.
 */
internal fun computeEdgeTonearmGeometry(
    widthPx: Float,
    heightPx: Float,
    maxPivotY: Float = Float.MAX_VALUE,
): EdgeTonearmGeometry {
    val wPx = widthPx.coerceAtLeast(1f)
    val hPx = heightPx.coerceAtLeast(1f)
    val isLandscape = wPx > hPx * 1.1f
    val discRadiusPx = (
        if (isLandscape) {
            hPx * 0.44f
        } else {
            min(hPx * 0.46f, wPx * 0.663f)
        }
        ).coerceAtLeast(1f)
    val discCenter = Offset(
        // In landscape, anchor the cropped vinyl firmly to the LEFT edge leaving room on the right for title/lyrics/controls.
        x = if (isLandscape) discRadiusPx * 0.42f else wPx * 0.809f - discRadiusPx,
        // Portrait follows the golden ratio: the spindle sits 0.146 in, the rim at 0.809, 0.236 of the radius runs
        // off the top and the label is 0.382 of the record.
        y = if (isLandscape) hPx * 0.05f + discRadiusPx else discRadiusPx * 0.764f,
    )
    val labelRadiusPx = discRadiusPx * if (isLandscape) 0.42f else 0.382f
    // Bottom-right gimbal mount sweeping up-left across outer -> inner grooves
    val pivot = Offset(
        x = if (isLandscape) {
            (discCenter.x + discRadiusPx * 1.24f).coerceAtMost(wPx * 0.56f)
        } else {
            (discCenter.x + discRadiusPx * 1.14f).coerceAtMost(wPx * 0.89f)
        },
        y = if (isLandscape) {
            hPx * 0.81f
        } else {
            (discCenter.y + discRadiusPx).coerceAtMost(hPx * 0.81f)
                .let { if (maxPivotY >= discCenter.y + discRadiusPx * 0.6f) minOf(it, maxPivotY) else it }
        },
    )
    return edgeGeometryOf(discRadiusPx, discCenter, labelRadiusPx, pivot, discRadiusPx * 1.32f)
}

/**
 * Portrait once the controls have faded ([t] = 1), always cut off by the left edge. Over lyrics ([solo] = 0) the
 * record ends at half the height and runs off the top; without them ([solo] = 1) it is as large as the screen
 * allows, in the middle of the height. Values in between are the way there.
 */
internal fun computeEdgeImmersiveGeometry(
    widthPx: Float, heightPx: Float, t: Float, solo: Float, maxPivotY: Float = Float.MAX_VALUE,
): EdgeTonearmGeometry {
    val rest = computeEdgeTonearmGeometry(widthPx, heightPx, maxPivotY)
    if (t <= 0f) return rest
    val w = widthPx.coerceAtLeast(1f)
    val h = heightPx.coerceAtLeast(1f)
    val r0 = rest.discRadiusPx
    val over = maxOf(0.5f * h / 1.764f, minOf(r0, 0.5f * h / 1.6f))
    val alone = maxOf(r0, minOf(0.9f * w, 0.46f * h))
    val r1 = lerp(over, alone, solo)
    val cy = lerp(0.5f * h - over, 0.5f * h, solo)
    val rim = lerp(0.83f, 0.87f, solo) * w
    val centre = lerp(rest.discCenter, Offset(minOf(rest.discCenter.x, rim - r1), cy), t)
    val r = lerp(r0, r1, t)
    val pivot = lerp(rest.pivot, Offset(lerp(0.89f, 0.92f, solo) * w, cy + 0.618f * r1), t)
    return edgeGeometryOf(r, centre, r * 0.382f, pivot, r * 1.32f)
}

/** The full landscape width includes the lyrics column. The resting deck only measures half of it. */
internal fun computeEdgeLandscapeGeometry(widthPx: Float, heightPx: Float, t: Float, solo: Float): EdgeTonearmGeometry {
    val rest = computeEdgeTonearmGeometry(widthPx / 2f, heightPx)
    if (t <= 0f) return rest
    val h = heightPx.coerceAtLeast(1f)
    val beside = minOf(0.52f * h, widthPx / 2f / 1.7f)
    val alone = 0.65f * h
    // Keep the base and swinging counterweight inside the column, even on a short screen.
    val leftX = minOf(0.72f * beside, widthPx / 2f - 1.48f * beside)
    val soloX = minOf(0.90f * alone, widthPx - 1.14f * alone - 0.17f * h)
    val targetR = lerp(beside, alone, solo)
    val targetX = lerp(leftX, soloX, solo)
    val r = lerp(rest.discRadiusPx, targetR, t)
    val centre = lerp(rest.discCenter, Offset(targetX, 0.5f * h), t)
    val pivot = lerp(rest.pivot, Offset(targetX + 1.14f * targetR, 0.76f * h), t)
    // Leave room above the cartridge when the arm is parked or lifted.
    val length = lerp(rest.effectiveArmLenPx, minOf(targetR * 1.32f, 0.66f * h), t)
    return edgeGeometryOf(r, centre, lerp(rest.labelRadiusPx, targetR * 0.42f, t), pivot, length)
}

internal fun edgeLandscapeArmUnit(radius: Float, height: Float, density: Float): Float =
    minOf(density * edgeArmScale(radius / density), height / 300f, radius / 150f)

private fun edgeGeometryOf(
    discRadiusPx: Float,
    discCenter: Offset,
    labelRadiusPx: Float,
    pivot: Offset,
    wantedArmPx: Float,
): EdgeTonearmGeometry {
    val rOuterGroove = discRadiusPx * 0.96f // Lead-in just inside the pressed rim
    val rInnerGroove = (labelRadiusPx * 1.12f).coerceAtLeast(discRadiusPx * 0.48f)
    val d = hypot(discCenter.x - pivot.x, discCenter.y - pivot.y)
    // Ensure arm reaches both rInnerGroove and rOuterGroove cleanly on any aspect ratio
    val minReachLen = kotlin.math.max(kotlin.math.abs(d - rInnerGroove), kotlin.math.abs(d - rOuterGroove))
    val maxReachLen = (d + rInnerGroove).coerceAtLeast(minReachLen + 8f)
    val desiredLen = wantedArmPx.coerceIn(minReachLen + 4f, maxReachLen - 4f)
    val outerDeg = solveEdgeTonearmAngleDeg(pivot, discCenter, desiredLen, rOuterGroove) ?: 132f
    val innerDeg = solveEdgeTonearmAngleDeg(pivot, discCenter, desiredLen, rInnerGroove) ?: 106f
    // Parked, the tube stands exactly upright beside the record. The stylus sits a little to its left.
    val uprightDeg = 180f - (kotlin.math.atan2(discRadiusPx * EDGE_TIP_OFFSET, desiredLen) * (180.0 / PI)).toFloat()
    val parkedDeg = maxOf(uprightDeg, outerDeg + 3f)
    return EdgeTonearmGeometry(
        discRadiusPx = discRadiusPx,
        discCenter = discCenter,
        labelRadiusPx = labelRadiusPx,
        pivot = pivot,
        rOuterGroove = rOuterGroove,
        rInnerGroove = rInnerGroove,
        effectiveArmLenPx = desiredLen,
        outerAngleDeg = outerDeg,
        innerAngleDeg = innerDeg,
        parkedAngleDeg = parkedDeg,
    )
}

/** The Edge arm from counterweight to cartridge, as the immersive view outlines it. [unit] is one arm unit in px. */
internal fun edgeArmOutline(
    pivot: Offset, armPx: Float, angleDeg: Float, unit: Float, curved: Boolean, padding: Float = 0f,
): FloatArray {
    // The same local shape as the drawn arm: a straight tube, then a bend to the headshell.
    val tipX = 14f * unit
    val tipY = kotlin.math.sqrt((armPx * armPx - tipX * tipX).coerceAtLeast(1f))
    val rad = edgeCanvasRotateDegForTip(angleDeg, tipX, tipY) * (PI / 180.0)
    val ux = cos(rad).toFloat()
    val uy = sin(rad).toFloat()
    val joints = floatArrayOf(
        0f, -38f * unit, 11f * unit,
        0f, -20f * unit, 11f * unit,
        0f, 0f, 21f * unit,
        0f, 21f * unit, 7f * unit,
        0f, tipY * 0.5f, 7f * unit,
        if (curved) -9f * unit else 0f, tipY * 0.78f, 7f * unit,
        tipX * 0.7f, tipY - 30f * unit, 12f * unit,
        tipX, tipY, 13f * unit,
    )
    for (i in joints.indices step 3) {
        val x = joints[i]
        val y = joints[i + 1]
        joints[i] = pivot.x + x * ux - y * uy
        joints[i + 1] = pivot.y + x * uy + y * ux
        joints[i + 2] += padding
    }
    return capsuleOutline(joints)
}

/**
 * Computes the Canvas rotation (degrees clockwise around pivot) needed so a bent headshell tip at
 * local offset `(localTipX, localTipY)` lands exactly on `targetTipAngleDeg` clockwise from +Y.
 */
internal fun edgeCanvasRotateDegForTip(
    targetTipAngleDeg: Float,
    localTipX: Float,
    localTipY: Float,
): Float {
    val localOffsetDeg = (kotlin.math.atan2(-localTipX, localTipY) * (180.0 / PI)).toFloat()
    return targetTipAngleDeg - localOffsetDeg
}

/**
 * Edge-cropped Vinyl Player variation:
 * - Oversized left-cropped vinyl disc filling most of the viewport from the left edge
 * - Toggleable Frosted Clear (default) and Gloss Black vinyl disc material
 * - Top-right machined aluminum tonearm resting cleanly on the right in paused state
 * - Wide invisible seek bar directly below the tonearm spanning the full vinyl radius
 * - Preserves Dazzit bottom player chrome and all original Vinyl swipe/spin/tap gestures
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun VinylEdgeNowPlayingScreen(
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
    onUpdateVinylConfig: (app.dazzit.player.data.VinylPlayerConfig) -> Unit = {},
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
    val tvMode = app.dazzit.player.ui.components.LocalTelevisionPlayer.current
    val animateMotion = motion.enabled && !deepPerf
    val adaptive = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val deckLight = rememberDeckLight(uiState.activeTrack)
    val scope = rememberCoroutineScope()
    val vinylCfg = uiState.settings.vinylPlayerConfig
    val isFrostedClear = vinylCfg.recordFinish == app.dazzit.player.data.VinylRecordFinish.FROSTED_CLEAR
    val translucent = vinylCfg.recordFinish == app.dazzit.player.data.VinylRecordFinish.TRANSLUCENT
    val artPalette = app.dazzit.player.ui.theme.rememberArtworkPalette(
        artworkUri = uiState.activeTrack?.uri,
        coverUrl = uiState.activeTrack?.coverUrl,
        fallbackKey = uiState.activeTrack?.album ?: uiState.activeTrack?.title,
    )

    var isSwapping by remember { mutableStateOf(false) }
    var isEngagingPlay by remember { mutableStateOf(false) }
    var engageJob by remember { mutableStateOf<Job?>(null) }
    val swapCoord = rememberDeckSwapCoordinator(
        uiState, onSkipNext, onSkipPrevious, onTogglePlayPause, onCommitMechanicalPlayback, onCancelMechanicalPlayback,
        playOnDetach = { isEngagingPlay },
    )
    var swapJob by remember { mutableStateOf<Job?>(null) }
    var isTonearmLifted by remember { mutableStateOf(false) }
    var isScrubbingBar by remember { mutableStateOf(false) }
    var isDraggingArmDirect by remember { mutableStateOf(false) }
    var draggingArmAngleDeg by remember { mutableFloatStateOf(0f) }
    var scrubPreviewProgress by remember { mutableFloatStateOf(0f) }
    var scratchOffsetDeg by remember { mutableFloatStateOf(0f) }

    val swapSlideRatio = remember { Animatable(0f) }
    val swapAlpha = remember { Animatable(1f) }
    val motorKickDeg = remember { Animatable(0f) }
    var prevIsPlaying by remember { mutableStateOf(uiState.isPlaying) }

    val basePlatterAngle = rememberContinuousSpinAngle(
        isPlaying = uiState.isPlaying && !isSwapping && !isScrubbingBar,
        degreesPerSecond = 66.67f * (vinylCfg.platterRpm / 33.3f),
        motionEnabled = if (adaptive.useSplitLandscapeLayout && !tvMode) animateMotion else motion.enabled,
        motionSpeed = motion.speed,
    )
    val recordGrip = rememberRecordGrip(animateMotion, motion.clampedSpeed)
    val platterAngle = { basePlatterAngle.value + motorKickDeg.value + scratchOffsetDeg + recordGrip.degrees }

    val latestIsPlaying by rememberUpdatedState(uiState.isPlaying)
    val latestIsGatePending by rememberUpdatedState(uiState.isMechanicalGatePending)
    val latestGateToken by rememberUpdatedState(uiState.mechanicalGateToken)
    val latestDurationMs by rememberUpdatedState(uiState.durationMs)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnCommitMechanical by rememberUpdatedState(onCommitMechanicalPlayback)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying != prevIsPlaying) {
            val nowPlaying = uiState.isPlaying
            prevIsPlaying = nowPlaying
            if (!isSwapping) {
                emitPlayerSfx(if (nowPlaying) PlayerUiSfx.MOTOR_RESUME else PlayerUiSfx.MOTOR_PAUSE)
                if (animateMotion && vinylCfg.enableMotorBacklash) {
                    val kickSpec = spring<Float>(
                        dampingRatio = 0.78f,
                        stiffness = app.dazzit.player.ui.theme.higSpringStiffness(0.24f, motion.clampedSpeed),
                    )
                    if (!nowPlaying) {
                        motorKickDeg.animateTo(motorKickDeg.value - 4f, kickSpec)
                    } else {
                        motorKickDeg.animateTo(motorKickDeg.value + 1.8f, kickSpec)
                    }
                }
            }
        }
    }

    suspend fun dropCue() {
        isTonearmLifted = true
        emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
        delay(motion.duration(130).toLong())
        isTonearmLifted = false
        emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
        delay(motion.duration(140).toLong())
    }

    fun startPlayWithCue(gateToken: Long? = null) {
        if (isEngagingPlay || latestIsPlaying) return
        if (swapCoord.isSwapping) {
            swapCoord.requestResume(true)
            return
        }
        swapCoord.claimPlayback()
        if (!animateMotion) {
            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
            val resolved = gateToken ?: if (latestIsGatePending) latestGateToken else null
            if (resolved != null) latestOnCommitMechanical(resolved) else latestOnTogglePlayPause()
            return
        }
        engageJob?.cancel()
        isEngagingPlay = true
        engageJob = scope.launch {
            try {
                dropCue()
                if (!swapCoord.ownsPlayback()) return@launch
                val resolved = gateToken ?: if (latestIsGatePending) latestGateToken else null
                if (resolved != null) latestOnCommitMechanical(resolved) else latestOnTogglePlayPause()
            } finally {
                isEngagingPlay = false
                isTonearmLifted = false
            }
        }
    }

    var lastObservedTransitionId by remember { mutableStateOf(uiState.trackTransitionEvent.eventId) }
    LaunchedEffect(uiState.mechanicalGateToken, uiState.isMechanicalGatePending, lastObservedTransitionId,
        swapCoord.isSwapping, isEngagingPlay) {
        // The automatic swap owns this gate, including when motion finishes synchronously.
        if (uiState.trackTransitionEvent.eventId != lastObservedTransitionId &&
            uiState.trackTransitionEvent.reason == app.dazzit.player.ui.TrackTransitionReason.AUTO_ADVANCE
        ) return@LaunchedEffect
        if (uiState.isMechanicalGatePending && swapCoord.wantsGate(uiState.mechanicalGateToken) && !uiState.isPlaying && !swapCoord.isSwapping && !isEngagingPlay) {
            startPlayWithCue(uiState.mechanicalGateToken)
        }
    }

    fun stopDeck() {
        if (swapCoord.cancel()) {
            swapJob?.cancel()
            isSwapping = false
            scope.launch {
                swapSlideRatio.snapTo(0f)
                swapAlpha.snapTo(1f)
            }
        }
        engageJob?.cancel()
        isEngagingPlay = false
        isTonearmLifted = false
        onStopAndReset()
    }

    fun togglePlaybackWithCue() {
        if (swapCoord.handlePlayPress()) return
        if (isEngagingPlay) {
            engageJob?.cancel()
            isEngagingPlay = false
            isTonearmLifted = false
            if (latestIsGatePending) swapCoord.dropGate()
            return
        }
        if (latestIsPlaying) {
            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
            latestOnTogglePlayPause()
        } else {
            startPlayWithCue(if (latestIsGatePending) latestGateToken else null)
        }
    }

    suspend fun cueAfterSwap(gen: Long) {
        if (!swapCoord.isCurrent(gen) || !swapCoord.resumeAfterSwap) return
        isEngagingPlay = true
        try {
            dropCue()
            swapCoord.commit(gen)
        } finally {
            if (swapCoord.isCurrent(gen)) {
                isEngagingPlay = false
                isTonearmLifted = false
            }
        }
    }

    fun swapRecord(dir: Int, callSkipCallback: Boolean = true) {
        if (callSkipCallback && swapCoord.staysPut(dir)) return
        val playRequested = isEngagingPlay || !callSkipCallback
        engageJob?.cancel()
        isEngagingPlay = false
        isTonearmLifted = false
        val start = swapCoord.requestSwap(
            dir = dir,
            currentlyPlaying = latestIsPlaying,
            playRequested = playRequested,
            callSkipCallback = callSkipCallback,
            fromSwipe = false,
        )
        swapJob?.cancel()
        isSwapping = true
        if (start.shouldPauseAudioNow) {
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
                    swapCoord.commit(start.generation)
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    isSwapping = false
                    scope.launch {
                        swapSlideRatio.snapTo(0f)
                        swapAlpha.snapTo(1f)
                    }
                }
            }
            return
        }
        swapJob = scope.launch {
            try {
                if (start.cancelOnly) {
                    val rSlide = launch { swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.85f, responseSeconds = 0.32f)) }
                    val rAlpha = launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                    rSlide.join()
                    rAlpha.join()
                    cueAfterSwap(start.generation)
                    return@launch
                }
                if (!start.wasAlreadySwapping) {
                    emitPlayerSfx(PlayerUiSfx.VINYL_DISC_LIFT)
                }
                emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SLIDE)
                val outTarget = if (start.dir > 0) -0.95f else 0.95f
                val exitSlide = launch { swapSlideRatio.animateTo(outTarget, motion.microSpringSpec()) }
                val exitAlpha = launch { swapAlpha.animateTo(0f, motion.microSpringSpec()) }
                exitSlide.join()
                exitAlpha.join()

                if (!swapCoord.isCurrent(start.generation)) return@launch
                swapCoord.applyPendingSkips(start.generation)
                swapSlideRatio.snapTo(if (start.dir > 0) 0.95f else -0.95f)
                delay(24L)

                emitPlayerSfx(PlayerUiSfx.VINYL_DISC_SEAT)
                val enterSlide = launch { swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.85f, responseSeconds = 0.34f)) }
                val enterAlpha = launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                enterSlide.join()
                enterAlpha.join()

                cueAfterSwap(start.generation)
            } finally {
                if (swapCoord.finish(start.generation)) {
                    swapSlideRatio.snapTo(0f)
                    swapAlpha.snapTo(1f)
                    isSwapping = false
                }
            }
        }
    }

    val liveProgress = if (uiState.durationMs > 0L) {
        (uiState.positionMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val effectiveProgress = if (isScrubbingBar) scrubPreviewProgress else liveProgress
    LaunchedEffect(uiState.trackTransitionEvent.eventId) {
        val ev = uiState.trackTransitionEvent
        if (ev.eventId != lastObservedTransitionId) {
            lastObservedTransitionId = ev.eventId
            if (ev.reason == app.dazzit.player.ui.TrackTransitionReason.AUTO_ADVANCE) {
                swapRecord(1, callSkipCallback = false)
            }
        }
    }

    var armGeometry by remember { mutableStateOf<EdgeTonearmGeometry?>(null) }
    var deckMoving by remember { mutableStateOf(false) }
    val activeProgress = if (isScrubbingBar) effectiveProgress else liveProgress
    val targetArmDeg = run {
        val g = armGeometry
        if (isDraggingArmDirect) {
            draggingArmAngleDeg
        } else if (g == null) {
            if (isScrubbingBar || isEngagingPlay || uiState.isPlaying) {
                EDGE_ARM_OUTER_DEG + activeProgress * (EDGE_ARM_INNER_DEG - EDGE_ARM_OUTER_DEG)
            } else {
                EDGE_ARM_PARKED_DEG
            }
        } else if (isScrubbingBar || isEngagingPlay || uiState.isPlaying) {
            val targetR = g.rOuterGroove + activeProgress * (g.rInnerGroove - g.rOuterGroove)
            solveEdgeTonearmAngleDeg(g.pivot, g.discCenter, g.effectiveArmLenPx, targetR)
                ?: (g.outerAngleDeg + activeProgress * (g.innerAngleDeg - g.outerAngleDeg))
        } else {
            g.parkedAngleDeg
        }
    }
    val animatedArmDeg by animateFloatAsState(
        targetValue = targetArmDeg,
        animationSpec = if (isScrubbingBar || isDraggingArmDirect || deckMoving || !animateMotion) {
            androidx.compose.animation.core.snap()
        } else {
            spring(dampingRatio = 0.80f, stiffness = 175f)
        },
        label = "vinylEdgeArmAngle",
    )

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
        onTogglePlayPause = ::togglePlaybackWithCue,
        onSkipNext = { swapRecord(1) },
        onSkipPrevious = { swapRecord(-1) },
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
        // Portrait uses full-bleed unclipped stage so the oversized vinyl starts at y = 0;
        // landscape keeps AnalogNowPlayingShell's split layout (left stage + right controls).
        unclippedFullScreenStage = !adaptive.useSplitLandscapeLayout,
        immersiveDeck = true,
        immersiveInLandscape = true,
        expandSplitStage = true,
        titleSideRoom = if (adaptive.useSplitLandscapeLayout) 0.dp else {
            edgeTitleSideRoomDp(adaptive.widthDp.value, adaptive.heightDp.value).dp
        },
        stageVisual = { _, _, _ ->
            val stage = LocalImmersiveStage.current
            val split = adaptive.useSplitLandscapeLayout
            var deckCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val scale = if (split && stage != null) {
                            // Keep the scale anchored to the original column as the canvas widens.
                            if (stage.spansBothColumns) transformOrigin = TransformOrigin(0.25f, 0.5f)
                            lerp(vinylCfg.uiScale, 1f, stage.move.value)
                        } else vinylCfg.uiScale
                        scaleX = scale
                        scaleY = scale
                    }
                    .onGloballyPositioned { deckCoords = it }
                    .testTag("vinyl_edge_stage"),
            ) {
                val density = LocalDensity.current
                val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

                val immersiveT = if (tvMode) 1f else (stage?.move?.value ?: 0f)
                val solo = if (tvMode) (if (uiState.showLyrics) 0f else 1f) else (stage?.centre?.value ?: 0f)
                val column = if (tvMode && !uiState.showLyrics) wPx / 2f
                    else if (split && stage?.spansBothColumns == true) wPx / 2f else wPx
                val dockTop = stage?.dockTop ?: Float.MAX_VALUE
                var deckFloor by remember { mutableFloatStateOf(Float.MAX_VALUE) }
                val geom = remember(split, column, hPx, immersiveT, solo, deckFloor) {
                    if (split) computeEdgeLandscapeGeometry(column * 2f, hPx, immersiveT, solo)
                    else {
                        val radius = computeEdgeTonearmGeometry(wPx, hPx).discRadiusPx
                        val base = 61f * density.density * edgeArmScale(radius / density.density)
                        computeEdgeImmersiveGeometry(wPx, hPx, immersiveT, solo, deckFloor - base)
                    }
                }
                val discRadiusPx = geom.discRadiusPx
                val discCenter = geom.discCenter
                val labelRadiusPx = geom.labelRadiusPx
                val pivot = geom.pivot
                val armLengthPx = geom.effectiveArmLenPx
                val normalUnit = density.density * edgeArmScale(discRadiusPx / density.density)
                val armUnit = if (split) {
                    lerp(normalUnit, edgeLandscapeArmUnit(discRadiusPx, hPx, density.density), immersiveT)
                } else normalUnit
                fun drawnLength() = if (isTonearmLifted) armLengthPx * 1.025f else armLengthPx
                fun armOutline(padding: Float = 0f) = edgeArmOutline(
                    pivot, if (split) drawnLength() else armLengthPx, animatedArmDeg, armUnit,
                    curved = vinylCfg.tonearmStyle == app.dazzit.player.data.VinylTonearmStyle.STYLE_1_FULL_PLATTER,
                    padding = padding,
                )
                fun hitsArm(at: Offset): Boolean {
                    if (split && stage?.active == true) return insideOutline(armOutline(8f * density.density), at)
                    val tip = edgeStylusTipOffset(pivot, armLengthPx, animatedArmDeg)
                    return with(density) {
                        hypot(at.x - tip.x, at.y - tip.y) <= 56.dp.toPx() ||
                            hypot(at.x - pivot.x, at.y - pivot.y) <= 40.dp.toPx() ||
                            distancePointToSegment(at, pivot, tip) <= 36.dp.toPx()
                    }
                }
                SideEffect {
                    if (armGeometry != geom) {
                        armGeometry = geom
                    }
                    deckMoving = stage?.move?.isRunning == true || stage?.centre?.isRunning == true
                    val coords = deckCoords
                    val shell = stage?.shell
                    if (!split && dockTop != Float.MAX_VALUE && coords?.isAttached == true && shell?.isAttached == true) {
                        deckFloor = coords.localPositionOf(shell, Offset(0f, dockTop)).y
                    }
                    if (stage != null && coords != null) {
                        val lyricsTop = if (split) 0f else {
                            val settled = computeEdgeImmersiveGeometry(wPx, hPx, 1f, solo = 0f)
                            val unit = density.density * edgeArmScale(settled.discRadiusPx / density.density)
                            // Below the record and the arm's base plate.
                            maxOf(settled.discCenter.y + settled.discRadiusPx, settled.pivot.y + 61f * unit) +
                                8f * density.density
                        }
                        stage.register(
                            ImmersiveTarget(
                                coords = coords,
                                outline = { armOutline() },
                                hits = ::hitsArm,
                                swallowsTap = split,
                                lyricsTop = lyricsTop,
                            ),
                        )
                    }
                }

                // Empty space beyond the arm isn't part of the seek bar or the swipe distance.
                val deckWidth = if (split) lerp(column, pivot.x + 50f * armUnit, immersiveT) else wPx
                val liveWidth by rememberUpdatedState(deckWidth)
                val liveGeometry by rememberUpdatedState(geom)
                val liveHitsArm by rememberUpdatedState { at: Offset -> hitsArm(at) }
                val slideOffsetPx = swapSlideRatio.value * deckWidth * 0.7f
                val activeCenter = Offset(discCenter.x + slideOffsetPx, discCenter.y)

                // Unified pointer handler:
                // 1) Wide invisible seek bar beneath tonearm -> radial seek + tonearm tracking
                // 2) Left vinyl platter -> needle down: only gives a little. Needle up: swipe to swap records, or spin it
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(split, hPx, if (split) null else geom, vinylCfg.disableTonearmSeekbar) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downPos = down.position

                                // Keep tracking a held finger while the landscape deck moves.
                                val start = liveGeometry
                                val seekBarRightX = (liveWidth * 0.96f).coerceAtLeast(start.discRadiusPx)
                                val seekBarLeftX = (seekBarRightX - start.discRadiusPx).coerceAtLeast(0f)
                                val seekBarTopY = (start.pivot.y - start.effectiveArmLenPx * 0.35f).coerceAtLeast(0f)
                                val seekBarBottomY = if (split) {
                                    (hPx * 0.96f).coerceAtLeast(seekBarTopY + 48f)
                                } else {
                                    (start.pivot.y + start.discRadiusPx * 0.12f).coerceIn(seekBarTopY + 48f, hPx * 0.96f)
                                }
                                val hitsTonearm = !vinylCfg.disableTonearmSeekbar && liveHitsArm(downPos)
                                val inSeekCorridor = !vinylCfg.disableTonearmSeekbar &&
                                    isPointInEdgeInvisibleSeekBar(
                                        point = downPos,
                                        seekBarLeftX = seekBarLeftX,
                                        seekBarRightX = seekBarRightX,
                                        seekBarTopY = seekBarTopY,
                                        seekBarBottomY = seekBarBottomY,
                                    )

                                var totalDx = 0f
                                var totalDy = 0f
                                var dragged = false

                                val immersiveLandscape = split && stage?.active == true
                                if (immersiveLandscape && !hitsTonearm && !inSeekCorridor &&
                                    (downPos - start.discCenter).getDistance() > start.discRadiusPx
                                ) return@awaitEachGesture

                                if (hitsTonearm) {
                                    // A wake tap leaves the needle alone. Use the same drag threshold as immersiveExit.
                                    val slop = if (immersiveLandscape) viewConfiguration.touchSlop else 10f
                                    fun liftArm() {
                                        emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                                        isTonearmLifted = true
                                    }
                                    if (!immersiveLandscape) liftArm()
                                    var draggedOffVinyl = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            val taken = change.isConsumed
                                            isTonearmLifted = false
                                            isScrubbingBar = false
                                            isDraggingArmDirect = false
                                            if (!dragged || taken) {
                                                // Only a real drag moves the needle.
                                            } else if (draggedOffVinyl) {
                                                if (latestIsPlaying) latestOnTogglePlayPause()
                                                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                                            } else if (latestDurationMs > 0L) {
                                                val targetMs = (scrubPreviewProgress * latestDurationMs).roundToLong()
                                                latestOnSeekTo(targetMs)
                                                emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                                                if (!latestIsPlaying) startPlayWithCue()
                                            }
                                            break
                                        }
                                        val delta = change.position - change.previousPosition
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        if (!dragged && hypot(totalDx, totalDy) > slop) {
                                            if (immersiveLandscape) liftArm()
                                            dragged = true
                                            isScrubbingBar = true
                                        }
                                        if (dragged) {
                                            change.consume()
                                            val current = liveGeometry
                                            // Unwrap angle smoothly around outerAngleDeg so crossing -180/+180 never teleports!
                                            val fromPivot = change.position - current.pivot
                                            val rawDeg = (kotlin.math.atan2(-fromPivot.x, fromPivot.y) * (180.0 / PI)).toFloat()
                                            var deltaDeg = rawDeg - current.outerAngleDeg
                                            while (deltaDeg > 180f) deltaDeg -= 360f
                                            while (deltaDeg < -180f) deltaDeg += 360f
                                            val unwrappedDeg = current.outerAngleDeg + deltaDeg
                                            val minDeg = minOf(current.innerAngleDeg, current.outerAngleDeg) - 2f
                                            val maxDeg = maxOf(current.parkedAngleDeg, current.outerAngleDeg) + 4f
                                            val clampedDeg = unwrappedDeg.coerceIn(minDeg, maxDeg)
                                            draggingArmAngleDeg = clampedDeg
                                            isDraggingArmDirect = true
                                            val distFromCenter = (change.position - current.discCenter).getDistance()
                                            if (distFromCenter > current.rOuterGroove * 1.04f || clampedDeg > current.outerAngleDeg + 1f) {
                                                draggedOffVinyl = true
                                            } else {
                                                draggedOffVinyl = false
                                                val span = (current.rOuterGroove - current.rInnerGroove).coerceAtLeast(1f)
                                                scrubPreviewProgress = ((current.rOuterGroove - distFromCenter) / span).coerceIn(0f, 1f)
                                            }
                                        }
                                    }
                                } else if (inSeekCorridor) {
                                    // Check if user moved into a seek drag or tapped the seek corridor
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            val taken = change.isConsumed
                                            if (taken) {
                                                isScrubbingBar = false
                                                isTonearmLifted = false
                                            } else if (isScrubbingBar) {
                                                val targetMs = (scrubPreviewProgress * latestDurationMs).roundToLong()
                                                latestOnSeekTo(targetMs)
                                                if (!latestIsPlaying && latestDurationMs > 0L) {
                                                    startPlayWithCue()
                                                }
                                                isScrubbingBar = false
                                                isTonearmLifted = false
                                            } else if (!dragged) {
                                                // Tapping inside the invisible seek corridor jumps directly to that groove!
                                                val tapProgress = edgeSeekProgressFromTouchX(
                                                    touchX = change.position.x,
                                                    seekBarRightX = seekBarRightX,
                                                    vinylRadiusPx = start.discRadiusPx,
                                                )
                                                if (latestDurationMs > 0L) {
                                                    latestOnSeekTo((tapProgress * latestDurationMs).roundToLong())
                                                    emitPlayerSfx(PlayerUiSfx.VINYL_ARM_DROP)
                                                }
                                            }
                                            break
                                        }
                                        val delta = change.position - change.previousPosition
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        if (!dragged && hypot(totalDx, totalDy) > 10f) {
                                            dragged = true
                                            isScrubbingBar = true
                                            isTonearmLifted = true
                                            emitPlayerSfx(PlayerUiSfx.VINYL_ARM_LIFT)
                                        }
                                        if (isScrubbingBar) {
                                            change.consume()
                                            scrubPreviewProgress = edgeSeekProgressFromTouchX(
                                                touchX = change.position.x,
                                                seekBarRightX = seekBarRightX,
                                                vinylRadiusPx = start.discRadiusPx,
                                            )
                                        }
                                    }
                                } else {
                                    var needleWasDown = false
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            val needleDown = latestIsPlaying || isEngagingPlay
                                            needleWasDown = needleWasDown || needleDown
                                            if (!change.pressed) {
                                                val taken = change.isConsumed
                                                // A record turned by hand carries on from where it was left.
                                                if (dragged && !taken && !needleWasDown && abs(totalDx) > liveWidth * 0.22f && abs(totalDx) > abs(totalDy) * 1.15f) {
                                                    swapRecord(if (totalDx < 0f) 1 else -1)
                                                }
                                                break
                                            }
                                            val delta = change.position - change.previousPosition
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (!dragged && hypot(totalDx, totalDy) > 14f) {
                                                dragged = true
                                                if (needleDown) emitPlayerSfx(PlayerUiSfx.VINYL_LOCKED_RESIST)
                                            }
                                            if (dragged) {
                                                change.consume()
                                                val deck = liveGeometry
                                                val turn = recordTurnDegrees(
                                                    deck.discCenter, change.previousPosition, change.position, deck.discRadiusPx * 0.3f,
                                                )
                                                if (needleDown) {
                                                    recordGrip.pull(turn)
                                                } else if (abs(totalDy) > abs(totalDx)) {
                                                    scratchOffsetDeg = (scratchOffsetDeg + turn) % SPIN_WRAP_DEGREES
                                                }
                                            }
                                        }
                                    } finally {
                                        recordGrip.release()
                                    }
                                }
                            }
                        }
                        .semantics {
                            contentDescription = "Edge-cropped Vinyl turntable with wide radial tonearm seek bar"
                        },
                ) {
                    val movingFace = vinylCfg.fullDiscArtwork && app.dazzit.player.ui.components.LocalArtworkVideo.current.attempt != null
                    val useCustomFinish = vinylCfg.recordFinish != app.dazzit.player.data.VinylRecordFinish.PLAIN ||
                        vinylCfg.colorMode != app.dazzit.player.data.VinylColorMode.BLACK
                    // 1. Vinyl Platter Canvas (Frosted Clear or Gloss Black)
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = swapAlpha.value },
                    ) {
                        // Subtle deep studio halo behind disc
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = if (translucent) 0.12f else 0.58f),
                                    Color.Black.copy(alpha = if (translucent) 0.06f else 0.24f),
                                    Color.Transparent,
                                ),
                                center = Offset(activeCenter.x + 8.dp.toPx(), activeCenter.y + 10.dp.toPx()),
                                radius = discRadiusPx * 1.07f,
                            ),
                            radius = discRadiusPx * 1.07f,
                            center = Offset(activeCenter.x + 8.dp.toPx(), activeCenter.y + 10.dp.toPx()),
                        )

                        // Disc body supporting all 19 Vinyl Record Finishes + Frosted Clear / Gloss Black modes
                        if (useCustomFinish) {
                            val resolvedBase = app.dazzit.player.ui.components.resolveVinylBaseColor(
                                colorMode = vinylCfg.colorMode,
                                customColorArgb = vinylCfg.customVinylColorArgb,
                                albumAccent = artPalette.vibrant,
                                isFrostedDefault = isFrostedClear,
                            )
                            drawCustomizedVinylDisc(
                                center = activeCenter,
                                radius = discRadiusPx,
                                labelRadius = labelRadiusPx,
                                finish = vinylCfg.recordFinish,
                                baseColor = if (translucent) {
                                    if (vinylCfg.translucentMatchesArtwork) artPalette.vibrant else Color.White
                                } else resolvedBase,
                                secondaryAccent = artPalette.secondary,
                                platterAngleDeg = platterAngle(),
                                grooveSheenIntensity = vinylCfg.grooveSheenIntensity,
                                drawGrooves = !movingFace,
                            )
                        } else {
                            if (isFrostedClear) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colorStops = arrayOf(
                                            0.00f to Color(0xFFE6EEF2).copy(alpha = 0.92f),
                                            0.52f to Color(0xFFD5E1E8).copy(alpha = 0.84f),
                                            0.78f to Color(0xFFB3C3CD).copy(alpha = 0.78f),
                                            0.96f to Color(0xFF8EA1AE).copy(alpha = 0.74f),
                                            1.00f to Color(0xFFDDE7EE).copy(alpha = 0.90f),
                                        ),
                                        center = activeCenter,
                                        radius = discRadiusPx,
                                    ),
                                    radius = discRadiusPx,
                                    center = activeCenter,
                                )
                            } else {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colorStops = arrayOf(
                                            0.00f to Color(0xFF1F2329),
                                            0.55f to Color(0xFF13161B),
                                            0.86f to Color(0xFF0A0C0F),
                                            0.98f to Color(0xFF282D35),
                                            1.00f to Color(0xFF101317),
                                        ),
                                        center = activeCenter,
                                        radius = discRadiusPx,
                                    ),
                                    radius = discRadiusPx,
                                    center = activeCenter,
                                )
                            }

                        }
                    }
                    // The edge deck intentionally extends beyond the stage. Measure the
                    // entire platter so the mask and rotation stay centered on the spindle.
                    if (movingFace) {
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            app.dazzit.player.ui.components.ArtworkVideoLayer(
                                modifier = Modifier
                                    .offset {
                                        IntOffset((activeCenter.x - discRadiusPx).roundToInt(),
                                            (activeCenter.y - discRadiusPx).roundToInt())
                                    }
                                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                                    .size(with(density) { (discRadiusPx * 2f).toDp() })
                                    .graphicsLayer {
                                        rotationZ = platterAngle()
                                        alpha = swapAlpha.value * vinylCfg.artworkOpacity
                                    }
                                    .clip(CircleShape),
                                circle = true,
                            )
                        }
                    }
                    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = swapAlpha.value }) {
                        if (!useCustomFinish || movingFace) {
                            // Conical specular sheen wedges rotating subtly with groove sheen intensity
                            val sheenAlpha = (if (isFrostedClear) 0.26f else 0.16f) * vinylCfg.grooveSheenIntensity
                            rotate(degrees = platterAngle() * 0.12f, pivot = activeCenter) {
                                drawCircle(
                                    brush = Brush.sweepGradient(
                                        colorStops = arrayOf(
                                            0.00f to Color.White.copy(alpha = sheenAlpha),
                                            0.16f to Color.Transparent,
                                            0.38f to Color.White.copy(alpha = sheenAlpha * 0.72f),
                                            0.54f to Color.Transparent,
                                            0.76f to Color.White.copy(alpha = sheenAlpha * 0.85f),
                                            0.92f to Color.Transparent,
                                            1.00f to Color.White.copy(alpha = sheenAlpha),
                                        ),
                                        center = activeCenter,
                                    ),
                                    radius = discRadiusPx * 0.985f,
                                    center = activeCenter,
                                )
                            }

                            // Concentric pressed micro-grooves
                            val grooveStart = labelRadiusPx * 1.07f
                            val grooveEnd = discRadiusPx * 0.975f
                            val grooveCount = 46
                            for (g in 0 until grooveCount) {
                                val frac = g.toFloat() / grooveCount.toFloat()
                                val r = grooveStart + (grooveEnd - grooveStart) * frac
                                val isBandBreak = g % 11 == 0
                                val ringColor = if (isFrostedClear) {
                                    if (isBandBreak) Color(0xFF5A6B76).copy(alpha = 0.42f)
                                    else if (g % 2 == 0) Color.White.copy(alpha = 0.34f)
                                    else Color(0xFF6B7C88).copy(alpha = 0.24f)
                                } else {
                                    if (isBandBreak) Color.White.copy(alpha = 0.20f)
                                    else if (g % 2 == 0) Color.White.copy(alpha = 0.08f)
                                    else Color.Black.copy(alpha = 0.42f)
                                }
                                drawCircle(
                                    color = ringColor,
                                    radius = r,
                                    center = activeCenter,
                                    style = Stroke(width = if (isBandBreak) 1.4.dp.toPx() else 0.75.dp.toPx()),
                                )
                            }

                            // Outer polished acrylic / vinyl bevel rim
                            drawCircle(
                                color = if (isFrostedClear) Color.White.copy(alpha = 0.78f) else Color(0xFF56606B).copy(alpha = 0.55f),
                                radius = discRadiusPx - 1.5.dp.toPx(),
                                center = activeCenter,
                                style = Stroke(width = 3.dp.toPx()),
                            )
                        }
                        // Soft edge where the label sits on the record.
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.26f),
                            radius = labelRadiusPx + 1.5.dp.toPx(),
                            center = activeCenter,
                            style = Stroke(width = 3.dp.toPx()),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.08f),
                            radius = labelRadiusPx + 3.5.dp.toPx(),
                            center = activeCenter,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                        if (deckLight != null && !translucent) pressedSurface(
                            Pressing.VINYL, activeCenter,
                            maxOf(labelRadiusPx, discRadiusPx * 0.45f), discRadiusPx * 0.965f,
                            if (isFrostedClear || vinylCfg.fullDiscArtwork) 0.35f else 1f,
                            vinylCfg.grooveSheenIntensity, deckLight,
                        )
                    }

                    // 2. Spinning Center Album Art Label (positioned over activeCenter)
                    val labelDiamDp = with(density) { (labelRadiusPx * 2f).toDp() }
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (activeCenter.x - labelRadiusPx).roundToInt(),
                                    y = (activeCenter.y - labelRadiusPx).roundToInt(),
                                )
                            }
                            .size(labelDiamDp)
                            .onGloballyPositioned { coords ->
                                sharedCtx?.onPlayerArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                            }
                            .graphicsLayer {
                                rotationZ = platterAngle()
                                alpha = swapAlpha.value * vinylCfg.artworkOpacity
                            }
                            .clip(CircleShape)
                            .border(
                                width = 2.dp,
                                color = if (isFrostedClear) Color.White.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.20f),
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        StitchTrackArtwork(
                            uri = uiState.activeTrack?.uri,
                            coverUrl = uiState.activeTrack?.coverUrl.orEmpty(),
                            contentDescription = uiState.activeTrack?.title ?: "Vinyl label artwork",
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (!vinylCfg.fullDiscArtwork) app.dazzit.player.ui.components.ArtworkVideoLayer(circle = true)
                        // Subtle frosted translucent glaze on clear disc
                        if (isFrostedClear) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.White.copy(alpha = 0.14f)),
                            )
                        }
                        // Machined spindle hole
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1A1E22))
                                .border(2.dp, Color(0xFFD5DDE4), CircleShape),
                        )
                    }

                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = swapAlpha.value }.recordEdge(activeCenter, discRadiusPx))

                    // 3. Machined Aluminum Tonearm Assembly (Lower-Right Pivot, Parked on Right When Paused)
                    val edgeArmColors = when (vinylCfg.tonearmFinish) {
                        app.dazzit.player.data.VinylTonearmFinish.MATTE_BLACK -> listOf(Color(0xFF1D2126), Color(0xFF3E454E), Color(0xFF15181C))
                        app.dazzit.player.data.VinylTonearmFinish.CHAMPAGNE_GOLD -> listOf(Color(0xFF9C804A), Color(0xFFF0DAA4), Color(0xFF7D6333))
                        app.dazzit.player.data.VinylTonearmFinish.BRUSHED_SILVER -> listOf(Color(0xFF94A0AA), Color(0xFFF3F7FA), Color(0xFF7F8B95))
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val shadowOffset = if (isTonearmLifted) Offset(12f * armUnit, 16f * armUnit) else Offset(5f * armUnit, 7f * armUnit)

                        // Dark rounded pivot baseplate
                        val baseW = 46f * armUnit
                        val baseH = 92f * armUnit
                        drawRoundRect(
                            color = Color(0xFF14181C),
                            topLeft = Offset(pivot.x - baseW * 0.5f, pivot.y - baseH * 0.34f),
                            size = Size(baseW, baseH),
                            cornerRadius = CornerRadius(baseW * 0.5f, baseW * 0.5f),
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.10f),
                            topLeft = Offset(pivot.x - baseW * 0.5f, pivot.y - baseH * 0.34f),
                            size = Size(baseW, baseH),
                            cornerRadius = CornerRadius(baseW * 0.5f, baseW * 0.5f),
                            style = Stroke(width = 1f * armUnit),
                        )

                        // Gimbal outer ring
                        drawCircle(
                            brush = Brush.linearGradient(
                                colors = listOf(edgeArmColors[1], lerp(edgeArmColors[2], Color.Black, 0.35f)),
                                start = Offset(pivot.x - 18f * armUnit, pivot.y - 18f * armUnit),
                                end = Offset(pivot.x + 18f * armUnit, pivot.y + 18f * armUnit),
                            ),
                            radius = 18f * armUnit,
                            center = pivot,
                        )

                        // Rotating aluminum tonearm rod + counterweight + black cartridge.
                        // Define local stylus tip so hypot(localTipX, localTipY) == armLengthPx and
                        // compensate Canvas rotation so the visible stylus dot lands exactly on the solved groove.
                        val effectiveLen = drawnLength()
                        val localTipX = 14f * armUnit
                        val localTipY = kotlin.math.sqrt(
                            (effectiveLen * effectiveLen - localTipX * localTipX).coerceAtLeast(1f),
                        )
                        val canvasRotateDeg = edgeCanvasRotateDegForTip(
                            targetTipAngleDeg = animatedArmDeg,
                            localTipX = localTipX,
                            localTipY = localTipY,
                        )
                        rotate(degrees = canvasRotateDeg, pivot = pivot) {
                            val tailLen = 36f * armUnit
                            val elbowY = pivot.y + localTipY * 0.78f
                            val tipX = pivot.x + localTipX
                            val tipY = pivot.y + localTipY

                            // Tonearm cast shadow
                            drawLine(
                                color = Color.Black.copy(alpha = 0.34f),
                                start = Offset(pivot.x, pivot.y - tailLen) + shadowOffset,
                                end = Offset(pivot.x, elbowY) + shadowOffset,
                                strokeWidth = 9f * armUnit,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color.Black.copy(alpha = 0.34f),
                                start = Offset(pivot.x, elbowY) + shadowOffset,
                                end = Offset(tipX, tipY) + shadowOffset,
                                strokeWidth = 9f * armUnit,
                                cap = StrokeCap.Round,
                            )

                            // Counterweight cylinder behind pivot
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    colors = edgeArmColors,
                                    startX = pivot.x - 10f * armUnit,
                                    endX = pivot.x + 10f * armUnit,
                                ),
                                topLeft = Offset(pivot.x - 9f * armUnit, pivot.y - tailLen - 8f * armUnit),
                                size = Size(18f * armUnit, 26f * armUnit),
                                cornerRadius = CornerRadius(4f * armUnit, 4f * armUnit),
                            )

                            // Brushed aluminum arm tube (honors Tonearm Finish + Tonearm Style!)
                            val isSCurveArm = vinylCfg.tonearmStyle == app.dazzit.player.data.VinylTonearmStyle.STYLE_1_FULL_PLATTER
                            if (isSCurveArm) {
                                val sCurvePath = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(pivot.x, pivot.y - 12f * armUnit)
                                    lineTo(pivot.x, pivot.y + localTipY * 0.35f)
                                    cubicTo(
                                        pivot.x, pivot.y + localTipY * 0.56f,
                                        pivot.x - 16f * armUnit, pivot.y + localTipY * 0.68f,
                                        pivot.x - 9f * armUnit, pivot.y + localTipY * 0.80f,
                                    )
                                    cubicTo(
                                        pivot.x - 2f * armUnit, pivot.y + localTipY * 0.88f,
                                        tipX - 2f * armUnit, tipY - 30f * armUnit,
                                        tipX, tipY - 22f * armUnit,
                                    )
                                }
                                drawPath(
                                    path = sCurvePath,
                                    brush = Brush.horizontalGradient(
                                        colors = edgeArmColors,
                                        startX = pivot.x - 16f * armUnit,
                                        endX = tipX + 6f * armUnit,
                                    ),
                                    style = Stroke(width = 7f * armUnit, cap = StrokeCap.Round),
                                )
                            } else {
                                drawLine(
                                    brush = Brush.horizontalGradient(
                                        colors = edgeArmColors,
                                        startX = pivot.x - 4f * armUnit,
                                        endX = pivot.x + 4f * armUnit,
                                    ),
                                    start = Offset(pivot.x, pivot.y - 12f * armUnit),
                                    end = Offset(pivot.x, elbowY),
                                    strokeWidth = 7f * armUnit,
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    brush = Brush.horizontalGradient(
                                        colors = edgeArmColors,
                                        startX = pivot.x - 4f * armUnit,
                                        endX = tipX + 4f * armUnit,
                                    ),
                                    start = Offset(pivot.x, elbowY),
                                    end = Offset(tipX, tipY - 22f * armUnit),
                                    strokeWidth = 6.5f * armUnit,
                                    cap = StrokeCap.Round,
                                )
                            }

                            // Machined gimbal saddle cap
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(edgeArmColors[1], edgeArmColors[0]),
                                    start = Offset(pivot.x - 14f * armUnit, pivot.y - 16f * armUnit),
                                    end = Offset(pivot.x + 14f * armUnit, pivot.y + 18f * armUnit),
                                ),
                                topLeft = Offset(pivot.x - 13f * armUnit, pivot.y - 14f * armUnit),
                                size = Size(26f * armUnit, 34f * armUnit),
                                cornerRadius = CornerRadius(7f * armUnit, 7f * armUnit),
                            )
                            drawCircle(
                                color = Color(0xFF2B3137),
                                radius = 3.2f * armUnit,
                                center = Offset(pivot.x, pivot.y - 3f * armUnit),
                            )
                            drawCircle(
                                color = Color(0xFF5A656E),
                                radius = 2.0f * armUnit,
                                center = Offset(pivot.x, pivot.y + 8f * armUnit),
                            )

                            // Matte black headshell cartridge with dual silver screws + cue finger lift
                            val cartW = 19f * armUnit
                            val cartH = 38f * armUnit
                            drawLine(
                                color = edgeArmColors[1],
                                start = Offset(tipX + cartW * 0.4f, tipY - 12f * armUnit),
                                end = Offset(tipX + cartW * 0.95f, tipY - 2f * armUnit),
                                strokeWidth = 2.4f * armUnit,
                                cap = StrokeCap.Round,
                            )
                            drawRoundRect(
                                color = Color(0xFF15181C),
                                topLeft = Offset(tipX - cartW * 0.5f, tipY - cartH + 4f * armUnit),
                                size = Size(cartW, cartH),
                                cornerRadius = CornerRadius(5f * armUnit, 5f * armUnit),
                            )
                            drawCircle(
                                color = Color(0xFFDDE5EC),
                                radius = 2f * armUnit,
                                center = Offset(tipX - 3.5f * armUnit, tipY - 17f * armUnit),
                            )
                            drawCircle(
                                color = Color(0xFFDDE5EC),
                                radius = 2f * armUnit,
                                center = Offset(tipX + 3.5f * armUnit, tipY - 17f * armUnit),
                            )
                            // Stylus tip highlight aligned identically to solved localTipX, localTipY
                            drawCircle(
                                color = Color.White,
                                radius = 2.4f * armUnit,
                                center = Offset(tipX, tipY),
                            )
                        }
                    }

                    // Top-left finish label pill removed — all finishes live unified in Settings -> Record Finish.

                    // 5. Crisp Scrub HUD Pill while dragging the wide invisible radial seek bar
                    if (isScrubbingBar && uiState.durationMs > 0L) {
                        val previewMs = (scrubPreviewProgress * uiState.durationMs).roundToLong()
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFF0E1318).copy(alpha = 0.86f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 16.dp, bottom = 12.dp)
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
                                .testTag("vinyl_edge_seek_hud"),
                        ) {
                            Text(
                                text = "${formatDurationMs(previewMs)} of ${formatDurationMs(uiState.durationMs)}",
                                style = MonoSmStyle,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}
