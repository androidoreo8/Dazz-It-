package app.dazzit.player.ui.hig

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.WoodGrain
import app.dazzit.player.data.WoodPaletteArgb
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** The colours a surface finish is mixed from. Shared by the app chrome and the home screen widgets. */
@Immutable
internal data class FinishColors(
    val isDark: Boolean,
    val surface: Color,
    val onSurface: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val accent: Color,
    val tertiary: Color,
    val wood: WoodPaletteArgb,
)

internal fun finishTint(finish: SurfaceFinish, colors: FinishColors, tintAlpha: Float): Color {
    return when (finish) {
        SurfaceFinish.TONAL -> colors.surfaceContainerHigh
        SurfaceFinish.MATTE -> colors.surfaceContainer
        SurfaceFinish.TRANSLUCENT -> colors.surface.copy(alpha = tintAlpha)
        SurfaceFinish.WOOD -> Color(colors.wood.base)
        SurfaceFinish.ANODIZED -> lerp(
            lerp(colors.surface, colors.onSurface, if (colors.isDark) 0.11f else 0.08f),
            colors.accent,
            0.04f,
        )
        SurfaceFinish.CARBON -> lerp(
            colors.surface,
            if (colors.isDark) Color(0xFF101216) else Color(0xFF2B2F36),
            0.72f,
        )
        SurfaceFinish.BRUSHED -> lerp(colors.surface, colors.onSurface, 0.09f).copy(alpha = tintAlpha)
        SurfaceFinish.Y2K -> lerp(colors.surface, colors.accent, 0.22f).copy(alpha = tintAlpha)
        SurfaceFinish.ACRYLIC -> lerp(colors.surface, colors.accent, 0.08f).copy(alpha = tintAlpha)
        SurfaceFinish.FROST -> colors.surface.copy(alpha = tintAlpha)
        SurfaceFinish.PRISM -> lerp(colors.surface, colors.accent, 0.09f).copy(alpha = tintAlpha)
        SurfaceFinish.LIQUID -> colors.surface.copy(alpha = tintAlpha)
    }
}

internal fun finishRim(finish: SurfaceFinish, colors: FinishColors, topAlpha: Float, bottomAlpha: Float): Brush {
    return when (finish) {
        SurfaceFinish.PRISM -> Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.50f),
            0.30f to colors.accent.copy(alpha = 0.34f),
            0.68f to colors.tertiary.copy(alpha = 0.32f),
            1f to Color.White.copy(alpha = 0.24f),
        )
        SurfaceFinish.FROST -> Brush.linearGradient(
            0f to Color.White.copy(alpha = if (colors.isDark) 0.20f else 0.48f),
            0.5f to Color.White.copy(alpha = 0.06f),
            1f to Color.Black.copy(alpha = if (colors.isDark) 0.18f else 0.08f),
        )
        SurfaceFinish.Y2K -> Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.62f),
            0.45f to colors.accent.copy(alpha = 0.28f),
            1f to Color.White.copy(alpha = 0.24f),
        )
        SurfaceFinish.BRUSHED -> Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (colors.isDark) 0.32f else 0.62f),
            0.5f to Color.White.copy(alpha = 0.08f),
            1f to Color.Black.copy(alpha = 0.34f),
        )
        SurfaceFinish.ANODIZED -> Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (colors.isDark) 0.28f else 0.56f),
            0.28f to Color.White.copy(alpha = 0.08f),
            1f to Color.Black.copy(alpha = 0.40f),
        )
        SurfaceFinish.CARBON -> Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.26f),
            0.45f to Color.White.copy(alpha = 0.05f),
            1f to colors.accent.copy(alpha = 0.22f),
        )
        SurfaceFinish.WOOD -> Brush.verticalGradient(
            0f to Color(colors.wood.sheen).copy(alpha = 0.68f),
            0.5f to Color(colors.wood.base).copy(alpha = 0.30f),
            1f to Color(colors.wood.grain).copy(alpha = 0.85f),
        )
        else -> Brush.linearGradient(
            0f to Color.White.copy(alpha = topAlpha),
            0.35f to Color.White.copy(alpha = topAlpha * 0.28f),
            0.75f to Color.Black.copy(alpha = bottomAlpha * 0.45f),
            1f to Color.White.copy(alpha = bottomAlpha),
        )
    }
}

