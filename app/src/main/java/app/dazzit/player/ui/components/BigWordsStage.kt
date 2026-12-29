package app.dazzit.player.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateOffsetAsState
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.theme.AppleEntranceEase
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** One word on the stage. [spaced] is false when it follows the last one without a space, as in Japanese. */
internal data class StageWord(val text: String, val startMs: Long, val endMs: Long, val spaced: Boolean = true)

/** A few words shown together. [key] is the one that gets the big size, or -1 when none stands out. */
internal data class StagePhrase(val words: List<StageWord>, val key: Int)

private const val PHRASE_WORDS = 6
private const val PHRASE_GLYPHS = 14

private val quietWords = setOf(
    "a", "an", "the", "and", "or", "but", "so", "if", "as", "at", "by", "for", "from", "in", "into", "of", "off", "on", "to", "up",
    "with", "i", "im", "ive", "ill", "id", "me", "my", "we", "us", "our", "you", "your", "youre", "youve", "he", "him", "his", "she",
    "her", "it", "its", "they", "them", "their", "is", "am", "are", "was", "were", "be", "been", "do", "did", "does", "has", "had",
    "have", "can", "will", "would", "could", "should", "this", "that", "than", "then", "when", "what", "who", "how", "just", "not",
    "que", "de", "la", "el", "los", "las", "un", "una", "en", "por", "con", "le", "les", "des", "et", "der", "die", "das", "und", "ich",
)

private fun StageWord.plain(): String = text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

private fun StageWord.isGlyph(): Boolean = plain().firstOrNull()?.let {
    Character.isIdeographic(it.code) || it in '\u3040'..'\u30FF'
} == true

internal fun StageWord.isRightToLeft(): Boolean = text.any { Character.getDirectionality(it) in RTL }

internal fun stageWords(text: String, cues: List<LyricCue>): List<StageWord> =
    cues.mapIndexedNotNull { i, cue ->
        val raw = text.substring(cue.range.first, (cue.range.last + 1).coerceAtMost(text.length))
        val joint = if (i == 0) " " else text.substring((cues[i - 1].range.last + 1).coerceAtMost(cue.range.first), cue.range.first)
        val spaced = joint.isNotEmpty() || raw.first().isWhitespace() || text[(cue.range.first - 1).coerceAtLeast(0)].isWhitespace()
        raw.trim().takeIf { it.isNotEmpty() }?.let { StageWord(it, cue.startMs, cue.endMs, spaced) }
    }

/** Splits a line into short phrases and picks the word to enlarge in each one. */
internal fun stagePhrases(text: String, cues: List<LyricCue>): List<StagePhrase> {
    val words = stageWords(text, cues)
    if (words.isEmpty()) return emptyList()
    val glued = words.count { !it.spaced } * 2 > words.size
    val limit = if (glued) PHRASE_GLYPHS else PHRASE_WORDS
    val parts = ceil(words.size / limit.toFloat()).toInt()
    val average = words.sumOf { it.endMs - it.startMs }.toFloat().coerceAtLeast(1f) / words.size

    // Break near even points, but prefer the end of a held word, a comma or a space over a stray "to" or "the".
    val cuts = mutableListOf(0)
    for (part in 1 until parts) {
        val ideal = words.size * part / parts.toFloat()
        val from = cuts.last() + 1
        val last = words.size - (parts - part)
        val near = (from..last).filter { abs(it - ideal) <= 2f }.ifEmpty { listOf(ideal.roundToInt().coerceIn(from, last)) }
        cuts += near.maxByOrNull { at ->
            val before = words[at - 1]
            (before.endMs - before.startMs) / average * 0.8f +
                (if (before.text.last() in ",;:.!?、。…") 2f else 0f) -
                (if (before.plain() in quietWords) 0.8f else 0f) +
                (if (glued && words[at].spaced) 3f else 0f) -
                abs(at - ideal) * 0.5f
        }!!
    }
    cuts += words.size
    return cuts.zipWithNext { a, b -> words.subList(a, b).let { StagePhrase(it, keyWord(it)) } }
}

internal fun keyWord(words: List<StageWord>): Int {
    if (words.size == 1) return 0
    val average = words.sumOf { it.endMs - it.startMs }.toFloat().coerceAtLeast(1f) / words.size
    return words.indices.filter { i ->
        val plain = words[i].plain()
        plain !in quietWords && plain.length >= if (words[i].isGlyph()) 2 else 3
    }.maxByOrNull { i ->
        minOf((words[i].endMs - words[i].startMs) / average, 3f) + words[i].plain().length * 0.15f + if (i == words.lastIndex) 0.5f else 0f
    } ?: if (words.last().plain().let { it.length >= 2 && it !in quietWords }) words.lastIndex else -1
}

