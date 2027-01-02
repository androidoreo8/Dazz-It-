package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.absoluteOffset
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
import androidx.compose.ui.graphics.Color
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** One word on the stage. [spaced] is false when it follows the last one without a space, as in Japanese. */
internal data class StageWord(val text: String, val startMs: Long, val endMs: Long, val spaced: Boolean = true)

/** A few words shown together. [key] is the one that gets the big size, or -1 when none stands out. */
internal data class StagePhrase(val words: List<StageWord>, val key: Int)

/** Painted behind the whole lyrics window, so it reaches every edge. */
internal val BigWordsTone = Color(0xD909090E)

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
    } ?: if (words.last().plain().let { it.length >= 2 && it !in quietWords }) words.lastIndex else words.lastIndex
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
        if (shrink <= 0.025f || (placed.groupBy { it.y }.values.sumOf { row -> row.maxOf { it.layout.lineCount } } <= 3 && placed.maxOf { it.bottom } <= height && placed.maxOf { it.right } <= width)) return placed
        shrink *= 0.86f
    }
}

private fun placeAt(phrase: StagePhrase, measurer: TextMeasurer, style: TextStyle, width: Float, shrink: Float): List<PlacedWord> {
    fun measure(word: StageWord, size: Float) = measurer.measure(
        word.text, style.copy(fontSize = style.fontSize * (size * shrink)), softWrap = true,
        constraints = Constraints(maxWidth = width.toInt().coerceAtLeast(1)),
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
        rowsOf(words.take(key), 1f, false)
        rowsOf(listOf(words[key]), 2.08f, false)
        rowsOf(words.drop(key + 1), 1f, true)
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
    readings: Map<String, String>,
    romanize: Boolean,
    swap: Boolean,
    animate: Boolean,
    onTone: Boolean,
    seek: (Long) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val moving = animate && motion.enabled && !LocalDeepPerformanceMode.current
    // Beside the player there is no dark tone, so the words take the theme's ink.
    val ink = if (onTone) Color(0xFFFFF7E8) else androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val otherInk = if (onTone) Color(0xFFB7C7DD) else ink.copy(alpha = 0.74f)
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
        val shownLine = line
        val prevLine = remember(lyrics, index) {
            (index - 1 downTo 0).firstOrNull { lyrics.lines[it].text.isNotBlank() }?.let { lyrics.lines[it] }
        }
        val nextTimeMs = lyrics.lines.getOrNull(index + 1)?.timeMs
        val fadeMs = (130f / motion.clampedSpeed).toLong().coerceAtLeast(1L)
        Box(
            Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = lead },
            contentAlignment = Alignment.Center,
        ) {
            if (prevLine != null && moving && shownLine.timeMs != null &&
                clockTransitionProgress(position.value, shownLine.timeMs, fadeMs) < 1f
            ) {
                val (prevText, _) = lyricLines(prevLine.text, if (romanize) readings[prevLine.text] else null, swap)
                val prevIndex = lyrics.lines.indexOf(prevLine).coerceAtLeast(0)
                if (showInterludeDots(lyrics.lines, prevIndex)) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        alpha = (1f - clockTransitionProgress(position.value, shownLine.timeMs, fadeMs)).coerceIn(0f, 1f)
                    }, contentAlignment = Alignment.Center) {
                        InterludeProgressDots(
                            startMs = prevLine.timeMs,
                            endMs = lyrics.lines.getOrNull(prevIndex + 1)?.timeMs,
                            position = position,
                            ink = ink,
                            dotSize = (12f * scale).dp,
                            spacing = (10f * scale).dp,
                        )
                    }
                } else {
                    val prevPhrase = rememberPhrases(lyrics, prevLine, prevIndex, prevText).lastOrNull()
                    if (prevPhrase != null) {
                        val prevMythic = isMythicPrompt(prevLine.text, prevLine.timeMs, lyrics.isSynced)
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            alpha = (1f - clockTransitionProgress(position.value, shownLine.timeMs, fadeMs)).coerceIn(0f, 1f)
                        }) {
                            Phrase(prevPhrase, position, scale, lyricInk(prevMythic, ink), lyricInk(prevMythic, otherInk, ink), moving)
                        }
                    }
                }
            }
            if (shownLine.text.trim() == "♪" && nextTimeMs != null && !isTrailingInterlude(lyrics.lines, index)) {
                InterludeProgressDots(
                    startMs = shownLine.timeMs,
                    endMs = nextTimeMs,
                    position = position,
                    ink = ink,
                    dotSize = (12f * scale).dp,
                    spacing = (10f * scale).dp,
                )
            } else if (shownLine.text.trim() == "♪") {
                Text("♪", color = ink.copy(alpha = 0.45f), fontSize = (34f * scale).sp)
            } else {
                val phrase = phrases.getOrNull(current)
                if (phrase != null) {
                    val mythic = isMythicPrompt(shownLine.text, shownLine.timeMs, lyrics.isSynced)
                    Phrase(phrase, position, scale, lyricInk(mythic, ink), lyricInk(mythic, otherInk, ink), moving)
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().heightIn(max = 84.dp).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 22.dp),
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
    remember(lyrics, index, text) {
        // The intro prompt has no time of its own, so all its words are there from the start.
        val timed = if (line.timeMs == null) line.copy(timeMs = 0L, endMs = 1L) else line
        stagePhrases(text, lyricCues(timed, text, lyrics.lines.getOrNull(index + 1)?.timeMs))
    }

@Composable
private fun Phrase(
    phrase: StagePhrase, position: State<Long>, scale: Float, ink: Color, otherInk: Color, moving: Boolean,
) {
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
        val centreX = (width - placed.maxOf { it.right }) / 2f
        val centreY = (height - placed.maxOf { it.bottom }) / 2f
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationX = centreX
                translationY = centreY
            },
        ) {
            placed.forEachIndexed { i, item -> Word(item, position, if (i == phrase.key) ink else otherInk, moving) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Word(item: PlacedWord, position: State<Long>, ink: Color, moving: Boolean) {
    val motion = LocalDazzitMotion.current
    val density = LocalDensity.current
    val landMs = (155f / motion.clampedSpeed).toLong().coerceAtLeast(1L)
    Spacer(
        Modifier
            .align(androidx.compose.ui.AbsoluteAlignment.TopLeft)
            .absoluteOffset { IntOffset(item.x.roundToInt(), item.y.roundToInt()) }
            .size(with(density) { item.layout.size.width.toDp() }, with(density) { item.layout.size.height.toDp() })
            .graphicsLayer {
                val landed = if (!moving) {
                    if (position.value >= item.word.startMs) 1f else 0f
                } else {
                    val t = clockTransitionProgress(position.value, item.word.startMs, landMs)
                    val inv = 1f - t
                    1f - inv * inv * inv
                }
                val rest = 1f - landed
                alpha = (landed * 1.6f).coerceAtMost(1f)
                translationY = item.layout.size.height * .065f * rest
            }
            .drawBehind { drawText(item.layout, color = ink) },
    )
}
