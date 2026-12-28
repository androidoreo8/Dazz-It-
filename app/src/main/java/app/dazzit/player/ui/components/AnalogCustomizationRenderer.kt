package app.dazzit.player.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.TapeMagneticColor
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.data.VinylColorMode
import app.dazzit.player.data.VinylRecordFinish
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Area-conserving cassette tape pack physics.
 * Near start (progress <= 0.025) the take-up (right) hub carries only a single thin plastic leader line.
 * Near end (progress >= 0.975) the supply (left) hub shrinks to only a single thin plastic leader line.
 */
data class RealisticTapePackState(
    val supplyPackFraction: Float,
    val takeUpPackFraction: Float,
    val supplyLeaderOnly: Boolean,
    val takeUpLeaderOnly: Boolean,
    val supplyLeaderBlend: Float = 0f,
    val takeUpLeaderBlend: Float = 0f,
)

/**
 * Exact external common tangent points connecting two spool circles of radii [r1] and [r2]
 * centered at [c1] and [c2]. Matches the real cassette ribbon path across shrinking/growing packs.
 */
fun computeExternalCommonTangent(
    c1: Offset,
    r1: Float,
    c2: Offset,
    r2: Float,
    bottomSide: Boolean = true,
): Pair<Offset, Offset> {
    val dx = c2.x - c1.x
    val dy = c2.y - c1.y
    val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1e-3f)
    val baseAngle = kotlin.math.atan2(dy.toDouble(), dx.toDouble()).toFloat()
    val cosAlpha = ((r1 - r2) / dist).coerceIn(-1f, 1f)
    val alpha = kotlin.math.acos(cosAlpha.toDouble()).toFloat()
    val normalAngle = if (bottomSide) baseAngle + alpha else baseAngle - alpha
    val nx = kotlin.math.cos(normalAngle.toDouble()).toFloat()
    val ny = kotlin.math.sin(normalAngle.toDouble()).toFloat()
    return Offset(c1.x + r1 * nx, c1.y + r1 * ny) to Offset(c2.x + r2 * nx, c2.y + r2 * ny)
}

fun computeRealisticTapePackState(progress: Float): RealisticTapePackState {
    val p = progress.coerceIn(0f, 1f)
    // Conserve cross-sectional area of wound tape: R(f) = sqrt(R_hub^2 + f*(R_max^2 - R_hub^2))
    val supplyAreaFrac = (1f - p).coerceIn(0f, 1f)
    val takeUpAreaFrac = p.coerceIn(0f, 1f)
    // Smooth leader-to-oxide splice transition band (0.0 -> 0.095 area fraction)
    val spliceBand = 0.095f
    val supplyLeaderBlend = (1f - (supplyAreaFrac / spliceBand)).coerceIn(0f, 1f)
    val takeUpLeaderBlend = (1f - (takeUpAreaFrac / spliceBand)).coerceIn(0f, 1f)
    val supplyLeaderOnly = supplyAreaFrac <= 0.015f
    val takeUpLeaderOnly = takeUpAreaFrac <= 0.015f
    val supplyRadial = if (supplyLeaderOnly) 0f else sqrt(supplyAreaFrac)
    val takeUpRadial = if (takeUpLeaderOnly) 0f else sqrt(takeUpAreaFrac)
    return RealisticTapePackState(
        supplyPackFraction = supplyRadial,
        takeUpPackFraction = takeUpRadial,
        supplyLeaderOnly = supplyLeaderOnly,
        takeUpLeaderOnly = takeUpLeaderOnly,
        supplyLeaderBlend = supplyLeaderBlend,
        takeUpLeaderBlend = takeUpLeaderBlend,
    )
}

/**
 * Curated custom color swatches for Vinyl & Tape Reel customization pickers.
 */
val ANALOG_CUSTOM_COLOR_SWATCHES: List<Pair<String, Long>> = listOf(
    "Ruby" to 0xFFD93848L,
    "Cobalt" to 0xFF2D76D8L,
    "Emerald" to 0xFF28A46AL,
    "Amber" to 0xFFE29B2CL,
    "Violet" to 0xFF8B58D8L,
    "Rose" to 0xFFDE669EL,
    "Teal" to 0xFF24A8B8L,
    "Pearl" to 0xFFDCE3ECL,
    "Mint" to 0xFF56D49AL,
    "Coral" to 0xFFE86A4AL,
)

