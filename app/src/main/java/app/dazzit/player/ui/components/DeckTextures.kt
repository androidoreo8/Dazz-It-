package app.dazzit.player.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.scale
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.rememberArtworkPalette
import kotlin.random.Random

// Small stationary relief maps. Each tile holds paired light and shadow so it can
// sit over any user-selected shell colour without replacing the underlying paint.
private fun relief(brushed: Boolean): ShaderBrush {
    val n = 192
    val rng = Random(if (brushed) 507 else 811)
    val noise = IntArray(n * n) { rng.nextInt(-18, 19) }
    val pixels = IntArray(n * n) { i ->
        val row = i / n * n
        fun sample(dx: Int) = noise[row + (i % n + n + dx) % n]
        val height = if (brushed) {
            // Directional milling marks, irregular along their length.
            (sample(0) + sample(1) + sample(2)) / 3 + noise[row] / 2 + noise[row + i % n / 16] / 3
        } else (sample(0) - noise[(i + n) % noise.size]) / 2
        if (height >= 0) (height shl 24) or 0xFFF9EE else (-height * 2 shl 24) or 0x060B14
    }
    val tile = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
    return ShaderBrush(BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
}

private val polymer by lazy { relief(false) }
private val satin by lazy { relief(true) }

// Normalized coordinates keep the brushes stable across resizing and moving hubs.
// Contact shading is confined to existing surfaces so no new silhouette is drawn.
internal class DeckLight(accent: Color) {
    val bounce = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.13f), 0.35f to Color.Transparent,
        0.71f to Color.Black.copy(alpha = 0.10f), 1f to accent.copy(alpha = 0.17f),
        start = Offset.Zero, end = Offset(1f, 1f),
    )
    val well = Brush.radialGradient(
        0f to Color.Transparent, 0.77f to Color.Transparent,
        0.96f to Color.Black.copy(alpha = 0.12f), 1f to Color.Black.copy(alpha = 0.34f),
        center = Offset(0.5f, 0.5f), radius = 0.52f,
    )
}

@Composable
internal fun rememberDeckLight(track: LibraryTrack?): DeckLight? {
    if (LocalDeepPerformanceMode.current) return null
    val accent = rememberArtworkPalette(track?.uri, track?.coverUrl, track?.id).vibrant
    return remember(accent) { DeckLight(accent) }
}

/** Soft light from the upper left on a moulded body: a broad highlight, a shaded lower part and a thin lit edge. */
internal fun Modifier.softBody(corner: Dp) = drawWithCache {
    val round = CornerRadius(minOf(corner.toPx(), size.minDimension / 2f))
    val light = Brush.radialGradient(
        listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
        center = Offset(size.width * 0.28f, size.height * 0.10f),
        radius = (size.maxDimension * 0.72f).coerceAtLeast(1f),
    )
    val shade = Brush.verticalGradient(0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.14f))
    val edge = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.22f), 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.22f),
    )
    val line = 1.dp.toPx()
    val inside = Size(size.width - line, size.height - line)
    val stroke = Stroke(line)
    onDrawBehind {
        drawRoundRect(light, cornerRadius = round)
        drawRoundRect(shade, cornerRadius = round)
        drawRoundRect(edge, Offset(line / 2f, line / 2f), inside, round, style = stroke)
    }
}

/** The lit upper left and shaded lower right edge of a record of [radius] px around [centre]. */
internal fun Modifier.recordEdge(centre: Offset? = null, radius: Float? = null) = drawWithCache {
    val c = centre ?: Offset(size.width / 2f, size.height / 2f)
    val line = 1.5.dp.toPx()
    val r = (radius ?: size.minDimension / 2f) - line / 2f
    val rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.24f), 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.30f),
        start = c - Offset(r, r) * 0.71f, end = c + Offset(r, r) * 0.71f,
    )
    val stroke = Stroke(line)
    onDrawWithContent {
        drawContent()
        if (r > 0f) drawCircle(rim, r, c, style = stroke)
    }
}

/** A faint pool of light on a deck that has no body. */
internal fun Modifier.deckPool() = drawWithCache {
    val centre = Offset(size.width * 0.42f, size.height * 0.40f)
    val reach = (size.minDimension * 0.62f).coerceAtLeast(1f)
    val pool = Brush.radialGradient(
        listOf(Color.White.copy(alpha = 0.06f), Color.Transparent), center = centre, radius = reach,
    )
    onDrawBehind { drawCircle(pool, reach, centre) }
}

