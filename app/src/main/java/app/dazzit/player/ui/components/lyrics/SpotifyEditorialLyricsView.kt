package app.dazzit.player.ui.components.lyrics

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 3. Spotify Editorial Card renderer:
 * - Solid dimmed dominant-color canvas with crisp high-contrast white active line
 * - Zero blur for punchy readability and instant weak-DAP performance
 */
@Composable
fun SpotifyEditorialLyricsView(
    state: LyricsRenderState,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.activeIndex) {
        if (state.activeIndex >= 0 && state.activeIndex < state.lines.size) {
            listState.scrollToItem((state.activeIndex - 2).coerceAtLeast(0))
        }
    }
    val cardBg = Color(
        red = state.accentColor.red * 0.34f,
        green = state.accentColor.green * 0.34f,
        blue = state.accentColor.blue * 0.34f,
        alpha = 0.96f,
    )
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(cardBg),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(state.lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { idx, line ->
            val isActive = idx == state.activeIndex
            val isPast = idx < state.activeIndex
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { state.onSeekToLine(line.timeMs) },
            ) {
                Text(
                    text = line.text,
                    color = when {
                        isActive -> Color.White
                        isPast -> Color.White.copy(alpha = 0.56f)
                        else -> Color.Black.copy(alpha = 0.72f)
                    },
                    fontSize = 25.sp * state.fontScale,
                    lineHeight = 31.sp * state.fontScale,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
