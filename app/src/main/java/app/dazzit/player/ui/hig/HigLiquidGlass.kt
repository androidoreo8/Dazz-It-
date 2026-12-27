package app.dazzit.player.ui.hig

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.WoodFinishConfig
import app.dazzit.player.data.WoodGrain
import app.dazzit.player.data.resolveWoodPalette
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.theme.LocalDazzitMotion
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Optical presets for Dazz It!'s cross-shell Liquid Glass surface system.
 *
 * Used by both `Daxx` ([app.dazzit.player.ui.components.StitchChrome]) and
 * `Obby` ([app.dazzit.player.ui.components.ObbyShellChrome]) shells so chrome stays in parity.
 */
enum class LiquidGlassStyle(
    val blurRadius: Dp,
    val darkTintAlpha: Float,
    val lightTintAlpha: Float,
    val specularTopAlpha: Float,
    val specularBottomAlpha: Float,
    val innerSheenAlpha: Float,
) {
    /** Floating primary navigation pills & docks. */
    NavPill(
        blurRadius = 8.dp,
        darkTintAlpha = 0.56f,
        lightTintAlpha = 0.68f,
        specularTopAlpha = 0.36f,
        specularBottomAlpha = 0.14f,
        innerSheenAlpha = 0.16f,
    ),

    /** Floating miniplayer bars sitting above scrolled artwork. */
    MiniPlayer(
        blurRadius = 10.dp,
        darkTintAlpha = 0.62f,
        lightTintAlpha = 0.74f,
        specularTopAlpha = 0.30f,
        specularBottomAlpha = 0.11f,
        innerSheenAlpha = 0.12f,
    ),

    /** Elevated dialogs, pickers, and transient overlays. */
    Overlay(
        blurRadius = 12.dp,
        darkTintAlpha = 0.74f,
        lightTintAlpha = 0.84f,
        specularTopAlpha = 0.32f,
        specularBottomAlpha = 0.10f,
        innerSheenAlpha = 0.08f,
    ),
}

/** Process the captured backdrop only. The border, text and controls are drawn separately. */
@RequiresApi(33)
object LiquidGlassAgsl {
    const val SHADER_SRC = """
        uniform shader inputShader;
        uniform float2 resolution;
        uniform float cornerRadius;
        uniform float bevel;
        uniform float saturation;
        uniform float topOnly;

        half4 main(float2 xy) {
            float2 halfSize = resolution * 0.5;
            float2 p = xy - halfSize;
            float r = (topOnly > 0.5 && p.y > 0.0) ? 0.0 : cornerRadius;
            float2 q = abs(p) - halfSize + r;
            float2 arc = max(q, 0.0);
            float len = length(arc);
            float depth = r - len - min(max(q.x, q.y), 0.0);
            if (depth > 0.0 && depth < bevel) {
                float2 axis = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                float2 outward = sign(p) * (len > 0.001 ? arc / len : axis);
                // Inward displacement and its slope both reach zero at the flat face.
                float edge = 1.0 - depth / bevel;
                xy -= outward * (0.44 * bevel * edge * edge);
            }
            half4 c = inputShader.eval(xy);
            float luma = dot(c.rgb, float3(0.2126, 0.7152, 0.0722));
            return half4(clamp(mix(float3(luma), c.rgb, saturation), 0.0, c.a), c.a);
        }
    """
}

// Pages are transparent over the shell. Fill gaps in the captured scene with the same
// color as the host so blurring text never exposes an unrelated gray surface behind it.
@Composable
private fun glassSceneColor(): Color = if (LocalAppUiShell.current == AppUiShell.OBBY) {
    rememberHigColors().groupedBackground
} else {
    MaterialTheme.colorScheme.background
}

internal val GlassTextShadow = Shadow(Color.Black.copy(alpha = 0.45f), blurRadius = 6f)
internal val GlassRim = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.45f),
    0.5f to Color.White.copy(alpha = 0.04f),
    1f to Color.White.copy(alpha = 0.20f),
)
private const val GlassSaturation = 1.25f

@Composable
internal fun liquidSurfaceActive(): Boolean = LocalSurfaceFinish.current == SurfaceFinish.LIQUID &&
    LocalLiquidGlassEnabled.current && !LocalDeepPerformanceMode.current

/** Active surface finish across both app shells. */
val LocalSurfaceFinish = staticCompositionLocalOf { SurfaceFinish.LIQUID }

/** Global surface effects toggle across both app shells. */
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