private class PlacedWord(val word: StageWord, val layout: TextLayoutResult, val x: Float, val y: Float) {
    val right get() = x + layout.size.width
    val bottom get() = y + layout.size.height
}

/** Sizes and positions of a whole phrase, so words that are still to come never push the others around. */
private fun place(phrase: StagePhrase, measurer: TextMeasurer, style: TextStyle, width: Float, height: Float): List<PlacedWord> {
    var shrink = 1f
    while (true) {
        val placed = placeAt(phrase, measurer, style, width, shrink)
        if (shrink <= 0.45f || (placed.maxOf { it.bottom } <= height && placed.maxOf { it.right } <= width)) return placed
        shrink *= 0.86f
    }
}

private fun placeAt(phrase: StagePhrase, measurer: TextMeasurer, style: TextStyle, width: Float, shrink: Float): List<PlacedWord> {
    fun measure(word: StageWord, size: Float) = measurer.measure(
        word.text, style.copy(fontSize = style.fontSize * (size * shrink)), softWrap = false, maxLines = 1,
    )
    val words = phrase.words
    val key = phrase.key
    val rows = mutableListOf<Pair<Boolean, List<Pair<StageWord, TextLayoutResult>>>>()
    fun rowsOf(part: List<StageWord>, size: Float, toEnd: Boolean) {
        val gap = measure(StageWord("n", 0L, 0L), size).size.height * 0.24f
        var row = mutableListOf<Pair<StageWord, TextLayoutResult>>()
        var used = 0f
        for (word in part) {
            val layout = measure(word, size)
            val lead = if (row.isEmpty() || !word.spaced) 0f else gap
            if (row.isNotEmpty() && used + lead + layout.size.width > width) {
                rows += toEnd to row
                row = mutableListOf()
                used = 0f
            }
            used += (if (row.isEmpty()) 0f else lead) + layout.size.width
            row += word to layout
        }
        if (row.isNotEmpty()) rows += toEnd to row
    }
    if (key < 0) rowsOf(words, 1.15f, false)
    else {
        // A single short word sits small above the end of the big one.
        val lone = key == 1
        rowsOf(words.take(key), if (lone) 0.62f else 1f, lone)
        val natural = measure(words[key], 1.75f).size.width
        rowsOf(listOf(words[key]), 1.75f * (if (natural > 0 && width > 0f) minOf(1f, width / natural) else 1f), false)
        rowsOf(words.drop(key + 1), 0.68f, false)
    }

    val gapOf = { row: List<Pair<StageWord, TextLayoutResult>> -> row.first().second.size.height * 0.24f }
    val widths = rows.map { (_, row) ->
        row.foldIndexed(0f) { i, sum, (word, layout) -> sum + layout.size.width + if (i > 0 && word.spaced) gapOf(row) else 0f }
    }
    val block = widths.max()
    val rtl = words.any { it.isRightToLeft() }
    val placed = mutableListOf<PlacedWord>()
    var y = 0f
    rows.forEachIndexed { at, (toEnd, row) ->
        var x = if (toEnd) block - widths[at] else 0f
        row.forEachIndexed { i, (word, layout) ->
            if (i > 0 && word.spaced) x += gapOf(row)
            placed += PlacedWord(word, layout, if (rtl) block - x - layout.size.width else x, y)
            x += layout.size.width
        }
        y += row.maxOf { it.second.size.height }
    }
    return placed
}

private val RTL = setOf(Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)

private data class StageKey(val line: Int, val phrase: Int)

