package app.dazzit.player.ui.components

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.FlowDiscFinish
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.data.VinylRecordFinish
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.rememberArtworkPalette
import app.dazzit.player.ui.theme.rubberBandPx
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private const val LABEL_FRACTION = 0.42f

/** Label size of a flow record against its whole width, for drawing one outside this file. */
internal const val FLOW_DISC_LABEL = LABEL_FRACTION
private const val LEAN_DEGREES = 16f
private const val SPIN_DEGREES_PER_SLOT = -48f
private const val FLOOR_FRACTION = 0.29f

/**
 * The Discs variant of the Flow library theme: angled vinyl discs with the album art as their label.
 * Position and spin are read from the scroll position inside graphics layers only, so scrolling
 * moves existing layers without recomposing or redrawing them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DiscFlowCarousel(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    config: CoverFlowConfig,
    scrollMode: LibraryScrollMode,
    onActiveIndexChange: (Int) -> Unit,
    onItemClick: (Int, LibraryBrowserItem) -> Unit,
    modifier: Modifier = Modifier,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onItemLongPress: ((Int, LibraryBrowserItem) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val safeConfig = config.clamped()
    val safeActive = activeIndex.coerceIn(0, items.lastIndex)
    val motion = LocalDazzitMotion.current
    val deepPerformance = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerformance
    val tick = LocalUiSoundTick.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val position = remember { Animatable(safeActive.toFloat()) }
    // Gesture bookkeeping only; nothing draws from it, so it is deliberately not snapshot state.
    val gesture = remember { FlowGesture() }
    val centerIndex by remember(items.size) {
        derivedStateOf { position.value.roundToInt().coerceIn(0, items.lastIndex) }
    }

    val latestSize by rememberUpdatedState(items.size)
    val latestActive by rememberUpdatedState(safeActive)
    val latestMode by rememberUpdatedState(scrollMode)
    val latestAnimate by rememberUpdatedState(animate)
    val latestMotion by rememberUpdatedState(motion)
    val latestOnChange by rememberUpdatedState(onActiveIndexChange)
    val latestSensitivity by rememberUpdatedState(safeConfig.swipeSensitivity)
    val latestScrollReport by rememberUpdatedState(onLiveScrollPos)

    LaunchedEffect(position) {
        snapshotFlow { position.value }.collect { latestScrollReport?.invoke(it) }
    }
    LaunchedEffect(position, items.size) {
        snapshotFlow { centerIndex }.distinctUntilChanged().drop(1).collect { tick() }
    }
    LaunchedEffect(safeActive, animate, items.size) {
        if (!gesture.dragging && gesture.target != safeActive && abs(position.value - safeActive) > 0.004f) {
            gesture.target = null
            if (animate) position.animateTo(safeActive.toFloat(), motion.smoothSpringSpec())
            else position.snapTo(safeActive.toFloat())
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().clipToBounds().testTag("disc_flow_carousel"),
        contentAlignment = Alignment.Center,
    ) {
        val discDp: Dp = min(
            safeConfig.coverSizeDp,
            min(maxWidth.value * 0.60f, maxHeight.value * 0.66f),
        ).coerceAtLeast(108f).dp
        val discPx = with(density) { discDp.toPx() }
        val stepPx = (discPx * 0.54f * safeConfig.sideSpacing).coerceAtLeast(48f)
        val centerGap = discPx * 0.66f * safeConfig.sideSpacing
        val outerStep = discPx * 0.32f * safeConfig.sideSpacing
        val tilt = safeConfig.sideTiltDeg
        val reflect = safeConfig.showReflection && safeConfig.reflectionAlpha > 0.01f && !deepPerformance

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items.size, stepPx) {
                    val tracker = VelocityTracker()
                    var dragPosition = 0f
                    var dragPx = 0f
                    var startIndex = 0f

                    fun settle(target: Int, velocity: Float) {
                        gesture.target = target
                        gesture.dragging = false
                        latestOnChange(target)
                        scope.launch {
                            if (latestAnimate) {
                                position.animateTo(
                                    targetValue = target.toFloat(),
                                    animationSpec = latestMotion.momentumSpringSpec(
                                        dampingRatio = 0.84f,
                                        responseSeconds = 0.36f,
                                    ),
                                    initialVelocity = velocity,
                                )
                            } else {
                                position.snapTo(target.toFloat())
                            }
                            if (gesture.target == target) gesture.target = null
                        }
                    }

                    detectHorizontalDragGestures(
                        onDragStart = {
                            gesture.dragging = true
                            gesture.target = null
                            dragPosition = position.value
                            startIndex = dragPosition
                            dragPx = 0f
                            tracker.resetTracking()
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { position.stop() }
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val last = (latestSize - 1).coerceAtLeast(0).toFloat()
                            val delta = amount * latestSensitivity
                            dragPx += delta
                            dragPosition = if (latestMode == LibraryScrollMode.ONE_STEP) {
                                (startIndex + (-dragPx / (stepPx * 1.4f)).coerceIn(-0.48f, 0.48f)).coerceIn(0f, last)
                            } else {
                                dragPosition - delta / stepPx
                            }
                            // Resist past either end without losing the finger's true position.
                            val shown = when {
                                dragPosition < 0f -> -rubberBandPx(-dragPosition, 1f, 0.55f)
                                dragPosition > last -> last + rubberBandPx(dragPosition - last, 1f, 0.55f)
                                else -> dragPosition
                            }
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { position.snapTo(shown) }
                        },
                        onDragEnd = {
                            val velocity = tracker.calculateVelocity().x * latestSensitivity
                            val target = flowFlingTarget(
                                mode = latestMode,
                                from = dragPosition,
                                velocityPx = velocity,
                                dragPx = dragPx,
                                stepPx = stepPx,
                                active = latestActive,
                                last = (latestSize - 1).coerceAtLeast(0),
                            )
                            settle(target, (-velocity / stepPx).coerceIn(-18f, 18f))
                        },
                        onDragCancel = {
                            val last = (latestSize - 1).coerceAtLeast(0)
                            settle(dragPosition.roundToInt().coerceIn(0, last), 0f)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val first = (centerIndex - 4).coerceAtLeast(0)
            val lastShown = (centerIndex + 4).coerceAtMost(items.lastIndex)
            for (index in first..lastShown) {
                val item = items[index]
                key(index, item.id) {
                    val distanceSlots = abs(index - centerIndex)
                    val focused = distanceSlots == 0
                    Column(
                        modifier = Modifier
                            .zIndex(50f - distanceSlots * 5f)
                            .graphicsLayer {
                                val rel = index - position.value
                                val distance = abs(rel)
                                val scale = flowSlotScale(distance)
                                translationX = flowSlotOffset(rel, centerGap, outerStep)
                                scaleX = scale
                                scaleY = scale
                                rotationY = -rel.coerceIn(-1f, 1f) * tilt
                                alpha = (1f - (distance - 2.8f).coerceAtLeast(0f) / 1.2f).coerceIn(0f, 1f)
                                cameraDistance = 12f * this.density
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val spin: () -> Float = {
                            if (animate) (index - position.value) * SPIN_DEGREES_PER_SLOT else 0f
                        }
                        val maxDim = safeConfig.artResolution.maxDimPx.let { if (it == 0) 480 else min(it, 480) }
                        FlowDisc(
                            uri = item.primaryTrack.uri,
                            coverUrl = item.primaryTrack.coverUrl,
                            fallbackKey = item.id,
                            finish = safeConfig.discFinish,
                            matchArtwork = safeConfig.translucentMatchesArtwork,
                            size = discDp,
                            maxDimPx = maxDim,
                            glow = focused && safeConfig.showGlow,
                            spin = spin,
                            modifier = Modifier
                                .graphicsLayer {
                                    rotationX = LEAN_DEGREES
                                    cameraDistance = 14f * this.density
                                }
                                .clip(CircleShape)
                                .spotlightAnchorBounds(item.primaryTrack.id)
                                .combinedClickable(
                                    onClick = { onItemClick(index, item) },
                                    onLongClick = onItemLongPress?.let { open -> { open(index, item) } },
                                )
                                .semantics { contentDescription = "${item.title}, ${item.subtitle}" }
                                .testTag("flow_disc_$index"),
                        )
                        if (reflect) {
                            FloorLight(
                                color = if (safeConfig.discFinish == FlowDiscFinish.TRANSLUCENT &&
                                    !safeConfig.translucentMatchesArtwork) Color.LightGray else rememberDiscColor(
                                    item.primaryTrack.uri, item.primaryTrack.coverUrl, item.id,
                                ),
                                strength = safeConfig.reflectionAlpha *
                                    if (safeConfig.discFinish == FlowDiscFinish.TRANSLUCENT) 2f else 1.3f,
                                modifier = Modifier.size(width = discDp, height = discDp * FLOOR_FRACTION),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The colour a disc is pressed in, taken from its artwork. */
