package app.dazzit.player.ui.poster

enum class PosterStyle(val label: String) { BLUR("Blur"), COLOUR("Colour"), PAPER("Paper"), BLACK("Black") }

enum class PosterShape(val label: String, val width: Int, val height: Int) {
    CARD("Card", 1080, 0), // Height follows the measured lyrics.
    SQUARE("Square", 1080, 1080),
    STORY("Story", 1080, 1920),
}

enum class PosterAlign(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

/** Alignment relative to a paragraph's own reading direction, as text layout expects it. */
enum class PosterParagraphAlign { NORMAL, OPPOSITE, CENTER }

/** Pure line-selection and text-fitting rules for lyric posters. */
object LyricPosterLogic {
    const val MAX_LINES = 6

    // Keep short synced phrases intact. Skip unselected passages and long silences.
    fun duration(start: Long?, end: Long?, next: Long?): Long {
        if (start == null || start < 0) return 3000
        val stop = listOfNotNull(end, next).filter { it > start }.minOrNull() ?: return 3000
        return (stop - start).coerceIn(250L, 10000L)
    }

    fun activeLine(durations: List<Long>, elapsed: Long): Int {
        var remaining = elapsed
        for ((index, duration) in durations.withIndex()) {
            if (remaining < duration) return index
            remaining -= duration
        }
        return durations.lastIndex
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
