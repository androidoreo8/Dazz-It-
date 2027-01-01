package app.dazzit.player.ui.screens

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader.TileMode.CLAMP
import android.graphics.SweepGradient
import androidx.core.graphics.ColorUtils.blendARGB

internal fun Canvas.record(inks: PressInks) {
    translate(500f, 500f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val edge = blendARGB(inks.vinyl, Color.WHITE, .32f)
    val deep = blendARGB(inks.vinyl, Color.BLACK, .52f)
    for (i in 10 downTo 1) {
        p.color = 0x1207000a
        drawCircle(4f, 13f, 482f + 2f * i, p)
    }
    p.color = Color.WHITE
    p.shader = RadialGradient(0f, 0f, 482f,
        intArrayOf(inks.vinyl, deep, inks.vinyl, deep, edge, deep),
        floatArrayOf(0f, .43f, .48f, .974f, .991f, 1f), CLAMP)
    drawCircle(0f, 0f, 482f, p)
    p.shader = null
    p.style = Paint.Style.STROKE
    for (i in 0..89) {
        val gap = i % 23 == 0
        p.strokeWidth = if (gap) 4f else 1.3f
        p.color = if (gap) 0x64071222 else if (i % 3 == 0) 0x30ffffff else 0x4704101d
        drawCircle(0f, 0f, 222f + i * 2.76f, p)
    }
    p.color = Color.WHITE
    p.style = Paint.Style.FILL
    p.shader = SweepGradient(0f, 0f,
        intArrayOf(0, 0x28000000, 0, 0x71fff9e9, 0, 0x28000000, 0, 0x61fff9e9, 0x2dffefdf, 0),
        floatArrayOf(0f, .12f, .28f, .358f, .42f, .62f, .78f, .852f, .878f, 1f))
    drawCircle(0f, 0f, 480f, p)
    p.shader = null
    p.color = inks.paper
    drawCircle(0f, 0f, 164f, p)
    if (!inks.copy.empty) {
        save()
        clipPath(Path().apply { addCircle(0f, 0f, 164f, Path.Direction.CW) })
        p.color = inks.second
        drawCircle(-74f, 183f, 166f, p)
        p.color = inks.tint
        drawCircle(108f, 220f, 164f, p)
        restore()
        p.color = inks.ink
        p.typeface = inks.bold
        p.textAlign = Paint.Align.CENTER
        p.textSize = 38f
        p.letterSpacing = -.045f
        drawText("Dazz It!", 0f, -68f, p)
        p.textSize = 19f
        p.color = 0xafffffff.toInt()
        p.typeface = inks.regular
        val runout = Path().apply { addArc(-188f, -188f, 188f, 188f, -48f, 96f) }
        drawTextOnPath(inks.copy.catalogue, runout, 0f, 0f, p)
    }
    p.style = Paint.Style.STROKE
    p.strokeWidth = 2f
    p.color = 0x32000000
    drawCircle(0f, 0f, 142f, p)
    drawCircle(0f, 0f, 38f, p)
    p.style = Paint.Style.FILL
    p.color = inks.ink
    drawCircle(0f, 0f, 12f, p)
}

internal fun Canvas.film(inks: PressInks) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 1030f, 462f,
        intArrayOf(0x50ffffff, 0x07ffffff, 0x27ffffff, 0x06ffffff, 0x04ffffff, 0x25ffffff, 0x12ffffff),
        floatArrayOf(0f, .13f, .31f, .36f, .81f, .84f, 1f), CLAMP)
    drawRoundRect(-3f, -3f, 1003f, 1003f, 8f, 8f, p)
    p.shader = null
    p.style = Paint.Style.STROKE
    p.color = 0x72ffffff
    p.strokeWidth = 3f
    drawRoundRect(-2f, -2f, 1002f, 1002f, 8f, 8f, p)
    for (i in 0..3) {
        val fold = Path().apply {
            moveTo(1f, 1f)
            quadTo(25f, 14f, 147f + i * 13f, 12f)
            moveTo(0f, 4f)
            quadTo(19f, 44f, 11f, 177f - i * 12f)
        }
        drawPath(fold, p)
        rotate(90f, 500f, 500f)
    }
    // A wordless die-cut sun on a translucent round seal.
    translate(855f, 143f)
    p.style = Paint.Style.FILL
    p.color = 0x47000000
    drawCircle(2f, 5f, 89f, p)
    p.color = inks.paper
    drawCircle(0f, 0f, 89f, p)
    p.color = inks.vinyl
    drawCircle(0f, 0f, 76f, p)
    p.color = inks.paper
    p.strokeWidth = 7f
    p.strokeCap = Paint.Cap.ROUND
    for (i in 0..15) {
        drawLine(0f, 24f, 0f, if (i % 2 == 0) 58f else 40f, p)
        rotate(22.5f)
    }
}
