package app.dazzit.player.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.TrackLyrics

@Composable
internal fun SpotlightStage(
    lyrics: TrackLyrics,
    active: Int,
    position: State<Long>,
    scale: Float,
    ink: Color,
    readings: Map<String, String>,
    romanize: Boolean,
    swap: Boolean,
    animate: Boolean,
    seek: (Long) -> Unit,
) {
    val index = active.coerceAtLeast(0)
    val line = lyrics.lines.getOrNull(index) ?: return
    val (lead, support) = lyricLines(line.text, if (romanize) readings[line.text] else null, swap)
    key(line, lead) {
        BoxWithConstraints(
            Modifier.fillMaxSize().testTag("lyrics_spotlight")
                .clickable(enabled = line.timeMs != null) { line.timeMs?.let(seek) },
            contentAlignment = Alignment.Center,
        ) {
            val size = minOf(maxWidth.value * .102f, maxHeight.value * .21f).coerceIn(20f, 58f)
            Column(
                Modifier.widthIn(max = 760.dp).verticalScroll(rememberScrollState()).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showInterludeDots(lyrics.lines, index)) {
                    InterludeProgressDots(
                        startMs = line.timeMs,
                        endMs = lyrics.lines.getOrNull(index + 1)?.timeMs,
                        position = position,
                        ink = ink,
                        dotSize = (12f * scale).dp,
                        spacing = (10f * scale).dp,
                    )
                } else if (line.text.trim() == "♪") {
                    Text("♪", color = ink.copy(alpha = 0.45f), fontSize = (size * scale).sp)
                } else {
                    LyricWordText(
                        line, lead, lyrics.lines.getOrNull(index + 1)?.timeMs, position,
                        LyricsAnimationStyle.SPOTLIGHT, lyricInk(isMythicPrompt(line.text, line.timeMs, lyrics.isSynced), ink),
                        TextStyle(fontSize = (size * scale).sp, fontWeight = FontWeight.Bold,
                            lineHeight = 1.24.em, textAlign = TextAlign.Center),
                        pending = ink.copy(alpha = .48f), motionAllowed = animate,
                    )
                }
                if (!support.isNullOrBlank()) {
                    Text(support, color = ink.copy(alpha = .78f), fontSize = (16 * scale).sp, textAlign = TextAlign.Center)
                }
                LyricMeaning(line.text, scale, TextAlign.Center, ink)
            }
        }
    }
}
