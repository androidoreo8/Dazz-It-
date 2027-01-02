package app.dazzit.player.ui.components

import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.ui.theme.LocalDazzitMotion
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt

internal data class LyricCue(val range: IntRange, val startMs: Long, val endMs: Long) {
    fun progress(positionMs: Long): Float =
        ((positionMs - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)

    // Zero velocity at both ends. A short syllable gets a smaller accent, never a one-frame pop.
    fun emphasis(positionMs: Long, speed: Float = 1f): Float {
        val duration = (endMs - startMs).coerceAtLeast(1L).toFloat()
        val rise = minOf(170f / speed, duration * 0.4f)
        val settle = minOf(260f / speed, duration * 0.6f)
        val t = minOf((positionMs - startMs) / rise, (endMs - positionMs) / settle).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t) * (duration / 180f).coerceAtMost(1f)
    }
}

private val lyricTokens = Regex("""[\p{IsHan}\p{IsHiragana}\p{IsKatakana}]\p{M}*|[^\s\p{IsHan}\p{IsHiragana}\p{IsKatakana}]+""")

internal fun lyricCues(line: LyricLine, text: String, nextTimeMs: Long?): List<LyricCue> {
    val start = line.timeMs ?: return emptyList()
    val end = listOfNotNull(line.endMs, nextTimeMs).filter { it > start }.minOrNull()
    if (text != line.text && line.words.isNotEmpty()) {
        val mapped = app.dazzit.player.hardware.RomanizedTiming.map(line, text)
        if (mapped != null) return lyricCues(line.copy(text = text, words = mapped), text, nextTimeMs)
    }
    // Match against the displayed string so spacing, repeated words and punctuation survive.
    if (text == line.text && line.words.isNotEmpty()) {
        var cursor = 0
        val timed = mutableListOf<LyricCue>()
        for ((i, word) in line.words.withIndex()) {
            val token = word.text.trim()
            if (token.isEmpty()) continue
            val offset = text.indexOf(token, cursor)
            if (offset < 0 || word.timeMs < (timed.lastOrNull()?.startMs ?: Long.MIN_VALUE)) break
            val until = listOfNotNull(word.endMs, line.words.getOrNull(i + 1)?.timeMs, end)
                .minOrNull() ?: (word.timeMs + 600L)
            val from = if (text.substring(cursor, offset).isBlank()) offset else cursor
            cursor = offset + token.length
            timed += LyricCue(from until cursor, word.timeMs, until.coerceAtLeast(word.timeMs + 1L))
        }
        if (timed.isNotEmpty() && timed.size == line.words.count { it.text.isNotBlank() }) {
            val last = timed.last()
            timed[timed.lastIndex] = last.copy(range = last.range.first until text.length)
            return timed
        }
    }

    // Line-only sync, unmappable provider text and romanization share the same fallback.
    // Longer words get more time so the sweep keeps a roughly even speed.
    val ranges = lyricTokens.findAll(text).map { it.range }.toList()
    val weights = ranges.map { text.codePointCount(it.first, it.last + 1) }
    val total = weights.sum().coerceAtLeast(1)
    val duration = end?.minus(start) ?: 3_200L
    var elapsed = 0
    return ranges.mapIndexed { i, range ->
        val from = start + duration * elapsed / total
        elapsed += weights[i]
        LyricCue(range, from, start + duration * elapsed / total)
    }
}

/** Shape the complete text once. Changing the playhead only redraws the measured glyphs. */
// Cinema pages are cut only at measured line starts. Keep the provider's
// timestamps when a page begins mid-phrase, including a word spanning pages.
internal fun pageCues(cues: List<LyricCue>, start: Int, end: Int): List<LyricCue> =
    cues.mapNotNull { cue ->
        val left = maxOf(start, cue.range.first)
        val right = minOf(end, cue.range.last + 1)
        if (left >= right) null else cue.copy(range = (left - start) until (right - start))
    }

