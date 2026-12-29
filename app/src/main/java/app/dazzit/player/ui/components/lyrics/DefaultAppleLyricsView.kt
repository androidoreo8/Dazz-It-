package app.dazzit.player.ui.components.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs

/**
 * 1. Default (Apple Music-inspired) editorial renderer:
 * - Huge left-aligned bold display typography (32sp active)
 * - Spring-centered active line lock
 * - Subtle depth blur on distant lines (automatically skipped on weak DAP chipsets)
 */
@Composable
fun DefaultAppleLyricsView(
    state: LyricsRenderState,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerf
    val listState = rememberLazyListState()
    LaunchedEffect(state.activeIndex, animate) {
        if (state.activeIndex >= 0 && state.activeIndex < state.lines.size) {
            val target = (state.activeIndex - 1).coerceAtLeast(0)
            if (animate) listState.animateScrollToItem(target) else listState.scrollToItem(target)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 96.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        itemsIndexed(state.lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { idx, line ->
            val distance = abs(idx - state.activeIndex)
            val isActive = idx == state.activeIndex
            val targetAlpha = when {
                isActive -> 1f
                distance == 1 -> 0.56f
                distance == 2 -> 0.34f
                else -> 0.18f
            }
            val targetScale = if (isActive) 1.03f else 0.98f
            val alpha by animateFloatAsState(
                targetAlpha,
                if (animate) spring(dampingRatio = 0.86f, stiffness = 320f) else snap(),
                label = "apple_alpha",
            )
            val scale by animateFloatAsState(
                targetScale,
                if (animate) spring(dampingRatio = 0.84f, stiffness = 340f) else snap(),
                label = "apple_scale",
            )
            val blurDp = if (!state.skipHeavyBlur && !deepPerf && distance > 0) (distance * 1.6f).coerceAtMost(6f).dp else 0.dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        this.alpha = alpha
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                    }
                    .then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier)
                    .clickable { state.onSeekToLine(line.timeMs) }
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    text = line.text,
                    color = if (isActive) Color.White else Color.White.copy(alpha = 0.92f),
                    fontSize = (if (isActive) 32f else 26f).sp * state.fontScale,
                    lineHeight = (if (isActive) 38f else 31f).sp * state.fontScale,
                    fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                )
                if (!line.romanized.isNullOrBlank()) {
                    Text(
                        text = line.romanized,
                        color = state.accentColor.copy(alpha = if (isActive) 0.92f else 0.55f),
                        fontSize = 14.sp * state.fontScale,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
