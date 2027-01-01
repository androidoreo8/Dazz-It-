package app.dazzit.player.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader.TileMode.CLAMP
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.ColorUtils.blendARGB
import kotlin.random.Random

/** A thousand units of board with a forty unit margin reserved for cast shadows. */
internal fun Canvas.jacket(inks: PressInks, covers: List<Bitmap>, back: Boolean) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    for (i in 12 downTo 1) {
        val spread = i * 2f
        p.color = Color.argb(20 - i, 9, 5, 12)
        drawRoundRect(4f - spread, 12f - spread, 1004f + spread, 1012f + spread, spread, spread, p)
    }
    save()
    clipPath(Path().apply { addRoundRect(0f, 0f, 1000f, 1000f, 7f, 7f, Path.Direction.CW) })
    drawColor(inks.paper)
    if (!inks.copy.empty) {
        if (back) liner(inks, covers, p) else printFront(inks, covers, p)
    }
    // Speckled stock and the shallow crease where the paper turns around the board.
    val random = Random(inks.copy.seed)
    val points = FloatArray(48000) { random.nextFloat() * 1000f }
    p.shader = null
    p.strokeWidth = 2f
    p.color = 0x12957b65
    drawPoints(points, 0, 24000, p)
    p.color = 0x19ffffff
    drawPoints(points, 24000, 24000, p)
    p.color = Color.WHITE
    p.shader = LinearGradient(0f, 0f, 870f, 1110f, 0x22ffffff, 0x130c0713, CLAMP)
    drawRect(0f, 0f, 1000f, 1000f, p)
    if (back) { translate(1000f, 0f); scale(-1f, 1f) }
    p.shader = LinearGradient(0f, 0f, 34f, 0f,
        intArrayOf(0x61000000, 0x50ffffff, 0x19000000, 0x43000000, 0x32ffffff, 0),
        floatArrayOf(0f, .19f, .45f, .54f, .66f, 1f), CLAMP)
    drawRect(0f, 0f, 34f, 1000f, p)
    p.shader = null
    p.color = 0x50ffffff
    drawRect(0f, 0f, 1000f, 3f, p)
    drawRect(993f, 0f, 996f, 1000f, p)
    p.color = 0x55000000
    drawRect(996f, 1f, 1000f, 1000f, p)
    drawRect(0f, 994f, 1000f, 1000f, p)
    p.color = 0x71ffefcf
    drawLine(0f, 16f, 18f, 0f, p)
    drawLine(988f, 999f, 1000f, 987f, p)
    restore()
}