/** Global opacity multiplier (`0.2f..1.0f`, default `0.7f`) shared across translucent/glass modes. */
val LocalGlassTransparency = staticCompositionLocalOf { 0.7f }

/** Active customizable wood finish settings across both app shells. */
val LocalWoodFinish = staticCompositionLocalOf { WoodFinishConfig() }

fun scaleGlassAlpha(baseAlpha: Float, transparency: Float): Float =
    (baseAlpha * transparency.coerceIn(0.2f, 1.0f)).coerceIn(0.08f, 1.0f)

fun resolveMaterialTintAlpha(
    finish: SurfaceFinish,
    baseTintAlpha: Float,
    transparency: Float,
    hasBackdrop: Boolean,
    isSolidFallback: Boolean,
): Float {
    if (isSolidFallback || finish.isSolid || finish.isOpaquePhysical) return 1f
    val t = transparency.coerceIn(0.2f, 1.0f)
    return when (finish) {
        // Translucent directly tracks the slider with no blur, gloss, or artificial high floor.
        SurfaceFinish.TRANSLUCENT -> scaleGlassAlpha(0.92f, t)
        SurfaceFinish.LIQUID -> (if (hasBackdrop) 0.06f else 0.10f) * (t / 0.7f)
        SurfaceFinish.ACRYLIC, SurfaceFinish.FROST, SurfaceFinish.PRISM -> if (hasBackdrop) {
            val density = when (finish) {
                SurfaceFinish.FROST -> 1.05f
                SurfaceFinish.ACRYLIC -> 0.86f
                else -> 0.64f
            }
            scaleGlassAlpha(baseTintAlpha * density, t)
        } else {
            scaleGlassAlpha(0.94f, t).coerceAtLeast(0.52f)
        }
        SurfaceFinish.BRUSHED, SurfaceFinish.Y2K -> scaleGlassAlpha(baseTintAlpha, t).coerceAtLeast(0.48f)
        else -> 1f
    }
}

fun blurRadiusForFinish(finish: SurfaceFinish, style: LiquidGlassStyle, isOverlay: Boolean): Dp {
    if (!finish.usesBlur) return 0.dp
    val raw = when (finish) {
        SurfaceFinish.LIQUID -> style.blurRadius
        SurfaceFinish.FROST -> 22.dp
        SurfaceFinish.ACRYLIC -> 14.dp
        SurfaceFinish.PRISM -> 10.dp
        else -> 0.dp
    }
    return if (isOverlay) raw.coerceAtMost(18.dp) else raw
}

fun noiseFactorForFinish(finish: SurfaceFinish): Float = when (finish) {
    SurfaceFinish.ACRYLIC -> 0.12f
    SurfaceFinish.FROST -> 0.06f
    SurfaceFinish.LIQUID -> 0f
    else -> 0f
}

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