/** Words land one at a time as they are sung, with the strongest one large, then the phrase clears for the next. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun BigWordsStage(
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
    val index = active.coerceIn(0, lyrics.lines.lastIndex)
    val line = lyrics.lines[index]
    val (lead, support) = lyricLines(line.text, if (romanize) readings[line.text] else null, swap)
    val phrases = rememberPhrases(lyrics, line, index, lead)
    val current by remember(phrases, position) {
        derivedStateOf { phrases.indexOfLast { it.words.first().startMs <= position.value }.coerceAtLeast(0) }
    }
    Column(
        Modifier.fillMaxSize().clickable(enabled = line.timeMs != null) { line.timeMs?.let(seek) }.testTag("lyrics_big_words"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = StageKey(index, current),
            transitionSpec = {
                // New words bring their own entrance, so only the old phrase is animated here.
                val leave = if (moving) motion.duration(130) else 0
                (fadeIn(snap()) togetherWith fadeOut(tween(leave, easing = FastOutLinearInEasing))).using(null)
            },
            contentAlignment = Alignment.Center,
            label = "bigWords",
            modifier = Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = lead },
        ) { key ->
            val shownLine = lyrics.lines.getOrNull(key.line) ?: return@AnimatedContent
            val (text, _) = lyricLines(shownLine.text, if (romanize) readings[shownLine.text] else null, swap)
            val phrase = rememberPhrases(lyrics, shownLine, key.line, text).getOrNull(key.phrase) ?: return@AnimatedContent
            val leaving = transition.animateFloat(
                transitionSpec = { tween(if (moving) motion.duration(130) else 0) }, label = "bigWordsLeave",
            ) { if (it == EnterExitState.PostExit) 1f else 0f }
            Phrase(phrase, position, scale, ink, moving, leaving)
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!support.isNullOrBlank()) {
                Text(support, color = ink.copy(alpha = 0.8f), fontSize = (15f * scale).sp, textAlign = TextAlign.Center)
            }
            LyricMeaning(line.text, scale, TextAlign.Center, ink)
        }
    }
}

@Composable
private fun rememberPhrases(lyrics: TrackLyrics, line: LyricLine, index: Int, text: String): List<StagePhrase> =
    remember(lyrics, index, text) { stagePhrases(text, lyricCues(line, text, lyrics.lines.getOrNull(index + 1)?.timeMs)) }

@Composable
private fun Phrase(phrase: StagePhrase, position: State<Long>, scale: Float, ink: Color, moving: Boolean, leaving: State<Float>) {
    val motion = LocalDazzitMotion.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val size = (minOf(maxWidth.value * 0.092f, maxHeight.value * 0.16f)).coerceIn(20f, 54f) * scale
        val placed = remember(phrase, width, height, size, base, density) {
            val style = base.copy(
                fontSize = size.sp, lineHeight = 1.14.em, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.02).em,
            )
            place(phrase, measurer, style, width, height)
        }
        val shown by remember(phrase, position) {
            derivedStateOf { phrase.words.count { it.startMs <= position.value } }
        }
        // Keeps the words that are on screen in the middle, gliding over as each new one joins.
        val visible = placed.take(shown.coerceAtLeast(1))
        val centre = Offset(
            (width - visible.minOf { it.x } - visible.maxOf { it.right }) / 2f,
            (height - visible.minOf { it.y } - visible.maxOf { it.bottom }) / 2f,
        )
        val shift = animateOffsetAsState(
            centre, if (moving) spring(dampingRatio = 1f, stiffness = higSpringStiffness(0.5f, motion.clampedSpeed)) else snap(),
            label = "bigWordsCentre",
        )
        val drift = with(density) { 10.dp.toPx() }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationX = shift.value.x
                translationY = shift.value.y - drift * leaving.value
            },
        ) {
            placed.forEachIndexed { i, item -> Word(item, i < shown, ink, moving, leaving) }
        }
    }
}

@Composable
private fun Word(item: PlacedWord, shown: Boolean, ink: Color, moving: Boolean, leaving: State<Float>) {
    val motion = LocalDazzitMotion.current
    val density = LocalDensity.current
    val landed = remember(item) { Animatable(0f) }
    LaunchedEffect(landed, shown, moving) {
        if (!moving || !shown) landed.snapTo(if (shown) 1f else 0f)
        else landed.animateTo(1f, tween(motion.duration(300), easing = AppleEntranceEase))
    }
    val softness = item.layout.size.height * 0.16f
    Spacer(
        Modifier
            .offset { IntOffset(item.x.roundToInt(), item.y.roundToInt()) }
            .size(with(density) { item.layout.size.width.toDp() }, with(density) { item.layout.size.height.toDp() })
            .graphicsLayer {
                val rest = 1f - landed.value
                alpha = (landed.value * 1.6f).coerceAtMost(1f)
                scaleX = 1f + 0.42f * rest
                scaleY = scaleX
                val blur = softness * maxOf(rest, leaving.value * 0.6f)
                renderEffect = if (moving && blur > 0.5f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BlurEffect(blur, blur, TileMode.Decal)
                } else null
            }
            .drawBehind { drawText(item.layout, color = ink) },
    )
}
