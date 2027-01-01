package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.spotlightAnchorBounds
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CardGradientStyle
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.data.Wall3DOrientation
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCardArtworkLayer
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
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
 * Legacy vertical row-major helper retained for backward compatibility with existing tests.
 */
internal fun computeWall3DGrid(
    totalItems: Int,
    configuredColumns: Int,
): Wall3DGridLayout = computeWall3DGrid(
    totalItems = totalItems,
    configuredRows = 3,
    configuredColumns = configuredColumns,
    orientation = Wall3DOrientation.VERTICAL,
)

/**
 * Computes a finite 3D Wall grid across all [totalItems] without truncation or duplicate tiles:
 * - [Wall3DOrientation.HORIZONTAL]: fixes [configuredRows] and expands columns horizontally.
 * - [Wall3DOrientation.VERTICAL]: fixes [configuredColumns] and expands rows vertically.
 */
internal fun computeWall3DGrid(
    totalItems: Int,
    configuredRows: Int,
    configuredColumns: Int,
    orientation: Wall3DOrientation = Wall3DOrientation.HORIZONTAL,
): Wall3DGridLayout {
    if (totalItems <= 0) return Wall3DGridLayout(visibleCount = 0, rows = 0, columns = 0)
    return when (orientation) {
        Wall3DOrientation.HORIZONTAL -> {
            val safeRows = configuredRows.coerceIn(1, 8).coerceAtMost(totalItems)
            val cols = ceil(totalItems / safeRows.toFloat()).toInt().coerceAtLeast(1)
            Wall3DGridLayout(
                visibleCount = totalItems,
                rows = safeRows,
                columns = cols,
            )
        }
        Wall3DOrientation.VERTICAL -> {
            val safeCols = configuredColumns.coerceIn(2, 12).coerceAtMost(totalItems)
            val rows = ceil(totalItems / safeCols.toFloat()).toInt().coerceAtLeast(1)
            Wall3DGridLayout(
                visibleCount = totalItems,
                rows = rows,
                columns = safeCols,
            )
        }
    }
}