private fun rememberCarbonBrush(isDark: Boolean): ShaderBrush {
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

/**
 * Applies a layered, cached surface material compatible with both `Daxx` and `Obby` shells:
 * - Optical modes (`Liquid Glass`, `Acrylic`, `Frosted`, `Prism`): real Haze backdrop blur + tailored depth/glints/rim.
 * - `Translucent`: clean alpha-scaled tint driven by the transparency slider, zero blur and zero gloss.
 * - Physical audiophile materials (`Wood`, `Anodized`, `Carbon Fiber`): opaque zero-blur cached procedural finishes.
 * - Solid fallbacks (`UMat3`, `Matte`): flat opaque surface + hairline border.
 *
 * Automatically drops blur, glints, and textures under [LocalDeepPerformanceMode] or when disabled.
 */
fun Modifier.higLiquidGlass(
    style: LiquidGlassStyle,
    shape: Shape,
    hazeState: HazeState? = null,
    tintOverride: Color? = null,
    glintBoost: Float = 0f,
): Modifier = composed {
    val colors = rememberHigColors()
    val hairline = higHairline()
    val activeHaze = hazeState ?: LocalHigHazeState.current
    val deepPerf = LocalDeepPerformanceMode.current
    val ctx = LocalContext.current
    val weakChip = remember(ctx) {
        LowEndChipsetProfile.detect(ctx).disableHeavyBlur
    }
    val glassEnabled = LocalLiquidGlassEnabled.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val finish = LocalSurfaceFinish.current
    val woodConfig = LocalWoodFinish.current
    val palette = MaterialTheme.colorScheme
    val accent = palette.primary
    val base = palette.surface

    val isOverlay = style == LiquidGlassStyle.Overlay
    val solidFallback = !glassEnabled || deepPerf || finish.isSolid
    val skipBlur = solidFallback || weakChip || !finish.usesBlur
    val hasBackdrop = activeHaze != null && !skipBlur
    val boost = glintBoost.coerceIn(0f, 1f)

    val baseTintAlpha = if (colors.isDark) style.darkTintAlpha else style.lightTintAlpha
    val tintAlpha = resolveMaterialTintAlpha(
        finish = finish,
        baseTintAlpha = baseTintAlpha,
        transparency = glassTransparency,
        hasBackdrop = hasBackdrop,
        isSolidFallback = solidFallback,
    )

    if (finish == SurfaceFinish.LIQUID && !solidFallback) {
        val scene = glassSceneColor()
        val face = Color.White.copy(alpha = tintAlpha)
        val clipped = clip(shape)
        val plate = when {
            hasBackdrop && activeHaze != null -> clipped.hazeEffect(state = activeHaze) {
                backgroundColor = scene
                blurRadius = blurRadiusForFinish(finish, style, isOverlay)
                noiseFactor = 0f
                tints = listOf(HazeTint(face))
                fallbackTint = HazeTint(base.copy(alpha = 0.80f))
            }
            // With no blur, separate foreground labels from the unfiltered page.
            weakChip -> clipped.background(lerp(base, Color.White, tintAlpha).copy(alpha = 0.82f))
            else -> clipped.background(face)
        }
        return@composed plate.border(1.2.dp, GlassRim, shape)
    }

    val woodPalette = remember(woodConfig, accent) {
        resolveWoodPalette(woodConfig, accent.toArgb().toLong() and 0xFFFFFFFFL)
    }

    val tint = when (finish) {
        SurfaceFinish.TONAL -> palette.surfaceContainerHigh
        SurfaceFinish.MATTE -> palette.surfaceContainer
        SurfaceFinish.TRANSLUCENT -> base.copy(alpha = tintAlpha)
        SurfaceFinish.WOOD -> Color(woodPalette.base)
        SurfaceFinish.ANODIZED -> lerp(
            lerp(base, palette.onSurface, if (colors.isDark) 0.11f else 0.08f),
            accent,
            0.04f,
        )
        SurfaceFinish.CARBON -> lerp(
            base,
            if (colors.isDark) Color(0xFF101216) else Color(0xFF2B2F36),
            0.72f,
        )
        SurfaceFinish.BRUSHED -> lerp(base, palette.onSurface, 0.09f).copy(alpha = tintAlpha)
        SurfaceFinish.Y2K -> lerp(base, accent, 0.22f).copy(alpha = tintAlpha)
        SurfaceFinish.ACRYLIC -> lerp(base, accent, 0.08f).copy(alpha = tintAlpha)
        SurfaceFinish.FROST -> base.copy(alpha = tintAlpha)
        SurfaceFinish.PRISM -> lerp(base, accent, 0.09f).copy(alpha = tintAlpha)
        SurfaceFinish.LIQUID -> base.copy(alpha = tintAlpha)
    }

    val resolvedTint = when {
        !glassEnabled || deepPerf -> base.copy(alpha = 1f)
        solidFallback || finish.isOpaquePhysical -> tint.copy(alpha = 1f)
        tintOverride != null && finish != SurfaceFinish.TRANSLUCENT -> tintOverride
        tintOverride != null -> tintOverride.copy(alpha = tintAlpha)
        else -> tint
    }

    val radius = blurRadiusForFinish(finish, style, isOverlay)
    val noise = noiseFactorForFinish(finish)
    val flatRim = palette.onSurface.copy(alpha = if (finish == SurfaceFinish.TRANSLUCENT) 0.16f else 0.12f)

    val baseLayer = if (hasBackdrop && activeHaze != null) {
        this
            .clip(shape)
            .hazeEffect(state = activeHaze) {
                backgroundColor = base
                blurRadius = radius
                noiseFactor = noise
                tints = listOf(HazeTint(resolvedTint))
            }
    } else {
        this
            .clip(shape)
            .background(color = resolvedTint, shape = shape)
    }

    // Translucent, UMat3, Matte, disabled, or Performance Mode: zero blur/gloss, crisp hairline only.
    if (solidFallback || finish == SurfaceFinish.TRANSLUCENT || (weakChip && !finish.isOpaquePhysical)) {
        return@composed baseLayer.border(hairline, flatRim, shape)
    }

    val borderWidth = hairline.coerceAtLeast(0.75.dp)
    val rimBrush = remember(finish, colors.isDark, style, boost, accent, palette.tertiary, woodPalette) {
        val topAlpha = (style.specularTopAlpha + boost * 0.16f).coerceIn(0f, 0.72f)
        val bottomAlpha = (style.specularBottomAlpha + boost * 0.08f).coerceIn(0f, 0.40f)
        when (finish) {
            SurfaceFinish.PRISM -> Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.50f),
                0.30f to accent.copy(alpha = 0.34f),
                0.68f to palette.tertiary.copy(alpha = 0.32f),
                1f to Color.White.copy(alpha = 0.24f),
            )
            SurfaceFinish.FROST -> Brush.linearGradient(
                0f to Color.White.copy(alpha = if (colors.isDark) 0.20f else 0.48f),
                0.5f to Color.White.copy(alpha = 0.06f),
                1f to Color.Black.copy(alpha = if (colors.isDark) 0.18f else 0.08f),
            )
            SurfaceFinish.Y2K -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.62f),
                0.45f to accent.copy(alpha = 0.28f),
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
                1f to accent.copy(alpha = 0.22f),
            )
            SurfaceFinish.WOOD -> Brush.verticalGradient(
                0f to Color(woodPalette.sheen).copy(alpha = 0.68f),
                0.5f to Color(woodPalette.base).copy(alpha = 0.30f),
                1f to Color(woodPalette.grain).copy(alpha = 0.85f),
            )
            else -> Brush.linearGradient(
                0f to Color.White.copy(alpha = topAlpha),
                0.35f to Color.White.copy(alpha = topAlpha * 0.28f),
                0.75f to Color.Black.copy(alpha = bottomAlpha * 0.45f),
                1f to Color.White.copy(alpha = bottomAlpha),
            )
        }
    }

    val glint = remember { mutableFloatStateOf(-1f) }
    val interactive = !isOverlay && LocalDazzitMotion.current.enabled &&
        finish == SurfaceFinish.PRISM

    // Observe initial pass without consuming taps or scrubs intended for child controls.
    val tracking = if (interactive) Modifier.trackGlassLight(glint) else Modifier

    val sheenAlpha = (style.innerSheenAlpha + boost * 0.08f).coerceIn(0f, 0.34f)
    val carbonBrush = if (finish == SurfaceFinish.CARBON) {
        remember(colors.isDark) { rememberCarbonBrush(colors.isDark) }
    } else null

    // Keep large overlays crisp and light while preserving optical depth and rim.
    if (isOverlay && (finish == SurfaceFinish.ACRYLIC || finish == SurfaceFinish.FROST)) {
        return@composed baseLayer.border(borderWidth, rimBrush, shape)
    }

    baseLayer
        .then(tracking)
        .drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val white = Color.White

            val wash = when (finish) {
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
                    1f to palette.tertiary.copy(alpha = 0.24f),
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
                    val cSheen = Color(woodPalette.sheen)
                    val cGrain = Color(woodPalette.grain)
                    if (woodConfig.grain.vertical) {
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

            val drawLens = !isOverlay && finish == SurfaceFinish.PRISM
            val lens = if (drawLens) {
                Brush.radialGradient(
                    0f to white.copy(alpha = 0.20f),
                    0.45f to white.copy(alpha = 0.08f),
                    1f to Color.Transparent,
                    center = Offset.Zero,
                    radius = h * 1.15f,
                )
            } else null
            // Cached grain / bead-blast point clouds.
            val grainPoints = when {
                finish == SurfaceFinish.ACRYLIC && !isOverlay -> {
                    val rng = Random(27)
                    List((w * h / 220f).toInt().coerceIn(0, 700)) {
                        Offset(rng.nextFloat() * w, rng.nextFloat() * h)
                    }
                }
                finish == SurfaceFinish.ANODIZED && !isOverlay -> {
                    val rng = Random(41)
                    List((w * h / 190f).toInt().coerceIn(0, 650)) {
                        Offset(rng.nextFloat() * w, rng.nextFloat() * h)
                    }
                }
                else -> emptyList()
            }

            // Single batched path for brushed aluminum hairlines.
            val brushedPath = if (finish == SurfaceFinish.BRUSHED && !isOverlay) {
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
            var woodPrimary: Path? = null
            var woodFine: Path? = null
            if (finish == SurfaceFinish.WOOD) {
                val cfg = woodConfig.grain
                val primary = Path()
                val fine = Path()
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
                woodPrimary = primary
                woodFine = fine
            }

            // Keep dark type readable on ebony and carbon, and light type on maple.
            val surfaceWash = when {
                finish == SurfaceFinish.CARBON && !colors.isDark -> 0.64f
                finish != SurfaceFinish.WOOD -> 0f
                colors.isDark -> ((tint.luminance() - 0.08f) * 1.25f).coerceIn(0f, 0.56f)
                else -> (0.68f - tint.luminance()).coerceIn(0f, 0.65f)
            }
            val woodGrainColor = Color(woodPalette.grain)
            val woodSheenColor = Color(woodPalette.sheen)
            val primaryStroke = Stroke(width = (1.25f * density).coerceAtLeast(1f))
            val fineStroke = Stroke(width = (0.7f * density).coerceAtLeast(0.75f))
            val brushStroke = Stroke(width = 1f)
            val grainContrast = woodConfig.grain.contrast
            val chamferInset = (1.1f * density).coerceAtLeast(1f)

            onDrawBehind {
                if (carbonBrush != null) {
                    drawRect(brush = carbonBrush)
                }
                drawRect(wash)

                when (finish) {
                    SurfaceFinish.ACRYLIC -> {
                        if (grainPoints.isNotEmpty()) {
                            drawPoints(grainPoints, PointMode.Points, white.copy(alpha = 0.09f), 1f)
                        }
                    }
                    SurfaceFinish.ANODIZED -> {
                        if (grainPoints.isNotEmpty()) {
                            drawPoints(grainPoints, PointMode.Points, white.copy(alpha = if (colors.isDark) 0.06f else 0.14f), 1f)
                        }
                        drawLine(
                            color = white.copy(alpha = if (colors.isDark) 0.18f else 0.38f),
                            start = Offset(0f, chamferInset),
                            end = Offset(w, chamferInset),
                            strokeWidth = 1f,
                        )
                    }
                    SurfaceFinish.BRUSHED -> {
                        if (brushedPath != null) {
                            drawPath(brushedPath, white.copy(alpha = if (colors.isDark) 0.07f else 0.15f), style = brushStroke)
                        }
                    }
                    SurfaceFinish.WOOD -> {
                        if (woodFine != null) {
                            drawPath(woodFine, woodGrainColor.copy(alpha = grainContrast * 0.55f), style = fineStroke)
                        }
                        if (woodPrimary != null) {
                            drawPath(woodPrimary, woodGrainColor.copy(alpha = grainContrast), style = primaryStroke)
                        }
                        drawLine(
                            color = woodSheenColor.copy(alpha = 0.28f),
                            start = Offset(0f, chamferInset),
                            end = Offset(w, chamferInset),
                            strokeWidth = 1f,
                        )
                    }
                    else -> Unit
                }

                if (surfaceWash > 0f) drawRect(base.copy(alpha = surfaceWash))
                if (lens != null) {
                    val x = if (interactive && glint.floatValue >= 0f) glint.floatValue else w * 0.18f
                    translate(left = x) {
                        drawRect(lens, topLeft = Offset(-x, 0f), size = size)
                    }
                }
            }
        }
        .border(borderWidth, rimBrush, shape)
}

private fun Modifier.trackGlassLight(glint: androidx.compose.runtime.MutableFloatState) = pointerInput(glint) {
    awaitEachGesture {
        val down = awaitFirstDown(false, PointerEventPass.Initial)
        try {
            glint.floatValue = down.position.x
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.firstOrNull { it.id == down.id && it.pressed } ?: break
                glint.floatValue = finger.position.x
            }
        } finally {
            glint.floatValue = -1f
        }
    }
}