fun resolveVinylBaseColor(
    colorMode: VinylColorMode,
    customColorArgb: Long,
    albumAccent: Color,
    isFrostedDefault: Boolean = false,
): Color = when (colorMode) {
    VinylColorMode.BLACK -> if (isFrostedDefault) Color(0xFFD6E2EA) else Color(0xFF0E1216)
    VinylColorMode.MATCH_ALBUM_ART -> lerp(albumAccent, Color(0xFF1A2028), 0.25f)
    VinylColorMode.CUSTOM -> Color(customColorArgb.toInt())
}

/**
 * Procedurally renders all 19 Vinyl Record finishes (Plain, Translucent, Smoked, Marbled, Swirl,
 * Galaxy, Splatter, Split, Color-in-color, Shimmer, Metallic, Glitter, Picture disc, Pinwheel,
 * Tri-Color, Gold Record, Platinum, Holographic, Neon Glow) onto any circular [DrawScope] region.
 */
fun DrawScope.drawCustomizedVinylDisc(
    center: Offset,
    radius: Float,
    labelRadius: Float,
    finish: VinylRecordFinish,
    baseColor: Color,
    secondaryAccent: Color,
    platterAngleDeg: Float,
    grooveSheenIntensity: Float,
    drawGrooves: Boolean = true,
) {
    val lightTone = lerp(baseColor, Color.White, 0.36f)
    val darkTone = lerp(baseColor, Color(0xFF05070A), 0.56f)
    val altTone = lerp(secondaryAccent, baseColor, 0.32f)

    // 1. Base record material & finish pattern
    when (finish) {
        VinylRecordFinish.PLAIN -> {
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to lightTone.copy(alpha = 0.28f),
                    0.35f to baseColor,
                    0.88f to darkTone,
                    1.0f to lerp(baseColor, Color.White, 0.18f),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
        VinylRecordFinish.TRANSLUCENT -> {
            drawTranslucentVinyl(center, radius, labelRadius, baseColor, grooveSheenIntensity, drawGrooves)
            return // Opaque pressings use a second, much darker groove and bevel pass.
        }
        VinylRecordFinish.SMOKED -> {
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color(0xFF2B3139).copy(alpha = 0.84f),
                    0.52f to lerp(baseColor, Color(0xFF151920), 0.55f).copy(alpha = 0.78f),
                    0.94f to Color(0xFF0B0D11).copy(alpha = 0.92f),
                    1.0f to Color(0xFF47515E).copy(alpha = 0.72f),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
            // Soft smoke wisps
            rotate(platterAngleDeg, pivot = center) {
                for (i in 0 until 5) {
                    val ang = i * 72.0 * PI / 180.0
                    val wispCenter = Offset(
                        center.x + (cos(ang) * radius * 0.54f).toFloat(),
                        center.y + (sin(ang) * radius * 0.54f).toFloat(),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(lightTone.copy(alpha = 0.22f), Color.Transparent),
                            center = wispCenter,
                            radius = radius * 0.42f,
                        ),
                        radius = radius * 0.42f,
                        center = wispCenter,
                    )
                }
            }
        }
        VinylRecordFinish.MARBLED -> {
            drawCircle(color = baseColor, radius = radius, center = center)
            rotate(platterAngleDeg, pivot = center) {
                for (i in 0 until 9) {
                    val a0 = i * 40.0 * PI / 180.0
                    val a1 = a0 + 0.85
                    val p = Path().apply {
                        moveTo(
                            center.x + (cos(a0) * labelRadius).toFloat(),
                            center.y + (sin(a0) * labelRadius).toFloat(),
                        )
                        quadraticTo(
                            center.x + (cos((a0 + a1) * 0.5) * radius * 0.76f).toFloat(),
                            center.y + (sin((a0 + a1) * 0.5) * radius * 0.76f).toFloat(),
                            center.x + (cos(a1) * radius * 0.96f).toFloat(),
                            center.y + (sin(a1) * radius * 0.96f).toFloat(),
                        )
                    }
                    drawPath(
                        path = p,
                        color = if (i % 2 == 0) lightTone.copy(alpha = 0.36f) else altTone.copy(alpha = 0.28f),
                        style = Stroke(width = (radius * 0.045f).coerceAtLeast(1.8f), cap = StrokeCap.Round),
                    )
                }
            }
        }
        VinylRecordFinish.SWIRL -> {
            rotate(platterAngleDeg, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.00f to baseColor,
                        0.18f to lightTone,
                        0.36f to darkTone,
                        0.55f to altTone,
                        0.74f to baseColor,
                        0.90f to lightTone,
                        1.00f to baseColor,
                        center = center,
                    ),
                    radius = radius,
                    center = center,
                )
            }
        }
        VinylRecordFinish.GALAXY -> {
            drawCircle(color = lerp(darkTone, Color(0xFF0A0918), 0.5f), radius = radius, center = center)
            rotate(platterAngleDeg, pivot = center) {
                val nebulaColors = listOf(Color(0xFF6B38D8), Color(0xFF28B8D8), Color(0xFFD94A98), altTone)
                nebulaColors.forEachIndexed { i, col ->
                    val ang = i * 90.0 * PI / 180.0
                    val nc = Offset(
                        center.x + (cos(ang) * radius * 0.52f).toFloat(),
                        center.y + (sin(ang) * radius * 0.52f).toFloat(),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(col.copy(alpha = 0.45f), Color.Transparent),
                            center = nc,
                            radius = radius * 0.50f,
                        ),
                        radius = radius * 0.50f,
                        center = nc,
                    )
                }
                for (s in 0 until 26) {
                    val ang = (s * 137.508) * PI / 180.0
                    val dist = labelRadius + ((s * 29) % 100) / 100f * (radius - labelRadius - 2f)
                    drawCircle(
                        color = Color.White.copy(alpha = if (s % 3 == 0) 0.78f else 0.40f),
                        radius = if (s % 4 == 0) 1.6.dp.toPx() else 0.9.dp.toPx(),
                        center = Offset(
                            center.x + (cos(ang) * dist).toFloat(),
                            center.y + (sin(ang) * dist).toFloat(),
                        ),
                    )
                }
            }
        }
        VinylRecordFinish.SPLATTER -> {
            drawCircle(color = baseColor, radius = radius, center = center)
            rotate(platterAngleDeg, pivot = center) {
                for (i in 0 until 22) {
                    val ang = (i * 16.36 + (i % 3) * 5.0) * PI / 180.0
                    val startR = labelRadius * 1.05f + (i % 4) * (radius * 0.08f)
                    val endR = radius * (0.76f + (i % 5) * 0.05f)
                    val col = when (i % 3) {
                        0 -> lightTone.copy(alpha = 0.72f)
                        1 -> altTone.copy(alpha = 0.68f)
                        else -> Color.White.copy(alpha = 0.42f)
                    }
                    drawLine(
                        color = col,
                        start = Offset(center.x + (cos(ang) * startR).toFloat(), center.y + (sin(ang) * startR).toFloat()),
                        end = Offset(center.x + (cos(ang) * endR).toFloat(), center.y + (sin(ang) * endR).toFloat()),
                        strokeWidth = (radius * 0.022f).coerceIn(1.2f, 4.5f),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
        VinylRecordFinish.SPLIT -> {
            rotate(platterAngleDeg, pivot = center) {
                val topLeft = Offset(center.x - radius, center.y - radius)
                val sz = Size(radius * 2f, radius * 2f)
                drawArc(color = baseColor, startAngle = -90f, sweepAngle = 180f, useCenter = true, topLeft = topLeft, size = sz)
                drawArc(color = lerp(lightTone, altTone, 0.45f), startAngle = 90f, sweepAngle = 180f, useCenter = true, topLeft = topLeft, size = sz)
            }
        }
        VinylRecordFinish.COLOR_IN_COLOR -> {
            drawCircle(color = baseColor, radius = radius, center = center)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to lightTone.copy(alpha = 0.90f),
                    0.62f to altTone.copy(alpha = 0.85f),
                    0.76f to Color.Transparent,
                    center = center,
                    radius = radius * 0.82f,
                ),
                radius = radius * 0.74f,
                center = center,
            )
        }
        VinylRecordFinish.SHIMMER -> {
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to lightTone,
                    0.50f to baseColor,
                    1.0f to darkTone,
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
            rotate(platterAngleDeg * 0.45f, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.0f to Color.White.copy(alpha = 0.34f),
                        0.25f to Color.Transparent,
                        0.50f to lightTone.copy(alpha = 0.32f),
                        0.75f to Color.Transparent,
                        1.0f to Color.White.copy(alpha = 0.34f),
                        center = center,
                    ),
                    radius = radius,
                    center = center,
                )
            }
        }
        VinylRecordFinish.METALLIC -> {
            drawCircle(
                brush = Brush.sweepGradient(
                    0.00f to Color(0xFF424952),
                    0.18f to Color(0xFFC8D0DA),
                    0.35f to Color(0xFF282E36),
                    0.52f to Color(0xFFE0E7F0),
                    0.72f to Color(0xFF333942),
                    0.88f to Color(0xFFB5BFC9),
                    1.00f to Color(0xFF424952),
                    center = center,
                ),
                radius = radius,
                center = center,
            )
        }
        VinylRecordFinish.GLITTER -> {
            drawCircle(color = baseColor, radius = radius, center = center)
            rotate(platterAngleDeg, pivot = center) {
                for (i in 0 until 44) {
                    val ang = (i * 137.508) * PI / 180.0
                    val r = labelRadius + ((i * 37) % 100) / 100f * (radius - labelRadius - 2f)
                    val sparkleAlpha = if (i % 3 == 0) 0.85f else 0.48f
                    drawCircle(
                        color = if (i % 4 == 0) lightTone.copy(alpha = sparkleAlpha) else Color.White.copy(alpha = sparkleAlpha),
                        radius = if (i % 5 == 0) 1.5.dp.toPx() else 0.9.dp.toPx(),
                        center = Offset(center.x + (cos(ang) * r).toFloat(), center.y + (sin(ang) * r).toFloat()),
                    )
                }
            }
        }
        VinylRecordFinish.PICTURE_DISC -> {
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color.White.copy(alpha = 0.20f),
                    0.75f to Color(0xFF1D242C).copy(alpha = 0.28f),
                    1.0f to Color(0xFF0A0D10).copy(alpha = 0.56f),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
        VinylRecordFinish.PINWHEEL -> {
            rotate(platterAngleDeg, pivot = center) {
                val topLeft = Offset(center.x - radius, center.y - radius)
                val sz = Size(radius * 2f, radius * 2f)
                val wedges = 12
                val sweep = 360f / wedges
                for (w in 0 until wedges) {
                    drawArc(
                        color = if (w % 2 == 0) baseColor else lightTone,
                        startAngle = w * sweep,
                        sweepAngle = sweep,
                        useCenter = true,
                        topLeft = topLeft,
                        size = sz,
                    )
                }
            }
        }
        VinylRecordFinish.TRI_COLOR -> {
            rotate(platterAngleDeg, pivot = center) {
                val topLeft = Offset(center.x - radius, center.y - radius)
                val sz = Size(radius * 2f, radius * 2f)
                drawArc(color = darkTone, startAngle = -90f, sweepAngle = 120f, useCenter = true, topLeft = topLeft, size = sz)
                drawArc(color = baseColor, startAngle = 30f, sweepAngle = 120f, useCenter = true, topLeft = topLeft, size = sz)
                drawArc(color = lightTone, startAngle = 150f, sweepAngle = 120f, useCenter = true, topLeft = topLeft, size = sz)
            }
        }
        VinylRecordFinish.GOLD_RECORD -> {
            drawCircle(
                brush = Brush.sweepGradient(
                    0.00f to Color(0xFF8C661A),
                    0.18f to Color(0xFFF6D97A),
                    0.38f to Color(0xFF6B4C12),
                    0.56f to Color(0xFFFFE58F),
                    0.76f to Color(0xFF7D5A18),
                    0.92f to Color(0xFFE7C15A),
                    1.00f to Color(0xFF8C661A),
                    center = center,
                ),
                radius = radius,
                center = center,
            )
        }
        VinylRecordFinish.PLATINUM_RECORD -> {
            drawCircle(
                brush = Brush.sweepGradient(
                    0.00f to Color(0xFF7B8592),
                    0.20f to Color(0xFFF2F6FC),
                    0.42f to Color(0xFF5A636E),
                    0.62f to Color(0xFFE4ECF5),
                    0.82f to Color(0xFF6F7A87),
                    1.00f to Color(0xFF7B8592),
                    center = center,
                ),
                radius = radius,
                center = center,
            )
        }
        VinylRecordFinish.HOLOGRAPHIC -> {
            rotate(platterAngleDeg * 0.35f, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.00f to Color(0xFF36D1DC),
                        0.20f to Color(0xFF5B86E5),
                        0.40f to Color(0xFFC471ED),
                        0.60f to Color(0xFFF64F59),
                        0.80f to Color(0xFFFEE140),
                        1.00f to Color(0xFF36D1DC),
                        center = center,
                    ),
                    radius = radius,
                    center = center,
                )
            }
        }
        VinylRecordFinish.NEON_GLOW -> {
            drawCircle(color = darkTone, radius = radius, center = center)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color.Transparent,
                    0.72f to baseColor.copy(alpha = 0.25f),
                    0.93f to lerp(baseColor, Color.White, 0.35f).copy(alpha = 0.85f),
                    1.0f to Color.White.copy(alpha = 0.92f),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
        VinylRecordFinish.FROSTED_CLEAR -> {
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to Color(0xFFE6EEF2).copy(alpha = 0.92f),
                        0.52f to Color(0xFFD5E1E8).copy(alpha = 0.84f),
                        0.78f to Color(0xFFB3C3CD).copy(alpha = 0.78f),
                        0.96f to Color(0xFF8EA1AE).copy(alpha = 0.74f),
                        1.00f to Color(0xFFDDE7EE).copy(alpha = 0.90f),
                    ),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
        VinylRecordFinish.GLOSS_BLACK -> {
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to Color(0xFF1A1D22),
                        0.55f to Color(0xFF0E1014),
                        0.88f to Color(0xFF08090C),
                        0.96f to Color(0xFF23272E),
                        1.00f to Color(0xFF14171C),
                    ),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
    }

    // 2. Anisotropic specular sheen wedge
    val sheenAlpha = (0.18f * grooveSheenIntensity).coerceIn(0f, 0.42f)
    rotate(degrees = platterAngleDeg * 0.12f, pivot = center) {
        drawCircle(
            brush = Brush.sweepGradient(
                0.00f to Color.White.copy(alpha = sheenAlpha),
                0.15f to Color.Transparent,
                0.42f to Color.White.copy(alpha = sheenAlpha * 0.72f),
                0.58f to Color.Transparent,
                0.80f to Color.White.copy(alpha = sheenAlpha * 0.82f),
                0.94f to Color.Transparent,
                1.00f to Color.White.copy(alpha = sheenAlpha),
                center = center,
            ),
            radius = radius * 0.985f,
            center = center,
        )
    }

    // 3. Concentric pressed micro-grooves
    if (drawGrooves) {
        val grooveStart = labelRadius * 1.07f
        val grooveEnd = radius * 0.972f
        val rings = ((grooveEnd - grooveStart) / 2.6.dp.toPx()).toInt().coerceIn(10, 48)
        for (g in 0 until rings) {
            val frac = g.toFloat() / rings.toFloat()
            val gr = grooveStart + (grooveEnd - grooveStart) * frac
            val isTrackGap = rings >= 20 && (g == rings / 3 || g == (rings * 2) / 3)
            val grooveCol = if (isTrackGap) {
                Color.Black.copy(alpha = 0.42f)
            } else if (g % 2 == 0) {
                Color.White.copy(alpha = (0.12f * grooveSheenIntensity).coerceIn(0.03f, 0.28f))
            } else {
                Color.Black.copy(alpha = 0.24f)
            }
            drawCircle(
                color = grooveCol,
                radius = gr,
                center = center,
                style = Stroke(width = if (isTrackGap) 1.5.dp.toPx() else 0.75.dp.toPx()),
            )
        }
    }

    // 4. Outer polished edge bevel
    drawCircle(
        color = Color.White.copy(alpha = 0.26f),
        radius = radius - 1.dp.toPx(),
        center = center,
        style = Stroke(width = 1.8.dp.toPx()),
    )
}

