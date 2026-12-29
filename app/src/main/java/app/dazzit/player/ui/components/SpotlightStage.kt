package app.dazzit.player.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness

/** How much the strongest word of a line grows while it is sung. */
private const val KEY_SCALE = 1.45f
private const val LEAVE_MS = 460
private const val ENTER_MS = 560

/** A word with its place before ([x]) and after ([shift]) the strong word has grown. */
private class LitWord(
    val word: StageWord,
    val layout: TextLayoutResult,
    val x: Float,
    val shift: Float,
    /** Baseline before growth, and how far it moves down with it. */
    val baseline: Float,
    val drop: Float,
    val strong: Boolean,
)

private class LitLine(val words: List<LitWord>, val height: Float, val growth: Float)

private fun light(
    words: List<StageWord>, key: Int, measurer: TextMeasurer, style: TextStyle, width: Float, height: Float,
): LitLine {
    var shrink = 1f
    while (true) {
        val line = lightAt(words, key, measurer, style, width, shrink)
        if (shrink <= 0.45f || (line.height <= height && line.words.all { it.x + it.shift + it.layout.size.width <= width + 1f })) return line
        shrink *= 0.88f
    }
}

private fun lightAt(
    words: List<StageWord>, key: Int, measurer: TextMeasurer, style: TextStyle, width: Float, shrink: Float,
): LitLine {
    fun measure(text: String, size: Float) =
        measurer.measure(text, style.copy(fontSize = style.fontSize * (size * shrink)), softWrap = false, maxLines = 1)
    val plain = measure("n", 1f)
    val gap = plain.size.height * 0.24f
    val layouts = words.mapIndexed { i, word -> measure(word.text, if (i == key) KEY_SCALE else 1f) }

    // Rows are broken for the grown word, so nothing jumps to another row while it swells.
    val rows = mutableListOf(mutableListOf<Int>())
    var used = 0f
    words.indices.forEach { i ->
        val lead = if (rows.last().isEmpty() || !words[i].spaced) 0f else gap
        val need = lead + layouts[i].size.width
        if (rows.last().isNotEmpty() && used + need > width) {
            rows += mutableListOf<Int>()
            used = layouts[i].size.width.toFloat()
        } else used += need
        rows.last() += i
    }
    val placed = mutableListOf<LitWord>()
    var top = 0f
    var push = 0f
    for (row in rows) {
        val tall = if (key in row) layouts[key].firstBaseline - layouts[key].firstBaseline / KEY_SCALE else 0f
        val baseline = top + plain.firstBaseline
        var x = 0f
        var shift = 0f
        row.forEachIndexed { at, i ->
            if (at > 0 && words[i].spaced) x += gap
            val strong = i == key
            placed += LitWord(words[i], layouts[i], x, shift, baseline, push + tall, strong)
            val full = layouts[i].size.width.toFloat()
            val small = if (strong) full / KEY_SCALE else full
            x += small
            shift += full - small
        }
        push += tall
        top += plain.size.height
    }
    return LitLine(placed, top + push, push)
}

private fun smooth(value: Float): Float = value.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/**
 * The line waits in a quiet tone and lights up word by word. Its strongest word grows in place and nudges the rest along.
 * When the line is over its words blur and lift away one after another while the next line settles in.
 */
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
    val motion = LocalDazzitMotion.current
    val moving = animate && motion.enabled && !LocalDeepPerformanceMode.current
    val enterMs = if (moving) motion.duration(ENTER_MS) else 0
    val leaveMs = if (moving) motion.duration(LEAVE_MS) else 0
    AnimatedContent(
        targetState = active.coerceIn(0, lyrics.lines.lastIndex),
        transitionSpec = {
            // Every word moves by itself. This only keeps the old line alive until its last word is gone.
            (fadeIn(snap()) togetherWith fadeOut(tween(leaveMs / 5, delayMillis = leaveMs - leaveMs / 5))).using(null)
        },
        label = "spotlightLine",
        modifier = Modifier.fillMaxSize().testTag("lyrics_spotlight"),
    ) { index ->
        val line = lyrics.lines.getOrNull(index) ?: return@AnimatedContent
        val next = lyrics.lines.getOrNull(index + 1)?.timeMs
        val (lead, support) = lyricLines(line.text, if (romanize) readings[line.text] else null, swap)
        val words = remember(lyrics, index, lead) { stageWords(lead, lyricCues(line, lead, next)) }
        val enter = transition.animateFloat(
            transitionSpec = { tween(enterMs, easing = LinearEasing) }, label = "spotlightEnter",
        ) { if (it == EnterExitState.PreEnter) 0f else 1f }
        val leave = transition.animateFloat(
            transitionSpec = { tween(leaveMs, easing = LinearEasing) }, label = "spotlightLeave",
        ) { if (it == EnterExitState.PostExit) 1f else 0f }
        Box(
            Modifier.fillMaxSize()
                .clickable(enabled = line.timeMs != null) { line.timeMs?.let(seek) }
                .semantics { contentDescription = lead },
        ) {
            if (words.isNotEmpty()) SpotlightLine(line.text, words, support, position, scale, ink, moving, enter, leave)
        }
    }
}