/** Grain, weave, brushing and wash of a finish, prepared once for a size. [simple] keeps large overlays plain. */
internal class FinishTexture(
    private val finish: SurfaceFinish,
    private val colors: FinishColors,
    woodGrain: WoodGrain,
    size: Size,
    density: Float,
    sheenAlpha: Float,
    simple: Boolean,
) {
    private val w = size.width.coerceAtLeast(1f)
    private val h = size.height.coerceAtLeast(1f)
    private val accent = colors.accent
    private val white = Color.White

    private val wash = when (finish) {
        SurfaceFinish.Y2K -> Brush.verticalGradient(
            0f to white.copy(alpha = 0.34f),
            0.47f to white.copy(alpha = 0.10f),
            0.50f to Color.Black.copy(alpha = 0.18f),
            0.86f to accent.copy(alpha = 0.14f),
            1f to accent.copy(alpha = 0.26f),
        )
        SurfaceFinish.PRISM -> Brush.linearGradient(
            0f to accent.copy(alpha = 0.24f),
            0.35f to Color.Transparent,
            0.65f to white.copy(alpha = 0.07f),
            1f to colors.tertiary.copy(alpha = 0.24f),
        )
        SurfaceFinish.FROST -> Brush.linearGradient(
            0f to white.copy(alpha = if (colors.isDark) 0.09f else 0.24f),
            0.5f to white.copy(alpha = 0.02f),
            1f to Color.Black.copy(alpha = if (colors.isDark) 0.08f else 0.03f),
        )
        SurfaceFinish.BRUSHED -> Brush.horizontalGradient(
            0f to Color.Black.copy(alpha = 0.08f),
            0.22f to white.copy(alpha = 0.14f),
            0.48f to Color.Transparent,
            0.76f to white.copy(alpha = 0.10f),
            1f to Color.Black.copy(alpha = 0.10f),
        )
        SurfaceFinish.ANODIZED -> Brush.linearGradient(
            0f to white.copy(alpha = if (colors.isDark) 0.08f else 0.22f),
            0.45f to Color.Transparent,
            1f to Color.Black.copy(alpha = if (colors.isDark) 0.16f else 0.08f),
        )
        SurfaceFinish.CARBON -> Brush.verticalGradient(
            0f to white.copy(alpha = 0.14f),
            0.32f to Color.Transparent,
            0.72f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.30f),
        )
        SurfaceFinish.WOOD -> {
            val cSheen = Color(colors.wood.sheen)
            val cGrain = Color(colors.wood.grain)
            if (woodGrain.vertical) {
                Brush.horizontalGradient(
                    0f to cSheen.copy(alpha = 0.22f),
                    0.38f to Color.Transparent,
                    0.78f to cGrain.copy(alpha = 0.16f),
                    1f to cGrain.copy(alpha = 0.28f),
                )
            } else {
                Brush.verticalGradient(
                    0f to cSheen.copy(alpha = 0.24f),
                    0.36f to Color.Transparent,
                    0.80f to cGrain.copy(alpha = 0.16f),
                    1f to cGrain.copy(alpha = 0.28f),
                )
            }
        }
        else -> Brush.verticalGradient(
            0f to white.copy(alpha = sheenAlpha),
            0.38f to Color.Transparent,
            1f to accent.copy(alpha = 0.08f),
        )
    }

    private val drawLens = !simple && finish == SurfaceFinish.PRISM
    private val lens = if (drawLens) {
        Brush.radialGradient(
            0f to white.copy(alpha = 0.20f),
            0.45f to white.copy(alpha = 0.08f),
            1f to Color.Transparent,
            center = Offset.Zero,
            radius = h * 1.15f,
        )
    } else null
    // Cached tiled grain / bead-blast shader (1 GPU quad instead of per-frame drawPoints FloatArray churn).
    private val grainBrush = when {
        finish == SurfaceFinish.ACRYLIC && !simple -> acrylicGrainBrush()
        finish == SurfaceFinish.ANODIZED && !simple -> anodizedGrainBrush(colors.isDark)
        else -> null
    }

    // Single batched path for brushed aluminum hairlines.
    private val brushedPath = if (finish == SurfaceFinish.BRUSHED && !simple) {
        Path().apply {
            val step = (2.5f * density).coerceAtLeast(3f)
            var y = 0f
            while (y < h) {
                moveTo(0f, y)
                lineTo(w, y)
                y += step
            }
        }
    } else null

    // Cached organic wood grain paths (primary cathedral fibers + fine secondary lines).
    private val woodPrimary = if (finish == SurfaceFinish.WOOD) Path() else null
    private val woodFine = if (finish == SurfaceFinish.WOOD) Path() else null

    init {
        if (woodPrimary != null && woodFine != null) traceWood(woodPrimary, woodFine, woodGrain, density)
    }

    private fun traceWood(primary: Path, fine: Path, cfg: WoodGrain, density: Float) {
        val span = if (cfg.vertical) w else h
        val length = if (cfg.vertical) h else w
        val baseStep = (if (cfg.vertical) 6f else 5.5f) * density / cfg.density
        val step = baseStep.coerceAtLeast(3f)
        val segCount = (length / 18f).toInt().coerceIn(6, 26)
        val knotX = length * 0.72f
        val knotY = span * 0.48f
        val hasKnot = cfg == WoodGrain.BOLD && span > 24f && length > 48f
        var idx = 0
        var pos = 0f
        while (pos <= span + step) {
            val target = if (idx % 3 == 0) primary else fine
            val seed = idx * 0.87f
            val amp = (1.6f + (idx % 4) * 0.75f) * density
            val freq1 = (2f * PI / (length * 0.85f).coerceAtLeast(24f)).toFloat()
            val freq2 = freq1 * 2.15f
            for (s in 0..segCount) {
                val along = length * (s.toFloat() / segCount)
                var wave = sin(along * freq1 + seed) * amp + sin(along * freq2 + seed * 1.6f) * (amp * 0.38f)
                if (hasKnot) {
                    val da = (along - knotX) / (18f * density)
                    val dp = (pos - knotY) / (8f * density)
                    val d2 = da * da + dp * dp
                    if (d2 < 3.2f) {
                        val sign = if (pos >= knotY) 1f else -1f
                        wave += sign * (3.8f * density) / (1f + d2)
                    }
                }
                val px = if (cfg.vertical) pos + wave else along
                val py = if (cfg.vertical) along else pos + wave
                if (s == 0) target.moveTo(px, py) else target.lineTo(px, py)
            }
            idx++
            pos += step
        }
    }

    // Keep dark type readable on ebony and carbon, and light type on maple.
    private val woodLuminance = Color(colors.wood.base).luminance()
    private val surfaceWash = when {
        finish == SurfaceFinish.CARBON && !colors.isDark -> 0.64f
        finish != SurfaceFinish.WOOD -> 0f
        colors.isDark -> ((woodLuminance - 0.08f) * 1.25f).coerceIn(0f, 0.56f)
        else -> (0.68f - woodLuminance).coerceIn(0f, 0.65f)
    }
    private val woodGrainColor = Color(colors.wood.grain)
    private val woodSheenColor = Color(colors.wood.sheen)
    private val primaryStroke = Stroke(width = (1.25f * density).coerceAtLeast(1f))
    private val fineStroke = Stroke(width = (0.7f * density).coerceAtLeast(0.75f))
    private val brushStroke = Stroke(width = 1f)
    private val grainContrast = woodGrain.contrast
    private val carbonBrush = if (finish == SurfaceFinish.CARBON) carbonWeaveBrush(colors.isDark) else null
    private val chamferInset = (1.1f * density).coerceAtLeast(1f)
    private val anodizedChamferColor = white.copy(alpha = if (colors.isDark) 0.18f else 0.38f)
    private val brushedColor = white.copy(alpha = if (colors.isDark) 0.07f else 0.15f)
    private val woodFineColor = woodGrainColor.copy(alpha = grainContrast * 0.55f)
    private val woodPrimaryColor = woodGrainColor.copy(alpha = grainContrast)
    private val woodChamferColor = woodSheenColor.copy(alpha = 0.28f)
    private val surfaceWashColor = if (surfaceWash > 0f) colors.surface.copy(alpha = surfaceWash) else Color.Transparent

    fun draw(scope: DrawScope, lensX: Float) = with(scope) {
        if (carbonBrush != null) {
            drawRect(brush = carbonBrush)
        }
        drawRect(wash)

        when (finish) {
            SurfaceFinish.ACRYLIC -> {
                if (grainBrush != null) {
                    drawRect(brush = grainBrush)
                }
            }
            SurfaceFinish.ANODIZED -> {
                if (grainBrush != null) {
                    drawRect(brush = grainBrush)
                }
                drawLine(
                    color = anodizedChamferColor,
                    start = Offset(0f, chamferInset),
                    end = Offset(w, chamferInset),
                    strokeWidth = 1f,
                )
            }
            SurfaceFinish.BRUSHED -> {
                if (brushedPath != null) {
                    drawPath(brushedPath, brushedColor, style = brushStroke)
                }
            }
            SurfaceFinish.WOOD -> {
                if (woodFine != null) {
                    drawPath(woodFine, woodFineColor, style = fineStroke)
                }
                if (woodPrimary != null) {
                    drawPath(woodPrimary, woodPrimaryColor, style = primaryStroke)
                }
                drawLine(
                    color = woodChamferColor,
                    start = Offset(0f, chamferInset),
                    end = Offset(w, chamferInset),
                    strokeWidth = 1f,
                )
            }
            else -> Unit
        }

        if (surfaceWash > 0f) drawRect(surfaceWashColor)
        if (lens != null) {
            translate(left = lensX) {
                drawRect(lens, topLeft = Offset(-lensX, 0f), size = size)
            }
        }
    }
}

