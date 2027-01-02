package app.dazzit.player.hardware

import kotlin.math.abs
import kotlin.math.roundToInt

/** Symmetric baked-in black bar fractions per side on each axis (0f..0.30f). */
internal data class VideoBars(val horizontal: Float = 0f, val vertical: Float = 0f) {
    val isEmpty: Boolean get() = horizontal <= 0f && vertical <= 0f

    companion object {
        val NONE = VideoBars()
    }
}

internal enum class BarSampleKind { TOO_DARK, MEASURED }

internal data class BarSample(val kind: BarSampleKind, val bars: VideoBars = VideoBars.NONE)

internal object VideoBarLimits {
    const val SAMPLE_SIZE = 64
    const val MAX_TRIES = 8
    const val REQUIRED_MATCHES = 3
    const val MIN_BAR_FRACTION = 0.04f
    const val MAX_BAR_FRACTION = 0.30f
    const val MAX_ASYMMETRY = 0.035f
    const val STEADY_TOLERANCE = 0.035f
    const val BAR_MEAN_MAX_LUMA = 18f
    const val BAR_P95_MAX_LUMA = 24
    const val MIN_ACTIVE_MEAN = 36f
    const val MIN_ACTIVE_P90 = 72
    const val MAX_CACHE_ENTRIES = 64
}

/**
 * Measures symmetric near-black letterbox/pillarbox bars from a small ARGB pixel buffer.
 * Dark frames, fade-ins and night shots return [BarSampleKind.TOO_DARK] so they never cause a crop.
 */
internal fun measureVideoBars(pixels: IntArray, width: Int, height: Int): BarSample {
    if (width <= 0 || height <= 0 || pixels.size < width * height) {
        return BarSample(BarSampleKind.TOO_DARK)
    }
    val maxRows = (height * VideoBarLimits.MAX_BAR_FRACTION).toInt()
    val maxCols = (width * VideoBarLimits.MAX_BAR_FRACTION).toInt()

    var top = 0
    while (top <= maxRows && isBlackRow(pixels, width, top)) top++
    var bottom = 0
    while (bottom <= maxRows && isBlackRow(pixels, width, height - 1 - bottom)) bottom++
    if (top > maxRows || bottom > maxRows) return BarSample(BarSampleKind.TOO_DARK)
    val barY = symmetricBar(top.toFloat() / height, bottom.toFloat() / height)

    val rowStart = if (barY > 0f) (barY * height).roundToInt() else 0
    val rowEnd = if (barY > 0f) (height - (barY * height).roundToInt()).coerceAtLeast(rowStart + 1) else height
    var left = 0
    while (left <= maxCols && isBlackCol(pixels, width, left, rowStart, rowEnd)) left++
    var right = 0
    while (right <= maxCols && isBlackCol(pixels, width, width - 1 - right, rowStart, rowEnd)) right++
    if (left > maxCols || right > maxCols) return BarSample(BarSampleKind.TOO_DARK)
    val barX = symmetricBar(left.toFloat() / width, right.toFloat() / width)

    val colStart = if (barX > 0f) (barX * width).roundToInt() else 0
    val colEnd = if (barX > 0f) (width - (barX * width).roundToInt()).coerceAtLeast(colStart + 1) else width
    if (!isBrightEnough(pixels, width, colStart, colEnd, rowStart, rowEnd)) {
        return BarSample(BarSampleKind.TOO_DARK)
    }
    return BarSample(BarSampleKind.MEASURED, VideoBars(horizontal = barX, vertical = barY))
}

/** Collects samples over the start of playback until bars are steady or tries run out. */
internal class VideoBarSession(
    private val maxTries: Int = VideoBarLimits.MAX_TRIES,
    private val requiredMatches: Int = VideoBarLimits.REQUIRED_MATCHES,
) {
    private val measured = ArrayList<VideoBars>(maxTries)
    var tries: Int = 0
        private set
    var result: VideoBars? = null
        private set
    val done: Boolean get() = result != null

    fun offer(sample: BarSample): VideoBars? {
        result?.let { return it }
        tries++
        if (sample.kind == BarSampleKind.MEASURED) {
            val candidate = sample.bars
            measured.add(candidate)
            val cluster = measured.filter {
                abs(it.horizontal - candidate.horizontal) <= VideoBarLimits.STEADY_TOLERANCE &&
                    abs(it.vertical - candidate.vertical) <= VideoBarLimits.STEADY_TOLERANCE
            }
            if (cluster.size >= requiredMatches) {
                val accepted = VideoBars(
                    horizontal = cluster.minOf { it.horizontal },
                    vertical = cluster.minOf { it.vertical },
                )
                result = accepted
                return accepted
            }
        }
        if (tries >= maxTries) {
            result = VideoBars.NONE
            return VideoBars.NONE
        }
        return null
    }
}

