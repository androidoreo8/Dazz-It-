package app.dazzit.player.widget

import android.content.Context
import android.graphics.Matrix
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.ShuffleOn
import androidx.compose.material.icons.outlined.SpeakerGroup
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import app.dazzit.player.R
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.roundToInt

internal fun DrawScope.px(frame: Frame) =
    Rect(frame.left.dp.toPx(), frame.top.dp.toPx(), frame.right.dp.toPx(), frame.bottom.dp.toPx())

/**
 * Draws something designed at [refWidth] dp so that it fills [at]. The app's own deck code measures
 * in dp, so this is what makes a deck look the same on a small widget as on the player.
 */
internal fun DrawScope.scene(at: Rect, refWidth: Float, block: DrawScope.() -> Unit) {
    if (at.width < 1f || at.height < 1f) return
    val canvas = drawContext.canvas
    canvas.save()
    canvas.translate(at.left, at.top)
    CanvasDrawScope().draw(Density(at.width / refWidth, 1f), layoutDirection, canvas, at.size, block)
    canvas.restore()
}

/** The app's continuous corner at any place. A radius of half the size or more gives a circle. */
internal fun DrawScope.cornered(at: Rect, radius: Float): Path = Path().apply {
    val short = min(at.width, at.height)
    if (radius >= short / 2f - 0.5f && at.width == at.height) {
        addOval(at)
    } else {
        val shape = ContinuousRoundedShape(min(radius, short / 2f).coerceAtLeast(0f).toDp())
        addOutline(shape.createOutline(at.size, layoutDirection, this@cornered))
        translate(at.topLeft)
    }
}

