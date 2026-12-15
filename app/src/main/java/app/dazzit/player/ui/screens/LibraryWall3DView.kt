package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CardGradientStyle
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCardArtworkLayer
import app.dazzit.player.ui.components.StitchTrackArtwork
import androidx.compose.runtime.snapshotFlow
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

internal data class Wall3DGridLayout(
    val visibleCount: Int,
    val rows: Int,
    val columns: Int,
)

/**
 * Computes a finite 3D Wall grid across all [totalItems] in sorted row-major order without
 * truncation or duplicate tiles.
 */
internal fun computeWall3DGrid(
    totalItems: Int,
    configuredColumns: Int,
): Wall3DGridLayout {
    if (totalItems <= 0) return Wall3DGridLayout(visibleCount = 0, rows = 0, columns = 0)
    val safeCols = configuredColumns.coerceIn(2, 12).coerceAtMost(totalItems)
    val rows = ceil(totalItems / safeCols.toFloat()).toInt().coerceAtLeast(1)
    return Wall3DGridLayout(
        visibleCount = totalItems,
        rows = rows,
        columns = safeCols,
    )
}

/**
 * Clean, airy 3D album wall displaying every track in sorted order with camera-like 4-way
 * perspective skew, zoom bounds, subtle bottom-row reflection, and icy deceleration.
 */