/** Shade the glyph mask, never the icon button's rectangular bounds. */
internal fun Modifier.glassIconShadow(): Modifier = composed {
    if (Build.VERSION.SDK_INT < 31 || !liquidSurfaceActive() || rememberHigSurfacePolicy().skipBlur) {
        return@composed this
    }
    val shadow = remember {
        val mask = android.graphics.RenderEffect.createColorFilterEffect(
            android.graphics.BlendModeColorFilter(GlassTextShadow.color.toArgb(), android.graphics.BlendMode.SRC_IN),
        )
        val halo = android.graphics.RenderEffect.createBlurEffect(
            GlassTextShadow.blurRadius, GlassTextShadow.blurRadius, mask, android.graphics.Shader.TileMode.DECAL,
        )
        android.graphics.RenderEffect.createBlendModeEffect(
            halo, android.graphics.RenderEffect.createOffsetEffect(0f, 0f), android.graphics.BlendMode.SRC_OVER,
        ).asComposeRenderEffect()
    }
    graphicsLayer { renderEffect = shadow }
}

/** A sibling backdrop keeps glyphs, album art and press feedback outside the shader. */
@Composable
internal fun NavigationGlass(
    modifier: Modifier,
    shape: Shape,
    corner: Dp? = null,
    style: LiquidGlassStyle = LiquidGlassStyle.NavPill,
    hazeState: HazeState? = LocalHigHazeState.current,
    contentAlignment: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.TopStart,
    fallback: Modifier? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val liquid = liquidSurfaceActive()
    val live = liquid && hazeState != null && !rememberHigSurfacePolicy().skipBlur
    val shell = when {
        live -> modifier.clip(shape).border(1.2.dp, GlassRim, shape)
        !liquid && fallback != null -> modifier.then(fallback)
        else -> modifier.higLiquidGlass(style, shape, hazeState)
    }
    Box(shell, contentAlignment = contentAlignment) {
        if (live && hazeState != null) {
            GlassBackdrop(Modifier.matchParentSize(), hazeState, shape, corner, style)
        }
        if (liquid) {
            CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(shadow = GlassTextShadow)) {
                content()
            }
        } else content()
    }
}