/** Lifts a colour to how it looks as see-through plastic with light behind it. Greys become smoke. */
internal fun translucentVinylTint(base: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(base.toArgb(), hsv)
    if (hsv[1] < 0.14f) {
        hsv[2] = hsv[2].coerceIn(0.26f, 0.86f)
    } else {
        hsv[1] = hsv[1].coerceIn(0.66f, 0.92f)
        hsv[2] = hsv[2].coerceIn(0.66f, 0.96f)
    }
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** Coloured see-through pressing: bright run-out ring, darker grooves, lit track gaps, light streaks and a glowing rim. */
private fun DrawScope.drawTranslucentVinyl(
    center: Offset, radius: Float, labelRadius: Float, baseColor: Color, sheen: Float, grooves: Boolean,
) {
    if (radius <= 0f) return
    val tint = translucentVinylTint(baseColor)
    val lit = lerp(tint, Color.White, 0.44f)
    val deep = lerp(tint, Color.Black, 0.38f)
    val density = if (baseColor == Color.White) 0.46f else 1f
    val shine = sheen.coerceIn(0f, 1.5f)
    val runOut = (labelRadius / radius + 0.12f).coerceIn(0.2f, 0.7f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to tint.copy(alpha = 0.49f * density),
            runOut to tint.copy(alpha = 0.72f * density),
            runOut + 0.025f to deep.copy(alpha = 0.52f * density),
            0.78f to tint.copy(alpha = 0.41f * density),
            0.95f to deep.copy(alpha = 0.52f * density),
            0.983f to tint.copy(alpha = 0.64f * density),
            1f to lit.copy(alpha = 0.80f),
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
    // A broad transmitted highlight through the upper left of the pressing.
    drawCircle(
        Brush.radialGradient(
            listOf(lit.copy(alpha = 0.54f * shine), tint.copy(alpha = 0.20f * density * shine),
                Color.Transparent),
            center = center - Offset(radius * 0.42f, radius * 0.44f), radius = radius * 1.1f,
        ), radius, center,
    )
    // The light does not turn with the record, so neither do its streaks.
    val band = radius * (1f - runOut)
    drawCircle(
        brush = Brush.sweepGradient(
            0.00f to Color.Transparent,
            0.07f to lit.copy(alpha = 0.20f),
            0.13f to Color.Transparent,
            0.32f to Color.Transparent,
            0.375f to lit.copy(alpha = 0.50f),
            0.43f to Color.Transparent,
            0.80f to Color.Transparent,
            0.855f to lerp(lit, Color.White, 0.45f).copy(alpha = 0.62f),
            0.875f to lit.copy(alpha = 0.40f),
            0.93f to Color.Transparent,
            1.00f to Color.Transparent,
            center = center,
        ),
        radius = radius - band / 2f,
        center = center,
        style = Stroke(width = band),
        alpha = shine.coerceAtMost(1f),
    )
    if (grooves) {
        val count = ((radius - labelRadius) / 2.5f).toInt().coerceIn(10, 80)
        val line = Stroke(width = (radius * 0.0024f).coerceIn(0.6f, 1.5f))
        for (i in 1 until count) {
            val r = labelRadius + (radius * 0.97f - labelRadius) * i / count
            val ink = if (i % 3 == 0) deep.copy(alpha = 0.17f) else lit.copy(alpha = 0.09f * shine)
            drawCircle(ink, r, center, style = line)
        }
    }
    val gap = Stroke(width = (radius * 0.005f).coerceAtLeast(1f))
    for (step in 1..3) {
        val at = radius * (runOut + (1f - runOut) * step * 0.25f)
        drawCircle(deep.copy(alpha = 0.30f), at - gap.width, center, style = gap)
        drawCircle(lit.copy(alpha = 0.31f), at, center, style = gap)
    }
    val rim = (radius * 0.008f).coerceAtLeast(1.5f)
    drawCircle(lit.copy(alpha = 0.30f), radius - rim * 1.5f, center, style = Stroke(width = rim * 3f))
    drawCircle(lit.copy(alpha = 0.95f), radius - rim * 0.5f, center, style = Stroke(width = rim))
}

/**
 * Draws a physically accurate cassette spool with:
 * - Customizable magnetic tape color (Classic brown / Jet black / Chrome cobalt / Metal silver)
 * - Area-conserving tape pack that shrinks to a SINGLE translucent plastic leader line when empty
 * - Customizable metallic/acrylic reel flange finish (Brushed aluminum, Black anodized, Champagne gold, etc.)
 * - Classic HEXAGONAL 6-tooth cassette drive hub center instead of a plain circle!
 */
fun DrawScope.drawCustomizedTapeSpoolAndHexHub(
    center: Offset,
    hubR: Float,
    maxSpoolR: Float,
    packFraction: Float,
    leaderOnly: Boolean,
    angleDeg: Float,
    reelFinish: TapeReelFinish,
    reelColorMode: TapeReelColorMode,
    customReelColorArgb: Long,
    albumAccent: Color,
    tapeColor: TapeMagneticColor,
    outlineColor: Color,
    leaderBlend: Float = if (leaderOnly) 1f else 0f,
    textureEnabled: Boolean = false,
) {
    val tapeBaseColor = when (tapeColor) {
        TapeMagneticColor.CLASSIC_BROWN -> Color(0xFF3E2618)
        TapeMagneticColor.JET_BLACK -> Color(0xFF141518)
        TapeMagneticColor.CHROME_COBALT -> Color(0xFF1A2535)
        TapeMagneticColor.METAL_SILVER -> Color(0xFF2D333B)
    }
    val tapeRibbonHighlight = when (tapeColor) {
        TapeMagneticColor.CLASSIC_BROWN -> Color(0xFF8C5A38)
        TapeMagneticColor.JET_BLACK -> Color(0xFF424852)
        TapeMagneticColor.CHROME_COBALT -> Color(0xFF567AA8)
        TapeMagneticColor.METAL_SILVER -> Color(0xFF8894A4)
    }
    val leaderWhite = Color(0xFFEDF3F8)
    val spliceBand = Color(0xFFD6CFC4)
    val blend = leaderBlend.coerceIn(0f, 1f)

    // 1. Tape pack with continuous leader -> splice -> magnetic oxide transition!
    if (leaderOnly || packFraction <= 0.01f) {
        val leaderR = hubR + 1.9.dp.toPx()
        val ringCol = lerp(tapeRibbonHighlight, leaderWhite, blend.coerceAtLeast(0.75f))
        drawCircle(
            color = ringCol.copy(alpha = 0.88f),
            radius = leaderR,
            center = center,
            style = Stroke(width = 1.6.dp.toPx()),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.30f * blend.coerceAtLeast(0.6f)),
            radius = leaderR + 0.9.dp.toPx(),
            center = center,
            style = Stroke(width = 0.6.dp.toPx()),
        )
    } else {
        val spoolR = hubR + 2.2.dp.toPx() + (maxSpoolR - hubR - 2.2.dp.toPx()).coerceAtLeast(0f) * packFraction.coerceIn(0f, 1f)
        val outerColor = when {
            blend <= 0.01f -> tapeBaseColor
            blend < 0.45f -> lerp(tapeBaseColor, spliceBand, blend / 0.45f)
            else -> lerp(spliceBand, leaderWhite, (blend - 0.45f) / 0.55f)
        }
        val innerEdgeFraction = (hubR / spoolR).coerceIn(0.05f, 0.92f)
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to leaderWhite.copy(alpha = 0.92f),
                innerEdgeFraction to lerp(tapeBaseColor, spliceBand, (0.35f + blend * 0.65f).coerceIn(0f, 1f)),
                (innerEdgeFraction + (1f - innerEdgeFraction) * 0.35f).coerceAtMost(0.98f) to lerp(tapeBaseColor, outerColor, 0.5f),
                1.0f to outerColor,
                center = center,
                radius = spoolR,
            ),
            radius = spoolR,
            center = center,
        )
        if (textureEnabled) pressedSurface(Pressing.OXIDE, center, hubR, spoolR, 1f - blend)
        // Smooth leader anchor ring fading cleanly into magnetic wraps
        drawCircle(
            color = lerp(tapeRibbonHighlight, leaderWhite, (0.45f + blend * 0.55f).coerceIn(0f, 1f)).copy(alpha = 0.62f),
            radius = hubR + 1.4.dp.toPx(),
            center = center,
            style = Stroke(width = 1.1.dp.toPx()),
        )
        // Concentric wound magnetic ribbon wraps (fade gently during splice transition)
        var ringR = hubR + 3.2.dp.toPx()
        var idx = 0
        val wrapAlpha = (1f - blend * 0.65f).coerceIn(0.2f, 1f)
        while (ringR < spoolR - 0.8.dp.toPx()) {
            val radialT = ((ringR - hubR) / (spoolR - hubR).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val wrapColor = if (idx % 2 == 0) {
                lerp(tapeRibbonHighlight, spliceBand, (1f - radialT) * blend * 0.7f).copy(alpha = 0.24f * wrapAlpha)
            } else {
                Color.Black.copy(alpha = 0.30f * wrapAlpha)
            }
            drawCircle(
                color = wrapColor,
                radius = ringR,
                center = center,
                style = Stroke(width = 0.8.dp.toPx()),
            )
            ringR += 2.3.dp.toPx()
            idx++
        }
        drawCircle(
            color = lerp(outlineColor, leaderWhite, blend * 0.45f).copy(alpha = 0.48f),
            radius = spoolR,
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )
    }

    // 2. Reel flange metallic/acrylic styling (from Reference Image 1)
    val baseFlange = when (reelFinish) {
        TapeReelFinish.BRUSHED_ALUMINUM -> Color(0xFFC8D0D8)
        TapeReelFinish.BLACK_ANODIZED -> Color(0xFF282D34)
        TapeReelFinish.CHAMPAGNE_GOLD -> Color(0xFFD6B46C)
        TapeReelFinish.POLISHED_CHROME -> Color(0xFFE4EBF2)
        TapeReelFinish.SMOKED_CLEAR -> Color(0xFF7B8794).copy(alpha = 0.65f)
        TapeReelFinish.COPPER_BRONZE -> Color(0xFFB8744B)
        TapeReelFinish.TITANIUM_MATTE -> Color(0xFF7D8692)
    }
    val tintedFlange = when (reelColorMode) {
        TapeReelColorMode.NATURAL -> baseFlange
        TapeReelColorMode.MATCH_ALBUM_ART -> lerp(baseFlange, albumAccent, 0.48f)
        TapeReelColorMode.CUSTOM -> lerp(baseFlange, Color(customReelColorArgb.toInt()), 0.55f)
    }
    val flangeLight = lerp(tintedFlange, Color.White, if (reelFinish == TapeReelFinish.POLISHED_CHROME) 0.58f else 0.34f)
    val flangeDark = lerp(tintedFlange, Color.Black, 0.46f)

    // Outer reel collar ring with brushed metallic sweep
    rotate(angleDeg, pivot = center) {
        drawCircle(
            brush = Brush.sweepGradient(
                0.00f to flangeDark,
                0.18f to flangeLight,
                0.42f to tintedFlange,
                0.65f to flangeLight,
                0.85f to flangeDark,
                1.00f to flangeDark,
                center = center,
            ),
            radius = hubR,
            center = center,
        )
        // 3 classic open-reel / precision cassette flange windows
        for (i in 0 until 3) {
            val startDeg = i * 120f + 16f
            drawArc(
                color = Color.Black.copy(alpha = if (reelFinish == TapeReelFinish.SMOKED_CLEAR) 0.25f else 0.42f),
                startAngle = startDeg,
                sweepAngle = 52f,
                useCenter = false,
                topLeft = Offset(center.x - hubR * 0.72f, center.y - hubR * 0.72f),
                size = Size(hubR * 1.44f, hubR * 1.44f),
                style = Stroke(width = hubR * 0.22f, cap = StrokeCap.Butt),
            )
        }
        drawCircle(
            color = flangeLight.copy(alpha = 0.85f),
            radius = hubR,
            center = center,
            style = Stroke(width = 1.4.dp.toPx()),
        )

        // 3. Classic HEXAGONAL 6-tooth cassette drive hub center!
        val boreOuterR = hubR * 0.50f
        val boreInnerR = hubR * 0.31f
        val hexBorePath = Path().apply {
            for (i in 0 until 6) {
                val a = (i * 60.0) * PI / 180.0
                val px = center.x + (cos(a) * boreOuterR).toFloat()
                val py = center.y + (sin(a) * boreOuterR).toFloat()
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }
        drawPath(path = hexBorePath, color = Color(0xFF0E1115))
        drawPath(
            path = hexBorePath,
            color = flangeLight.copy(alpha = 0.75f),
            style = Stroke(width = 1.1.dp.toPx()),
        )

        // 6 inward rectangular/hexagonal drive spline teeth pointing cleanly into the spindle bore
        val toothColor = lerp(flangeLight, Color.White, 0.28f)
        for (i in 0 until 6) {
            val midAngle = (i * 60.0 + 30.0) * PI / 180.0
            val halfSpan = 0.145 // radians half-width of each tooth
            val toothPath = Path().apply {
                moveTo(
                    center.x + (cos(midAngle - halfSpan) * boreOuterR).toFloat(),
                    center.y + (sin(midAngle - halfSpan) * boreOuterR).toFloat(),
                )
                lineTo(
                    center.x + (cos(midAngle - halfSpan * 0.65) * boreInnerR).toFloat(),
                    center.y + (sin(midAngle - halfSpan * 0.65) * boreInnerR).toFloat(),
                )
                lineTo(
                    center.x + (cos(midAngle + halfSpan * 0.65) * boreInnerR).toFloat(),
                    center.y + (sin(midAngle + halfSpan * 0.65) * boreInnerR).toFloat(),
                )
                lineTo(
                    center.x + (cos(midAngle + halfSpan) * boreOuterR).toFloat(),
                    center.y + (sin(midAngle + halfSpan) * boreOuterR).toFloat(),
                )
                close()
            }
            drawPath(path = toothPath, color = toothColor)
        }
    }
}
