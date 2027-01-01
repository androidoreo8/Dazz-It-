package app.dazzit.player.ui.poster

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One chosen lyric line. [secondary] is the romanised or original partner, when shown. */
data class PosterLine(val text: String, val secondary: String?)

data class PosterSpec(
    val lines: List<PosterLine>,
    val title: String,
    val artist: String,
    val artwork: Bitmap?,
    val dominant: Int,
    val accent: Int,
    val style: PosterStyle,
    val shape: PosterShape,
    val align: PosterAlign,
    val showMark: Boolean = false,
)

/** Draws a lyric poster with plain Android canvas calls, so it can run on a background thread. */
object LyricPosterRenderer {
    private const val MARGIN = 88f
    private const val MIN_TEXT = 26f
    private const val FOOTER_HEIGHT = 128f
    private const val SECONDARY_RATIO = 0.56f

    private class Ink(val main: Int, val soft: Int, val accent: Int, val serif: Boolean)

    private class Block(val text: String, val secondary: Boolean, val layout: StaticLayout) {
        val rows: Int get() = layout.lineCount
        val height: Float get() = LyricPosterRenderer.heightOf(layout)
    }

    fun render(spec: PosterSpec, scale: Float = 1f): Bitmap {
        if (spec.shape == PosterShape.CARD) return card(spec, scale).background
        val width = spec.shape.width
        val height = spec.shape.height
        val bitmap = Bitmap.createBitmap(
            (width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        val ink = inkFor(spec)
        drawBackground(canvas, spec, ink, width.toFloat(), height.toFloat())
        if (spec.showMark) drawMark(canvas, ink)

        val contentWidth = width - MARGIN * 2
        val story = spec.shape == PosterShape.STORY
        var top = MARGIN + 96f
        val footerTop = height - MARGIN - FOOTER_HEIGHT
        if (story) {
            val art = 520f
            val left = when (spec.align) {
                PosterAlign.LEFT -> MARGIN
                PosterAlign.CENTER -> (width - art) / 2f
                PosterAlign.RIGHT -> width - MARGIN - art
            }
            drawArtwork(canvas, spec, ink, RectF(left, top + 24f, left + art, top + 24f + art), 36f)
            top += art + 96f
        }
        drawLyrics(canvas, spec, ink, RectF(MARGIN, top, MARGIN + contentWidth, footerTop - 56f))
        drawFooter(canvas, spec, ink, footerTop, contentWidth)
        return bitmap
    }

    internal class Card(val background: Bitmap, val drawAt: (Canvas, Long) -> Unit)

    /** Lay out once. The preview and encoder draw the same timed text over a cached backdrop. */
    internal fun card(spec: PosterSpec, scale: Float, durations: List<Long> = emptyList()): Card {
        val video = durations.isNotEmpty()
        val ink = inkFor(spec)
        val width = 936
        fun measure(size: Float) = blocks(spec, ink, size, width)
        val size = LyricPosterLogic.largestFittingSize(24f, if (video) 82f else 96f, 1430f) {
            totalHeight(measure(it), it)
        }
        val rows = measure(size)
        val body = totalHeight(rows, size)
        require(body <= 1440f) { "Selection too long" }
        val footer = 96f + body + 108f
        val height = footer + 256f
        val output = Bitmap.createBitmap((1080 * scale).roundToInt(),
            ((if (video) 1920f else height) * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)
        fun place(c: Canvas) {
            c.scale(scale, scale)
            if (video) {
                val zoom = 0.78f
                c.translate((1080 - 1080 * zoom) / 2, (1920 - height * zoom) / 2)
                c.scale(zoom, zoom)
            }
        }
        canvas.save()
        place(canvas)
        if (video) {
            canvas.clipPath(android.graphics.Path().apply {
                addRoundRect(RectF(0f, 0f, 1080f, height), 40f, 40f, android.graphics.Path.Direction.CW)
            })
        }
        drawBackground(canvas, spec, ink, 1080f, height)
        if (video) canvas.drawColor(0x12FFFFFF)
        drawArtwork(canvas, spec, ink, RectF(72f, footer, 232f, footer + 160), 18f)
        fun caption(text: String, y: Float, font: Float, soft: Boolean) {
            val paint = textPaint(ink, font, soft).apply { textSize = font }
            canvas.save()
            canvas.translate(264f, footer + y)
            paragraph(text.replace('\n', ' '), paint, 744, PosterAlign.LEFT, 1).draw(canvas)
            canvas.restore()
        }
        caption(spec.title, if (spec.showMark) 0f else 14f, 50f, false)
        caption(spec.artist, if (spec.showMark) 63f else 84f, 40f, true)
        if (spec.showMark) caption("Dazz It!", 116f, 28f, true)
        canvas.restore()

        fun draw(c: Canvas, elapsed: Long) {
            val active = LyricPosterLogic.activeLine(durations, elapsed)
            var line = -1
            c.save()
            place(c)
            c.translate(72f, 96f)
            rows.forEachIndexed { index, row ->
                if (!row.secondary) line++
                c.translate(0f, gapBefore(rows, index, size))
                val paint = row.layout.paint
                val alpha = paint.alpha
                if (!video) row.layout.draw(c) else {
                    paint.alpha = (alpha * if (line < active) 0.52f else 0.27f).roundToInt()
                    row.layout.draw(c)
                    paint.alpha = alpha
                    if (line == active) {
                        val progress = ((elapsed - durations.take(line).sum()).toFloat() /
                            durations[line] * 1.15f).coerceIn(0f, 1f)
                        val layout = row.layout
                        val rtl = LyricPosterLogic.isRtl(row.text)
                        for (i in 0 until layout.lineCount) {
                            val fraction = (progress * layout.lineCount - i).coerceIn(0f, 1f)
                            val left = layout.getLineLeft(i)
                            val right = layout.getLineRight(i)
                            val span = (right - left) * fraction
                            c.save()
                            c.clipRect(if (rtl) right - span else left, layout.getLineTop(i).toFloat(),
                                if (rtl) right else left + span, layout.getLineBottom(i).toFloat())
                            layout.draw(c)
                            c.restore()
                        }
                    }
                }
                c.translate(0f, row.height)
            }
            c.restore()
        }
        if (!video) draw(canvas, 0)
        return Card(output, ::draw)
    }

    private fun inkFor(spec: PosterSpec): Ink = when (spec.style) {
        PosterStyle.PAPER -> Ink(0xFF2A1D14.toInt(), 0xFF6B5647.toInt(), 0xFF8A3B1F.toInt(), serif = true)
        PosterStyle.COLOUR -> {
            val dark = ColorUtils.calculateLuminance(opaque(spec.dominant)) < 0.36
            val main = if (dark) Color.WHITE else 0xFF111318.toInt()
            Ink(main, ColorUtils.setAlphaComponent(main, 190), main, serif = false)
        }
        PosterStyle.BLUR -> Ink(Color.WHITE, 0xC8FFFFFF.toInt(), Color.WHITE, serif = false)
        PosterStyle.BLACK -> Ink(
            Color.WHITE,
            0xB8FFFFFF.toInt(),
            ColorUtils.blendARGB(opaque(spec.accent), Color.WHITE, 0.2f),
            serif = false,
        )
    }

    private fun opaque(color: Int): Int = ColorUtils.setAlphaComponent(color, 255)

    private fun drawBackground(canvas: Canvas, spec: PosterSpec, ink: Ink, width: Float, height: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        when (spec.style) {
            PosterStyle.COLOUR -> canvas.drawColor(opaque(spec.dominant))
            PosterStyle.BLACK -> canvas.drawColor(Color.BLACK)
            PosterStyle.PAPER -> {
                canvas.drawColor(0xFFF3EADA.toInt())
                paint.color = 0x14503A26
                val random = java.util.Random(7L)
                repeat((width * height / 620f).toInt()) {
                    canvas.drawCircle(random.nextFloat() * width, random.nextFloat() * height, 1.6f, paint)
                }
            }
            PosterStyle.BLUR -> {
                val art = spec.artwork
                if (art != null) {
                    val blurred = blurred(art)
                    canvas.drawBitmap(blurred, coverSource(blurred, width / height), RectF(0f, 0f, width, height), paint)
                    paint.shader = LinearGradient(
                        0f, 0f, 0f, height,
                        intArrayOf(0x66000000, 0x80000000.toInt(), 0xC0000000.toInt()),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                } else {
                    paint.shader = LinearGradient(
                        0f, 0f, width, height,
                        opaque(spec.dominant), 0xFF07080C.toInt(), Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, width, height, paint)
                paint.shader = null
            }
        }
    }

    private fun blurred(source: Bitmap): Bitmap {
        val size = 192
        val small = Bitmap.createScaledBitmap(source, size, size, true)
        val pixels = IntArray(size * size)
        small.getPixels(pixels, 0, size, 0, 0, size, size)
        val soft = LyricPosterLogic.boxBlur(pixels, size, size, radius = 9)
        return Bitmap.createBitmap(soft, size, size, Bitmap.Config.ARGB_8888)
    }

    /** Centre crop of [bitmap] for a target of the given width/height ratio. */
    private fun coverSource(bitmap: Bitmap, ratio: Float): Rect {
        val own = bitmap.width.toFloat() / bitmap.height
        return if (own > ratio) {
            val w = (bitmap.height * ratio).roundToInt()
            val left = (bitmap.width - w) / 2
            Rect(left, 0, left + w, bitmap.height)
        } else {
            val h = (bitmap.width / ratio).roundToInt()
            val top = (bitmap.height - h) / 2
            Rect(0, top, bitmap.width, top + h)
        }
    }

    private fun drawArtwork(canvas: Canvas, spec: PosterSpec, ink: Ink, box: RectF, radius: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val art = spec.artwork
        if (art != null) {
            val shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = max(box.width() / art.width, box.height() / art.height)
            shader.setLocalMatrix(
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(box.centerX() - art.width * scale / 2f, box.centerY() - art.height * scale / 2f)
                },
            )
            paint.shader = shader
            canvas.drawRoundRect(box, radius, radius, paint)
            return
        }
        // No artwork: a plain record in the track's colour.
        paint.color = opaque(spec.dominant)
        canvas.drawRoundRect(box, radius, radius, paint)
        val half = box.width() / 2f
        paint.style = Paint.Style.STROKE
        paint.color = 0x30FFFFFF
        paint.strokeWidth = max(1.5f, half * 0.008f)
        for (ring in 0..5) canvas.drawCircle(box.centerX(), box.centerY(), half * (0.40f + ring * 0.09f), paint)
        paint.style = Paint.Style.FILL
        paint.color = opaque(spec.accent)
        canvas.drawCircle(box.centerX(), box.centerY(), half * 0.30f, paint)
        paint.color = ink.main
        canvas.drawCircle(box.centerX(), box.centerY(), half * 0.04f, paint)
    }

    private fun drawMark(canvas: Canvas, ink: Ink) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = MARGIN + 20f
        val cy = MARGIN + 18f
        paint.color = ink.accent
        canvas.drawCircle(cx, cy, 20f, paint)
        paint.color = if (ColorUtils.calculateLuminance(ink.accent) > 0.5) 0xFF111318.toInt() else Color.WHITE
        canvas.drawCircle(cx, cy, 5f, paint)
        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink.main
            textSize = 32f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("Dazz It!", cx + 34f, cy + 11f, text)
    }

    private fun textPaint(ink: Ink, size: Float, secondary: Boolean): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            color = if (secondary) ink.soft else ink.main
            textSize = if (secondary) size * SECONDARY_RATIO else size
            val family = if (ink.serif) Typeface.SERIF else Typeface.SANS_SERIF
            typeface = Typeface.create(family, if (secondary) Typeface.NORMAL else Typeface.BOLD)
        }

    private fun paragraph(
        text: String,
        paint: TextPaint,
        width: Int,
        align: PosterAlign,
        maxLines: Int = Int.MAX_VALUE,
    ): StaticLayout {
        val alignment = when (LyricPosterLogic.paragraphAlign(align, LyricPosterLogic.isRtl(text))) {
            PosterParagraphAlign.NORMAL -> Layout.Alignment.ALIGN_NORMAL
            PosterParagraphAlign.OPPOSITE -> Layout.Alignment.ALIGN_OPPOSITE
            PosterParagraphAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
        }
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(alignment)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, 1.1f)
            .setIncludePad(true)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
        if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
        if (maxLines != Int.MAX_VALUE) builder.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
        return builder.build()
    }

    private fun heightOf(layout: StaticLayout): Float =
        if (layout.lineCount == 0) 0f else layout.getLineBottom(layout.lineCount - 1).toFloat()

    private fun blocks(spec: PosterSpec, ink: Ink, size: Float, width: Int): List<Block> =
        spec.lines.flatMap { line ->
            listOfNotNull(
                line.text to false,
                line.secondary?.takeIf { it.isNotBlank() }?.let { it to true },
            ).map { (text, secondary) ->
                val clean = text.replace('\n', ' ').trim()
                val paint = textPaint(ink, size, secondary)
                if (spec.shape == PosterShape.CARD && !secondary && !ink.serif) {
                    paint.typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
                    paint.letterSpacing = -0.035f
                }
                Block(clean, secondary, paragraph(clean, paint, width, spec.align))
            }
        }

    /** Space above block [index]: wide between lyric lines, tight before a secondary line. */
    private fun gapBefore(blocks: List<Block>, index: Int, size: Float): Float = when {
        index == 0 -> 0f
        blocks[index].secondary -> size * 0.08f
        else -> size * 0.55f
    }

    private fun totalHeight(blocks: List<Block>, size: Float): Float =
        blocks.indices.sumOf { (gapBefore(blocks, it, size) + blocks[it].height).toDouble() }.toFloat()

    private fun drawLyrics(canvas: Canvas, spec: PosterSpec, ink: Ink, box: RectF) {
        if (spec.lines.isEmpty()) return
        val width = box.width().toInt()
        val largest = if (spec.shape == PosterShape.STORY) 100f else 88f
        val size = LyricPosterLogic.largestFittingSize(MIN_TEXT, largest, box.height()) {
            totalHeight(blocks(spec, ink, it, width), it)
        }
        var placed = blocks(spec, ink, size, width)
        if (totalHeight(placed, size) > box.height()) {
            val spacing = placed.indices.sumOf { gapBefore(placed, it, size).toDouble() }.toFloat()
            val rows = LyricPosterLogic.trimRows(
                placed.map { it.rows },
                placed.map { it.height / max(1, it.rows) },
                spacing,
                box.height(),
            )
            placed = placed.mapIndexed { index, block ->
                if (rows[index] >= block.rows) block else Block(
                    block.text,
                    block.secondary,
                    paragraph(block.text, textPaint(ink, size, block.secondary), width, spec.align, rows[index]),
                )
            }
        }
        val total = totalHeight(placed, size)
        // Last resort, so that nothing can ever run past the box.
        val shrink = if (total > box.height()) box.height() / total else 1f
        canvas.save()
        canvas.translate(
            box.left + box.width() * (1f - shrink) / 2f,
            box.top + max(0f, (box.height() - total * shrink) / 2f),
        )
        canvas.scale(shrink, shrink)
        placed.forEachIndexed { index, block ->
            canvas.translate(0f, gapBefore(placed, index, size))
            block.layout.draw(canvas)
            canvas.translate(0f, block.height)
        }
        canvas.restore()
    }

    private fun drawFooter(canvas: Canvas, spec: PosterSpec, ink: Ink, top: Float, contentWidth: Float) {
        val square = spec.shape == PosterShape.SQUARE
        val textLeft = if (square) MARGIN + FOOTER_HEIGHT + 32f else MARGIN
        val textWidth = if (square) (contentWidth - FOOTER_HEIGHT - 32f).toInt() else contentWidth.toInt()
        val align = if (square) PosterAlign.LEFT else spec.align
        if (square) {
            drawArtwork(canvas, spec, ink, RectF(MARGIN, top, MARGIN + FOOTER_HEIGHT, top + FOOTER_HEIGHT), 20f)
        }
        val titlePaint = textPaint(ink, 40f, secondary = false)
        val artistPaint = TextPaint(textPaint(ink, 32f, secondary = false)).apply {
            color = ink.soft
            typeface = Typeface.create(if (ink.serif) Typeface.SERIF else Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val title = paragraph(spec.title.ifBlank { "Untitled" }, titlePaint, textWidth, align, 1)
        val artist = paragraph(spec.artist, artistPaint, textWidth, align, 1)
        val total = heightOf(title) + heightOf(artist)
        canvas.save()
        canvas.translate(textLeft, top + min(FOOTER_HEIGHT, max(0f, (FOOTER_HEIGHT - total) / 2f)))
        title.draw(canvas)
        canvas.translate(0f, heightOf(title))
        artist.draw(canvas)
        canvas.restore()
    }
}
