package app.dazzit.player.ui.screens

import android.graphics.Matrix
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.ui.components.DeckLight
import app.dazzit.player.ui.components.Pressing
import app.dazzit.player.ui.components.pressedSurface
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private fun polar(radius: Float, degrees: Float): Offset {
    val a = degrees * PI.toFloat() / 180f
    return Offset(cos(a) * radius, sin(a) * radius)
}

/** Where everything sits on the deck. Nothing covers the head or the rollers, with the reels on or held. */
internal class OpenReelLayout(w: Float, h: Float, wide: Boolean, dp: Float) {
    val supply = if (wide) Offset(w * 0.25f, h * 0.37f) else Offset(w * 0.29f, h * 0.30f)
    val takeup = if (wide) Offset(w * 0.72f, h * 0.59f) else Offset(w * 0.71f, h * 0.56f)
    val radius = minOf(
        w * if (wide) 0.22f else 0.255f,
        h * if (wide) 0.29f else 0.24f,
        (takeup - supply).getDistance() * 0.455f,
    ).coerceAtLeast(1f)
    val head = Offset(w * if (wide) 0.42f else 0.40f, h * if (wide) 0.84f else 0.86f)
    val guideLeft = Offset(supply.x - radius * 0.62f, head.y - 6f * dp)
    val guideRight = takeup + polar(radius + 15f * dp, 118f)
}

/** How far a lifted reel has moved, as fractions of its radius. */
internal class ReelPose(val dx: Float, val dy: Float, val scale: Float, val turn: Float)

/**
 * A reel in the hand: a little closer, tipped, drifting slightly and always moving away from the other reel.
 * [side] is -1 for the supply reel and 1 for the take-up reel.
 */
internal fun heldReelPose(side: Int, lift: Float, seconds: Float): ReelPose {
    val l = lift.coerceIn(0f, 1.05f)
    val t = seconds + if (side < 0) 0f else 1.7f
    return ReelPose(
        dx = l * (side * 0.04f + 0.017f * sin(t * 1.25f)),
        dy = l * (side * 0.12f + 0.02f * sin(t * 0.85f + 0.6f)),
        scale = 1f + 0.05f * l,
        turn = l * (side * 9f + 1.8f * sin(t * 1.05f + 0.3f)),
    )
}

/** Point where a straight length of tape from [from] meets a pack turning clockwise. */
internal fun tapeTangent(pack: Offset, radius: Float, from: Offset, leaving: Boolean): Offset {
    val d = from - pack
    val distance = hypot(d.x, d.y)
    if (distance <= radius) return pack
    val spread = acos(radius / distance)
    val angle = atan2(d.y, d.x) + if (leaving) -spread else spread
    return pack + Offset(cos(angle) * radius, sin(angle) * radius)
}

/** Three rounded openings and three small holes, for a reel of radius 100. */
private val ReelOpenings: Path by lazy {
    val inner = 42f
    val outer = 84f
    val corner = 6f
    val half = 41f
    val deg = 180f / PI.toFloat()
    val atOuter = corner / outer * deg
    val atInner = corner / inner * deg
    Path().apply {
        for (i in 0..2) {
            val from = 30f + i * 120f - half
            val to = from + half * 2f
            polar(outer, from + atOuter).let { moveTo(it.x, it.y) }
            arcTo(Rect(Offset.Zero, outer), from + atOuter, half * 2f - atOuter * 2f, false)
            val a = polar(outer, to); val b = polar(outer - corner, to)
            quadraticTo(a.x, a.y, b.x, b.y)
            polar(inner + corner, to).let { lineTo(it.x, it.y) }
            val c = polar(inner, to); val d = polar(inner, to - atInner)
            quadraticTo(c.x, c.y, d.x, d.y)
            arcTo(Rect(Offset.Zero, inner), to - atInner, -(half * 2f - atInner * 2f), false)
            val e = polar(inner, from); val f = polar(inner + corner, from)
            quadraticTo(e.x, e.y, f.x, f.y)
            polar(outer - corner, from).let { lineTo(it.x, it.y) }
            val g = polar(outer, from); val h = polar(outer, from + atOuter)
            quadraticTo(g.x, g.y, h.x, h.y)
            close()
            addOval(Rect(polar(66f, 90f + i * 120f), 4.2f))
        }
    }
}