@Composable
fun Wall3DLibraryStage(
    scrollMode: LibraryScrollMode,
    config: Wall3DConfig,
    autoPlayOnSelect: Boolean,
    firstTapInstaPlay: Boolean,
    items: List<LibraryBrowserItem>,
    onAutoPlayTrack: (LibraryTrack) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onShowTrackInfo: (LibraryTrack) -> Unit = {},
    onHeaderReadout: (String?) -> Unit,
    jumpIndex: Int = 0,
    jumpNonce: Int = 0,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val safeConfig = config.clamped()
    val grid = remember(items.size, safeConfig.columns) {
        computeWall3DGrid(
            totalItems = items.size,
            configuredColumns = safeConfig.columns,
        )
    }
    val visibleCount = grid.visibleCount
    val rows = grid.rows
    val cols = grid.columns

    val adaptive = LocalDazzitAdaptive.current
    val motion = LocalDazzitMotion.current
    val density = LocalDensity.current
    val emitUiTick = LocalUiSoundTick.current

    var selectedIdx by remember(visibleCount) { mutableStateOf<Int?>(null) }
    val selectedItem = selectedIdx?.takeIf { it in 0 until visibleCount }?.let { items[it] }
    val showLeftSidebar = !firstTapInstaPlay && safeConfig.showDetailsPanel && selectedItem != null

    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestAutoPlay by rememberUpdatedState(autoPlayOnSelect)
    val latestFirstTapInstaPlay by rememberUpdatedState(firstTapInstaPlay)
    val latestMotion by rememberUpdatedState(motion)
    val latestConfig by rememberUpdatedState(safeConfig)

    LaunchedEffect(selectedIdx, visibleCount, firstTapInstaPlay) {
        if (selectedIdx == null || selectedIdx !in 0 until visibleCount) {
            onHeaderReadout("$visibleCount")
        } else {
            val item = items[selectedIdx!!]
            val hint = if (firstTapInstaPlay) "PLAY" else "TAP TO PLAY"
            onHeaderReadout("${item.codecLabel} · $hint")
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("wall_3d_stage"),
    ) {
        val useDockedSplit = showLeftSidebar && maxWidth >= 560.dp

        val visibleRowTarget = min(rows.coerceAtLeast(1), safeConfig.rows.coerceIn(1, 8))
        val effectiveTileDp = remember(safeConfig.tileSizeDp, maxWidth, maxHeight, visibleRowTarget, safeConfig.tileSpacing, adaptive.isTinyScreen) {
            val base = safeConfig.tileSizeDp
            val heightBudget = ((maxHeight.value - 52f) / (visibleRowTarget * safeConfig.tileSpacing)).coerceIn(48f, 152f)
            val tinyCap = if (adaptive.isTinyScreen) 76f else base
            min(min(base, tinyCap), heightBudget).coerceAtLeast(48f).dp
        }
        val cellDp = effectiveTileDp * safeConfig.tileSpacing
        val cellPx = with(density) { cellDp.toPx() }
        val tileHalfPx = with(density) { (effectiveTileDp / 2).toPx() }
        val centerCol = (cols - 1) * 0.5f
        val centerRow = (rows - 1) * 0.5f
        val maxPanX = (centerCol * cellPx + cellPx * 0.38f).coerceAtLeast(1f)
        val maxPanY = (centerRow * cellPx + cellPx * 0.38f).coerceAtLeast(1f)

        var panX by remember(visibleCount, rows, cols) { mutableFloatStateOf(0f) }
        var panY by remember(visibleCount, rows, cols) { mutableFloatStateOf(0f) }
        var vx by remember { mutableFloatStateOf(0f) }
        var vy by remember { mutableFloatStateOf(0f) }
        var isGesturing by remember { mutableStateOf(false) }
        var stepStartPanX by remember { mutableFloatStateOf(0f) }
        var stepStartPanY by remember { mutableFloatStateOf(0f) }
        var stepAccumX by remember { mutableFloatStateOf(0f) }
        var stepAccumY by remember { mutableFloatStateOf(0f) }
        var oneStepTargetX by remember { mutableStateOf<Float?>(null) }
        var oneStepTargetY by remember { mutableStateOf<Float?>(null) }

        var rotY by remember { mutableFloatStateOf(0f) }
        var rotX by remember { mutableFloatStateOf(0f) }
        var userPinchZoom by remember { mutableFloatStateOf(1.0f) }
        var motionZoom by remember { mutableFloatStateOf(1.0f) }
        var zoomOutAmount by remember { mutableFloatStateOf(0f) }

        var shakeEnergy by remember { mutableFloatStateOf(0f) }
        var simTimeSec by remember { mutableFloatStateOf(0f) }
        var camShakeX by remember { mutableFloatStateOf(0f) }
        var camShakeY by remember { mutableFloatStateOf(0f) }
        var camShakeRoll by remember { mutableFloatStateOf(0f) }
        var camShakePitch by remember { mutableFloatStateOf(0f) }

        LaunchedEffect(safeConfig.minZoom, safeConfig.maxZoom) {
            userPinchZoom = userPinchZoom.coerceIn(safeConfig.minZoom, safeConfig.maxZoom)
        }

        LaunchedEffect(visibleCount, cellPx, rows, cols) {
            if (visibleCount > 1 && cellPx > 1f) {
                snapshotFlow {
                    val cCell = ((-panX / cellPx) + centerCol).roundToInt()
                    val rCell = ((-panY / cellPx) + centerRow).roundToInt()
                    cCell to rCell
                }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { emitUiTick() }
            }
        }

        LaunchedEffect(visibleCount, cellPx, rows, cols) {
            if (visibleCount > 1 && cellPx > 1f) {
                snapshotFlow {
                    val cCell = ((-panX / cellPx) + centerCol).coerceIn(0f, (cols - 1).coerceAtLeast(0).toFloat())
                    val rCell = ((-panY / cellPx) + centerRow).coerceIn(0f, (rows - 1).coerceAtLeast(0).toFloat())
                    (rCell * cols + cCell).coerceIn(0f, (visibleCount - 1).toFloat())
                }.collect { onLiveScrollPos?.invoke(it) }
            }
        }

        LaunchedEffect(jumpNonce) {
            if (jumpNonce > 0 && visibleCount > 0 && cols > 0) {
                val targetIdx = jumpIndex.coerceIn(0, visibleCount - 1)
                val r = targetIdx / cols
                val c = targetIdx % cols
                vx = 0f
                vy = 0f
                oneStepTargetX = (-(c - centerCol) * cellPx).coerceIn(-maxPanX, maxPanX)
                oneStepTargetY = (-(r - centerRow) * cellPx).coerceIn(-maxPanY, maxPanY)
                selectedIdx = targetIdx
                emitUiTick()
            }
        }

        LaunchedEffect(maxPanX, maxPanY) {
            var lastNanos = 0L
            var prevRotY = rotY
            var prevRotX = rotX
            var prevZoom = motionZoom
            while (true) {
                withFrameNanos { nanos ->
                    val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = nanos
                    simTimeSec += dt

                    val mode = latestScrollMode
                    if (!latestMotion.enabled) {
                        if (!isGesturing) {
                            val tX = oneStepTargetX
                            val tY = oneStepTargetY
                            if (tX != null && tY != null) {
                                panX = tX.coerceIn(-maxPanX, maxPanX)
                                panY = tY.coerceIn(-maxPanY, maxPanY)
                                oneStepTargetX = null
                                oneStepTargetY = null
                            }
                            vx = 0f
                            vy = 0f
                        }
                        zoomOutAmount = 0f
                        motionZoom = 1.0f
                        rotY = 0f
                        rotX = 0f
                        shakeEnergy = 0f
                        camShakeX = 0f
                        camShakeY = 0f
                        camShakeRoll = 0f
                        camShakePitch = 0f
                        prevRotY = 0f
                        prevRotX = 0f
                        prevZoom = 1.0f
                        return@withFrameNanos
                    }

                    if (!isGesturing) {
                        val tX = oneStepTargetX
                        val tY = oneStepTargetY
                        if (tX != null && tY != null) {
                            val stepAlpha = 1f - exp(-11.5f * latestMotion.clampedSpeed * dt)
                            val dx = tX - panX
                            val dy = tY - panY
                            panX = (panX + dx * stepAlpha).coerceIn(-maxPanX, maxPanX)
                            panY = (panY + dy * stepAlpha).coerceIn(-maxPanY, maxPanY)
                            vx = dx * stepAlpha
                            vy = dy * stepAlpha
                            if (hypot(dx, dy) < 0.6f) {
                                panX = tX.coerceIn(-maxPanX, maxPanX)
                                panY = tY.coerceIn(-maxPanY, maxPanY)
                                oneStepTargetX = null
                                oneStepTargetY = null
                                vx = 0f
                                vy = 0f
                            }
                        } else {
                            val decayRate = when (mode) {
                                LibraryScrollMode.EXPONENTIAL -> 2.45f
                                LibraryScrollMode.LINEAR -> 3.60f
                                LibraryScrollMode.FIXED,
                                LibraryScrollMode.ONE_STEP,
                                -> 56f
                            }
                            val frameStep = dt / 0.016f
                            val nextX = panX + vx * frameStep
                            val nextY = panY + vy * frameStep
                            panX = nextX.coerceIn(-maxPanX, maxPanX)
                            panY = nextY.coerceIn(-maxPanY, maxPanY)
                            if (nextX != panX) vx *= 0.40f
                            if (nextY != panY) vy *= 0.40f
                            val damp = exp(-decayRate * dt)
                            vx *= damp
                            vy *= damp
                            if (abs(vx) < 0.04f) vx = 0f
                            if (abs(vy) < 0.04f) vy = 0f
                        }
                    }

                    val speed = hypot(vx, vy)
                    val isMoving = isGesturing || speed > 0.25f

                    val targetZoomOut = if (isMoving) {
                        (0.38f + (speed / 28f)).coerceIn(0.38f, 0.92f)
                    } else {
                        0f
                    }
                    val zoomRate = (if (targetZoomOut > zoomOutAmount) 14f else 5.2f) * latestMotion.clampedSpeed
                    zoomOutAmount += (targetZoomOut - zoomOutAmount) * (1f - exp(-zoomRate * dt))
                    motionZoom = 1.0f - zoomOutAmount * 0.14f

                    // Immediate camera-follow 4-way perspective tilt: left tilts left, right tilts right, up tilts up, down tilts down
                    val skewGate = (zoomOutAmount / 0.38f).coerceIn(0f, 1f)
                    val skewFactor = latestConfig.skewIntensity
                    val expSkewY = sign(vx) * min(28f, (exp(min(abs(vx) * 0.055f, 1.95f)) - 1f) * 4.8f) * skewFactor
                    val expSkewX = -sign(vy) * min(18f, (exp(min(abs(vy) * 0.055f, 1.75f)) - 1f) * 3.5f) * skewFactor
                    val targetRotY = expSkewY * skewGate
                    val targetRotX = expSkewX * skewGate

                    val rotAlpha = 1f - exp(-9.5f * latestMotion.clampedSpeed * dt)
                    rotY += (targetRotY - rotY) * rotAlpha
                    rotX += (targetRotX - rotX) * rotAlpha
                    if (!isMoving && abs(rotY) < 0.03f) rotY = 0f
                    if (!isMoving && abs(rotX) < 0.03f) rotX = 0f

                    val rotRate = (abs(rotY - prevRotY) + abs(rotX - prevRotX)) / dt
                    val zoomDeltaRate = (abs(motionZoom - prevZoom) / dt) * 85f
                    prevRotY = rotY
                    prevRotX = rotX
                    prevZoom = motionZoom

                    if (latestConfig.cameraShake) {
                        val perspectiveActivity = (rotRate + zoomDeltaRate + speed * 3.2f) / 180f
                        val targetShake = perspectiveActivity.coerceIn(0f, 1f)
                        shakeEnergy += (targetShake - shakeEnergy) * (1f - exp(-10f * dt))

                        if (shakeEnergy > 0.004f) {
                            val intensity = latestConfig.shakeIntensity
                            val t = simTimeSec
                            camShakeX = (sin(t * 7.3f) * 0.55f + sin(t * 13.7f + 1.1f) * 0.30f) *
                                3.6f * shakeEnergy * intensity
                            camShakeY = (cos(t * 6.1f + 0.7f) * 0.55f + sin(t * 11.9f + 2.3f) * 0.30f) *
                                3.6f * shakeEnergy * intensity
                            camShakeRoll = (sin(t * 5.2f + 1.9f) * 0.65f + cos(t * 10.4f) * 0.35f) *
                                1.1f * shakeEnergy * intensity
                            camShakePitch = (sin(t * 4.7f) * 0.6f + cos(t * 9.8f) * 0.4f) *
                                0.85f * shakeEnergy * intensity
                        } else {
                            camShakeX = 0f
                            camShakeY = 0f
                            camShakeRoll = 0f
                            camShakePitch = 0f
                        }
                    } else {
                        shakeEnergy = 0f
                        camShakeX = 0f
                        camShakeY = 0f
                        camShakeRoll = 0f
                        camShakePitch = 0f
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (useDockedSplit && selectedItem != null) {
                Wall3DLeftDetailsPanel(
                    item = selectedItem,
                    artResolutionPx = safeConfig.artResolution.maxDimPx,
                    onPlay = { onActivateItem(selectedItem) },
                    onShowInfo = { onShowTrackInfo(selectedItem.primaryTrack) },
                    onClose = { selectedIdx = null },
                    compact = adaptive.isTinyScreen,
                    modifier = Modifier
                        .widthIn(min = 210.dp, max = 270.dp)
                        .fillMaxHeight()
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { selectedIdx = null },
                        )
                    }
                    .pointerInput(maxPanX, maxPanY, cellPx) {
                        detectTransformGestures { _, pan, zoomChange, _ ->
                            val moved = hypot(pan.x, pan.y) > 2f || abs(zoomChange - 1f) > 0.01f
                            if (moved) {
                                if (!isGesturing) {
                                    stepStartPanX = panX
                                    stepStartPanY = panY
                                    stepAccumX = 0f
                                    stepAccumY = 0f
                                    oneStepTargetX = null
                                    oneStepTargetY = null
                                }
                                isGesturing = true
                                userPinchZoom = (userPinchZoom * zoomChange).coerceIn(latestConfig.minZoom, latestConfig.maxZoom)
                                val zoomDiv = userPinchZoom.coerceAtLeast(0.35f)
                                val sens = latestConfig.swipeSensitivity
                                val adjPanX = (pan.x * sens) / zoomDiv
                                val adjPanY = (pan.y * sens) / zoomDiv
                                when (latestScrollMode) {
                                    LibraryScrollMode.EXPONENTIAL -> {
                                        val mag = hypot(adjPanX, adjPanY)
                                        val gain = 1f + (exp(min(mag / 26f, 1.85f)) - 1f) * 0.55f
                                        panX = (panX + adjPanX * gain).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + adjPanY * gain).coerceIn(-maxPanY, maxPanY)
                                        vx = adjPanX * gain * 0.94f
                                        vy = adjPanY * gain * 0.94f
                                    }
                                    LibraryScrollMode.LINEAR -> {
                                        panX = (panX + adjPanX).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + adjPanY).coerceIn(-maxPanY, maxPanY)
                                        vx = adjPanX * 0.88f
                                        vy = adjPanY * 0.88f
                                    }
                                    LibraryScrollMode.FIXED -> {
                                        panX = (panX + adjPanX).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + adjPanY).coerceIn(-maxPanY, maxPanY)
                                        vx = adjPanX * 0.35f
                                        vy = adjPanY * 0.35f
                                    }
                                    LibraryScrollMode.ONE_STEP -> {
                                        stepAccumX += adjPanX
                                        stepAccumY += adjPanY
                                        panX = (stepStartPanX + (stepAccumX * 0.45f).coerceIn(-cellPx * 0.55f, cellPx * 0.55f))
                                            .coerceIn(-maxPanX, maxPanX)
                                        panY = (stepStartPanY + (stepAccumY * 0.45f).coerceIn(-cellPx * 0.55f, cellPx * 0.55f))
                                            .coerceIn(-maxPanY, maxPanY)
                                        vx = adjPanX * 0.55f
                                        vy = adjPanY * 0.55f
                                    }
                                }
                            }
                        }
                    }
                    .pointerInput(maxPanX, maxPanY, cellPx) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                                if (event.changes.all { !it.pressed }) {
                                    if (isGesturing) {
                                        isGesturing = false
                                        when (latestScrollMode) {
                                            LibraryScrollMode.FIXED -> {
                                                vx = 0f
                                                vy = 0f
                                            }
                                            LibraryScrollMode.ONE_STEP -> {
                                                if (max(abs(stepAccumX), abs(stepAccumY)) > 20f) {
                                                    if (abs(stepAccumX) >= abs(stepAccumY)) {
                                                        oneStepTargetX = (stepStartPanX + sign(stepAccumX) * cellPx)
                                                            .coerceIn(-maxPanX, maxPanX)
                                                        oneStepTargetY = stepStartPanY.coerceIn(-maxPanY, maxPanY)
                                                    } else {
                                                        oneStepTargetX = stepStartPanX.coerceIn(-maxPanX, maxPanX)
                                                        oneStepTargetY = (stepStartPanY + sign(stepAccumY) * cellPx)
                                                            .coerceIn(-maxPanY, maxPanY)
                                                    }
                                                } else {
                                                    oneStepTargetX = stepStartPanX
                                                    oneStepTargetY = stepStartPanY
                                                }
                                            }
                                            LibraryScrollMode.EXPONENTIAL,
                                            LibraryScrollMode.LINEAR,
                                            -> Unit
                                        }
                                    }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                // Showroom perspective wall container: configurable resting skew + dynamic pan tilt
                val baseWallTiltY = safeConfig.restingSkewDeg
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val effectiveZoom = (userPinchZoom * motionZoom).coerceIn(
                                safeConfig.minZoom * 0.85f,
                                safeConfig.maxZoom * 1.15f,
                            )
                            scaleX = effectiveZoom
                            scaleY = effectiveZoom
                            rotationX = rotX + camShakePitch
                            rotationY = baseWallTiltY + rotY
                            rotationZ = camShakeRoll
                            translationX = camShakeX.dp.toPx()
                            translationY = camShakeY.dp.toPx()
                            cameraDistance = 14f * density.density
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val maxWidthPx = with(density) { this@BoxWithConstraints.maxWidth.toPx() }
                    val maxHeightPx = with(density) { this@BoxWithConstraints.maxHeight.toPx() }
                    val cullZoomFloor = (userPinchZoom * motionZoom).coerceAtLeast(safeConfig.minZoom * 0.72f)
                    val cullHalfW = (maxWidthPx * 0.55f) / cullZoomFloor + cellPx * 2.0f
                    val cullHalfH = (maxHeightPx * 0.55f) / cullZoomFloor + cellPx * 2.2f

                    for (linearIdx in 0 until visibleCount) {
                        val r = linearIdx / cols
                        val c = linearIdx % cols
                        val approxX = (c - centerCol) * cellPx + panX
                        val approxY = (r - centerRow) * cellPx + panY
                        if (abs(approxX) > cullHalfW || abs(approxY) > cullHalfH) continue
                        val isBottomRow = r == rows - 1
                        key(linearIdx) {
                            val isSelected = linearIdx == selectedIdx
                            val item = items[linearIdx]
                            val liftAnim = remember { Animatable(0f) }

                            LaunchedEffect(isSelected) {
                                if (latestMotion.enabled) {
                                    liftAnim.animateTo(
                                        targetValue = if (isSelected) 1f else 0f,
                                        animationSpec = latestMotion.springSpec(
                                            dampingRatio = 0.84f,
                                            baseStiffness = 260f,
                                        ),
                                    )
                                } else {
                                    liftAnim.snapTo(if (isSelected) 1f else 0f)
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .offset {
                                        val baseWx = (c - centerCol) * cellPx + panX
                                        val baseWy = (r - centerRow) * cellPx + panY
                                        IntOffset(
                                            x = (baseWx - tileHalfPx).roundToInt(),
                                            y = (baseWy - tileHalfPx).roundToInt(),
                                        )
                                    }
                                    .size(effectiveTileDp)
                                    .zIndex(if (isSelected) 50f else 1f)
                                    .graphicsLayer {
                                        val lift = liftAnim.value
                                        val scale = 1f + lift * 0.18f
                                        scaleX = scale
                                        scaleY = scale
                                        shadowElevation = (lift * 16f).dp.toPx()
                                        cameraDistance = 12f * density.density
                                    }
                                    .testTag("wall_tile_${c}_${r}"),
                            ) {
                                // Main crisp album artwork tile
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .border(
                                            width = if (isSelected) 2.dp else 0.75.dp,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                        )
                                        .clickable {
                                            emitUiTick()
                                            if (latestFirstTapInstaPlay) {
                                                selectedIdx = linearIdx
                                                onActivateItem(item)
                                            } else if (isSelected) {
                                                onActivateItem(item)
                                            } else {
                                                selectedIdx = linearIdx
                                                if (latestAutoPlay) {
                                                    onAutoPlayTrack(item.primaryTrack)
                                                }
                                            }
                                        },
                                ) {
                                    if (safeConfig.gradientStyle == CardGradientStyle.DEFAULT) {
                                        StitchTrackArtwork(
                                            uri = item.primaryTrack.uri,
                                            contentDescription = "${item.title} artwork",
                                            maxDimPx = safeConfig.artResolution.maxDimPx,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        LibraryCardArtworkLayer(
                                            uri = item.primaryTrack.uri,
                                            trackKey = item.id,
                                            contentDescription = "${item.title} artwork",
                                            gradientStyle = safeConfig.gradientStyle,
                                            resolutionPx = safeConfig.artResolution.maxDimPx,
                                            isHorizontalGradient = false,
                                            isFocused = isSelected,
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }

                                // Soft floor reflection below the bottom row (JRiver 3D Albums showcase style)
                                if (safeConfig.showFloorReflection && isBottomRow) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .offset(y = effectiveTileDp + 4.dp)
                                            .fillMaxWidth()
                                            .height(effectiveTileDp * 0.46f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .graphicsLayer {
                                                scaleY = -1f
                                                alpha = 0.24f
                                            },
                                    ) {
                                        StitchTrackArtwork(
                                            uri = item.primaryTrack.uri,
                                            contentDescription = null,
                                            maxDimPx = min(safeConfig.artResolution.maxDimPx.takeIf { it > 0 } ?: 160, 160),
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.verticalGradient(
                                                        0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                                        0.55f to MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                                                        1.0f to Color.Transparent,
                                                    ),
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Soft edge horizon fades
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(28.dp)
                        .background(
                            Brush.verticalGradient(
                                0.0f to MaterialTheme.colorScheme.surface,
                                1.0f to Color.Transparent,
                            ),
                        ),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                1.0f to MaterialTheme.colorScheme.surface,
                            ),
                        ),
                )
            }
        }

        // Overlay Left Track Details + Artwork Panel for compact / narrow portrait viewports
        AnimatedVisibility(
            visible = !useDockedSplit && showLeftSidebar && selectedItem != null,
            enter = if (motion.enabled) {
                slideInHorizontally(motion.tweenSpec(260)) { -it / 2 } + fadeIn(motion.tweenSpec(200))
            } else {
                fadeIn(motion.tweenSpec(0))
            },
            exit = if (motion.enabled) {
                slideOutHorizontally(motion.tweenSpec(220)) { -it / 2 } + fadeOut(motion.tweenSpec(180))
            } else {
                fadeOut(motion.tweenSpec(0))
            },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = if (adaptive.isTinyScreen) 6.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        ) {
            selectedItem?.let { item ->
                Wall3DLeftDetailsPanel(
                    item = item,
                    artResolutionPx = safeConfig.artResolution.maxDimPx,
                    onPlay = { onActivateItem(item) },
                    onShowInfo = { onShowTrackInfo(item.primaryTrack) },
                    onClose = { selectedIdx = null },
                    compact = adaptive.isTinyScreen,
                    modifier = Modifier
                        .widthIn(
                            min = if (adaptive.isTinyScreen) 156.dp else 196.dp,
                            max = min(maxWidth.value * 0.62f, 250f).dp,
                        )
                        .fillMaxHeight(if (adaptive.isTinyScreen) 0.94f else 0.86f),
                )
            }
        }
    }
}

@Composable
private fun Wall3DLeftDetailsPanel(
    item: LibraryBrowserItem,
    artResolutionPx: Int,
    onPlay: () -> Unit,
    onShowInfo: () -> Unit,
    onClose: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val artSize = if (compact) 84.dp else 128.dp
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(enabled = true) {}
            .padding(if (compact) 10.dp else 14.dp)
            .testTag("wall_3d_details_panel"),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                // Artwork with subtle floor reflection mirroring JRiver / showcase sidebar
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    StitchTrackArtwork(
                        uri = item.primaryTrack.uri,
                        contentDescription = "${item.title} detail artwork",
                        maxDimPx = artResolutionPx,
                        modifier = Modifier
                            .size(artSize)
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                RoundedCornerShape(8.dp),
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .width(artSize)
                            .height(if (compact) 16.dp else 24.dp)
                            .clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                            .graphicsLayer {
                                scaleY = -1f
                                alpha = 0.25f
                            },
                    ) {
                        StitchTrackArtwork(
                            uri = item.primaryTrack.uri,
                            contentDescription = null,
                            maxDimPx = 140,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to MaterialTheme.colorScheme.surfaceContainerLow,
                                        1.0f to Color.Transparent,
                                    ),
                                ),
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .testTag("wall_3d_details_close"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.title,
                    style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.primaryTrack.album.isNotBlank() && item.primaryTrack.album != item.title) {
                    Text(
                        text = item.primaryTrack.album,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CodecChip(label = item.codecLabel, isHiRes = item.isHiRes)
                Text(
                    text = item.durationLabel,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (item.tracks.size > 1) {
                Text(
                    text = "${item.tracks.size} Tracks · ${item.bitrateLabel}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = "${item.primaryTrack.format.formatted()} · ${item.bitrateLabel}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .applePressScale(0.95f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onPlay)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("wall_3d_details_play"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (item.tracks.size > 1) " Open" else " Play",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .applePressScale(0.95f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onShowInfo)
                    .testTag("wall_3d_details_info"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = "Track info",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