@Composable
private fun rememberDiscColor(uri: Uri?, coverUrl: String, fallbackKey: String): Color {
    val palette = rememberArtworkPalette(artworkUri = uri, coverUrl = coverUrl, fallbackKey = fallbackKey)
    return lerp(palette.dominant, palette.vibrant, 0.62f)
}

/** Coloured light the disc throws on the floor: a soft flat ring with the label's shadow in the middle. */
@Composable
private fun FloorLight(color: Color, strength: Float, modifier: Modifier) {
    Spacer(
        modifier.drawWithCache {
            val radius = size.width * 0.52f
            val middle = Offset(size.width * 0.53f, radius)
            val edge = 0.86f
            fun tint(amount: Float) = color.copy(alpha = (amount * strength).coerceIn(0f, 0.9f))
            val ring = Brush.radialGradient(
                0f to tint(0.22f),
                LABEL_FRACTION * 0.62f to tint(0.22f),
                LABEL_FRACTION * 0.92f to tint(0.92f),
                edge to tint(0.74f),
                1f to tint(0f),
                center = middle,
                radius = radius,
            )
            val flatten = size.height / (radius * 2f)
            onDrawBehind {
                scale(1f, flatten, pivot = Offset.Zero) { drawCircle(ring, radius, middle) }
            }
        },
    )
}