internal fun subtitlePage(starts: List<Int>, cues: List<LyricCue>, now: Long): Int {
    val cue = cues.lastOrNull { it.startMs <= now } ?: return 0
    val offset = cue.range.first + ((cue.range.last - cue.range.first) * cue.progress(now)).toInt()
    return starts.indexOfLast { it <= offset }.coerceAtLeast(0)
}

@Composable
internal fun LyricWordText(
    line: LyricLine,
    text: String,
    nextTimeMs: Long?,
    position: State<Long>,
    effect: LyricsAnimationStyle?,
    ink: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    pending: Color = ink.copy(alpha = 0.44f),
    motionAllowed: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    pageCues: List<LyricCue>? = null,
) {
    if (effect == null || line.timeMs == null || text.isBlank() ||
        (line.wordConfidence != null && line.words.isEmpty())
    ) {
        Text(text, modifier, color = ink, style = style, maxLines = maxLines)
        return
    }

    val motion = LocalDazzitMotion.current
    val animate = motionAllowed && motion.enabled && !LocalDeepPerformanceMode.current
    val cues = pageCues ?: remember(line, text, nextTimeMs) { lyricCues(line, text, nextTimeMs) }
    val current by remember(cues, position) {
        derivedStateOf {
            val now = position.value
            cues.indexOfLast { it.startMs <= now }
        }
    }
    val focus = effect == LyricsAnimationStyle.SPOTLIGHT
    if (!animate) {
        val cutoff = cues.getOrNull(current)?.range?.last?.plus(1) ?: 0
        val highlighted = remember(text, cues, cutoff, ink, focus) {
            buildAnnotatedString {
                append(text)
                if (cutoff > 0) addStyle(SpanStyle(color = ink), if (focus) cues[current].range.first else 0, cutoff)
            }
        }
        Text(highlighted, modifier, color = pending, style = style, maxLines = maxLines)
        return
    }
    val layoutState = remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val glow = effect == LyricsAnimationStyle.RISE_AND_GLOW || effect == LyricsAnimationStyle.APPLE_WORD_GLOW
    val shimmer = effect == LyricsAnimationStyle.SHIMMER_SWEEP
    val pop = glow
    val lift = when {
        pop -> 0.085f
        effect == LyricsAnimationStyle.WORD_LIFT -> 0.105f
        else -> 0f
    }

    Text(
        text, color = pending, style = style, maxLines = maxLines,
        onTextLayout = { layoutState.value = it },
        modifier = modifier.drawWithCache {
            val layout = layoutState.value
            val cue = cues.getOrNull(current)
            if (layout == null || cue == null) return@drawWithCache onDrawWithContent { drawContent() }

            val em = style.fontSize.toPx()
            val start = cue.range.first
            val end = cue.range.last + 1
            if (focus) {
                // Preserve shaping, wrapping and baseline. Only two cached masks change at a cue boundary.
                val lit = layout.getPathForRange(start, end)
                val previous = cues.getOrNull(current - 1)?.let { layout.getPathForRange(it.range.first, it.range.last + 1) }
                val light = Shadow(ink.copy(alpha = .52f), Offset.Zero, em * .12f)
                return@drawWithCache onDrawWithContent {
                    drawContent()
                    val transfer = ((position.value - cue.startMs) / 112f).coerceIn(0f, 1f)
                    if (previous != null && transfer < 1f) clipPath(previous) {
                        drawText(layout, color = ink.copy(alpha = .65f * (1f - transfer)))
                    }
                    clipPath(lit) { drawText(layout, color = ink, shadow = light) }
                }
            }
            val before = if (start > 0) layout.getPathForRange(0, start) else null
            val after = if (end < text.length) layout.getPathForRange(end, text.length) else null
            val halo = if (glow) Shadow(ink.copy(alpha = 0.56f), Offset.Zero, em * 0.36f) else null
            val shimmerRadius = em * 0.48f
            val shimmerShader = if (shimmer && shimmerRadius > 0f) {
                val peak = lerp(ink, Color.White, 0.45f).copy(alpha = 1f)
                val edgeColor = peak.copy(alpha = 0f).toArgb()
                LinearGradient(
                    -shimmerRadius, 0f, shimmerRadius, 0f,
                    intArrayOf(edgeColor, peak.toArgb(), edgeColor),
                    null,
                    Shader.TileMode.CLAMP,
                )
            } else null
            val shimmerMatrix = if (shimmerShader != null) Matrix() else null
            val shimmerBrush = if (shimmerShader != null) ShaderBrush(shimmerShader) else null
            val shimmerBlur = em * 0.20f
            val shimmerShadows = if (shimmerShader != null) arrayOfNulls<Shadow>(256) else null
            var lastShimmerEdge = Float.NaN

            // A long word can wrap. Sweep its visible pieces in reading order, even in RTL.
            val firstLine = layout.getLineForOffset(start)
            val lastLine = layout.getLineForOffset(end - 1)
            val pieces = (firstLine..lastLine).mapNotNull { row ->
                val from = maxOf(start, layout.getLineStart(row))
                val until = minOf(end, layout.getLineEnd(row, visibleEnd = true))
                if (until <= from) return@mapNotNull null
                val path = layout.getPathForRange(from, until)
                val bounds = path.getBounds()
                if (bounds.width <= 0f) return@mapNotNull null
                Triple(path, bounds, layout.getBidiRunDirection(from) == ResolvedTextDirection.Rtl)
            }
            val width = pieces.fold(0f) { sum, piece -> sum + piece.second.width }

            onDrawWithContent {
                if (before != null) clipPath(before) { drawText(layout, color = ink) }
                if (after != null) clipPath(after) { drawText(layout, color = pending) }
                val now = position.value
                val amount = if (lift > 0f) cue.emphasis(now, motion.clampedSpeed) else 0f
                var remaining = if (lift > 0f) width else width * cue.progress(now)
                for ((path, bounds, rtl) in pieces) {
                    val filled = remaining.coerceIn(0f, bounds.width)
                    remaining -= bounds.width
                    val edge = if (rtl) bounds.right - filled else bounds.left + filled
                    // Limit growth to a fraction of the inter-word gap, even for very long words.
                    val zoom = if (pop) 1f + amount * minOf(0.065f, em * 0.16f / bounds.width) else 1f
                    translate(top = -em * lift * amount) {
                        scale(zoom, pivot = bounds.center) {
                            clipPath(path) {
                                if (filled < bounds.width) {
                                    clipRect(
                                        left = if (rtl) bounds.left else edge,
                                        right = if (rtl) edge else bounds.right,
                                    ) { drawText(layout, color = pending) }
                                }
                                if (filled > 0f) {
                                    clipRect(
                                        left = if (rtl) edge else bounds.left,
                                        right = if (rtl) bounds.right else edge,
                                    ) { drawText(layout, color = ink, shadow = halo) }
                                }
                                if (shimmerShader != null && shimmerMatrix != null && shimmerBrush != null && shimmerShadows != null && filled > 0f && filled < bounds.width) {
                                    val intensity = (minOf(filled, bounds.width - filled) / (shimmerRadius * 0.5f)).coerceIn(0f, 1f)
                                    val alphaStep = (intensity * 255f).roundToInt().coerceIn(0, 255)
                                    if (alphaStep > 0) {
                                        if (edge != lastShimmerEdge) {
                                            shimmerMatrix.setTranslate(edge, 0f)
                                            shimmerShader.setLocalMatrix(shimmerMatrix)
                                            lastShimmerEdge = edge
                                        }
                                        val shimmerShadow = shimmerShadows[alphaStep]
                                            ?: Shadow(ink.copy(alpha = 0.9f * (alphaStep / 255f)), Offset.Zero, shimmerBlur)
                                                .also { shimmerShadows[alphaStep] = it }
                                        clipRect(left = edge - shimmerRadius, right = edge + shimmerRadius) {
                                            drawText(
                                                layout,
                                                brush = shimmerBrush,
                                                alpha = intensity,
                                                shadow = shimmerShadow,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}