/** Extra uniform zoom over cover scaling so the active picture (excluding bars) fills the viewport. */
internal fun videoBarZoom(
    w: Int,
    h: Int,
    vw: Int,
    vh: Int,
    bars: VideoBars,
    fit: Boolean,
    circle: Boolean,
): Float {
    if (fit || circle || bars.isEmpty || minOf(w, h, vw, vh) <= 0) return 1f
    val minActive = 1f - 2f * VideoBarLimits.MAX_BAR_FRACTION
    val activeW = vw * (1f - 2f * bars.horizontal).coerceAtLeast(minActive)
    val activeH = vh * (1f - 2f * bars.vertical).coerceAtLeast(minActive)
    val baseUniform = maxOf(w.toFloat() / vw, h.toFloat() / vh)
    val cropUniform = maxOf(w.toFloat() / activeW, h.toFloat() / activeH)
    return (cropUniform / baseUniform).coerceAtLeast(1f)
}

/** Bounded in-memory LRU cache remembering detected bars per video id for this session. */
internal class VideoBarCache(private val maxEntries: Int = VideoBarLimits.MAX_CACHE_ENTRIES) {
    private val map = object : LinkedHashMap<String, VideoBars>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoBars>): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(videoId: String): VideoBars? = map[videoId]

    @Synchronized
    fun put(videoId: String, bars: VideoBars) {
        map[videoId] = bars
    }

    companion object {
        val shared = VideoBarCache()
    }
}

private fun luma(argb: Int): Int {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return (77 * r + 150 * g + 29 * b) shr 8
}

private fun isBlackRow(pixels: IntArray, width: Int, row: Int): Boolean {
    val offset = row * width
    var sum = 0
    var bright = 0
    val maxBright = width / 20
    for (x in 0 until width) {
        val y = luma(pixels[offset + x])
        sum += y
        if (y > VideoBarLimits.BAR_P95_MAX_LUMA && ++bright > maxBright) return false
    }
    return sum.toFloat() / width <= VideoBarLimits.BAR_MEAN_MAX_LUMA
}

private fun isBlackCol(pixels: IntArray, width: Int, col: Int, rowStart: Int, rowEnd: Int): Boolean {
    val count = rowEnd - rowStart
    var sum = 0
    var bright = 0
    val maxBright = count / 20
    for (row in rowStart until rowEnd) {
        val y = luma(pixels[row * width + col])
        sum += y
        if (y > VideoBarLimits.BAR_P95_MAX_LUMA && ++bright > maxBright) return false
    }
    return sum.toFloat() / count <= VideoBarLimits.BAR_MEAN_MAX_LUMA
}

private fun isBrightEnough(
    pixels: IntArray,
    width: Int,
    colStart: Int,
    colEnd: Int,
    rowStart: Int,
    rowEnd: Int,
): Boolean {
    val hist = IntArray(256)
    var sum = 0L
    var count = 0
    for (row in rowStart until rowEnd) {
        val offset = row * width
        for (col in colStart until colEnd) {
            val y = luma(pixels[offset + col])
            hist[y]++
            sum += y
            count++
        }
    }
    if (count <= 0) return false
    if (sum.toFloat() / count < VideoBarLimits.MIN_ACTIVE_MEAN) return false
    val p90Target = (count * 9) / 10
    var seen = 0
    var p90 = 0
    for (level in 0..255) {
        seen += hist[level]
        if (seen >= p90Target) {
            p90 = level
            break
        }
    }
    return p90 >= VideoBarLimits.MIN_ACTIVE_P90
}

private fun symmetricBar(a: Float, b: Float): Float {
    if (abs(a - b) > VideoBarLimits.MAX_ASYMMETRY) return 0f
    val bar = minOf(a, b)
    return if (bar < VideoBarLimits.MIN_BAR_FRACTION || bar > VideoBarLimits.MAX_BAR_FRACTION) 0f else bar
}