private val ReelFlange: Path by lazy {
    Path().apply {
        fillType = PathFillType.EvenOdd
        addOval(Rect(Offset.Zero, 100f))
        addPath(ReelOpenings)
    }
}

/** Reflections stay where the light is while the reel turns beneath them. */
private fun stillMetal(mid: Color, shine: Color, shade: Color, angleDeg: Float): Brush {
    val shader = SweepGradientShader(
        center = Offset.Zero,
        colors = listOf(
            mid, lerp(mid, shine, 0.42f), shade, mid, shine, mid,
            shade, lerp(mid, shine, 0.34f), shade, mid, shine, mid, mid,
        ),
        colorStops = listOf(0f, 0.11f, 0.20f, 0.30f, 0.361f, 0.42f, 0.52f, 0.61f, 0.70f, 0.80f, 0.861f, 0.92f, 1f),
    )
    shader.setLocalMatrix(Matrix().apply { setRotate(-angleDeg) })
    return ShaderBrush(shader)
}

/** Draws on a turning reel as if its radius were 100. */
private inline fun DrawScope.onReel(center: Offset, unit: Float, angleDeg: Float, draw: DrawScope.() -> Unit) {
    withTransform({
        translate(center.x, center.y)
        scale(unit, unit, Offset.Zero)
        rotate(angleDeg, Offset.Zero)
    }) { draw() }
}

internal fun DrawScope.drawOpenReelSpool(
    light: DeckLight?,
    center: Offset,
    outerRadius: Float,
    tapeRadius: Float,
    angleDeg: Float,
    metalBase: Color,
    tapeColor: Color,
    finish: TapeReelFinish,
    accent: Color,
    alphaScale: Float = 1f,
) {
    if (outerRadius <= 0f) return
    val clear = finish == TapeReelFinish.SMOKED_CLEAR
    val solid = alphaScale.coerceIn(0f, 1f)
    val body = solid * if (clear) 0.5f else 1f
    val shine = lerp(metalBase, Color.White, 0.55f)
    val mid = lerp(metalBase, Color.Black, 0.14f)
    val shade = lerp(metalBase, Color.Black, 0.46f)

    // Back flange, seen through the openings.
    drawCircle(
        Brush.radialGradient(
            listOf(lerp(metalBase, Color.Black, 0.88f), lerp(metalBase, Color.Black, 0.74f)), center, outerRadius,
        ),
        outerRadius * 0.985f, center, alpha = solid * if (clear) 0.55f else 0.97f,
    )

    val pack = tapeRadius.coerceIn(outerRadius * 0.30f, outerRadius * 0.92f)
    drawCircle(
        Brush.radialGradient(
            listOf(lerp(tapeColor, Color.White, 0.16f), tapeColor, lerp(tapeColor, Color.Black, 0.5f)),
            center - Offset(pack * 0.35f, pack * 0.45f), pack * 1.6f,
        ),
        pack, center, alpha = solid,
    )
    if (light != null) pressedSurface(Pressing.OXIDE, center, outerRadius * 0.32f, pack, solid, light = light)
    drawCircle(Color.White.copy(alpha = 0.20f * solid), pack - 0.5.dp.toPx(), center, style = Stroke(1.dp.toPx()))

    val unit = outerRadius / 100f
    val metal = stillMetal(mid, shine, shade, angleDeg)
    val toLight = polar(100f, -125f - angleDeg)
    val raised = Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.12f), Color.Black.copy(alpha = 0.55f)),
        toLight, -toLight,
    )
    val cut = Brush.linearGradient(
        listOf(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.10f), Color.White.copy(alpha = 0.72f)),
        toLight, -toLight,
    )
    onReel(center, unit, angleDeg) {
        // The front flange throws a thin shadow onto the tape.
        translate(-toLight.x * 0.026f, -toLight.y * 0.026f) {
            drawPath(ReelFlange, Color.Black, alpha = 0.34f * body)
        }
        drawPath(ReelFlange, metal, alpha = body)
    }
    if (light != null && !clear) {
        pressedSurface(Pressing.ALLOY, center, outerRadius * 0.85f, outerRadius * 0.975f, solid, light = light)
    }
    onReel(center, unit, angleDeg) {
        drawPath(ReelOpenings, cut, alpha = solid, style = Stroke(1.5f))
        drawCircle(raised, 99f, Offset.Zero, alpha = solid, style = Stroke(2f))
        drawCircle(Color.Black, 90.6f, Offset.Zero, alpha = 0.26f * solid, style = Stroke(0.8f))
        drawCircle(Color.White, 91.5f, Offset.Zero, alpha = 0.26f * solid, style = Stroke(0.6f))

        // Hub, with three locking slots around the spindle adapter.
        drawCircle(Color.Black, 35f, Offset.Zero, alpha = 0.30f * solid)
        drawCircle(metal, 33f, Offset.Zero, alpha = solid)
        drawCircle(raised, 32.4f, Offset.Zero, alpha = solid, style = Stroke(1.2f))
        for (i in 0..2) rotate(i * 120f, Offset.Zero) {
            drawRoundRect(
                Color(0xFF0E1116), Offset(20f, -2.6f), Size(8.5f, 5.2f), CornerRadius(2.6f, 2.6f), alpha = solid,
            )
        }
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFF3A404A), Color(0xFF12151A)), toLight * 0.06f, 20f),
            17f, Offset.Zero, alpha = solid,
        )
        drawCircle(accent, 16.4f, Offset.Zero, alpha = 0.8f * solid, style = Stroke(1f))
        drawCircle(metal, 6.4f, Offset.Zero, alpha = solid)
        drawCircle(cut, 6.4f, Offset.Zero, alpha = solid, style = Stroke(0.9f))
    }
}