private fun Canvas.printFront(inks: PressInks, covers: List<Bitmap>, p: Paint) {
    // Centre crops print through masks like overlapping passes of coloured ink.
    fun plate(index: Int, x: Float, y: Float, r: Float, mask: Path? = null) {
        save()
        if (mask != null) clipPath(mask)
        val image = covers.getOrNull(index)
        if (image == null) {
            p.color = when (index) { 0 -> inks.vinyl; 1 -> inks.second; else -> inks.ink }
            drawRect(x - r, y - r, x + r, y + r, p)
            p.color = if (index == 0) inks.ink else inks.paper
            drawCircle(x + .19f * r, y - .1f * r, .66f * r, p)
            p.style = Paint.Style.STROKE
            for (i in 0..23) {
                p.strokeWidth = r * (.004f + i * .00045f)
                drawCircle(x - .25f * r, y + .33f * r, r * (.28f + i * .038f), p)
            }
            p.style = Paint.Style.FILL
        } else {
            p.color = Color.BLACK
            val half = minOf(image.width, image.height) / 2
            val cx = image.width / 2
            val cy = image.height / 2
            drawBitmap(image, Rect(cx - half, cy - half, cx + half, cy + half),
                RectF(x - r, y - r, x + r, y + r), p)
        }
        restore()
    }
    fun circle(x: Float, y: Float, radius: Float) = Path().apply { addCircle(x, y, radius, Path.Direction.CW) }
    when (inks.copy.cut) {
        Cut.ECLIPSE -> {
            drawColor(inks.ink)
            plate(1, 775f, 630f, 395f, circle(775f, 630f, 395f))
            p.color = inks.paper
            drawCircle(385f, 396f, 427f, p)
            plate(0, 385f, 396f, 412f, circle(385f, 396f, 412f))
            plate(2, 331f, 816f, 145f, circle(331f, 816f, 145f))
        }
        Cut.FOLD -> {
            plate(0, 500f, 500f, 500f)
            p.color = inks.paper
            drawPath(Path().apply { moveTo(0f, 860f); lineTo(1000f, 488f); lineTo(1000f, 1000f); lineTo(0f, 1000f) }, p)
            plate(1, 500f, 786f, 500f, Path().apply {
                moveTo(0f, 880f); lineTo(1000f, 508f); lineTo(1000f, 1000f); lineTo(0f, 1000f)
            })
            plate(2, 782f, 576f, 159f, circle(782f, 576f, 159f))
        }
        Cut.ARCH -> {
            plate(1, 626f, 617f, 381f, Path().apply { addRoundRect(302f, 238f, 950f, 1260f, 324f, 324f, Path.Direction.CW) })
            plate(0, 420f, 475f, 420f, Path().apply { addRoundRect(80f, 55f, 760f, 895f, 340f, 340f, Path.Direction.CW) })
            plate(2, 745f, 779f, 172f, circle(745f, 779f, 172f))
        }
        Cut.HORIZON -> {
            drawColor(inks.second)
            plate(0, 500f, 515f, 438f, circle(500f, 515f, 438f))
            plate(1, 500f, 688f, 500f, Path().apply { addRect(0f, 570f, 1000f, 1000f, Path.Direction.CW) })
            plate(2, 500f, 525f, 206f, circle(500f, 525f, 206f))
        }
    }
}

private fun Canvas.liner(inks: PressInks, covers: List<Bitmap>, p: Paint) {
    val copy = inks.copy
    val type = TextPaint(Paint.ANTI_ALIAS_FLAG)
    fun line(text: String, x: Float, y: Float, size: Float, width: Float, bold: Boolean = false) {
        type.color = inks.ink
        type.typeface = if (bold) inks.bold else inks.regular
        type.letterSpacing = if (bold) -.038f else -.014f
        type.textSize = size
        if (type.measureText(text) > width) type.textSize = maxOf(size * .78f, size * width / type.measureText(text))
        drawText(TextUtils.ellipsize(text, type, width, TextUtils.TruncateAt.END).toString(), x, y, type)
    }
    if (copy.tracks.isEmpty()) {
        save()
        translate(165f, 48f)
        scale(.67f, .67f)
        clipPath(Path().apply { addCircle(500f, 500f, 490f, Path.Direction.CW) })
        printFront(inks, covers, p)
        restore()
    } else {
        line("A", 62f, 179f, 136f, 132f, true)
        if (copy.sideA < copy.tracks.size) line("B", 62f, 489f, 136f, 132f, true)
        copy.tracks.forEachIndexed { i, title ->
            val a = i < copy.sideA
            val index = if (a) i else i - copy.sideA
            val y = (if (a) 134f else 444f) + index * 78f
            line("0${index + 1}", 222f, y, 28f, 48f)
            line(title, 286f, y, 55f, 644f, true)
        }
        p.color = blendARGB(inks.vinyl, inks.ink, .18f)
        drawCircle(118f, 777f, 53f, p)
        p.color = inks.paper
        drawCircle(118f, 777f, 12f, p)
    }
    copy.artists.forEachIndexed { i, artist -> line(artist, 286f, 746f + i * 46f, 37f, 644f) }
    line(copy.catalogue, 68f, 939f, 34f, 400f, true)
    line(copy.duration, 680f, 939f, 34f, 250f)
}
