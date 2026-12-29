package app.dazzit.player.ui.screens

import android.net.Uri
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion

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

/** Scrollable browse list with lightweight zero-blur edge fades that never recompose the list. */
@Composable
internal fun BrowseList(
    state: LazyListState,
    modifier: Modifier,
    contentPadding: PaddingValues,
    verticalArrangement: Arrangement.Vertical,
    content: LazyListScope.() -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val simple = LocalDeepPerformanceMode.current || !motion.enabled
    Box(modifier) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().dapScroll(state),
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
        )
        if (!simple) {
            BrowseEdge(state = state, top = true)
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