/** Soft shadow under a reel. It spreads and falls further away as the reel is lifted. */
internal fun DrawScope.drawReelShadow(center: Offset, radius: Float, lift: Float) {
    val l = lift.coerceIn(0f, 1f)
    val spot = center + Offset(radius * (0.03f + 0.07f * l), radius * (0.07f + 0.15f * l))
    val reach = radius * (1.10f + 0.10f * l)
    drawCircle(
        Brush.radialGradient(
            0f to Color.Black.copy(alpha = 0.60f - 0.16f * l),
            0.80f - 0.10f * l to Color.Black.copy(alpha = 0.50f - 0.18f * l),
            1f to Color.Transparent,
            center = spot, radius = reach,
        ),
        reach, spot,
    )
}

/** The spindle left on the deck when a reel is taken off. */
internal fun DrawScope.drawReelSpindle(center: Offset, radius: Float) {
    drawCircle(Color.Black.copy(alpha = 0.34f), radius * 0.40f, center)
    drawCircle(Color.White.copy(alpha = 0.10f), radius * 0.40f, center, style = Stroke(1.dp.toPx()))
    drawCircle(
        Brush.linearGradient(
            listOf(Color(0xFFB9C1CC), Color(0xFF3B424D)),
            center - Offset(radius, radius) * 0.16f, center + Offset(radius, radius) * 0.16f,
        ),
        radius * 0.20f, center,
    )
    drawCircle(Color(0xFF15181D), radius * 0.11f, center)
    drawCircle(Color(0xFFDCE2EA), radius * 0.055f, center)
}

/** The metal face the reels sit on. */
internal fun DrawScope.drawOpenReelFaceplate(tint: Color) {
    val inset = 8.dp.toPx()
    val area = Size(size.width - inset * 2f, size.height - inset)
    val corner = CornerRadius(26.dp.toPx(), 26.dp.toPx())
    val top = Offset(inset, inset * 0.5f)
    drawRoundRect(
        Brush.verticalGradient(listOf(lerp(Color(0xFF30353D), tint, 0.10f), lerp(Color(0xFF15181D), tint, 0.05f))),
        top, area, corner, alpha = 0.94f,
    )
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.03f), Color.Black.copy(alpha = 0.35f)),
        ),
        top, area, corner, style = Stroke(1.dp.toPx()),
    )
}

