package app.dazzit.player.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.MiniplayerTransitionStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Major and minor artwork color tones sampled off-main-thread for the Paint Droplet Morph transition.
 */
data class PaintDropletPalette(
    val dominant: Color,
    val secondary: Color,
    val highlight: Color,
    val deep: Color,
) {
    companion object {
        fun fallback(primary: Color, secondary: Color, tertiary: Color): PaintDropletPalette =
            PaintDropletPalette(
                dominant = primary,
                secondary = secondary,
                highlight = lerp(tertiary, Color.White, 0.35f),
                deep = lerp(primary, Color.Black, 0.45f),
            )
    }
}

/**
 * Shared transition state driving the ~750ms Paint Droplet Morph:
 * 1. `0.00 .. 0.36`: Swirling multi-tone paint sphere launches from the miniplayer artwork along an arc
 *    to an apex above the target player artwork center.
 * 2. `0.36 .. 0.54`: Sphere stretches into a rain/water droplet and plunges vertically into the target center.
 * 3. `0.50 .. 1.00`: Droplet splashes and spreads radially **strictly behind** the deck's hardware overlays,
 *    filling the exact size and shape of the track artwork and revealing it cleanly.
 */
@Stable
class PaintDropletTransitionState {
    var isActive by mutableStateOf(false)
    var progress by mutableFloatStateOf(1f)
    var sourceBoundsInRoot by mutableStateOf<Rect?>(null)
    var targetBoundsInRoot by mutableStateOf<Rect?>(null)
    var palette by mutableStateOf(
        PaintDropletPalette(
            dominant = Color(0xFF6750A4),
            secondary = Color(0xFF00A896),
            highlight = Color(0xFFFFD166),
            deep = Color(0xFF1F1638),
        ),
    )
    var style by mutableStateOf(MiniplayerTransitionStyle.PAINT_DROPLET)

    fun isDropletRevealRunning(): Boolean =
        style == MiniplayerTransitionStyle.PAINT_DROPLET && isActive && progress < 0.995f
}

/**
 * Samples major & minor tones from a decoded artwork [ImageBitmap] on [Dispatchers.Default].
 * Uses pure Compose `readPixels` so it works safely on hardware/software bitmaps and JVM tests.
 */