@Composable
private fun SpotlightLine(
    source: String, words: List<StageWord>, support: String?, position: State<Long>, scale: Float, ink: Color,
    moving: Boolean, enter: State<Float>, leave: State<Float>,
) {
    val motion = LocalDazzitMotion.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    val key = remember(words) { if (words.size > 1) keyWord(words) else -1 }
    val rtl = remember(words) { words.any { it.isRightToLeft() } }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        val width = constraints.maxWidth.toFloat()
        val notes = with(density) { (72.dp * scale).toPx() }
        val room = (constraints.maxHeight - notes).coerceAtLeast(constraints.maxHeight * 0.6f)
        val size = minOf(maxWidth.value * 0.105f, maxHeight.value * 0.17f).coerceIn(22f, 58f) * scale
        val lit = remember(words, key, width, room, size, base, density) {
            val style = base.copy(
                fontSize = size.sp, lineHeight = 1.2.em, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em,
            )
            light(words, key, measurer, style, width, room)
        }
        val strongNow by remember(words, key, position) {
            derivedStateOf { key >= 0 && position.value >= words[key].startMs }
        }
        val growth = remember(words) { Animatable(if (strongNow) 1f else 0f) }
        LaunchedEffect(growth, strongNow, moving) {
            val target = if (strongNow) 1f else 0f
            if (!moving) growth.snapTo(target)
            else growth.animateTo(target, spring(dampingRatio = 0.92f, stiffness = higSpringStiffness(0.5f, motion.clampedSpeed)))
        }
        val top = ((room - lit.height) / 2f).coerceAtLeast(0f)
        lit.words.forEachIndexed { i, item ->
            LitWordView(item, i, lit.words.size, top, width, rtl, position, ink, moving, growth, enter, leave)
        }
        Column(
            Modifier.fillMaxWidth().graphicsLayer {
                translationY = top + lit.height - lit.growth * (1f - growth.value) + 8.dp.toPx()
                travel(1f, enter.value, leave.value, 24.dp.toPx(), moving)
            },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val align = if (rtl) TextAlign.End else TextAlign.Start
            if (!support.isNullOrBlank()) {
                Text(support, Modifier.fillMaxWidth(), color = ink.copy(alpha = 0.8f), fontSize = (15f * scale).sp, textAlign = align)
            }
            LyricMeaning(source, scale, align, ink)
        }
    }
}

/** Entrance and exit of one piece. [order] runs from 0 for the first word to 1 for the last. Adds to translationY. */
private fun GraphicsLayerScope.travel(order: Float, enter: Float, leave: Float, em: Float, moving: Boolean) {
    if (!moving) {
        alpha = if (leave > 0f) 0f else 1f
        return
    }
    val come = smooth((enter - order * 0.4f) / 0.6f)
    val go = smooth((leave - order * 0.4f) / 0.6f)
    alpha = come * (1f - go)
    translationY += em * (0.3f * (1f - come) - 0.55f * go)
    val blur = em * 0.2f * maxOf(1f - come, go)
    renderEffect = if (blur > 0.5f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BlurEffect(blur, blur, TileMode.Decal) else null
}

@Composable
private fun LitWordView(
    item: LitWord, index: Int, count: Int, top: Float, width: Float, rtl: Boolean, position: State<Long>, ink: Color,
    moving: Boolean, growth: Animatable<Float, *>, enter: State<Float>, leave: State<Float>,
) {
    val density = LocalDensity.current
    val w = item.layout.size.width.toFloat()
    val h = item.layout.size.height.toFloat()
    val em = if (item.strong) h / KEY_SCALE else h
    val order = if (count > 1) index / (count - 1f) else 0f
    Spacer(
        Modifier
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .graphicsLayer {
                clip = false
                val grown = growth.value
                val x = item.x + item.shift * grown
                val rise = if (moving) 1f - smooth((position.value - item.word.startMs) / 240f) else 0f
                translationX = if (rtl) width - x - w else x
                translationY = top + item.baseline + item.drop * grown - item.layout.firstBaseline + em * 0.05f * rise
                if (item.strong) {
                    scaleX = (1f + (KEY_SCALE - 1f) * grown) / KEY_SCALE
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(if (rtl) 1f else 0f, if (h > 0f) item.layout.firstBaseline / h else 0.5f)
                }
                travel(order, enter.value, leave.value, em, moving)
            }
            .drawBehind { drawLight(item, em, rtl, position.value, ink, moving) },
    )
}

private fun DrawScope.drawLight(item: LitWord, em: Float, rtl: Boolean, now: Long, ink: Color, moving: Boolean) {
    val word = item.word
    val quiet = ink.copy(alpha = ink.alpha * 0.36f)
    if (now < word.startMs) return drawText(item.layout, color = quiet)
    val length = (word.endMs - word.startMs).coerceAtLeast(1L)
    val sung = if (moving) ((now - word.startMs) / length.toFloat()).coerceIn(0f, 1f) else 1f
    val glow = if (moving) smooth((now - word.startMs) / 160f) * (1f - smooth((now - word.endMs) / 520f)) else 0f
    val halo = if (glow > 0.02f) Shadow(ink.copy(alpha = 0.5f * glow), Offset.Zero, em * 0.32f) else Shadow.None
    if (sung >= 1f) return drawText(item.layout, color = ink, shadow = halo)

    // The light has a soft front that starts just before the word and ends just past it.
    val soft = (em * 0.5f).coerceAtMost(size.width * 0.6f)
    val front = (size.width + soft) * sung
    drawText(item.layout, color = quiet)
    if (halo !== Shadow.None) {
        val reach = (front - soft / 2f).coerceAtLeast(0f)
        clipRect(
            left = if (rtl) size.width - reach else -em, right = if (rtl) size.width + em else reach, top = -em, bottom = size.height + em,
        ) { drawText(item.layout, color = quiet, shadow = halo) }
    }
    val from = if (rtl) size.width - front + soft else front - soft
    val to = if (rtl) size.width - front else front
    drawText(item.layout, brush = Brush.horizontalGradient(0f to ink, 1f to ink.copy(alpha = 0f), startX = from, endX = to))
}
