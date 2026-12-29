package app.dazzit.player.ui.components.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * 4. YouTube Music / DAP Clean renderer:
 * - Compact high-density list (8-10 lines visible at once)
 * - Crisp hairline vertical active bar; zero blur, zero scale jumps
 * - Built to feel effortless on small DAP screens like the 2.8" Surfans F20 Pro+
 */
@Composable
fun YoutubeCleanLyricsView(
    state: LyricsRenderState,
    modifier: Modifier = Modifier,
) {
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val listState = rememberLazyListState()
    LaunchedEffect(state.activeIndex, animate) {
        if (state.activeIndex >= 0 && state.activeIndex < state.lines.size) {
            val target = (state.activeIndex - 2).coerceAtLeast(0)
            if (animate) listState.animateScrollToItem(target) else listState.scrollToItem(target)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(state.lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { idx, line ->
            val isActive = idx == state.activeIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { state.onSeekToLine(line.timeMs) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(if (isActive) 26.dp else 18.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isActive) state.accentColor else Color.Transparent),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = line.text,
                        color = if (isActive) Color.White else Color.White.copy(alpha = 0.45f),
                        fontSize = 19.sp * state.fontScale,
                        lineHeight = 24.sp * state.fontScale,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (!line.romanized.isNullOrBlank() && isActive) {
                        Text(
                            text = line.romanized,
                            color = state.accentColor.copy(alpha = 0.85f),
                            fontSize = 13.sp * state.fontScale,
                        )
                    }
                }
            }
        }
    }
}