@Composable
private fun GlassBackdrop(
    modifier: Modifier,
    source: HazeState,
    shape: Shape,
    corner: Dp?,
    style: LiquidGlassStyle,
) {
    val base = glassSceneColor()
    val overlay = style == LiquidGlassStyle.Overlay
    val opacity = resolveMaterialTintAlpha(SurfaceFinish.LIQUID, 0f, LocalGlassTransparency.current, true, false)
    val layer = if (Build.VERSION.SDK_INT >= 33) {
        modifier.refract(shape, corner)
    } else if (Build.VERSION.SDK_INT >= 31) {
        modifier.vibrantBackdrop()
    } else modifier
    Box(layer.hazeEffect(state = source) {
        backgroundColor = base
        blurRadius = blurRadiusForFinish(SurfaceFinish.LIQUID, style, overlay)
        noiseFactor = 0f
        tints = listOf(HazeTint(Color.White.copy(alpha = opacity)))
        fallbackTint = HazeTint(base.copy(alpha = 0.80f))
    })
}

@RequiresApi(31)
@Composable
private fun Modifier.vibrantBackdrop(): Modifier {
    val saturation = remember {
        val matrix = android.graphics.ColorMatrix().apply { setSaturation(GlassSaturation) }
        android.graphics.RenderEffect.createColorFilterEffect(
            android.graphics.ColorMatrixColorFilter(matrix),
        ).asComposeRenderEffect()
    }
    return graphicsLayer { renderEffect = saturation }
}

