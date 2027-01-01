package app.dazzit.player.ui.poster

import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricWord

enum class PosterStyle(val label: String) { BLUR("Blur"), COLOUR("Colour"), PAPER("Paper"), BLACK("Black") }

enum class PosterShape(val label: String, val width: Int, val height: Int) {
    CARD("Card", 1080, 0), // Height follows the measured lyrics.
    SQUARE("Square", 1080, 1080),
    STORY("Story", 1080, 1920),
}

enum class PosterAlign(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

/** Alignment relative to a paragraph's own reading direction, as text layout expects it. */
enum class PosterParagraphAlign { NORMAL, OPPOSITE, CENTER }

/** Characters [from] until [to] are sung between [startMs] and [endMs], counted from the line's start. */
internal data class ClipWord(val from: Int, val to: Int, val startMs: Long, val endMs: Long)

/** One chosen line in a video. [startMs] is its place in the recording, [singMs] how long the words take. */
internal data class ClipSegment(
    val startMs: Long?,
    val durationMs: Long,
    val singMs: Long,
    val words: List<ClipWord> = emptyList(),
)

internal data class AudioRange(val startMs: Long, val durationMs: Long, val fadeOutMs: Long)

/** Pure line-selection and text-fitting rules for lyric posters. */
object LyricPosterLogic {
    const val MAX_LINES = 6

    private const val UNTIMED_MS = 3_000L
    private const val LONGEST_MS = 10_000L
    private const val TAIL_MS = 700L

    /**
     * Turns the chosen lines into a clip. Lines that follow each other play straight through, so the music
     * never jumps between them. Unchosen passages and long silences are skipped, and the end rings out.
     */
    internal fun clip(
        lines: List<LyricLine>,
        selected: Collection<Int>,
        shown: (Int) -> String,
        cueStartMs: Long,
        songMs: Long,
    ): List<ClipSegment> {
        val chosen = selected.filter { it in lines.indices }.sorted()
        return chosen.mapIndexed { position, index ->
            val line = lines[index]
            val start = line.timeMs?.takeIf { it >= 0 }
                ?: return@mapIndexed ClipSegment(null, UNTIMED_MS, UNTIMED_MS * 4 / 5)
            val next = lines.drop(index + 1).firstNotNullOfOrNull { it.timeMs?.takeIf { at -> at > start } }
            val sungUntil = line.endMs?.takeIf { it > start && (next == null || it <= next) }
            val span = ((sungUntil ?: next ?: (start + UNTIMED_MS)) - start).coerceIn(250L, LONGEST_MS)
            val following = chosen.getOrNull(position + 1)
            val through = following?.let { lines[it].timeMs }?.takeIf { at ->
                at > start && at - start <= LONGEST_MS && (index + 1 until following).none { isSelectable(lines[it].text) }
            }
            val room = if (songMs > start) songMs - start else Long.MAX_VALUE
            val duration = when {
                through != null -> through - start
                following == null -> span + TAIL_MS
                else -> span
            }.coerceAtMost(room).coerceAtLeast(250L)
            ClipSegment(
                startMs = start + cueStartMs,
                durationMs = duration,
                // Without an end time the singer is assumed to finish a little before the next line.
                singMs = minOf(duration, if (sungUntil != null) span else span * 7 / 8),
                words = wordSpans(shown(index), line.words, start),
            )
        }
    }

    /** Where each timed word stands in the shown line. Empty when they do not match, as with romanised text. */
    internal fun wordSpans(text: String, words: List<LyricWord>, lineStartMs: Long): List<ClipWord> {
        var cursor = 0
        val spans = words.mapNotNull { word ->
            val piece = word.text.trim()
            if (piece.isEmpty()) return@mapNotNull null
            val from = text.indexOf(piece, cursor)
            if (from < 0 || isSelectable(text.substring(cursor, from))) return emptyList()
            cursor = from + piece.length
            Triple(from, cursor, word)
        }
        if (spans.isEmpty() || isSelectable(text.substring(cursor))) return emptyList()
        return spans.mapIndexed { i, (from, to, word) ->
            val start = (word.timeMs - lineStartMs).coerceAtLeast(0L)
            val next = spans.getOrNull(i + 1)?.third?.timeMs?.minus(lineStartMs)
            val end = (word.endMs?.minus(lineStartMs) ?: next ?: (start + 400L)).coerceAtLeast(start + 1)
            ClipWord(from, to, start, if (next != null && next > start) minOf(end, next) else end)
        }
    }

    internal fun totalMs(segments: List<ClipSegment>): Long = segments.sumOf { it.durationMs }

    /** The line on screen and the time spent in it. */
    internal fun activeAt(segments: List<ClipSegment>, elapsedMs: Long): Pair<Int, Long> {
        var left = elapsedMs
        for ((index, segment) in segments.withIndex()) {
            if (left < segment.durationMs || index == segments.lastIndex) return index to left
            left -= segment.durationMs
        }
        return 0 to 0L
    }

    /** How many of the line's [length] characters have been sung, with fractions for a smooth edge. */
    internal fun sung(segment: ClipSegment, length: Int, elapsedMs: Long): Float {
        if (segment.words.isEmpty()) return length * (elapsedMs.toFloat() / segment.singMs.coerceAtLeast(1)).coerceIn(0f, 1f)
        val word = segment.words.lastOrNull { it.startMs <= elapsedMs } ?: return 0f
        if (word === segment.words.last() && elapsedMs >= word.endMs) return length.toFloat()
        val part = ((elapsedMs - word.startMs).toFloat() / (word.endMs - word.startMs)).coerceIn(0f, 1f)
        return word.from + (word.to - word.from) * part
    }

    /** Lines that touch are read in one piece. Only the very end fades slowly. */
    internal fun audioRanges(segments: List<ClipSegment>): List<AudioRange> {
        val ranges = mutableListOf<AudioRange>()
        for (segment in segments) {
            val start = requireNotNull(segment.startMs)
            val last = ranges.lastOrNull()
            if (last != null && last.startMs + last.durationMs == start) {
                ranges[ranges.lastIndex] = last.copy(durationMs = last.durationMs + segment.durationMs)
            } else {
                ranges += AudioRange(start, segment.durationMs, 30L)
            }
        }
        if (ranges.isNotEmpty()) ranges[ranges.lastIndex] = ranges.last().copy(fadeOutMs = TAIL_MS)
        return ranges
    }

    /** True when two entries are the same recording, so one's timing fits the other's sound. */
    internal fun sameRecording(
        title: String, artist: String, durationMs: Long,
        otherTitle: String, otherArtist: String, otherDurationMs: Long,
    ): Boolean {
        fun key(text: String) = text.lowercase().filter(Char::isLetterOrDigit)
        return durationMs > 0 && otherDurationMs > 0 && kotlin.math.abs(durationMs - otherDurationMs) <= 2_000L &&
            key(title).isNotEmpty() && key(title) == key(otherTitle) && key(artist) == key(otherArtist)
    }

    /** Blank lines and instrumental markers cannot be put on a poster. */
    fun isSelectable(line: String): Boolean {
        var index = 0
        while (index < line.length) {
            val codePoint = line.codePointAt(index)
            if (Character.isLetterOrDigit(codePoint)) return true
            index += Character.charCount(codePoint)
        }
        return false
    }

    /** Starts with the line at [focus], or the nearest usable one after it (else before it). */
    fun initialSelection(lines: List<String>, focus: Int): Set<Int> {
        val usable = lines.indices.filter { isSelectable(lines[it]) }
        if (usable.isEmpty()) return emptySet()
        return setOf(usable.firstOrNull { it >= focus } ?: usable.last())
    }

    /** Adds or removes a line, keeping between one and [MAX_LINES] chosen. */
    fun toggle(selected: Set<Int>, index: Int): Set<Int> = when {
        index in selected -> if (selected.size == 1) selected else selected - index
        selected.size >= MAX_LINES -> selected
        else -> selected + index
    }

    /** Largest size in [min]..[max] whose measured height fits [available]; [min] when none does. */
    fun largestFittingSize(min: Float, max: Float, available: Float, heightAt: (Float) -> Float): Float {
        if (heightAt(max) <= available) return max
        if (heightAt(min) > available) return min
        var low = min
        var high = max
        repeat(10) {
            val mid = (low + high) / 2f
            if (heightAt(mid) <= available) low = mid else high = mid
        }
        return low
    }

    /**
     * For text that is too tall even at the smallest size: removes rows from the tallest paragraph
     * until the block fits. Every paragraph keeps at least one row.
     */
    fun trimRows(rows: List<Int>, rowHeights: List<Float>, spacing: Float, available: Float): List<Int> {
        val kept = rows.toMutableList()
        fun total() = spacing + kept.indices.sumOf { (kept[it] * rowHeights[it]).toDouble() }.toFloat()
        while (total() > available) {
            val tallest = kept.indices.filter { kept[it] > 1 }.maxByOrNull { kept[it] * rowHeights[it] } ?: break
            kept[tallest] = kept[tallest] - 1
        }
        return kept
    }

    /** Direction of the first strongly directional character. */
    fun isRtl(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            when (Character.getDirectionality(codePoint)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
                -> return true
            }
            index += Character.charCount(codePoint)
        }
        return false
    }

    /** Left and Right mean the screen edge, whichever way the line reads. */
    fun paragraphAlign(align: PosterAlign, rtl: Boolean): PosterParagraphAlign = when (align) {
        PosterAlign.CENTER -> PosterParagraphAlign.CENTER
        PosterAlign.LEFT -> if (rtl) PosterParagraphAlign.OPPOSITE else PosterParagraphAlign.NORMAL
        PosterAlign.RIGHT -> if (rtl) PosterParagraphAlign.NORMAL else PosterParagraphAlign.OPPOSITE
    }

    /** In-place-safe box blur over an ARGB pixel array; used for the artwork backdrop. */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3): IntArray {
        require(pixels.size == width * height)
        var source = pixels.copyOf()
        var target = IntArray(pixels.size)
        if (radius <= 0 || width <= 0 || height <= 0) return source
        repeat(passes) {
            blurAxis(source, target, width, height, radius, horizontal = true)
            blurAxis(target, source, width, height, radius, horizontal = false)
        }
        return source
    }

    private fun blurAxis(src: IntArray, dst: IntArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val step = if (horizontal) 1 else width
        val window = radius * 2 + 1
        for (line in 0 until lines) {
            val start = if (horizontal) line * width else line
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (offset in -radius..radius) {
                val pixel = src[start + offset.coerceIn(0, length - 1) * step]
                a += pixel ushr 24
                r += (pixel shr 16) and 0xFF
                g += (pixel shr 8) and 0xFF
                b += pixel and 0xFF
            }
            for (i in 0 until length) {
                dst[start + i * step] = ((a / window) shl 24) or ((r / window) shl 16) or
                    ((g / window) shl 8) or (b / window)
                val leaving = src[start + (i - radius).coerceIn(0, length - 1) * step]
                val entering = src[start + (i + radius + 1).coerceIn(0, length - 1) * step]
                a += (entering ushr 24) - (leaving ushr 24)
                r += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
                g += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
                b += (entering and 0xFF) - (leaving and 0xFF)
            }
        }
    }
}
