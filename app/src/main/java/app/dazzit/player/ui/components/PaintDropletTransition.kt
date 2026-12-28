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
import androidx.compose.ui.draw.drawWithContent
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
import app.dazzit.player.data.PlayerUiStyle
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
    var playerUiStyle by mutableStateOf(PlayerUiStyle.DEFAULT)
    var targetDiscAngleDeg by mutableFloatStateOf(0f)

    fun isDropletRevealRunning(): Boolean =
        style == MiniplayerTransitionStyle.PAINT_DROPLET && isActive && progress < 0.995f
}

/**
 * Returns true for rotary disc Player UIs (Vinyl, CD Player, CD Tray) that perform a
 * synchronized Rotate + Morph transition into the spinning disc.
 */
fun PlayerUiStyle.usesRotaryDiscMorph(): Boolean = when (this) {
    PlayerUiStyle.VINYL,
    PlayerUiStyle.CD_PLAYER,
    PlayerUiStyle.CD_TRAY,
    -> true
    PlayerUiStyle.DEFAULT,
    PlayerUiStyle.COVERFLOW,
    PlayerUiStyle.CASSETTE,
    PlayerUiStyle.DAZU_OSU,
    PlayerUiStyle.DAZHU_GD,
    PlayerUiStyle.APPLE_MUSIC,
    PlayerUiStyle.SPECTRUM,
    -> false
}

/**
 * Computes the simultaneous rotation angle (in degrees) applied during a miniplayer-to-player
 * Rotate + Morph transition for Vinyl / CD Player / CD Tray so the artwork spins smoothly into
 * exact rotational phase lock with [targetDiscAngleDeg] at `progress = 1f`.
 */