/** Fine brushed grain and corner screws of the reel deck. */
internal fun DrawScope.drawOpenReelPlate() {
    val edge = 9.dp.toPx()
    val step = 2.dp.toPx()
    val round = 26.dp.toPx()
    var y = round
    var row = 0
    while (y < size.height - round) {
        val strength = (row * 37 % 11) / 11f
        drawLine(
            (if (row % 2 == 0) Color.White else Color.Black).copy(alpha = 0.012f + 0.022f * strength),
            Offset(edge, y), Offset(size.width - edge, y), 1f,
        )
        y += step
        row++
    }
    val inset = 22.dp.toPx()
    for (x in listOf(inset, size.width - inset)) for (screwY in listOf(inset, size.height - inset)) {
        val spot = Offset(x, screwY)
        drawCircle(Color.Black.copy(alpha = 0.55f), 4.8.dp.toPx(), spot)
        drawCircle(
            Brush.linearGradient(
                listOf(Color(0xFF9AA3AF), Color(0xFF2A3038)),
                spot - Offset(3.dp.toPx(), 3.dp.toPx()), spot + Offset(3.dp.toPx(), 3.dp.toPx()),
            ),
            3.8.dp.toPx(), spot,
        )
        drawCircle(Color(0xFF0C0F13), 1.6.dp.toPx(), spot)
    }
}

/** A ribbon of tape with its shadow on the deck and light along its edge. */
internal fun DrawScope.drawReelTape(path: Path, tape: Color, edge: Color) {
    translate(1.dp.toPx(), 3.dp.toPx()) {
        drawPath(path, Color.Black.copy(alpha = 0.34f), style = Stroke(5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    drawPath(path, lerp(tape, Color.Black, 0.25f), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, edge, style = Stroke(1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Head cover, its lamp and the guide rollers of the reel deck. */
internal fun DrawScope.drawOpenReelHead(headCenter: Offset, guides: List<Offset>, lamp: Color) {
    val w = 64.dp.toPx()
    val h = 34.dp.toPx()
    val at = headCenter - Offset(w / 2f, h / 2f)
    val corner = CornerRadius(9.dp.toPx(), 9.dp.toPx())
    for (i in 3 downTo 1) drawRoundRect(
        Color.Black.copy(alpha = 0.16f), at + Offset(-i * 1.dp.toPx(), i * 1.6.dp.toPx()),
        Size(w + i * 2.dp.toPx(), h + i * 1.dp.toPx()), corner,
    )
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF4A515C), Color(0xFF23282F)), at.y, at.y + h), at, Size(w, h), corner)
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.42f), Color.Black.copy(alpha = 0.30f)), at.y, at.y + h),
        at, Size(w, h), corner, style = Stroke(1.dp.toPx()),
    )
    // Erase, record and play heads in their slot.
    val slot = Size(w * 0.62f, h * 0.42f)
    val slotAt = at + Offset(w * 0.10f, h * 0.29f)
    drawRoundRect(Color(0xFF0B0D11), slotAt, slot, CornerRadius(3.dp.toPx(), 3.dp.toPx()))
    val face = Size(slot.width * 0.24f, slot.height * 0.74f)
    for (i in 0..2) {
        val x = slotAt.x + slot.width * (0.07f + i * 0.31f)
        drawRoundRect(
            Brush.horizontalGradient(listOf(Color(0xFF6B7480), Color(0xFFEFF3F8), Color(0xFF59616D)), x, x + face.width),
            Offset(x, slotAt.y + slot.height * 0.13f), face, CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
        )
    }
    val jewel = at + Offset(w * 0.86f, h * 0.5f)
    drawCircle(
        Brush.radialGradient(listOf(lamp.copy(alpha = 0.55f), Color.Transparent), jewel, 9.dp.toPx()), 9.dp.toPx(), jewel,
    )
    drawCircle(lamp, 2.6.dp.toPx(), jewel)
    drawCircle(Color.White.copy(alpha = 0.65f), 0.8.dp.toPx(), jewel - Offset(0.8.dp.toPx(), 0.8.dp.toPx()))

    for (spot in guides) {
        val r = 10.dp.toPx()
        drawCircle(
            Brush.radialGradient(
                listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent), spot + Offset(1.dp.toPx(), 4.dp.toPx()), r * 1.5f,
            ),
            r * 1.5f, spot + Offset(1.dp.toPx(), 4.dp.toPx()),
        )
        drawCircle(
            Brush.sweepGradient(
                listOf(Color(0xFF8B949F), Color(0xFF4A525D), Color(0xFFF2F5F9), Color(0xFF5A626E), Color(0xFFD3D9E1), Color(0xFF8B949F)),
                spot,
            ),
            r, spot,
        )
        drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.72f, spot, style = Stroke(1.dp.toPx()))
        drawCircle(Color(0xFF1B1F25), r * 0.42f, spot)
        drawCircle(Color(0xFFCBD2DB), r * 0.16f, spot)
    }
}