suspend fun extractPaintDropletPaletteFromBitmap(
    bitmap: ImageBitmap?,
    fallbackPrimary: Color,
    fallbackSecondary: Color,
    fallbackTertiary: Color,
): PaintDropletPalette = withContext(Dispatchers.Default) {
    val fallback = PaintDropletPalette.fallback(fallbackPrimary, fallbackSecondary, fallbackTertiary)
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return@withContext fallback

    try {
        val w = bitmap.width
        val h = bitmap.height
        val stepX = max(1, w / 16)
        val stepY = max(1, h / 16)
        val sampleW = (w + stepX - 1) / stepX
        val sampleH = (h + stepY - 1) / stepY
        val pixelRow = IntArray(w)

        // 12 hue buckets (30 deg each) + achromatic accumulator
        val bucketWeight = FloatArray(12)
        val bucketR = FloatArray(12)
        val bucketG = FloatArray(12)
        val bucketB = FloatArray(12)
        val hsv = FloatArray(3)

        var totalR = 0f
        var totalG = 0f
        var totalB = 0f
        var totalCount = 0f
        var brightScore = -1f
        var brightColor = fallback.highlight.toArgb()

        var y = 0
        while (y < h) {
            bitmap.readPixels(pixelRow, startX = 0, startY = y, width = w, height = 1)
            var x = 0
            while (x < w) {
                val argb = pixelRow[x]
                val a = (argb ushr 24) and 0xFF
                if (a >= 96) {
                    val r = (argb ushr 16) and 0xFF
                    val g = (argb ushr 8) and 0xFF
                    val b = argb and 0xFF
                    AndroidColor.RGBToHSV(r, g, b, hsv)
                    val hue = hsv[0]
                    val sat = hsv[1]
                    val value = hsv[2]

                    totalR += r
                    totalG += g
                    totalB += b
                    totalCount += 1f

                    // Weight vivid, well-lit tones more heavily so major/minor accents pop cleanly.
                    val weight = (0.25f + sat * 1.4f) * (0.35f + value * 0.85f)
                    if (sat >= 0.14f && value >= 0.12f) {
                        val bin = ((hue / 30f).toInt()).coerceIn(0, 11)
                        bucketWeight[bin] += weight
                        bucketR[bin] += r * weight
                        bucketG[bin] += g * weight
                        bucketB[bin] += b * weight
                    }
                    val hlScore = value * 0.7f + sat * 0.3f
                    if (hlScore > brightScore && value > 0.45f) {
                        brightScore = hlScore
                        brightColor = argb
                    }
                }
                x += stepX
            }
            y += stepY
        }

        if (totalCount < 1f) return@withContext fallback

        var primaryBin = -1
        var primaryBest = 0f
        for (i in 0 until 12) {
            if (bucketWeight[i] > primaryBest) {
                primaryBest = bucketWeight[i]
                primaryBin = i
            }
        }

        val dominant = if (primaryBin >= 0 && primaryBest > 0f) {
            Color(
                red = (bucketR[primaryBin] / primaryBest / 255f).coerceIn(0f, 1f),
                green = (bucketG[primaryBin] / primaryBest / 255f).coerceIn(0f, 1f),
                blue = (bucketB[primaryBin] / primaryBest / 255f).coerceIn(0f, 1f),
            )
        } else {
            Color(
                red = (totalR / totalCount / 255f).coerceIn(0f, 1f),
                green = (totalG / totalCount / 255f).coerceIn(0f, 1f),
                blue = (totalB / totalCount / 255f).coerceIn(0f, 1f),
            )
        }

        // Pick a minor tone at least 2 hue buckets (60 deg) away for rich multi-tone swirl.
        var secondaryBin = -1
        var secondaryBest = 0f
        for (i in 0 until 12) {
            if (primaryBin >= 0) {
                val circularDist = min(abs(i - primaryBin), 12 - abs(i - primaryBin))
                if (circularDist < 2) continue
            }
            if (bucketWeight[i] > secondaryBest) {
                secondaryBest = bucketWeight[i]
                secondaryBin = i
            }
        }

        val secondary = if (secondaryBin >= 0 && secondaryBest > 0f) {
            Color(
                red = (bucketR[secondaryBin] / secondaryBest / 255f).coerceIn(0f, 1f),
                green = (bucketG[secondaryBin] / secondaryBest / 255f).coerceIn(0f, 1f),
                blue = (bucketB[secondaryBin] / secondaryBest / 255f).coerceIn(0f, 1f),
            )
        } else {
            lerp(dominant, fallbackSecondary, 0.55f)
        }

        val highlight = lerp(Color(brightColor), Color.White, 0.25f)
        val deep = lerp(dominant, Color.Black, 0.48f)

        PaintDropletPalette(
            dominant = dominant,
            secondary = secondary,
            highlight = highlight,
            deep = deep,
        )
    } catch (_: Throwable) {
        fallback
    }
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Full-screen non-interactive overlay drawn during phases 1 & 2 (`progress in 0.0..0.56`)
 * of the Paint Droplet Morph:
 * - Phase 1 (`0.00..0.36`): Swirling multi-tone paint ball arcs from the miniplayer artwork
 *   to an apex directly above the player artwork center.
 * - Phase 2 (`0.36..0.55`): Stretches into a rain/water droplet and falls cleanly into the target center.
 *
 * Uses zero pointer modifiers so touches pass directly through to the UI.
 */
@Composable
fun PaintDropletFlightOverlay(
    state: PaintDropletTransitionState,
    modifier: Modifier = Modifier,
) {
    val p = state.progress
    if (!state.isDropletRevealRunning() || p >= 0.58f) return

    val palette = state.palette
    val sourceRect = state.sourceBoundsInRoot
    val targetRect = state.targetBoundsInRoot

    Canvas(modifier = modifier.fillMaxSize()) {
        val startCenter = sourceRect?.center ?: Offset(size.width * 0.14f, size.height * 0.84f)
        val endCenter = targetRect?.center ?: Offset(size.width * 0.50f, size.height * 0.40f)
        val dropHeight = min(size.height * 0.16f, max(64.dp.toPx(), (targetRect?.height ?: 200f) * 0.42f))
        val apexPoint = Offset(endCenter.x, (endCenter.y - dropHeight).coerceAtLeast(36.dp.toPx()))

        val baseRadius = ((sourceRect?.minDimension ?: 44.dp.toPx()) * 0.56f).coerceIn(18.dp.toPx(), 34.dp.toPx())

        if (p < 0.36f) {
            // Phase 1: Curved Bézier arc launch as a swirling paint ball of major + minor tones
            val t = smoothstep(0f, 0.36f, p)
            val ctrl = Offset(
                x = (startCenter.x + apexPoint.x) * 0.5f + (if (startCenter.x < apexPoint.x) -size.width * 0.08f else size.width * 0.08f),
                y = min(startCenter.y, apexPoint.y) - size.height * 0.06f,
            )
            val oneMinusT = 1f - t
            val cx = oneMinusT * oneMinusT * startCenter.x + 2f * oneMinusT * t * ctrl.x + t * t * apexPoint.x
            val cy = oneMinusT * oneMinusT * startCenter.y + 2f * oneMinusT * t * ctrl.y + t * t * apexPoint.y
            val center = Offset(cx, cy)

            // Trailing micro paint beads along the arc
            for (trailIdx in 1..4) {
                val tt = (t - trailIdx * 0.055f).coerceAtLeast(0f)
                if (tt > 0.01f) {
                    val omt = 1f - tt
                    val tx = omt * omt * startCenter.x + 2f * omt * tt * ctrl.x + tt * tt * apexPoint.x
                    val ty = omt * omt * startCenter.y + 2f * omt * tt * ctrl.y + tt * tt * apexPoint.y
                    val trailR = baseRadius * (0.46f - trailIdx * 0.085f)
                    val trailColor = if (trailIdx % 2 == 0) palette.secondary else palette.dominant
                    drawCircle(
                        color = trailColor.copy(alpha = (0.42f - trailIdx * 0.08f).coerceAtLeast(0.05f) * (1f - t * 0.25f)),
                        radius = trailR.coerceAtLeast(2f),
                        center = Offset(tx, ty),
                    )
                }
            }

            // Swirling multi-tone organic paint sphere
            val sphereRadius = baseRadius * (0.86f + 0.24f * sin(t * PI.toFloat()))
            val swirlAngle = t * 5.2f
            val organicPath = Path()
            val segments = 32
            for (i in 0..segments) {
                val theta = (i.toFloat() / segments) * (2f * PI.toFloat())
                val wobble = 1f + 0.07f * sin(theta * 3f + swirlAngle) + 0.04f * cos(theta * 5f - swirlAngle * 1.3f)
                val r = sphereRadius * wobble
                val px = center.x + cos(theta) * r
                val py = center.y + sin(theta) * r
                if (i == 0) organicPath.moveTo(px, py) else organicPath.lineTo(px, py)
            }
            organicPath.close()

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.dominant.copy(alpha = 0.34f), Color.Transparent),
                    center = center,
                    radius = sphereRadius * 1.9f,
                ),
                radius = sphereRadius * 1.9f,
                center = center,
            )

            // Primary paint sphere fill
            drawPath(
                path = organicPath,
                brush = Brush.radialGradient(
                    colors = listOf(palette.highlight, palette.dominant, palette.deep),
                    center = Offset(center.x - sphereRadius * 0.28f, center.y - sphereRadius * 0.28f),
                    radius = sphereRadius * 1.35f,
                ),
            )

            // Swirling minor-tone paint ribbons orbiting inside the ball
            val swirlOffsetA = Offset(
                center.x + cos(swirlAngle) * sphereRadius * 0.34f,
                center.y + sin(swirlAngle) * sphereRadius * 0.34f,
            )
            val swirlOffsetB = Offset(
                center.x + cos(swirlAngle + 2.4f) * sphereRadius * 0.30f,
                center.y + sin(swirlAngle + 2.4f) * sphereRadius * 0.30f,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.secondary.copy(alpha = 0.90f), Color.Transparent),
                    center = swirlOffsetA,
                    radius = sphereRadius * 0.68f,
                ),
                radius = sphereRadius * 0.68f,
                center = swirlOffsetA,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.highlight.copy(alpha = 0.72f), Color.Transparent),
                    center = swirlOffsetB,
                    radius = sphereRadius * 0.48f,
                ),
                radius = sphereRadius * 0.48f,
                center = swirlOffsetB,
            )
            // Specular glossy paint highlight
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = sphereRadius * 0.18f,
                center = Offset(center.x - sphereRadius * 0.32f, center.y - sphereRadius * 0.34f),
            )
        } else {
            // Phase 2: Teardrop / raindrop vertical fall into target artwork center
            val fallRaw = ((p - 0.36f) / 0.19f).coerceIn(0f, 1f)
            // Gravity acceleration (ease-in)
            val fallEased = fallRaw * fallRaw
            val impactFade = (1f - smoothstep(0.51f, 0.58f, p)).coerceIn(0f, 1f)
            val dropY = apexPoint.y + (endCenter.y - apexPoint.y) * fallEased
            val dropX = endCenter.x

            val stretch = 1f + 0.75f * sin(fallRaw * PI.toFloat()).coerceAtLeast(0f)
            val dropRadius = baseRadius * (0.94f - 0.16f * fallRaw)
            val tipY = dropY - dropRadius * (1.55f * stretch)
            val bulbY = dropY + dropRadius * 0.38f

            val dropletPath = Path().apply {
                moveTo(dropX, tipY)
                cubicTo(
                    dropX + dropRadius * 0.42f, dropY - dropRadius * 0.45f,
                    dropX + dropRadius * 1.12f, dropY + dropRadius * 0.10f,
                    dropX, bulbY + dropRadius * 0.72f,
                )
                cubicTo(
                    dropX - dropRadius * 1.12f, dropY + dropRadius * 0.10f,
                    dropX - dropRadius * 0.42f, dropY - dropRadius * 0.45f,
                    dropX, tipY,
                )
                close()
            }

            drawPath(
                path = dropletPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        palette.highlight.copy(alpha = 0.92f * impactFade),
                        palette.secondary.copy(alpha = 0.95f * impactFade),
                        palette.dominant.copy(alpha = 0.98f * impactFade),
                        palette.deep.copy(alpha = 0.95f * impactFade),
                    ),
                    startY = tipY,
                    endY = bulbY + dropRadius * 0.72f,
                ),
            )
            // Wet droplet sheen highlight along left curve
            drawCircle(
                color = Color.White.copy(alpha = 0.52f * impactFade),
                radius = dropRadius * 0.22f,
                center = Offset(dropX - dropRadius * 0.26f, dropY + dropRadius * 0.08f),
            )
        }
    }
}