fun computeMorphDiscRotationDeg(
    playerUiStyle: PlayerUiStyle,
    progress: Float,
    targetDiscAngleDeg: Float,
): Float {
    if (!playerUiStyle.usesRotaryDiscMorph()) return 0f
    val p = progress.coerceIn(0f, 1f)
    val eased = p * p * (3f - 2f * p)
    val normalizedTarget = ((targetDiscAngleDeg % 360f) + 360f) % 360f
    return normalizedTarget * eased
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
 * Full-screen non-interactive overlay drawn during phases 1 & 2 (`progress in 0.0..0.62`)
 * of the Paint Droplet Morph:
 * - Phase 1 (`0.00..0.40`): Large swirling multi-tone paint ball arcs from the miniplayer artwork
 *   to an apex directly above the player artwork center with 6 decaying motion trailing frames.
 * - Phase 2 (`0.40..0.60`): Stretches into a luminous rain/water droplet and plunges cleanly into
 *   the target artwork center with 6 vertical motion trailing frames before triggering the radial splash.
 *
 * Uses zero pointer modifiers so touches pass directly through to the UI.
 */
@Composable
fun PaintDropletFlightOverlay(
    state: PaintDropletTransitionState,
    modifier: Modifier = Modifier,
) {
    if (!state.isActive) return

    val palette = state.palette
    val sourceRect = state.sourceBoundsInRoot
    val targetRect = state.targetBoundsInRoot

    Canvas(modifier = modifier.fillMaxSize()) {
        val p = state.progress
        if (p >= 0.62f) return@Canvas
        val startCenter = sourceRect?.center ?: Offset(size.width * 0.14f, size.height * 0.84f)
        val endCenter = targetRect?.center ?: Offset(size.width * 0.50f, size.height * 0.38f)
        val dropHeight = min(size.height * 0.20f, max(84.dp.toPx(), (targetRect?.height ?: 240f) * 0.46f))
        val apexPoint = Offset(endCenter.x, (endCenter.y - dropHeight).coerceAtLeast(48.dp.toPx()))

        // Larger, easier-to-track paint sphere & raindrop radius
        val baseRadius = ((sourceRect?.minDimension ?: 52.dp.toPx()) * 0.72f)
            .coerceIn(24.dp.toPx(), 44.dp.toPx())

        val ctrl = Offset(
            x = (startCenter.x + apexPoint.x) * 0.5f +
                (if (startCenter.x < apexPoint.x) -size.width * 0.10f else size.width * 0.10f),
            y = min(startCenter.y, apexPoint.y) - size.height * 0.08f,
        )

        fun evalArcCenter(u: Float): Offset {
            val t = smoothstep(0f, 1f, u.coerceIn(0f, 1f))
            val omt = 1f - t
            return Offset(
                x = omt * omt * startCenter.x + 2f * omt * t * ctrl.x + t * t * apexPoint.x,
                y = omt * omt * startCenter.y + 2f * omt * t * ctrl.y + t * t * apexPoint.y,
            )
        }

        if (p < 0.40f) {
            // Phase 1: Curved Bézier arc launch as a swirling paint sphere with 6 decaying trailing frames
            val arcU = (p / 0.40f).coerceIn(0f, 1f)
            val center = evalArcCenter(arcU)
            val sphereRadius = baseRadius * (0.92f + 0.26f * sin(arcU * PI.toFloat()))
            val swirlAngle = arcU * 5.6f

            // 6 smooth decaying motion trailing frames (afterimage spheres + chromatic paint wake)
            for (trailIdx in 6 downTo 1) {
                val trailU = (arcU - trailIdx * 0.048f).coerceAtLeast(0f)
                if (trailU > 0.005f) {
                    val trailCenter = evalArcCenter(trailU)
                    val decay = (1f - trailIdx / 7.2f).coerceIn(0.08f, 0.85f)
                    val trailRadius = sphereRadius * (0.94f - trailIdx * 0.105f).coerceAtLeast(0.24f)
                    val trailPrimary = if (trailIdx % 2 == 0) palette.secondary else palette.dominant
                    val trailAccent = if (trailIdx % 2 == 0) palette.highlight else palette.secondary
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                trailAccent.copy(alpha = 0.52f * decay * decay),
                                trailPrimary.copy(alpha = 0.42f * decay * decay),
                                Color.Transparent,
                            ),
                            center = trailCenter,
                            radius = trailRadius * 1.45f,
                        ),
                        radius = trailRadius * 1.45f,
                        center = trailCenter,
                    )
                    drawCircle(
                        color = trailPrimary.copy(alpha = 0.56f * decay * decay),
                        radius = trailRadius * 0.78f,
                        center = trailCenter,
                    )
                }
            }

            // Swirling multi-tone organic paint sphere
            val organicPath = Path()
            val segments = 36
            for (i in 0..segments) {
                val theta = (i.toFloat() / segments) * (2f * PI.toFloat())
                val wobble = 1f + 0.075f * sin(theta * 3f + swirlAngle) + 0.042f * cos(theta * 5f - swirlAngle * 1.3f)
                val r = sphereRadius * wobble
                val px = center.x + cos(theta) * r
                val py = center.y + sin(theta) * r
                if (i == 0) organicPath.moveTo(px, py) else organicPath.lineTo(px, py)
            }
            organicPath.close()

            // Luminous outer halo so the moving sphere stands out crisply against both light and dark UIs
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.dominant.copy(alpha = 0.42f), Color.Transparent),
                    center = center,
                    radius = sphereRadius * 2.1f,
                ),
                radius = sphereRadius * 2.1f,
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

            // Swirling minor-tone paint ribbons orbiting inside the sphere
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
                    colors = listOf(palette.secondary.copy(alpha = 0.92f), Color.Transparent),
                    center = swirlOffsetA,
                    radius = sphereRadius * 0.70f,
                ),
                radius = sphereRadius * 0.70f,
                center = swirlOffsetA,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.highlight.copy(alpha = 0.78f), Color.Transparent),
                    center = swirlOffsetB,
                    radius = sphereRadius * 0.50f,
                ),
                radius = sphereRadius * 0.50f,
                center = swirlOffsetB,
            )
            // Crisp specular glossy paint highlight
            drawCircle(
                color = Color.White.copy(alpha = 0.68f),
                radius = sphereRadius * 0.20f,
                center = Offset(center.x - sphereRadius * 0.32f, center.y - sphereRadius * 0.34f),
            )
        } else {
            // Phase 2: Teardrop / raindrop vertical fall directly into target artwork center with 6 trailing frames
            val fallRaw = ((p - 0.40f) / 0.20f).coerceIn(0f, 1f)
            val fallEased = fallRaw * fallRaw
            val impactFade = (1f - smoothstep(0.54f, 0.62f, p)).coerceIn(0f, 1f)
            val dropY = apexPoint.y + (endCenter.y - apexPoint.y) * fallEased
            val dropX = endCenter.x

            val stretch = 1f + 0.78f * sin(fallRaw * PI.toFloat()).coerceAtLeast(0f)
            val dropRadius = baseRadius * (1.02f - 0.14f * fallRaw)

            // 6 vertical trailing afterimage frames seamlessly bridging the apex turn & plunge
            for (trailIdx in 6 downTo 1) {
                val trailP = p - trailIdx * 0.018f
                val decay = (1f - trailIdx / 7.2f).coerceIn(0.08f, 0.85f) * impactFade
                if (decay <= 0.02f) continue
                val trailPos = if (trailP < 0.40f) {
                    evalArcCenter((trailP / 0.40f).coerceIn(0f, 1f))
                } else {
                    val tf = ((trailP - 0.40f) / 0.20f).coerceIn(0f, 1f)
                    Offset(dropX, apexPoint.y + (endCenter.y - apexPoint.y) * (tf * tf))
                }
                val trailR = dropRadius * (0.90f - trailIdx * 0.11f).coerceAtLeast(0.24f)
                val trailTint = if (trailIdx % 2 == 0) palette.secondary else palette.dominant
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.highlight.copy(alpha = 0.48f * decay),
                            trailTint.copy(alpha = 0.42f * decay),
                            Color.Transparent,
                        ),
                        center = trailPos,
                        radius = trailR * 1.45f,
                    ),
                    radius = trailR * 1.45f,
                    center = trailPos,
                )
            }

            val tipY = dropY - dropRadius * (1.58f * stretch)
            val bulbY = dropY + dropRadius * 0.38f

            // Ambient drop aura for unmistakable visibility
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.dominant.copy(alpha = 0.36f * impactFade), Color.Transparent),
                    center = Offset(dropX, dropY),
                    radius = dropRadius * 2.0f,
                ),
                radius = dropRadius * 2.0f,
                center = Offset(dropX, dropY),
            )

            val dropletPath = Path().apply {
                moveTo(dropX, tipY)
                cubicTo(
                    dropX + dropRadius * 0.44f, dropY - dropRadius * 0.45f,
                    dropX + dropRadius * 1.15f, dropY + dropRadius * 0.10f,
                    dropX, bulbY + dropRadius * 0.74f,
                )
                cubicTo(
                    dropX - dropRadius * 1.15f, dropY + dropRadius * 0.10f,
                    dropX - dropRadius * 0.44f, dropY - dropRadius * 0.45f,
                    dropX, tipY,
                )
                close()
            }

            drawPath(
                path = dropletPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        palette.highlight.copy(alpha = 0.94f * impactFade),
                        palette.secondary.copy(alpha = 0.96f * impactFade),
                        palette.dominant.copy(alpha = 0.98f * impactFade),
                        palette.deep.copy(alpha = 0.95f * impactFade),
                    ),
                    startY = tipY,
                    endY = bulbY + dropRadius * 0.74f,
                ),
            )
            // Wet droplet sheen highlight along left curve
            drawCircle(
                color = Color.White.copy(alpha = 0.64f * impactFade),
                radius = dropRadius * 0.24f,
                center = Offset(dropX - dropRadius * 0.26f, dropY + dropRadius * 0.08f),
            )
        }
    }
}