@Volatile
private var cachedAcrylicGrainBrush: ShaderBrush? = null

@Volatile
private var cachedDarkAnodizedGrainBrush: ShaderBrush? = null

@Volatile
private var cachedLightAnodizedGrainBrush: ShaderBrush? = null

private fun acrylicGrainBrush(): ShaderBrush? = cachedAcrylicGrainBrush ?: buildSpeckleGrainBrush(
    seed = 27,
    speckleCount = 24,
    alphaByte = 23, // ~0.09f
)?.also { cachedAcrylicGrainBrush = it }

private fun anodizedGrainBrush(isDark: Boolean): ShaderBrush? {
    val existing = if (isDark) cachedDarkAnodizedGrainBrush else cachedLightAnodizedGrainBrush
    if (existing != null) return existing
    return buildSpeckleGrainBrush(
        seed = 41,
        speckleCount = 28,
        alphaByte = if (isDark) 15 else 36, // ~0.06f dark, ~0.14f light
    )?.also {
        if (isDark) cachedDarkAnodizedGrainBrush = it else cachedLightAnodizedGrainBrush = it
    }
}

private fun buildSpeckleGrainBrush(seed: Int, speckleCount: Int, alphaByte: Int): ShaderBrush? = runCatching {
    val tile = 64
    val pixels = IntArray(tile * tile)
    val argb = ((alphaByte and 0xFF) shl 24) or 0x00FFFFFF
    val rng = Random(seed)
    repeat(speckleCount) {
        val x = rng.nextInt(tile)
        val y = rng.nextInt(tile)
        pixels[y * tile + x] = argb
    }
    val bmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, tile, 0, 0, tile, tile)
    ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}.getOrNull()

