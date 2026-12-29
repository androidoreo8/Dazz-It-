package app.dazzit.player.ui.components.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * 2. Karaoke Stage renderer:
 * - Centered dual-line stage: active line huge + upcoming preview line below
 * - Live horizontal progress fill bar tracking timing through the active phrase
 * - Distinct from every scrolling LazyColumn style
 */
@Composable
fun KaraokeStageLyricsView(
    state: LyricsRenderState,
    modifier: Modifier = Modifier,
) {
    val active = state.activeLine
    val next = state.nextLine
    val progress = state.activeLineProgress
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = active,
            transitionSpec = {
                if (animate) fadeIn() togetherWith fadeOut()
                else fadeIn(snap()) togetherWith fadeOut(snap())
            },
            label = "karaoke_active_line",
        ) { line ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = line?.text ?: "♪",
                    color = Color.White,
                    fontSize = 31.sp * state.fontScale,
                    lineHeight = 38.sp * state.fontScale,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    modifier = if (line != null) Modifier.clickable { state.onSeekToLine(line.timeMs) } else Modifier,
                )
                if (!line?.romanized.isNullOrBlank()) {
                    Text(
                        text = line.romanized,
                        color = state.accentColor,
                        fontSize = 15.sp * state.fontScale,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        // Live phrase timing sweep bar
        Box(
            modifier = Modifier
                .padding(vertical = 20.dp)
                .fillMaxWidth(0.72f)
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(state.accentColor),
            )
        }

        Text(
            text = next?.text.orEmpty(),
            color = Color.White.copy(alpha = 0.48f),
            fontSize = 18.sp * state.fontScale,
            lineHeight = 24.sp * state.fontScale,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = if (next != null) Modifier.clickable { state.onSeekToLine(next.timeMs) } else Modifier,
        )
    }
}