internal fun Modifier.mouldedShell(light: DeckLight?) =
    if (light == null) this else drawBehind { deckGrain(light) }

private fun DrawScope.surfaceLight(light: DeckLight, recessed: Boolean) {
    if (size.minDimension <= 0f) return
    scale(size.width, size.height, pivot = Offset.Zero) {
        val unit = androidx.compose.ui.geometry.Size(1f, 1f)
        drawRect(light.bounce, size = unit)
        if (recessed) drawRect(light.well, size = unit)
    }
}

internal fun DrawScope.deckGrain(light: DeckLight?, brushed: Boolean = false, recessed: Boolean = false) {
    if (light == null) return
    surfaceLight(light, recessed)
    drawRect(if (brushed) satin else polymer)
}

// The shaders live in local pixel space. Moving the origin keeps the grooves
// registered to the hub without allocating new gradients as a reel winds.
internal enum class Pressing(val pitch: Float, val strength: Float) {
    VINYL(3.8f, 0.62f), OPTICAL(2.8f, 0.34f), OXIDE(3.3f, 0.82f), ALLOY(2.9f, 0.65f);

    val striations by lazy {
        val random = Random(91 + ordinal)
        val stops = IntArray(65) { i ->
            val light = i % 4 == 1
            val alpha = when (i % 4) {
                0 -> 0
                1 -> random.nextInt(14, 45)
                2 -> random.nextInt(20, 63)
                else -> random.nextInt(6, 22)
            }
            (alpha shl 24) or if (light) 0xFFF7EC else 0x030714
        }
        ShaderBrush(RadialGradient(0f, 0f, pitch * 16, stops, null, Shader.TileMode.REPEAT))
    }

    val reflection by lazy {
        val fan = when (this) {
            OPTICAL -> intArrayOf(0, 0x17415190, 0x383989FF, 0x4531F5CD, 0x52FFEEA8,
                0x3EFF805A, 0x2EC369DD, 0x117469E2, 0)
            OXIDE -> intArrayOf(0, 0x12090402, 0x26D8AB81, 0x45FFE4BB, 0x26D4AE87,
                0x1B886C51, 0x1A100908, 0x15060201, 0)
            else -> intArrayOf(0, 0x1C00030B, 0x1094A5BF, 0x39C6D5E5, 0x65FFFFFF,
                0x2DFFF5DA, 0x13838589, 0x20000005, 0)
        }
        val colors = fan + fan.drop(1).map { ((it ushr 24) * 2 / 3 shl 24) or (it and 0xFFFFFF) }
        ShaderBrush(SweepGradient(0f, 0f, colors, floatArrayOf(
            0f, .07f, .105f, .137f, .15f, .158f, .185f, .26f, .5f,
            .575f, .601f, .625f, .65f, .675f, .71f, .78f, 1f,
        )))
    }
}

internal fun DrawScope.pressedSurface(
    material: Pressing, center: Offset, inner: Float, outer: Float,
    opacity: Float = 1f, sheen: Float = 1f, light: DeckLight? = null,
) {
    if (outer <= inner || inner < 0f || opacity <= 0f) return
    val stroke = Stroke(outer - inner)
    val radius = (outer + inner) * 0.5f
    val gain = opacity.coerceIn(0f, 1f) * material.strength
    translate(center.x, center.y) {
        if (light != null) {
            val diameter = outer * 2f
            translate(-outer, -outer) {
                scale(diameter, diameter, pivot = Offset.Zero) {
                    val band = Stroke((outer - inner) / diameter)
                    val hub = Offset(0.5f, 0.5f)
                    drawCircle(light.well, radius / diameter, hub, alpha = gain, style = band)
                    if (sheen > 0f) drawCircle(light.bounce, radius / diameter, hub,
                        alpha = (gain * sheen).coerceAtMost(1f), style = band)
                }
            }
        }
        drawCircle(material.striations, radius, Offset.Zero, alpha = gain, style = stroke)
        if (sheen > 0f) drawCircle(material.reflection, radius, Offset.Zero,
            alpha = (gain * sheen).coerceAtMost(1f), style = stroke)
    }
}
