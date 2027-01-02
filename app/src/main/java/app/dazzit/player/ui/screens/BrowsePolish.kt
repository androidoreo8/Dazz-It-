package app.dazzit.player.ui.screens

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.LocalInsideHazeSurface
import app.dazzit.player.ui.hig.dockBlurScale
import app.dazzit.player.ui.hig.glassSceneColor
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.hig.rememberHigSurfacePolicy
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** Carry the current cover's cached tint between tabs without starting an artwork load. */
@Composable
internal fun Modifier.browseAmbience(uri: Uri?): Modifier {
    if (LocalDeepPerformanceMode.current) return this
    val accent = uri?.let(EmbeddedArtCache::getAccentColor)
    val tintState = animateColorAsState(
        targetValue = accent?.copy(alpha = 0.095f) ?: Color.Transparent,
        animationSpec = LocalDazzitMotion.current.smoothSpringSpec(),
        label = "browseArtworkTint",
    )
    return drawWithCache {
        val color = tintState.value
        val wash = if (color.alpha > 0f && size.width > 0f) Brush.radialGradient(
            colors = listOf(color, color.copy(alpha = 0f)),
            center = Offset(size.width * 0.5f, 0f),
            radius = size.width * 0.85f,
        ) else null
        onDrawBehind { if (wash != null) drawRect(wash) }
    }
}

/**
 * Progressive top edge blur using Haze 1.6.10. Must be placed as a sibling ABOVE the
 * [hazeState] source container (never inside it) to avoid feedback loops.
 * Falls back to a lightweight zero-blur vertical tint when blur is disallowed or reduced motion is active.
 */
@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun TopProgressiveBlurScrim(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    includeStatusBars: Boolean = true,
    bandHeight: Dp = Dp.Unspecified,
    heightOverride: Dp? = null,
    blurRadius: Dp = 18.dp,
    tintAlpha: Float = 0.28f,
) {
    val adaptive = LocalDazzitAdaptive.current
    val policy = rememberHigSurfacePolicy()
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val canBlur = hazeState != null && !policy.skipBlur && !deepPerf && motion.enabled && !LocalInsideHazeSurface.current
    val resolvedBand = when {
        bandHeight != Dp.Unspecified -> bandHeight
        adaptive.isShortWindow -> 24.dp
        else -> 44.dp
    }
    val scene = glassSceneColor()
    val topTints = remember(scene, tintAlpha) { listOf(HazeTint(scene.copy(alpha = tintAlpha))) }
    val fallback = remember(scene) { HazeTint(scene.copy(alpha = 0.72f)) }
    val fallbackBrush = remember(scene) {
        Brush.verticalGradient(
            0f to scene.copy(alpha = 0.68f),
            0.55f to scene.copy(alpha = 0.26f),
            1f to Color.Transparent,
        )
    }
    val scale = dockBlurScale()
    val amountState = if (motion.enabled && !deepPerf) {
        animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = motion.smoothSpringSpec(),
            label = "topProgressiveBlurAlpha",
        )
    } else {
        null
    }
    val effectModifier = if (canBlur && hazeState != null) {
        Modifier.hazeEffect(state = hazeState) {
            inputScale = scale
            backgroundColor = scene
            this.blurRadius = blurRadius
            noiseFactor = 0f
            tints = topTints
            fallbackTint = fallback
            progressive = HazeProgressive.verticalGradient(
                easing = EaseIn,
                startY = 0f,
                startIntensity = 1f,
                endY = Float.POSITIVE_INFINITY,
                endIntensity = 0f,
                preferPerformance = false,
            )
        }
    } else {
        Modifier.background(fallbackBrush)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = (amountState?.value ?: if (visible) 1f else 0f).coerceIn(0f, 1f) }
            .then(effectModifier),
    ) {
        val sizing = when {
            heightOverride != null -> Modifier.fillMaxWidth().height(heightOverride)
            includeStatusBars -> Modifier.fillMaxWidth().statusBarsPadding().height(resolvedBand)
            else -> Modifier.fillMaxWidth().height(resolvedBand)
        }
        Spacer(sizing)
    }
}

/**
 * Scrollable browse list with progressive top blur (when [topBlurState] is supplied) and a
 * lightweight bottom edge fade that never recomposes the list.
 */
@Composable
internal fun BrowseList(
    state: LazyListState,
    modifier: Modifier,
    contentPadding: PaddingValues,
    verticalArrangement: Arrangement.Vertical,
    topBlurState: HazeState? = null,
    topBlurIncludeStatusBars: Boolean = true,
    topBlurOverlay: (@Composable BoxScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val simple = LocalDeepPerformanceMode.current || !motion.enabled
    Box(modifier) {
        LazyColumn(
            state = state,
            modifier = Modifier
                .fillMaxSize()
                .then(if (topBlurState != null) Modifier.higBlurSource(topBlurState) else Modifier)
                .dapScroll(state),
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
        )
        if (topBlurState != null) {
            TopProgressiveBlurScrim(
                hazeState = topBlurState,
                modifier = Modifier.align(Alignment.TopCenter),
                includeStatusBars = topBlurIncludeStatusBars,
                visible = true,
            )
        }
        if (topBlurOverlay != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                content = topBlurOverlay,
            )
        }
        if (!simple) {
            BrowseEdge(state = state, top = false)
        }
    }
}

@Composable
private fun BoxScope.BrowseEdge(state: LazyListState, top: Boolean) {
    val visible by remember(state, top) {
        derivedStateOf { if (top) state.canScrollBackward else state.canScrollForward }
    }
    val amountState = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = LocalDazzitMotion.current.smoothSpringSpec(),
        label = "browseScrollEdge",
    )
    val surfaceColor = MaterialTheme.colorScheme.surface
    val edgeBrush = remember(surfaceColor, top) {
        val edge = surfaceColor.copy(alpha = 0.24f)
        if (top) {
            Brush.verticalGradient(0f to edge, 1f to Color.Transparent)
        } else {
            Brush.verticalGradient(0f to Color.Transparent, 1f to edge)
        }
    }
    val edgeHeight = if (LocalDazzitAdaptive.current.isTinyScreen) HigSpacing.x1 else HigSpacing.x2
    Spacer(
        Modifier
            .align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .fillMaxWidth()
            .height(edgeHeight)
            .graphicsLayer { alpha = amountState.value.coerceIn(0f, 1f) }
            .background(edgeBrush),
    )
}