/** The falling bead reaches its destination at 0.60. Reveal actual pixels from that point. */
internal fun dropletSpread(progress: Float): Float = smoothstep(0.60f, 0.99f, progress)

internal fun Modifier.dropletMask(state: PaintDropletTransitionState?, fullStage: Boolean = false): Modifier {
    if (state == null || !state.isActive) return this
    return graphicsLayer {
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
    }.drawWithContent {
        val spread = dropletSpread(state.progress)
        if (spread <= 0f) return@drawWithContent
        drawContent()
        if (spread >= 1f) return@drawWithContent
        val origin = if (fullStage) state.targetBoundsInRoot?.center ?: Offset(size.width * 0.5f, size.height * 0.38f)
            else center
        val reach = hypot(max(origin.x, size.width - origin.x), max(origin.y, size.height - origin.y))
        val radius = (reach * spread * 1.22f).coerceAtLeast(1f)
        drawRect(
            brush = Brush.radialGradient(
                0f to Color.White, 0.82f to Color.White, 1f to Color.Transparent,
                center = origin, radius = radius,
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }
}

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
    val clipShape = if (isCircular) CircleShape else RoundedCornerShape(cornerRadius)
    Box(modifier = modifier.clip(clipShape).dropletMask(transitionState)) {
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = clampedArtworkAlpha
                if (transitionState?.isActive == true && transitionState.playerUiStyle.usesRotaryDiscMorph()) {
                    rotationZ = -180f * (1f - dropletSpread(transitionState.progress))
                }
            },
            content = artworkContent,
        )
    }
}