@RequiresApi(33)
@Composable
private fun Modifier.refract(shape: Shape, corner: Dp?): Modifier {
    val shader = remember {
        runCatching { RuntimeShader(LiquidGlassAgsl.SHADER_SRC) }.onFailure {
            android.util.Log.w("DazzGlass", "Lens unavailable, using saturation only", it)
        }.getOrNull()
    } ?: return vibrantBackdrop()
    val direction = LocalLayoutDirection.current
    val plateLayer: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = remember(shader, shape, corner, direction) {
        var lastSize = androidx.compose.ui.geometry.Size.Zero
        var lastDensity = 0f
        var cachedEffect: androidx.compose.ui.graphics.RenderEffect? = null
        val applyLens: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
            if (size.minDimension > 0f && (size != lastSize || density != lastDensity)) {
                lastSize = size
                lastDensity = density
                val radius = size.minDimension / 2f
                val curve = corner?.toPx() ?: when (shape) {
                    is ContinuousRoundedShape -> shape.radius.toPx()
                    else -> when (val outline = shape.createOutline(size, direction, this)) {
                        is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                        is Outline.Rectangle -> 0f
                        else -> radius
                    }
                }
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("cornerRadius", curve.coerceIn(0f, radius))
                shader.setFloatUniform("bevel", minOf(10.dp.toPx(), radius))
                shader.setFloatUniform("saturation", GlassSaturation)
                shader.setFloatUniform("topOnly", if (shape is ContinuousRoundedShape && shape.topOnly) 1f else 0f)
                cachedEffect = android.graphics.RenderEffect
                    .createRuntimeShaderEffect(shader, "inputShader").asComposeRenderEffect()
            }
            renderEffect = cachedEffect
        }
        applyLens
    }
    return graphicsLayer(plateLayer)
}