private class FlowGesture {
    var dragging = false
    var target: Int? = null
}

/** One record: tinted vinyl, artwork label that turns with it, and a light reflex that stays put. */
@Composable
internal fun FlowDisc(
    uri: Uri?,
    coverUrl: String,
    fallbackKey: String,
    finish: FlowDiscFinish,
    matchArtwork: Boolean,
    size: Dp,
    maxDimPx: Int,
    glow: Boolean,
    spin: () -> Float,
    modifier: Modifier = Modifier,
) {
    val clear = finish == FlowDiscFinish.TRANSLUCENT && !matchArtwork
    val base = if (clear) Color.White else rememberDiscColor(uri, coverUrl, fallbackKey)
    val lightMode = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val accent = if (finish == FlowDiscFinish.TRANSLUCENT) translucentVinylTint(base) else MaterialTheme.colorScheme.primary
    val vinyl = when (finish) {
        FlowDiscFinish.OPAQUE -> VinylRecordFinish.PLAIN
        FlowDiscFinish.TRANSLUCENT -> VinylRecordFinish.TRANSLUCENT
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Spacer(
                Modifier.fillMaxSize().drawWithCache {
                    val radius = this.size.minDimension / 2f
                    onDrawBehind {
                        drawCustomizedVinylDisc(
                            center = center,
                            radius = radius,
                            labelRadius = radius * LABEL_FRACTION,
                            finish = vinyl,
                            baseColor = base,
                            secondaryAccent = base,
                            platterAngleDeg = 0f,
                            grooveSheenIntensity = if (vinyl == VinylRecordFinish.TRANSLUCENT) 0.9f else 0f,
                        )
                    }
                },
            )
            Box(Modifier.size(size * LABEL_FRACTION).graphicsLayer { rotationZ = spin() }.clip(CircleShape)) {
                StitchTrackArtwork(
                    uri = uri,
                    contentDescription = null,
                    maxDimPx = maxDimPx,
                    coverUrl = coverUrl,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val sheen = FlowDiscSheen(this.size, density, lightMode)
                onDrawBehind { sheen.draw(this, if (glow) accent else null) }
            },
        )
    }
}

/** The still light on a spinning record: sheen on the vinyl only, rim, label edge and spindle. */
internal class FlowDiscSheen(size: Size, density: Float, lightMode: Boolean) {
    private val radius = size.minDimension / 2f
    private val middle = Offset(size.width / 2f, size.height / 2f)
    private val shine = Color.White.copy(alpha = if (lightMode) 0.30f else 0.18f)
    private val sheen = Brush.sweepGradient(
        0.00f to Color.Transparent,
        0.12f to shine,
        0.24f to Color.Transparent,
        0.62f to shine,
        0.76f to Color.Transparent,
        1.00f to Color.Transparent,
        center = middle,
    )
    private val band = radius * (1f - LABEL_FRACTION)
    private val sheenStroke = Stroke(width = band)
    private val rimStroke = Stroke(width = density)
    private val glowStroke = Stroke(width = 2f * density)
    private val rim = if (lightMode) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.20f)

    fun draw(scope: DrawScope, glow: Color?) = with(scope) {
        drawCircle(sheen, radius = radius - band / 2f, center = middle, style = sheenStroke)
        drawCircle(rim, radius = radius - rimStroke.width / 2f, center = middle, style = rimStroke)
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = radius * LABEL_FRACTION, center = middle, style = rimStroke)
        drawCircle(Color.White.copy(alpha = 0.85f), radius = radius * 0.034f, center = middle)
        drawCircle(Color(0xFF15171C), radius = radius * 0.022f, center = middle)
        if (glow != null) drawCircle(glow, radius = radius - glowStroke.width / 2f, center = middle, style = glowStroke)
    }
}
