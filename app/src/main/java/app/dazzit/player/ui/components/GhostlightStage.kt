package app.dazzit.player.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.theme.LocalDazzitMotion

internal const val GHOSTLIGHT_TRANSITION_MS = 360L

/**
 * Normalized 0f..1f transition progress driven purely by the playback clock.
 * Pausing at any instant freezes both the exiting and entering phrases in place.
 */
internal fun clockTransitionProgress(
    positionMs: Long,
    lineStartMs: Long?,
    durationMs: Long = GHOSTLIGHT_TRANSITION_MS,
): Float {
    val start = lineStartMs ?: return 1f
    if (durationMs <= 0L) return 1f
    return ((positionMs - start).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

private fun smoothOut(t: Float): Float {
    val inv = 1f - t.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}

private fun findPrevVisibleLine(lines: List<LyricLine>, active: Int): Int {
    for (i in (active - 1) downTo 0) {
        if (lines[i].text.isNotBlank()) return i
    }
    return -1
}

/**
 * Original Dazz It! left-aligned phrase stage with smooth word-by-word sweep and
 * playback-clock-driven depth drift between phrases (pauses at the exact frame).
 */
@Composable
internal fun GhostlightStage(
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
    if (lyrics.lines.isEmpty()) return
    val motion = LocalDazzitMotion.current
    val moving = animate && motion.enabled && !LocalDeepPerformanceMode.current
    val canBlur = moving && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val index = active.coerceIn(0, lyrics.lines.lastIndex)
    val line = lyrics.lines[index]
    val prevIndex = remember(lyrics, index) { findPrevVisibleLine(lyrics.lines, index) }
    val prevLine = lyrics.lines.getOrNull(prevIndex)
    val nextTimeMs = lyrics.lines.getOrNull(index + 1)?.timeMs
    val transitionDurationMs = (GHOSTLIGHT_TRANSITION_MS / motion.clampedSpeed).toLong().coerceAtLeast(1L)
    val inTransition by remember(line.timeMs, transitionDurationMs, moving, position) {
        derivedStateOf {
            moving && prevLine != null && line.timeMs != null &&
                clockTransitionProgress(position.value, line.timeMs, transitionDurationMs) < 1f
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clickable(enabled = line.timeMs != null) { line.timeMs?.let(seek) }
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .testTag("lyrics_ghostlight"),
        contentAlignment = Alignment.CenterStart,
    ) {
        val size = minOf(maxWidth.value * 0.095f, maxHeight.value * 0.16f).coerceIn(24f, 54f) * scale
        val phraseStyle = TextStyle(
            fontSize = size.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 1.14.em,
            letterSpacing = (-0.025).em,
            textAlign = TextAlign.Start,
        )

        if (prevLine != null && inTransition) {
            GhostlightPhraseBlock(
                line = prevLine,
                nextTimeMs = line.timeMs,
                position = position,
                isSynced = lyrics.isSynced,
                showDots = showInterludeDots(lyrics.lines, prevIndex),
                phraseStyle = phraseStyle,
                scale = scale,
                ink = ink,
                readings = readings,
                romanize = romanize,
                swap = swap,
                animateWords = moving,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val t = smoothOut(clockTransitionProgress(position.value, line.timeMs, transitionDurationMs))
                        alpha = (1f - t).coerceIn(0f, 1f)
                        val liftPx = size * 0.55f * density
                        translationY = -liftPx * t
                        val s = 1f - 0.05f * t
                        scaleX = s
                        scaleY = s
                        if (canBlur) {
                            val blurPx = (14f * t * density).coerceAtLeast(0f)
                            renderEffect = if (blurPx > 0.5f) {
                                RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.DECAL)
                                    .asComposeRenderEffect()
                            } else {
                                null
                            }
                        }
                    },
            )
        }

        GhostlightPhraseBlock(
            line = line,
            nextTimeMs = nextTimeMs,
            position = position,
            isSynced = lyrics.isSynced,
            showDots = showInterludeDots(lyrics.lines, index),
            phraseStyle = phraseStyle,
            scale = scale,
            ink = ink,
            readings = readings,
            romanize = romanize,
            swap = swap,
            animateWords = moving,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    if (!moving || prevLine == null || line.timeMs == null) {
                        alpha = 1f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        if (canBlur) renderEffect = null
                        return@graphicsLayer
                    }
                    val t = smoothOut(clockTransitionProgress(position.value, line.timeMs, transitionDurationMs))
                    alpha = t.coerceIn(0f, 1f)
                    val dropPx = size * 0.48f * density
                    translationY = dropPx * (1f - t)
                    val s = 0.96f + 0.04f * t
                    scaleX = s
                    scaleY = s
                    if (canBlur) {
                        val blurPx = (10f * (1f - t) * density).coerceAtLeast(0f)
                        renderEffect = if (blurPx > 0.5f) {
                            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.DECAL)
                                .asComposeRenderEffect()
                        } else {
                            null
                        }
                    }
                },
        )
    }
}

@Composable
private fun GhostlightPhraseBlock(
    line: LyricLine,
    nextTimeMs: Long?,
    position: State<Long>,
    isSynced: Boolean,
    showDots: Boolean,
    phraseStyle: TextStyle,
    scale: Float,
    ink: Color,
    readings: Map<String, String>,
    romanize: Boolean,
    swap: Boolean,
    animateWords: Boolean,
    modifier: Modifier = Modifier,
) {
    val (lead, support) = lyricLines(line.text, if (romanize) readings[line.text] else null, swap)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showDots) {
            InterludeProgressDots(
                startMs = line.timeMs,
                endMs = nextTimeMs,
                position = position,
                ink = ink,
                dotSize = (12f * scale).dp,
                spacing = (10f * scale).dp,
            )
        } else if (line.text.trim() == "♪") {
            Text(
                text = "♪",
                color = ink.copy(alpha = 0.45f),
                style = phraseStyle,
            )
        } else {
            LyricWordText(
                line = line,
                text = lead,
                nextTimeMs = nextTimeMs,
                position = position,
                effect = LyricsAnimationStyle.PLAIN_SWEEP,
                ink = lyricInk(isMythicPrompt(line.text, line.timeMs, isSynced), ink),
                pending = ink.copy(alpha = 0.42f),
                style = phraseStyle,
                motionAllowed = animateWords,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!support.isNullOrBlank()) {
                Text(
                    text = support,
                    color = ink.copy(alpha = 0.72f),
                    fontSize = (15f * scale).sp,
                    lineHeight = (20f * scale).sp,
                    textAlign = TextAlign.Start,
                )
            }
            LyricMeaning(line.text, scale, TextAlign.Start, ink)
        }
    }
}