/** Pure deterministic 2x2 twill carbon weave pixel generator (opaque ARGB Int). */
fun carbonWeavePixel(x: Int, y: Int, isDark: Boolean): Int {
    val mx = ((x % 16) + 16) % 16
    val my = ((y % 16) + 16) % 16
    val cellX = mx / 4
    val cellY = my / 4
    val u = mx % 4
    val v = my % 4
    val diag = (cellX + cellY) and 3
    val warpOver = diag < 2
    val strand = if (warpOver) u else v
    val along = if (warpOver) v else u
    val profile = when (strand) {
        0 -> 0.70f
        1 -> 1.00f
        2 -> 0.90f
        else -> 0.62f
    }
    val edgeShade = if (along == 0 || along == 3) 0.84f else 1.0f
    val baseLum = if (isDark) (if (warpOver) 38f else 22f) else (if (warpOver) 74f else 48f)
    val tone = (baseLum * profile * edgeShade).toInt().coerceIn(8, 120)
    val blueBias = (tone + if (isDark) 4 else 6).coerceAtMost(132)
    return (0xFF shl 24) or (tone shl 16) or ((tone + 1).coerceAtMost(128) shl 8) or blueBias
}

@Volatile
private var cachedDarkCarbonBrush: ShaderBrush? = null

@Volatile
private var cachedLightCarbonBrush: ShaderBrush? = null

private fun carbonWeaveBrush(isDark: Boolean): ShaderBrush {
    val existing = if (isDark) cachedDarkCarbonBrush else cachedLightCarbonBrush
    if (existing != null) return existing
    val size = 32
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val rowOffset = y * size
        for (x in 0 until size) {
            pixels[rowOffset + x] = carbonWeavePixel(x, y, isDark)
        }
    }
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, size, 0, 0, size, size)
    val brush = ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    if (isDark) cachedDarkCarbonBrush = brush else cachedLightCarbonBrush = brush
    return brush
}
