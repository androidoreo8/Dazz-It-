package app.dazzit.player.ui.components.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * 5. Cinema Focus renderer:
 * - Single centered phrase with whisper-dim previous/next lines
 * - Slow filmic cross-dissolve fade between lines
 * - Letter-spaced editorial display aesthetic for night listening
 */
@Composable
fun CinemaFocusLyricsView(
    state: LyricsRenderState,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = state.prevLine?.text.orEmpty(),
            color = Color.White.copy(alpha = 0.22f),
            fontSize = 14.sp * state.fontScale,
            textAlign = TextAlign.Center,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(bottom = 18.dp),
        )
        AnimatedContent(
            targetState = state.activeLine,
            transitionSpec = {
                if (animate) {
                    fadeIn(tween(motion.duration(420))) togetherWith fadeOut(tween(motion.duration(340)))
                } else {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                }
            },
            label = "cinema_focus_line",
        ) { line ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = line?.text ?: "—",
                    color = Color.White.copy(alpha = 0.96f),
                    fontSize = 27.sp * state.fontScale,
                    lineHeight = 36.sp * state.fontScale,
                    fontWeight = FontWeight.Light,
                    letterSpacing = 0.9.sp,
                    textAlign = TextAlign.Center,
                )
                if (!line?.romanized.isNullOrBlank()) {
                    Text(
                        text = line.romanized,
                        color = state.accentColor.copy(alpha = 0.78f),
                        fontSize = 13.sp * state.fontScale,
                        letterSpacing = 0.8.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        Text(
            text = state.nextLine?.text.orEmpty(),
            color = Color.White.copy(alpha = 0.24f),
            fontSize = 14.sp * state.fontScale,
            textAlign = TextAlign.Center,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(top = 18.dp),
        )
    }
}
