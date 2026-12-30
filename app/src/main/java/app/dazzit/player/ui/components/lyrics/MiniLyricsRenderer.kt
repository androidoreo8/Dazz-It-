package app.dazzit.player.ui.components.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * 4 genuinely distinct Mini Lyrics windows anchored cleanly above the bottom player UI.
 * Never overlaps transport controls, seekbar, or bottom navigation.
 */
@Composable
fun MiniLyricsRenderer(
    style: LyricsWindowStyle,
    state: LyricsRenderState,
    modifier: Modifier = Modifier,
) {
    val active = state.activeLine ?: return
    val next = state.nextLine
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    when (style) {
        LyricsWindowStyle.KARAOKE_STAGE -> {
            // Pill with live horizontal progress bar underneath the active phrase
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = active.text,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.18f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(state.activeLineProgress.coerceIn(0.03f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(state.accentColor),
                    )
                }
            }
        }
        LyricsWindowStyle.SPOTIFY -> {
            // Solid accent-tinted compact editorial card
            val bg = Color(
                red = state.accentColor.red * 0.36f,
                green = state.accentColor.green * 0.36f,
                blue = state.accentColor.blue * 0.36f,
                alpha = 0.94f,
            )
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = active.text,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (next != null) {
                    Text(
                        text = next.text,
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        LyricsWindowStyle.YOUTUBE_MUSIC,
        LyricsWindowStyle.MINIMAL_SINGLE_LINE,
        -> {
            // Ultra-compact hairline single-line strip ideal for 2.8" DAP screens
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(state.accentColor),
                )
                Text(
                    text = active.text,
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        LyricsWindowStyle.DUET, LyricsWindowStyle.PAPER,
        LyricsWindowStyle.CLASSIC_LEFT, LyricsWindowStyle.CLASSIC_CENTERED,
        LyricsWindowStyle.NOCTURNE,
        LyricsWindowStyle.APPLE_MUSIC,
        LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE,
        LyricsWindowStyle.CINEMA,
        -> {
            // Borderless floating 2-line caption (active + muted next line)
            AnimatedContent(
                targetState = active to next,
                transitionSpec = {
                    if (animate) fadeIn() togetherWith fadeOut()
                    else fadeIn(snap()) togetherWith fadeOut(snap())
                },
                label = "mini_lyrics_default",
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 4.dp),
            ) { (cur, upcoming) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = cur.text,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (upcoming != null) {
                        Text(
                            text = upcoming.text,
                            color = Color.White.copy(alpha = 0.48f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
