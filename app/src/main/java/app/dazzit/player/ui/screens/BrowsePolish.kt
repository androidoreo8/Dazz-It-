package app.dazzit.player.ui.screens

import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/** Carry the current cover's cached tint between tabs without starting an artwork load. */
@Composable
internal fun Modifier.browseAmbience(uri: Uri?): Modifier {
    if (LocalDeepPerformanceMode.current) return this
    val accent = uri?.let(EmbeddedArtCache::getAccentColor)
    val tint by animateColorAsState(
        targetValue = accent?.copy(alpha = 0.095f) ?: Color.Transparent,
        animationSpec = LocalDazzitMotion.current.smoothSpringSpec(),
        label = "browseArtworkTint",
    )
    return drawWithCache {
        val color = tint
        val wash = if (color.alpha > 0f && size.width > 0f) Brush.radialGradient(
            colors = listOf(color, color.copy(alpha = 0f)),
            center = Offset(size.width * 0.5f, 0f),
            radius = size.width * 0.85f,
        ) else null
        onDrawBehind { if (wash != null) drawRect(wash) }
    }
}

/** Keep the artwork source local to this list so the dock and headers never blur themselves. */
@Composable
internal fun BrowseList(
    state: LazyListState,
    modifier: Modifier,
    contentPadding: PaddingValues,
    verticalArrangement: Arrangement.Vertical,
    content: LazyListScope.() -> Unit,
) {
    val context = LocalContext.current
    val motion = LocalDazzitMotion.current
    val simple = LocalDeepPerformanceMode.current || !motion.enabled
    val blur = !simple && app.dazzit.player.ui.hig.useFrostedBackdrop() && Build.VERSION.SDK_INT >= 31 &&
        !remember(context) { LowEndChipsetProfile.detect(context).disableHeavyBlur }
    val haze = if (blur) remember { HazeState() } else null
    Box(modifier) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().dapScroll(state).then(if (haze != null) Modifier.hazeSource(haze) else Modifier),
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
        )
        if (!simple) {
            BrowseEdge(haze, state.canScrollBackward, top = true)
            BrowseEdge(haze, state.canScrollForward, top = false)
        }
    }
}

@Composable
private fun BoxScope.BrowseEdge(haze: HazeState?, visible: Boolean, top: Boolean) {
    val amount by animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = LocalDazzitMotion.current.smoothSpringSpec(),
        label = "browseScrollEdge",
    )
    if (!visible && amount == 0f) return
    val tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f)
    val overlay = if (haze != null) {
        val gradient = remember(top) {
            HazeProgressive.verticalGradient(
                startIntensity = if (top) 1f else 0f,
                endIntensity = if (top) 0f else 1f,
                preferPerformance = true,
            )
        }
        Modifier.hazeEffect(state = haze) {
            backgroundColor = Color.Transparent
            blurRadius = HigSpacing.half
            noiseFactor = 0f
            tints = emptyList()
            progressive = gradient
        }
    } else {
        val colors = if (top) listOf(tint, Color.Transparent) else listOf(Color.Transparent, tint)
        Modifier.background(Brush.verticalGradient(colors))
    }
    Spacer(
        Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .fillMaxWidth()
            .height(if (LocalDazzitAdaptive.current.isTinyScreen) HigSpacing.x1 else HigSpacing.x2)
            .graphicsLayer { alpha = amount.coerceIn(0f, 1f) }
            .then(overlay),
    )
}