/**
 * Showroom 3D Album Wall:
 * - Defaults to Horizontal aisle scrolling with optional Vertical layout/scrolling.
 * - Unified multi-touch pinch-to-zoom + inertial 4-way perspective pan.
 * - Selecting a track keeps the 3D Wall anchored in place while sliding its info card smoothly
 *   from the left edge and lifting the chosen cover toward the camera as if picked up by two
 *   invisible hands, gliding it in sync to hover on the right side of the screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Wall3DLibraryStage(
    scrollMode: LibraryScrollMode,
    config: Wall3DConfig,
    autoPlayOnSelect: Boolean,
    firstTapInstaPlay: Boolean,
    items: List<LibraryBrowserItem>,
    onActiveIndexChange: (Int) -> Unit = {},
    onAutoPlayTrack: (LibraryTrack) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onShowTrackInfo: (LibraryTrack) -> Unit = {},
    onHeaderReadout: (String?) -> Unit,
    jumpIndex: Int = 0,
    jumpNonce: Int = 0,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val safeConfig = config.clamped()
    val isHorizontal = safeConfig.orientation == Wall3DOrientation.HORIZONTAL
    val grid = remember(items.size, safeConfig.rows, safeConfig.columns, safeConfig.orientation) {
        computeWall3DGrid(
            totalItems = items.size,
            configuredRows = safeConfig.rows,
            configuredColumns = safeConfig.columns,
            orientation = safeConfig.orientation,
        )
    }
    val visibleCount = grid.visibleCount
    val rows = grid.rows
    val cols = grid.columns

    val adaptive = LocalDazzitAdaptive.current
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val density = LocalDensity.current
    val emitUiTick = LocalUiSoundTick.current

    // Index-based overlays must never survive a reorder or same-size filter change.
    val order = remember(items) { items.map { it.id } }
    var selectedIdx by remember(order, visibleCount) { mutableStateOf<Int?>(null) }
    var activeOverlayIdx by remember(order, visibleCount) { mutableStateOf<Int?>(null) }
    val pickupAnim = remember(order, visibleCount) { Animatable(0f) }

    val selectedItem = selectedIdx?.takeIf { it in 0 until visibleCount }?.let { items[it] }
    val showLeftSidebar = !firstTapInstaPlay && safeConfig.showDetailsPanel && selectedItem != null
    // The panel still needs its song while it slides away.
    val panelItem = remember(order, visibleCount) { mutableStateOf<LibraryBrowserItem?>(null) }
    if (selectedItem != null) panelItem.value = selectedItem

    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestOnActiveIndex by rememberUpdatedState(onActiveIndexChange)
    val latestAutoPlay by rememberUpdatedState(autoPlayOnSelect)
    val latestFirstTapInstaPlay by rememberUpdatedState(firstTapInstaPlay)
    val latestMotion by rememberUpdatedState(motion)
    val latestConfig by rememberUpdatedState(safeConfig)
    val playerCovers = app.dazzit.player.ui.components.LocalPlayerCovers.current

    LaunchedEffect(selectedIdx, motion.enabled, visibleCount) {
        val target = selectedIdx
        if (target != null && target in 0 until visibleCount) {
            val switchingTile = activeOverlayIdx != null && activeOverlayIdx != target
            activeOverlayIdx = target
            if (switchingTile) {
                pickupAnim.snapTo(0.08f)
            }
            if (latestMotion.enabled && !deepPerf) {
                pickupAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = latestMotion.springSpec(
                        dampingRatio = 0.86f,
                        baseStiffness = 280f,
                    ),
                )
            } else {
                pickupAnim.snapTo(1f)
            }
        } else if (activeOverlayIdx != null) {
            if (latestMotion.enabled && !deepPerf) {
                pickupAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = latestMotion.springSpec(
                        dampingRatio = 0.86f,
                        baseStiffness = 280f,
                    ),
                )
            } else {
                pickupAnim.snapTo(0f)
            }
            activeOverlayIdx = null
        }
    }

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
        val dock = LocalStageDock.current
        val visibleRowTarget = if (isHorizontal) rows.coerceAtLeast(1) else min(rows.coerceAtLeast(1), safeConfig.rows.coerceIn(1, 8))
        val effectiveTileDp = remember(safeConfig.tileSizeDp, maxWidth, maxHeight, dock, visibleRowTarget, cols, isHorizontal, safeConfig.tileSpacing, adaptive.isTinyScreen) {
            val base = safeConfig.tileSizeDp
            val heightBudget = (((maxHeight - dock).value - 52f) / (visibleRowTarget * safeConfig.tileSpacing)).coerceIn(48f, 152f)
            val widthBudget = if (!isHorizontal && cols > 0) {
                ((maxWidth.value - 24f) / (cols * safeConfig.tileSpacing)).coerceIn(44f, 152f)
            } else {
                152f
            }
            val tinyCap = if (adaptive.isTinyScreen) 76f else base
            min(min(base, tinyCap), min(heightBudget, widthBudget)).coerceAtLeast(48f).dp
        }
        val cellDp = effectiveTileDp * safeConfig.tileSpacing
        val cellPx = with(density) { cellDp.toPx() }
        val tilePx = with(density) { effectiveTileDp.toPx() }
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

        // Browsing on leaves a lifted cover behind, so it flies back to its own spot and its details slide away.
        LaunchedEffect(selectedIdx, visibleCount, rows, cols, cellPx) {
            if (selectedIdx == null || cellPx <= 1f) return@LaunchedEffect
            val fromX = panX
            val fromY = panY
            snapshotFlow { hypot(panX - fromX, panY - fromY) > cellPx * 1.4f }.first { it }
            selectedIdx = null
        }

        // True while covers fly past too quickly to make out. Small copies load in time; sharp ones follow.
        var rushing by remember { mutableStateOf(false) }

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

        LaunchedEffect(visibleCount, cellPx, rows, cols, isHorizontal) {
            if (visibleCount > 1 && cellPx > 1f) {
                snapshotFlow {
                    val cCell = ((-panX / cellPx) + centerCol).coerceIn(0f, (cols - 1).coerceAtLeast(0).toFloat())
                    val rCell = ((-panY / cellPx) + centerRow).coerceIn(0f, (rows - 1).coerceAtLeast(0).toFloat())
                    val approx = if (isHorizontal) cCell * rows + rCell else rCell * cols + cCell
                    approx.coerceIn(0f, (visibleCount - 1).toFloat())
                }.collect { onLiveScrollPos?.invoke(it) }
            }
        }

        val wheel = app.dazzit.player.dap.usingDapKeys()
        LaunchedEffect(jumpNonce, wheel) {
            if ((wheel || jumpNonce > 0) && visibleCount > 0 && cols > 0 && rows > 0) {
                val targetIdx = jumpIndex.coerceIn(0, visibleCount - 1)
                val r = if (isHorizontal) targetIdx % rows else targetIdx / cols
                val c = if (isHorizontal) targetIdx / rows else targetIdx % cols
                vx = 0f
                vy = 0f
                oneStepTargetX = (-(c - centerCol) * cellPx).coerceIn(-maxPanX, maxPanX)
                oneStepTargetY = (-(r - centerRow) * cellPx).coerceIn(-maxPanY, maxPanY)
                if (wheel) {
                    panX = oneStepTargetX ?: panX
                    panY = oneStepTargetY ?: panY
                    oneStepTargetX = null
                    oneStepTargetY = null
                }
                selectedIdx = if (wheel) targetIdx else null
            }
        }

        LaunchedEffect(oneStepTargetX, oneStepTargetY, maxPanX, maxPanY, motion.enabled, deepPerf) {
            if (!motion.enabled || deepPerf) {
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
            }
        }

        LaunchedEffect(maxPanX, maxPanY, cellPx, motion.enabled, deepPerf) {
            if (!motion.enabled || deepPerf) {
                rushing = false
                zoomOutAmount = 0f
                motionZoom = 1.0f
                rotY = 0f
                rotX = 0f
                shakeEnergy = 0f
                camShakeX = 0f
                camShakeY = 0f
                camShakeRoll = 0f
                camShakePitch = 0f
                return@LaunchedEffect
            }
            var lastNanos = 0L
            var prevRotY = rotY
            var prevRotX = rotX
            var prevZoom = motionZoom
            var prevPanX = panX
            var prevPanY = panY
            while (true) {
                if (playerCovers()) {
                    snapshotFlow { playerCovers() }.first { !it }
                    lastNanos = 0L
                }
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

                    val tilesPerSecond = hypot(panX - prevPanX, panY - prevPanY) / (cellPx * dt).coerceAtLeast(1f)
                    prevPanX = panX
                    prevPanY = panY
                    if (tilesPerSecond > 7f) rushing = true else if (tilesPerSecond < 2.5f) rushing = false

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

        val maxWidthPx = with(density) { maxWidth.toPx() }
        // Half the stage height is measured from the middle of the free area, so the lower part is the longer one.
        val maxHeightPx = with(density) { (maxHeight + dock).toPx() }

        // Full-bleed stationary 3D wall box — NEVER shifts right when left track card opens
        Box(
            modifier = Modifier
                .offset(y = -dock / 2)
                .fillMaxSize()
                .pointerInput(order, maxPanX, maxPanY, cellPx, isHorizontal, safeConfig.minZoom, safeConfig.maxZoom) {
                    val velocityTracker = VelocityTracker()
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val touchSlop = viewConfiguration.touchSlop
                        var gestureClaimed = false
                        var moved = false
                        var rawAccumX = 0f
                        var rawAccumY = 0f
                        var wasPinching = false
                        var lastUpConsumed = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                lastUpConsumed = event.changes.any { it.isConsumed }
                                break
                            }

                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val isMultiTouch = pressed.size >= 2
                            if (isMultiTouch) {
                                wasPinching = true
                            }
                            rawAccumX += pan.x
                            rawAccumY += pan.y

                            if (!gestureClaimed && (isMultiTouch || hypot(rawAccumX, rawAccumY) > (touchSlop * 1.25f) || abs(zoomChange - 1f) > 0.02f)) {
                                gestureClaimed = true
                                moved = true
                                isGesturing = true
                                stepStartPanX = panX
                                stepStartPanY = panY
                                stepAccumX = 0f
                                stepAccumY = 0f
                                oneStepTargetX = null
                                oneStepTargetY = null
                                velocityTracker.resetTracking()
                            }

                            if (gestureClaimed) {
                                if (isMultiTouch && abs(zoomChange - 1f) > 0.002f) {
                                    userPinchZoom = (userPinchZoom * zoomChange).coerceIn(latestConfig.minZoom, latestConfig.maxZoom)
                                }
                                val zoomDiv = userPinchZoom.coerceAtLeast(0.35f)
                                val sens = latestConfig.swipeSensitivity
                                val adjPanX = (pan.x * sens) / zoomDiv
                                val adjPanY = (pan.y * sens) / zoomDiv
                                if (!isMultiTouch && !wasPinching) {
                                    val lead = pressed.first()
                                    velocityTracker.addPosition(lead.uptimeMillis, lead.position)
                                }
                                if (!isMultiTouch && pan != Offset.Zero) {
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
                                } else if (isMultiTouch) {
                                    // Smoothly follow 2-finger midpoint pan while pinching
                                    panX = (panX + adjPanX).coerceIn(-maxPanX, maxPanX)
                                    panY = (panY + adjPanY).coerceIn(-maxPanY, maxPanY)
                                    vx = 0f
                                    vy = 0f
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }

                        if (gestureClaimed) {
                            isGesturing = false
                            if (wasPinching) {
                                vx = 0f
                                vy = 0f
                            } else {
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
                                    -> {
                                        val vel = velocityTracker.calculateVelocity()
                                        val zoomDiv = userPinchZoom.coerceAtLeast(0.35f)
                                        val sens = latestConfig.swipeSensitivity
                                        // Convert px/sec velocity to per-16ms frame velocity for smooth inertial coast
                                        val vFrameX = (vel.x * sens / zoomDiv) * 0.016f
                                        val vFrameY = (vel.y * sens / zoomDiv) * 0.016f
                                        if (hypot(vFrameX, vFrameY) > hypot(vx, vy)) {
                                            vx = vFrameX
                                            vy = vFrameY
                                        }
                                    }
                                }
                            }
                        } else if (!moved && !lastUpConsumed && selectedIdx != null) {
                            // Unconsumed tap on empty backdrop clears selection smoothly
                            selectedIdx = null
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val baseWallTiltY = safeConfig.restingSkewDeg
            // Read while drawing. The wall moves every frame, so composing from it would rebuild every tile.
            val zoomNow: () -> Float = {
                (userPinchZoom * motionZoom).coerceIn(safeConfig.minZoom * 0.85f, safeConfig.maxZoom * 1.15f)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val zoom = zoomNow()
                        scaleX = zoom
                        scaleY = zoom
                        rotationX = rotX + camShakePitch
                        rotationY = baseWallTiltY + rotY
                        rotationZ = camShakeRoll
                        translationX = camShakeX.dp.toPx()
                        translationY = camShakeY.dp.toPx()
                        cameraDistance = 14f * density.density
                    },
                contentAlignment = Alignment.Center,
            ) {
                // The cover size follows the pinch zoom only. The short zoom-out while moving used to swap
                // every cover for another size in the middle of a swipe.
                val sharpPixels by remember(tilePx, safeConfig) {
                    derivedStateOf { coverPixels(tilePx * userPinchZoom, safeConfig.artResolution.maxDimPx) }
                }
                val pixels = if (rushing && sharpPixels !in 1..144) 144 else sharpPixels
                val windows by remember(
                    visibleCount, rows, cols, isHorizontal, cellPx, maxWidthPx, maxHeightPx, safeConfig,
                ) {
                    derivedStateOf {
                        val floor = zoomNow().coerceAtLeast(safeConfig.minZoom * 0.72f)
                        val halfW = (maxWidthPx * 0.55f) / floor + cellPx * 2.0f
                        val halfH = (maxHeightPx * 0.55f) / floor + cellPx * 2.2f
                        if (isHorizontal) wallRange(visibleCount, rows, centerCol, panX, halfW, cellPx) to
                            wallRange(rows, 1, centerRow, panY, halfH, cellPx)
                        else wallRange(visibleCount, cols, centerRow, panY, halfH, cellPx) to
                            wallRange(cols, 1, centerCol, panX, halfW, cellPx)
                    }
                }
                val (range, crossRange) = windows
                val margin = (if (isHorizontal) rows else cols) * if (rushing) 8 else 4
                val lastFirst = remember { intArrayOf(0) }
                val ahead = remember(range, margin, visibleCount) {
                    val before = (maxOf(0, range.first - margin) until range.first).reversed().toList()
                    val after = (range.last + 1 until minOf(visibleCount, range.last + 1 + margin)).toList()
                    val backwards = range.first < lastFirst[0]
                    lastFirst[0] = range.first
                    // Load the side you are moving towards first.
                    if (backwards) before + after else after + before
                }
                WarmSpatialCovers(items, ahead, pixels)
                val pickedUp by remember(pickupAnim) { derivedStateOf { pickupAnim.value > 0.02f } }
                // One moving layer carries every tile, so a swipe shifts the wall without placing tiles again.
                Box(
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        translationX = panX
                        translationY = panY
                    },
                    contentAlignment = Alignment.Center,
                ) {
                for (linearIdx in range) {
                    val r = if (isHorizontal) linearIdx % rows else linearIdx / cols
                    val c = if (isHorizontal) linearIdx / rows else linearIdx % cols
                    if ((if (isHorizontal) r else c) !in crossRange) continue
                    val isBottomRow = r == rows - 1
                    key(linearIdx) {
                        val isSelected = linearIdx == selectedIdx
                        val isPickedOverlay = linearIdx == activeOverlayIdx && pickedUp
                        val item = items[linearIdx]

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = ((c - centerCol) * cellPx).roundToInt(),
                                        y = ((r - centerRow) * cellPx).roundToInt(),
                                    )
                                }
                                .size(effectiveTileDp)
                                .zIndex(if (isSelected) 10f else 1f),
                        ) {
                            // Subtle recessed slot on the shelf when the tile is picked up by invisible hands
                            if (isPickedOverlay) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.55f))
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                            RoundedCornerShape(6.dp),
                                        ),
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val lift = if (linearIdx == activeOverlayIdx) pickupAnim.value else 0f
                                        alpha = (1f - lift * 2.5f).coerceIn(0f, 1f)
                                    }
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
                                    .spotlightAnchorBounds(item.primaryTrack.id)
                                    .combinedClickable(
                                        enabled = !isPickedOverlay,
                                        onClickLabel = if (latestFirstTapInstaPlay || isSelected) {
                                            "Play ${item.title}"
                                        } else {
                                            "Select ${item.title}"
                                        },
                                        onClick = {
                                            vx = 0f
                                            vy = 0f
                                            oneStepTargetX = null
                                            oneStepTargetY = null
                                            emitUiTick()
                                            latestOnActiveIndex(linearIdx)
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
                                        onLongClick = onLongPressItem?.let { cb -> { cb(item) } },
                                    )
                                    .testTag("wall_tile_${c}_${r}"),
                            ) {
                                if (safeConfig.gradientStyle == CardGradientStyle.DEFAULT) {
                                    StitchTrackArtwork(
                                        uri = item.primaryTrack.uri,
                                        contentDescription = "${item.title} artwork",
                                        maxDimPx = pixels,
                                        coverUrl = item.primaryTrack.coverUrl,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    LibraryCardArtworkLayer(
                                        uri = item.primaryTrack.uri,
                                        trackKey = item.id,
                                        contentDescription = "${item.title} artwork",
                                        gradientStyle = safeConfig.gradientStyle,
                                        resolutionPx = pixels,
                                        isHorizontalGradient = false,
                                        isFocused = isSelected,
                                        shape = RoundedCornerShape(6.dp),
                                        coverUrl = item.primaryTrack.coverUrl,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }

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
                                        coverUrl = item.primaryTrack.coverUrl,
                                        contentDescription = null,
                                        maxDimPx = if (pixels in 1..144) pixels else 144,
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
            }

            // Picked-up chosen tile floating closer to camera & gliding to the right side of the screen
            // in sync with the sliding left track info popup
            Isolated {
            val overlayIdx = activeOverlayIdx
            if (overlayIdx != null && overlayIdx in 0 until visibleCount) {
                val overlayItem = items[overlayIdx]
                val r = if (isHorizontal) overlayIdx % rows else overlayIdx / cols
                val c = if (isHorizontal) overlayIdx / rows else overlayIdx % cols
                val lift = pickupAnim.value
                // The gentle hover never stops, so it is read while drawing only. Reading it here would
                // rebuild the whole wall every frame for as long as a cover is lifted.
                val hoverPose: () -> WallHoverPose = {
                    val rise = pickupAnim.value
                    val time = if (deepPerf) null else simTimeSec
                    val cosY = cos(Math.toRadians((baseWallTiltY + rotY).toDouble())).toFloat()
                    val cosX = cos(Math.toRadians((rotX + camShakePitch).toDouble())).toFloat()
                    val dp = density.density
                    val zoom = zoomNow()
                    val startX = ((c - centerCol) * cellPx + panX) * zoom * cosY + camShakeX * dp
                    val startY = ((r - centerRow) * cellPx + panY) * zoom * cosX + camShakeY * dp

                    val maxHoverScale = ((maxWidthPx * 0.42f) / tilePx).coerceIn(1.22f, 2.05f)
                    val targetHoverScale = max(1.42f, min(zoom * 1.24f, maxHoverScale)).coerceAtMost(maxHoverScale)
                    val hoveredHalfPx = (tilePx * targetHoverScale) * 0.5f
                    val targetRightX = (maxWidthPx * 0.24f).coerceIn(
                        0f,
                        (maxWidthPx * 0.5f - hoveredHalfPx - 16f * dp).coerceAtLeast(0f),
                    )
                    val arc = sin(rise * PI.toFloat())
                    val driftX = if (time != null) cos(time * 1.4f) * 2.5f * dp * rise else 0f
                    val bobY = if (time != null) sin(time * 2.1f) * 4.5f * dp * rise else 0f
                    WallHoverPose(
                        x = startX + (targetRightX - startX) * rise + driftX,
                        y = startY + (-4f * dp - startY) * rise - arc * 18f * dp + bobY,
                        scale = zoom + (targetHoverScale - zoom) * rise + arc * 0.10f,
                        pitch = (if (time != null) cos(time * 1.9f) * 2.4f * rise else 0f) + arc * 7.5f,
                        yaw = if (time != null) sin(time * 1.25f) * 3.0f * rise else 0f,
                        roll = (if (time != null) sin(time * 1.6f) * 1.8f * rise else 0f) - arc * 3.2f,
                    )
                }

                // Detached ambient hover shadow cast onto the wall plane beneath the picked-up tile
                Box(
                    modifier = Modifier
                        .offset {
                            val pose = hoverPose()
                            IntOffset(pose.x.roundToInt(), (pose.y + (18f * lift).dp.toPx()).roundToInt())
                        }
                        .size(effectiveTileDp)
                        .zIndex(79f)
                        .graphicsLayer {
                            val pose = hoverPose()
                            scaleX = pose.scale * 1.06f
                            scaleY = pose.scale * 0.92f
                            alpha = (lift * 0.42f).coerceIn(0f, 0.42f)
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.radialGradient(
                                0.0f to Color.Black.copy(alpha = 0.72f),
                                0.75f to Color.Black.copy(alpha = 0.35f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                )

                // Floating picked-up tile itself
                Box(
                    modifier = Modifier
                        .offset { hoverPose().let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                        .size(effectiveTileDp)
                        .zIndex(85f)
                        .graphicsLayer {
                            val pose = hoverPose()
                            scaleX = pose.scale
                            scaleY = pose.scale
                            rotationX = (1f - lift) * (rotX + camShakePitch) + pose.pitch
                            rotationY = (1f - lift) * (baseWallTiltY + rotY) + pose.yaw
                            rotationZ = (1f - lift) * camShakeRoll + pose.roll
                            shadowElevation = (lift * 30f).dp.toPx()
                            cameraDistance = 12f * density.density
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f + 0.55f * lift),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .spotlightAnchorBounds(overlayItem.primaryTrack.id)
                        .combinedClickable(
                            onClick = {
                                emitUiTick()
                                onActivateItem(overlayItem)
                            },
                            onLongClick = onLongPressItem?.let { cb -> { cb(overlayItem) } },
                        )
                        .testTag("wall_3d_picked_tile"),
                ) {
                    val hoveredResPx = if (safeConfig.artResolution.maxDimPx == 0) {
                        0
                    } else {
                        max(safeConfig.artResolution.maxDimPx, 480)
                    }
                    if (safeConfig.gradientStyle == CardGradientStyle.DEFAULT) {
                        StitchTrackArtwork(
                            uri = overlayItem.primaryTrack.uri,
                            contentDescription = "${overlayItem.title} hovered artwork",
                            maxDimPx = hoveredResPx,
                            coverUrl = overlayItem.primaryTrack.coverUrl,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        LibraryCardArtworkLayer(
                            uri = overlayItem.primaryTrack.uri,
                            trackKey = overlayItem.id,
                            contentDescription = "${overlayItem.title} hovered artwork",
                            gradientStyle = safeConfig.gradientStyle,
                            resolutionPx = hoveredResPx,
                            isHorizontalGradient = false,
                            isFocused = true,
                            shape = RoundedCornerShape(8.dp),
                            coverUrl = overlayItem.primaryTrack.coverUrl,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            }
        }

        // Track Info Card smoothly slides in from the left edge without shifting the 3D wall
        val animatePanel = motion.enabled && !app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
        val panelSlideSpec = motion.springSpec<IntOffset>(dampingRatio = 0.86f, baseStiffness = 280f)
        val panelFadeSpec = motion.tweenSpec<Float>(220)
        AnimatedVisibility(
            visible = showLeftSidebar,
            enter = if (animatePanel) {
                slideInHorizontally(animationSpec = panelSlideSpec) { fullW -> -fullW - 48 } + fadeIn(panelFadeSpec)
            } else {
                fadeIn(androidx.compose.animation.core.snap())
            },
            exit = if (animatePanel) {
                slideOutHorizontally(animationSpec = panelSlideSpec) { fullW -> -fullW - 48 } + fadeOut(panelFadeSpec)
            } else {
                fadeOut(androidx.compose.animation.core.snap())
            },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .zIndex(120f)
                .padding(start = if (adaptive.isTinyScreen) 6.dp else 12.dp, top = 8.dp, bottom = 8.dp + dock),
        ) {
            panelItem.value?.let { item ->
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
                            max = min(maxWidth.value * 0.50f, 250f).dp,
                        )
                        .fillMaxHeight(if (adaptive.isTinyScreen) 0.94f else 0.86f),
                )
            }
        }
    }
}

/** Gives [content] its own redraw scope, so a change inside it does not rebuild its parent. */
@Composable
private fun Isolated(content: @Composable () -> Unit) = content()

private class WallHoverPose(
    val x: Float, val y: Float, val scale: Float, val pitch: Float, val yaw: Float, val roll: Float,
)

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
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
            ) {}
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
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    StitchTrackArtwork(
                        uri = item.primaryTrack.uri,
                        coverUrl = item.primaryTrack.coverUrl,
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
                            coverUrl = item.primaryTrack.coverUrl,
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