/**
 * Container rendered **inside the artwork slot, strictly behind hardware overlays** (CD hub ring,
 * CD smoked lid/glass, Vinyl spindle/tonearm, Cassette window/shell).
 *
 * When the Paint Droplet Morph is active:
 * - `progress < 0.48`: keeps the artwork hidden until the falling droplet lands.
 * - `0.48 .. 1.00`: spreads a swirling radial splash of the artwork's major/minor paint tones
 *   clipped to the artwork's exact shape & size (`CircleShape` or `RoundedCornerShape`), then
 *   cleanly crossfades into the crisp track artwork at its configured [artworkAlpha].
 */
@Composable
fun PaintDropletArtworkSplashReveal(
    transitionState: PaintDropletTransitionState?,
    isCircular: Boolean,
    cornerRadius: Dp = 8.dp,
    artworkAlpha: Float = 1f,
    modifier: Modifier = Modifier,
    artworkContent: @Composable BoxScope.() -> Unit,
) {
    val clampedArtworkAlpha = artworkAlpha.coerceIn(0.10f, 1.0f)
    val running = transitionState?.isDropletRevealRunning() == true
    val p = transitionState?.progress ?: 1f
    val clipShape = if (isCircular) CircleShape else RoundedCornerShape(cornerRadius)

    val artworkRevealAlpha = if (!running) {
        clampedArtworkAlpha
    } else {
        smoothstep(0.58f, 0.94f, p) * clampedArtworkAlpha
    }

    Box(
        modifier = modifier.clip(clipShape),
    ) {
        // Underlying track artwork with per-UI translucency and splash-coordinated reveal
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = artworkRevealAlpha },
            content = artworkContent,
        )

        // Behind-layer paint droplet impact & radial liquid spread (strictly inside the artwork shape!)
        if (running && p >= 0.46f) {
            val palette = transitionState!!.palette
            val splashT = smoothstep(0.48f, 0.88f, p)
            val veilFade = (1f - smoothstep(0.70f, 0.99f, p)).coerceIn(0f, 1f)
            val rippleT = ((p - 0.48f) / 0.34f).coerceIn(0f, 1f)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val maxR = hypot(size.width * 0.5f, size.height * 0.5f) * 1.18f
                val spreadR = maxR * (0.04f + 0.96f * splashT)

                // Organic paint splash polygon with fluid harmonic lobes expanding radially
                val lobeAmp = (1f - splashT) * 0.18f
                val splashPath = Path()
                val steps = 48
                for (i in 0..steps) {
                    val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
                    val harmonic = 1f + lobeAmp * (
                        sin(theta * 5f + splashT * 3.1f) * 0.65f +
                            cos(theta * 8f - splashT * 2.2f) * 0.35f
                        )
                    val r = spreadR * harmonic
                    val px = center.x + cos(theta) * r
                    val py = center.y + sin(theta) * r
                    if (i == 0) splashPath.moveTo(px, py) else splashPath.lineTo(px, py)
                }
                splashPath.close()

                val effectiveVeilAlpha = (veilFade * clampedArtworkAlpha.coerceAtLeast(0.45f)).coerceIn(0f, 1f)

                // Primary expanding paint pool
                drawPath(
                    path = splashPath,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.highlight.copy(alpha = 0.88f * effectiveVeilAlpha),
                            palette.dominant.copy(alpha = 0.96f * effectiveVeilAlpha),
                            palette.secondary.copy(alpha = 0.92f * effectiveVeilAlpha),
                            palette.deep.copy(alpha = 0.88f * effectiveVeilAlpha),
                        ),
                        center = center,
                        radius = spreadR.coerceAtLeast(1f),
                    ),
                )

                // Secondary marbled paint swirl crest
                if (effectiveVeilAlpha > 0.04f) {
                    val swirlR = spreadR * 0.72f
                    val swirlOffset = Offset(
                        center.x + cos(splashT * 2.8f) * spreadR * 0.14f,
                        center.y + sin(splashT * 2.8f) * spreadR * 0.14f,
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                palette.secondary.copy(alpha = 0.70f * effectiveVeilAlpha),
                                Color.Transparent,
                            ),
                            center = swirlOffset,
                            radius = swirlR.coerceAtLeast(1f),
                        ),
                        radius = swirlR.coerceAtLeast(1f),
                        center = swirlOffset,
                    )
                }

                // Water-drop impact shockwave ring
                if (rippleT in 0.02f..0.98f) {
                    val ringAlpha = (1f - rippleT) * 0.65f * clampedArtworkAlpha.coerceAtLeast(0.5f)
                    drawCircle(
                        color = palette.highlight.copy(alpha = ringAlpha),
                        radius = (maxR * (0.08f + 0.88f * rippleT)).coerceAtLeast(1f),
                        center = center,
                        style = Stroke(width = (3.5.dp.toPx() * (1f - rippleT * 0.6f)).coerceAtLeast(1f)),
                    )
                }
            }
        }
    }
}