/** Fills [at] with the middle of a cover, or with a quiet gradient (and optional note) when there is none. */
internal fun DrawScope.cover(
    image: ImageBitmap?,
    at: Rect,
    blank: Color,
    clip: Path? = null,
    alpha: Float = 1f,
    showPlaceholder: Boolean = true,
) {
    if (at.width < 1f || at.height < 1f) return
    if (clip != null) {
        clipPath(clip) { cover(image, at, blank, null, alpha, showPlaceholder) }
        return
    }
    if (image == null) {
        drawRect(
            Brush.linearGradient(
                listOf(lerp(blank, Color.White, 0.14f), lerp(blank, Color.Black, 0.42f)),
                start = at.topLeft,
                end = at.bottomRight,
            ),
            at.topLeft,
            at.size,
            alpha,
        )
        if (showPlaceholder) {
            icon(Icons.Rounded.MusicNote, at.center, min(at.width, at.height) * 0.42f, Color.White.copy(alpha = 0.72f * alpha))
        }
        return
    }
    val scale = maxOf(at.width / image.width, at.height / image.height)
    val sourceWidth = (at.width / scale).roundToInt().coerceIn(1, image.width)
    val sourceHeight = (at.height / scale).roundToInt().coerceIn(1, image.height)
    drawImage(
        image = image,
        srcOffset = IntOffset((image.width - sourceWidth) / 2, (image.height - sourceHeight) / 2),
        srcSize = IntSize(sourceWidth, sourceHeight),
        dstOffset = IntOffset(at.left.roundToInt(), at.top.roundToInt()),
        dstSize = IntSize(at.width.roundToInt().coerceAtLeast(1), at.height.roundToInt().coerceAtLeast(1)),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

/** A cover turned away on one side. [nearLeft] is the side closer to the viewer. */
internal fun DrawScope.leaningCover(image: ImageBitmap?, at: Rect, blank: Color, nearLeft: Boolean, depth: Float, alpha: Float) {
    if (at.width < 2f || at.height < 2f) return
    val cut = at.height * depth
    val flat = floatArrayOf(0f, 0f, at.width, 0f, at.width, at.height, 0f, at.height)
    val leaning = if (nearLeft) {
        floatArrayOf(0f, 0f, at.width, cut, at.width, at.height - cut, 0f, at.height)
    } else {
        floatArrayOf(0f, cut, at.width, 0f, at.width, at.height, 0f, at.height - cut)
    }
    val matrix = Matrix().apply {
        setPolyToPoly(flat, 0, leaning, 0, 4)
        postTranslate(at.left, at.top)
    }
    val native = drawContext.canvas.nativeCanvas
    native.save()
    native.concat(matrix)
    // The whole cover squeezed into the narrow side, the way a turned sleeve looks.
    val local = Rect(Offset.Zero, at.size)
    if (image == null) cover(null, local, blank, null, alpha) else {
        drawImage(
            image = image,
            dstSize = IntSize(at.width.roundToInt(), at.height.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.Medium,
        )
    }
    drawRect(Color.Black, Offset.Zero, at.size, alpha = 0.22f * alpha)
    native.restore()
}

private val iconPaths = ConcurrentHashMap<String, Path>()

private fun gather(group: VectorGroup, into: Path) {
    for (node in group) {
        when (node) {
            is VectorGroup -> gather(node, into)
            is VectorPath -> into.addPath(PathParser().addPathNodes(node.pathData).toPath())
        }
    }
}

/** The app's own icons, drawn without a composition. */
internal fun DrawScope.icon(image: ImageVector, center: Offset, side: Float, color: Color) {
    val path = iconPaths.getOrPut(image.name) { Path().also { gather(image.root, it) } }
    val scale = side / image.viewportWidth
    withTransform({
        translate(center.x - side / 2f, center.y - side / 2f)
        scale(scale, scale, Offset.Zero)
    }) {
        drawPath(path, color)
    }
}

internal fun WidgetButton.icon(state: WidgetPlayerState): ImageVector = when (this) {
    WidgetButton.PREVIOUS -> Icons.Rounded.SkipPrevious
    WidgetButton.PLAY -> if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    WidgetButton.NEXT -> Icons.Rounded.SkipNext
    WidgetButton.MODE -> modeIcon(state.mode)
    WidgetButton.LIKE -> if (state.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
    WidgetButton.QUEUE -> Icons.AutoMirrored.Outlined.QueueMusic
    WidgetButton.LYRICS -> Icons.Outlined.Lyrics
    WidgetButton.VOLUME_DOWN -> Icons.AutoMirrored.Outlined.VolumeDown
    WidgetButton.VOLUME_UP -> Icons.AutoMirrored.Outlined.VolumeUp
    WidgetButton.MUTE -> Icons.AutoMirrored.Outlined.VolumeOff
    WidgetButton.SEARCH -> Icons.Outlined.Search
    WidgetButton.RADIO -> Icons.Outlined.Radio
    WidgetButton.SMART_DJ -> Icons.Outlined.AutoAwesome
    WidgetButton.OUTPUT -> Icons.Outlined.SpeakerGroup
    WidgetButton.LIBRARY -> Icons.Outlined.LibraryMusic
    WidgetButton.RECAP -> Icons.Outlined.Insights
    WidgetButton.RIVE -> Icons.AutoMirrored.Outlined.PlaylistAdd
}

private fun modeIcon(mode: String): ImageVector = when (mode) {
    PlaybackMode.SMART_SHUFFLE.name -> Icons.Outlined.ShuffleOn
    PlaybackMode.SHUFFLE.name -> Icons.Outlined.Shuffle
    PlaybackMode.SMART_DJ.name -> Icons.Outlined.AutoAwesome
    PlaybackMode.REPEAT_ONE.name -> Icons.Outlined.RepeatOne
    PlaybackMode.SEQUENTIAL.name -> Icons.AutoMirrored.Outlined.ArrowForward
    else -> Icons.Outlined.Repeat
}

/** What a screen reader says for a button. */
internal fun WidgetButton.spoken(state: WidgetPlayerState): String = when (this) {
    WidgetButton.PLAY -> if (state.isPlaying) "Pause" else "Play"
    WidgetButton.LIKE -> if (state.liked) "Unlike" else "Like"
    WidgetButton.MODE -> PlaybackMode.entries.firstOrNull { it.name == state.mode }
        ?.let { "Playback mode, ${it.label}" } ?: "Playback mode"
    else -> title
}

/**
 * Cuts [text] with an ellipsis so the measured width stays within [maxWidth].
 * Uses [measure] directly rather than [android.text.TextUtils.ellipsize] so devices and tests agree.
 */
internal fun ellipsizeText(text: String, maxWidth: Float, measure: (String) -> Float): String {
    if (text.isEmpty() || maxWidth <= 0f) return ""
    if (measure(text) <= maxWidth) return text
    val ellipsis = "\u2026"
    if (measure(ellipsis) > maxWidth) return ""
    val offsets = IntArray(text.codePointCount(0, text.length) + 1)
    var count = 0
    var pos = 0
    while (pos < text.length) {
        offsets[count++] = pos
        pos += Character.charCount(text.codePointAt(pos))
    }
    offsets[count] = text.length
    var lo = 0
    var hi = count
    var best = ellipsis
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val candidate = text.substring(0, offsets[mid]).trimEnd() + ellipsis
        if (measure(candidate) <= maxWidth) {
            best = candidate
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    while (best.length > 1 && measure(best) > maxWidth) {
        val body = best.dropLast(1)
        val prev = body.offsetByCodePoints(body.length, -1)
        best = body.substring(0, prev).trimEnd() + ellipsis
    }
    return best
}

/** Text without a composition: Inter, one line, cut with an ellipsis. */
internal class WidgetPen(private val context: Context, private val shadow: Boolean = false) {
    private val fonts = arrayOfNulls<Typeface>(3)

    private fun font(weight: Int): Typeface = fonts[weight] ?: run {
        val id = when (weight) {
            BOLD -> R.font.inter_bold
            STRONG -> R.font.inter_semibold
            else -> R.font.inter_medium
        }
        val face = runCatching { ResourcesCompat.getFont(context, id) }.getOrNull()
            ?: if (weight == PLAIN) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
        fonts[weight] = face
        face
    }

    private fun paint(size: Float, color: Color, weight: Int) = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        typeface = font(weight)
        textSize = size
        this.color = color.toArgb()
        letterSpacing = if (weight == BOLD) -0.02f else -0.005f
        if (shadow) setShadowLayer(size * 0.22f, 0f, size * 0.05f, 0x99000000.toInt())
    }

    fun width(text: String, size: Float, weight: Int = STRONG): Float = paint(size, Color.White, weight).measureText(text)

    /** One line centred on the height of [at]. [size] is in pixels. */
    fun line(
        scope: DrawScope,
        text: String,
        at: Rect,
        size: Float,
        color: Color,
        weight: Int = STRONG,
        align: WidgetAlign = WidgetAlign.START,
        shrink: Boolean = false,
    ) {
        if (text.isBlank() || at.width <= 0f || at.height <= 0f || size <= 0f) return
        val paint = paint(size, color, weight)
        if (shrink) {
            val natural = paint.measureText(text)
            if (natural > at.width) paint.textSize = (size * at.width / natural).coerceAtLeast(size * 0.5f)
            val m = paint.fontMetrics
            val lineH = m.descent - m.ascent
            if (lineH > at.height) paint.textSize = (paint.textSize * at.height / lineH).coerceAtLeast(size * 0.4f)
        }
        val shown = ellipsizeText(text, at.width) { paint.measureText(it) }
        if (shown.isEmpty()) return
        val length = paint.measureText(shown)
        val x = when (align) {
            WidgetAlign.START -> at.left
            WidgetAlign.CENTER -> at.center.x - length / 2f
            WidgetAlign.END -> at.right - length
        }.coerceIn(at.left, (at.right - length).coerceAtLeast(at.left))
        val metrics = paint.fontMetrics
        val native = scope.drawContext.canvas.nativeCanvas
        native.save()
        native.clipRect(at.left - 0.5f, at.top - 1f, at.right + 0.5f, at.bottom + 1f)
        native.drawText(
            shown, x, at.center.y - (metrics.ascent + metrics.descent) / 2f, paint,
        )
        native.restore()
    }

    companion object {
        const val PLAIN = 0
        const val STRONG = 1
        const val BOLD = 2
    }
}

/** A soft copy of a cover, cheap enough for a weak chip: shrink hard, average, then scale back up. */
internal fun softened(image: ImageBitmap): ImageBitmap {
    val side = 24
    val small = android.graphics.Bitmap.createScaledBitmap(image.asAndroidBitmap(), side, side, true)
    val from = IntArray(side * side)
    small.getPixels(from, 0, side, 0, 0, side, side)
    var current = from
    repeat(2) { current = boxBlur(current, side, 3) }
    return android.graphics.Bitmap.createBitmap(current, side, side, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

internal fun boxBlur(pixels: IntArray, side: Int, reach: Int): IntArray {
    fun pass(source: IntArray, stepX: Int, stepY: Int) = IntArray(source.size) { i ->
        val x = i % side
        val y = i / side
        var r = 0
        var g = 0
        var b = 0
        var count = 0
        for (d in -reach..reach) {
            val sx = (x + d * stepX).coerceIn(0, side - 1)
            val sy = (y + d * stepY).coerceIn(0, side - 1)
            val pixel = source[sy * side + sx]
            r += (pixel shr 16) and 0xFF
            g += (pixel shr 8) and 0xFF
            b += pixel and 0xFF
            count++
        }
        (0xFF shl 24) or (r / count shl 16) or (g / count shl 8) or (b / count)
    }
    return pass(pass(pixels, 1, 0), 0, 1)
}
