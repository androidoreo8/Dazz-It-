package app.dazzit.player.widget

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.resolveWoodPalette
import app.dazzit.player.ui.hig.FinishColors
import app.dazzit.player.ui.hig.FinishTexture
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.finishRim
import app.dazzit.player.ui.hig.finishTint
import app.dazzit.player.ui.hig.liquidRimBrush
import app.dazzit.player.ui.theme.ArtworkPaletteColors
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.appColorScheme
import app.dazzit.player.ui.theme.contrastingInk

/** Every colour a widget is drawn with, worked out once per drawing. */
internal class WidgetLook(
    val dark: Boolean,
    val scheme: ColorScheme,
    val palette: ArtworkPaletteColors,
    val accent: Color,
    val second: Color,
    val third: Color,
    val ink: Color,
    val finish: FinishColors,
    /** Nothing solid sits behind the text, so it needs a shadow of its own. */
    val floating: Boolean,
) {
    val softInk: Color get() = ink.copy(alpha = 0.72f)
    val faintInk: Color get() = ink.copy(alpha = 0.26f)
    val onAccent: Color get() = contrastingInk(accent)
}

/** Moves a colour towards white or black until it stands out from the surface. */
internal fun readableAccent(color: Color, dark: Boolean): Color {
    val surface = if (dark) 0.012f else 0.90f
    val target = if (dark) Color.White else Color.Black
    for (step in 0..10) {
        val candidate = lerp(color.copy(alpha = 1f), target, step / 14f)
        val light = candidate.luminance()
        if ((maxOf(light, surface) + 0.05f) / (minOf(light, surface) + 0.05f) >= 3.4f) return candidate
    }
    return target
}

internal fun widgetLook(
    config: WidgetConfig,
    palette: ArtworkPaletteColors,
    systemDark: Boolean,
    appTheme: XmbColorTheme,
): WidgetLook {
    val dark = when (config.tone) {
        WidgetTone.AUTO -> systemDark
        WidgetTone.DARK -> true
        WidgetTone.LIGHT -> false
    }
    val scheme = appColorScheme(dark, if (config.accent == WidgetAccent.APP_THEME) appTheme else XmbColorTheme.DEFAULT)
    val accent = when (config.accent) {
        WidgetAccent.ARTWORK -> readableAccent(palette.vibrant, dark)
        WidgetAccent.APP_THEME -> scheme.primary
        WidgetAccent.CUSTOM -> readableAccent(Color(config.accentArgb), dark)
    }
    val fromApp = config.accent == WidgetAccent.APP_THEME
    val third = if (fromApp) scheme.tertiary else lerp(accent, palette.secondary, 0.55f)
    return WidgetLook(
        dark = dark,
        scheme = scheme,
        palette = palette,
        accent = accent,
        second = if (fromApp) scheme.secondary else lerp(accent, scheme.onSurface, 0.42f),
        third = third,
        ink = scheme.onSurface,
        finish = FinishColors(
            isDark = dark,
            surface = scheme.surface,
            onSurface = scheme.onSurface,
            surfaceContainer = scheme.surfaceContainer,
            surfaceContainerHigh = scheme.surfaceContainerHigh,
            accent = accent,
            tertiary = third,
            wood = resolveWoodPalette(config.wood, accent.toArgb().toLong() and 0xFFFFFFFFL),
        ),
        floating = config.backdrop == WidgetBackdrop.NONE || config.opacity < 0.45f,
    )
}

/**
 * The widget's own plate. The grain, weave, brushing and rims come from the same code as the app's
 * surfaces. Glass has no live blur on a home screen, so there it is a tint with its rim and sheen.
 */
internal fun DrawScope.widgetSurface(
    config: WidgetConfig,
    look: WidgetLook,
    art: ImageBitmap?,
    soft: ImageBitmap?,
    outline: Path,
) {
    if (config.backdrop == WidgetBackdrop.NONE) return
    val all = Rect(Offset.Zero, size)
    val canvas = drawContext.canvas
    canvas.saveLayer(all, Paint().apply { alpha = config.opacity })
    clipPath(outline) {
        when (config.backdrop) {
            WidgetBackdrop.SURFACE -> finishPlate(config, look)
            WidgetBackdrop.ARTWORK, WidgetBackdrop.BLURRED -> {
                val blurred = config.backdrop == WidgetBackdrop.BLURRED
                cover(if (blurred) soft else art, all, look.palette.dominant)
                val shade = if (look.dark) Color.Black else Color.White
                val even = if (blurred) (if (look.dark) 0.42f else 0.58f) else (if (look.dark) 0.36f else 0.52f)
                drawRect(
                    Brush.verticalGradient(
                        0f to shade.copy(alpha = even),
                        0.45f to shade.copy(alpha = even),
                        1f to shade.copy(alpha = (even + 0.26f).coerceAtMost(0.86f)),
                    ),
                )
            }
            WidgetBackdrop.NONE -> Unit
        }
    }
    if (config.backdrop == WidgetBackdrop.SURFACE) {
        val style = LiquidGlassStyle.MiniPlayer
        val rim = if (config.finish == SurfaceFinish.LIQUID) liquidRimBrush(look.dark) else {
            finishRim(config.finish, look.finish, style.specularTopAlpha, style.specularBottomAlpha)
        }
        drawPath(outline, rim, style = Stroke(1.5.dp.toPx()))
    } else {
        drawPath(outline, liquidRimBrush(look.dark), style = Stroke(1.dp.toPx()), alpha = 0.7f)
    }
    canvas.restore()
}

private fun DrawScope.finishPlate(config: WidgetConfig, look: WidgetLook) {
    val finish = config.finish
    val base = if (finish == SurfaceFinish.LIQUID) {
        lerp(if (look.dark) Color(0xFF0A0A0F) else Color(0xFFF7F7FC), look.accent, 0.05f)
    } else {
        finishTint(finish, look.finish, 1f).copy(alpha = 1f)
    }
    drawRect(base)
    // Flat finishes stay flat, as they do in the app.
    if (finish.isSolid || finish == SurfaceFinish.TRANSLUCENT) return
    FinishTexture(
        finish = finish,
        colors = look.finish,
        woodGrain = config.woodGrain,
        size = size,
        density = density,
        sheenAlpha = LiquidGlassStyle.MiniPlayer.innerSheenAlpha,
        simple = false,
    ).draw(this, size.width * 0.18f)
}
