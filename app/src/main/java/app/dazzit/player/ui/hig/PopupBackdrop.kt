package app.dazzit.player.ui.hig

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.resolveWoodPalette
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The window that popups open over. Each sheet provides its own, so a menu inside a sheet frosts that sheet. */
internal val LocalPopupHost = staticCompositionLocalOf<View?> { null }

internal fun popupCaptureShrink(weakChip: Boolean): Int = if (weakChip) 8 else 4

internal fun popupBlurRadiusDp(finish: SurfaceFinish): Dp =
    blurRadiusForFinish(finish, LiquidGlassStyle.Overlay, isOverlay = true)

/** A small blurred picture of the host window, with where that window sits on screen. */
private class PopupBackdrop(val image: ImageBitmap, val x: Int, val y: Int, val size: IntSize)

/**
 * Glass surface shared by sheets, dialogs and menus.
 *
 * The frosted scene is one still picture taken as the popup opens. Blurring the live app instead made
 * every popup redraw the whole screen behind it on each frame, which stuttered on phones and DAPs alike.
 */
@Composable
internal fun PopupGlass(
    modifier: Modifier,
    shape: Shape,
    lightVelocity: () -> Offset = { Offset.Zero },
    menu: Boolean = false,
    extraOffsetY: () -> Float = { 0f },
    content: @Composable () -> Unit,
) {
    if (!popupCustomSurfaceActive()) {
        Box(
            modifier.higMaterial(
                material = HigMaterial.Thick,
                shape = shape,
                minTranslucentAlpha = if (menu) MIN_MENU_TINT_ALPHA else 0.55f,
                enforceMinAlpha = menu,
            ),
        ) {
            CompositionLocalProvider(LocalInPopupGlass provides false) { content() }
        }
        return
    }
    val finish = LocalSurfaceFinish.current
    val policy = rememberHigSurfacePolicy()
    val ctx = LocalContext.current
    val weakChip = remember(ctx) { LowEndChipsetProfile.detect(ctx).disableHeavyBlur }
    val usesSnapshot = finish.usesBlur && !policy.solidSurface
    val dark = rememberHigColors().isDark
    val palette = MaterialTheme.colorScheme
    val woodConfig = LocalWoodFinish.current
    val finishColors = remember(dark, palette, woodConfig) {
        FinishColors(
            isDark = dark,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceContainer = palette.surfaceContainer,
            surfaceContainerHigh = palette.surfaceContainerHigh,
            accent = palette.primary,
            tertiary = palette.tertiary,
            wood = resolveWoodPalette(woodConfig, palette.primary.toArgb().toLong() and 0xFFFFFFFFL),
        )
    }
    val host = if (usesSnapshot) LocalPopupHost.current else null
    val configuration = LocalConfiguration.current
    val shrink = popupCaptureShrink(weakChip)
    val blurPx = with(LocalDensity.current) { popupBlurRadiusDp(finish).toPx() / shrink }
    val optics = usesSnapshot && !policy.skipBlur && !weakChip
    val lens = if (optics && finish == SurfaceFinish.LIQUID && Build.VERSION.SDK_INT >= 33) {
        remember { createLiquidLensShader() }
    } else null
    val saturation = popupSaturation(finish, lens != null)
    val backdrop by produceState<PopupBackdrop?>(
        null, usesSnapshot, host, configuration, shrink, blurPx, dark, saturation,
    ) {
        value = if (usesSnapshot && host != null) {
            runCatching { capture(host, shrink, blurPx, dark, saturation) }.getOrNull()
        } else {
            null
        }
    }
    val tint = if (menu) {
        menuTintForFinish(
            finish, dark, policy.cardTransparency, finishColors,
            hasTonedBackdrop = usesSnapshot && backdrop != null,
        )
    } else {
        popupTintForFinish(finish, dark, policy.cardTransparency, finishColors)
    }
    val style = LiquidGlassStyle.Overlay
    val rim = when (finish) {
        SurfaceFinish.LIQUID -> Modifier.border(higHairline(), liquidRimBrush(dark), shape)
        SurfaceFinish.TRANSLUCENT -> Modifier.border(higHairline(), palette.onSurface.copy(alpha = 0.16f), shape)
        else -> {
            val brush = remember(finish, finishColors) {
                finishRim(finish, finishColors, style.specularTopAlpha, style.specularBottomAlpha)
            }
            Modifier.border(higHairline(), brush, shape)
        }
    }
    var positionX by remember { mutableFloatStateOf(0f) }
    var positionY by remember { mutableFloatStateOf(0f) }
    val tracking = if (usesSnapshot) Modifier.onGloballyPositioned {
        val position = it.positionOnScreen()
        positionX = position.x
        positionY = position.y
    } else Modifier
    Box(modifier.clip(shape).then(tracking).then(rim)) {
        if (usesSnapshot) {
            val base = glassSceneColor()
            val quality = if (weakChip) FilterQuality.Low else FilterQuality.Medium
            val layer = Modifier.matchParentSize()
            val sceneLayer = when {
                Build.VERSION.SDK_INT >= 33 && lens != null -> layer.refract(
                    lens, shape, corner = null, isDark = dark,
                    transparency = cardToLiquidTransparency(policy.cardTransparency),
                    lightVelocity = lightVelocity,
                )
                else -> layer.graphicsLayer()
            }
            Box(sceneLayer.drawBehind {
                drawRect(base)
                backdrop?.let { scene ->
                    translate(scene.x - positionX, scene.y - positionY - extraOffsetY()) {
                        drawImage(scene.image, dstSize = scene.size, filterQuality = quality)
                    }
                }
            })
        }
        Box(Modifier.matchParentSize().drawWithCache {
            val texture = when (finish) {
                SurfaceFinish.LIQUID, SurfaceFinish.TRANSLUCENT, SurfaceFinish.TONAL, SurfaceFinish.MATTE -> null
                else -> FinishTexture(
                    finish, finishColors, woodConfig.grain, size, density,
                    sheenAlpha = style.innerSheenAlpha, simple = weakChip,
                )
            }
            onDrawBehind {
                drawRect(tint)
                texture?.draw(this, size.width * 0.18f)
            }
        })
        val translucentInnerCards = usesSnapshot ||
            finish.isOpaquePhysical ||
            finish == SurfaceFinish.TRANSLUCENT ||
            finish == SurfaceFinish.BRUSHED ||
            finish == SurfaceFinish.Y2K
        CompositionLocalProvider(LocalInPopupGlass provides translucentInnerCards) {
            content()
        }
    }
}

/** Pure policy check keeping non-blur finishes true even when live glass blur is off. */
internal fun isPopupCustomSurfaceActive(
    finish: SurfaceFinish,
    glassEnabled: Boolean,
    deepPerf: Boolean,
): Boolean = when {
    deepPerf -> false
    !finish.usesBlur -> true
    else -> glassEnabled
}

/** Maps inverted card transparency (`0` = solid, `0.8` = clearest) into Liquid Glass (`0.2..1.0`). */
internal fun cardToLiquidTransparency(cardTransparency: Float): Float {
    val fraction = (cardTransparency / MAX_CARD_TRANSPARENCY).coerceIn(0f, 1f)
    return (1.0f - 0.8f * fraction).coerceIn(0.2f, 1.0f)
}

/** Finishes that show the scene through frosted glass. The still picture is cheap enough for weak chips too. */
@Composable
internal fun popupGlassActive(): Boolean =
    LocalSurfaceFinish.current.usesBlur && !rememberHigSurfacePolicy().solidSurface

@Composable
internal fun popupCustomSurfaceActive(): Boolean =
    isPopupCustomSurfaceActive(
        finish = LocalSurfaceFinish.current,
        glassEnabled = LocalLiquidGlassEnabled.current,
        deepPerf = LocalDeepPerformanceMode.current,
    )

/** [tonePixels] already keeps the picture readable, so this tint can let its colour through. */
internal fun popupTint(dark: Boolean, transparency: Float): Color =
    (if (dark) Color(0xFF121216) else Color(0xFFF7F7FC)).copy(alpha = popupCover(dark, transparency))

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

/** Shifts a status colour just enough to read as text on popup glass, whatever cover is behind it. */
internal fun popupReadable(color: Color, dark: Boolean, transparency: Float): Color {
    val grey = if (dark) POPUP_MAX_LIGHT else 1f - POPUP_MAX_LIGHT
    val plate = popupTint(dark, transparency).compositeOver(Color(grey, grey, grey))
    val behind = popupInnerCardColor(dark).compositeOver(plate)
    val ink = if (dark) Color.White else Color.Black
    return (0..20).firstNotNullOfOrNull { step ->
        lerp(color, ink, step / 20f).takeIf { contrastRatio(it, behind) >= 4.5f }
    } ?: ink
}

/** Finish-aware overload accounting for wood/physical washes, frosted toning, and untoned scrims. */
internal fun popupReadable(
    color: Color,
    dark: Boolean,
    transparency: Float,
    finish: SurfaceFinish,
    colors: FinishColors,
): Color {
    val tint = popupTintForFinish(finish, dark, transparency, colors)
    val wash = when {
        finish == SurfaceFinish.CARBON && !colors.isDark -> 0.64f
        finish != SurfaceFinish.WOOD -> 0f
        colors.isDark -> ((Color(colors.wood.base).luminance() - 0.08f) * 1.25f).coerceIn(0f, 0.56f)
        else -> (0.68f - Color(colors.wood.base).luminance()).coerceIn(0f, 0.65f)
    }
    val washed = if (wash > 0f) lerp(tint, colors.surface, wash) else tint
    val plate = when {
        finish.isSolid || finish.isOpaquePhysical -> washed
        finish.usesBlur -> {
            val grey = if (dark) POPUP_MAX_LIGHT else 1f - POPUP_MAX_LIGHT
            washed.compositeOver(Color(grey, grey, grey))
        }
        else -> washed.compositeOver(if (dark) Color.White else Color.Black)
    }
    val hasInnerCard = finish.usesBlur ||
        finish.isOpaquePhysical ||
        finish == SurfaceFinish.TRANSLUCENT ||
        finish == SurfaceFinish.BRUSHED ||
        finish == SurfaceFinish.Y2K
    val behind = if (hasInnerCard) popupInnerCardColor(dark).compositeOver(plate) else plate
    val targetInk = if (contrastRatio(Color.White, behind) >= contrastRatio(Color.Black, behind)) {
        Color.White
    } else {
        Color.Black
    }
    return (0..20).firstNotNullOfOrNull { step ->
        lerp(color, targetInk, step / 20f).takeIf { contrastRatio(it, behind) >= 4.5f }
    } ?: targetInk
}

/** Solid at 0, about half at the default setting, and mostly picture from the middle up. */
private fun popupCover(dark: Boolean, transparency: Float): Float {
    val solid = 1f - transparency.coerceIn(0f, MAX_CARD_TRANSPARENCY) / MAX_CARD_TRANSPARENCY
    val least = if (dark) 0.22f else 0.30f
    return least + (1f - least) * solid * solid * solid * solid
}

internal const val MIN_MENU_TINT_ALPHA = 220f / 255f
internal const val UNTONED_POPUP_MIN_ALPHA = 0.86f

/**
 * Keeps popover menus readable over bright artwork across all shells and finishes.
 * When [hasTonedBackdrop] is true, [tonePixels] already clamps bright artwork so the
 * user's chosen glass tint and transparency shine through with safe contrast.
 */
internal fun menuTintForFinish(
    finish: SurfaceFinish,
    dark: Boolean,
    transparency: Float,
    colors: FinishColors,
    hasTonedBackdrop: Boolean = false,
): Color {
    val base = popupTintForFinish(finish, dark, transparency, colors)
    return if (hasTonedBackdrop || finish.isSolid || finish.isOpaquePhysical) base
    else base.copy(alpha = base.alpha.coerceAtLeast(MIN_MENU_TINT_ALPHA))
}

internal fun popupTintForFinish(
    finish: SurfaceFinish,
    dark: Boolean,
    transparency: Float,
    colors: FinishColors,
): Color = when (finish) {
    SurfaceFinish.LIQUID -> popupTint(dark, transparency)
    SurfaceFinish.ACRYLIC, SurfaceFinish.PRISM ->
        finishTint(finish, colors, popupCover(dark, transparency))
    // Frost is milky, so it hides more than clear glass.
    SurfaceFinish.FROST ->
        finishTint(finish, colors, (popupCover(dark, transparency) + 0.12f).coerceAtMost(1f))
    SurfaceFinish.TRANSLUCENT -> finishTint(
        finish, colors, cardOpacity(0.72f, transparency).coerceAtLeast(UNTONED_POPUP_MIN_ALPHA),
    )
    SurfaceFinish.BRUSHED, SurfaceFinish.Y2K -> finishTint(
        finish, colors, cardOpacity(if (dark) 0.86f else 0.88f, transparency).coerceAtLeast(UNTONED_POPUP_MIN_ALPHA),
    )
    SurfaceFinish.WOOD, SurfaceFinish.ANODIZED, SurfaceFinish.CARBON,
    SurfaceFinish.TONAL, SurfaceFinish.MATTE -> finishTint(finish, colors, 1f).copy(alpha = 1f)
}

/** The Liquid lens adds its own colour boost, so its picture needs none. */
private fun popupSaturation(finish: SurfaceFinish, hasLens: Boolean): Float = when (finish) {
    SurfaceFinish.LIQUID -> if (hasLens) 1f else 1.25f
    SurfaceFinish.PRISM -> 1.5f
    SurfaceFinish.ACRYLIC -> 1.3f
    else -> 1f
}

private suspend fun capture(
    host: View,
    shrink: Int,
    blurPx: Float,
    dark: Boolean,
    saturation: Float,
): PopupBackdrop? {
    val window = host.hostWindow() ?: return null
    val decor = window.decorView
    val size = IntSize(decor.width, decor.height)
    if (size.width < shrink || size.height < shrink) return null
    val at = IntArray(2).also(decor::getLocationOnScreen)
    val bitmap = withContext(Dispatchers.Default) {
        Bitmap.createBitmap(size.width / shrink, size.height / shrink, Bitmap.Config.ARGB_8888)
    }
    // Before Android 14 the request itself waits for the copy, so it must not run on the main thread.
    val copied = withContext(Dispatchers.Default) {
        suspendCancellableCoroutine { continuation ->
            PixelCopy.request(window, bitmap, { continuation.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
        }
    }
    if (!copied) {
        bitmap.recycle()
        return null
    }
    withContext(Dispatchers.Default) {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        softenPixels(pixels, bitmap.width, bitmap.height, blurPx.toInt().coerceAtLeast(1))
        tonePixels(pixels, dark, saturation)
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }
    return PopupBackdrop(bitmap.asImageBitmap(), at[0], at[1], size)
}

internal fun View.hostWindow(): Window? {
    (parent as? DialogWindowProvider)?.let { return it.window }
    var context = context
    while (context is ContextWrapper) {
        if (context is Activity) return context.window
        context = context.baseContext
    }
    return null
}

/** The lightest grey a white picture may become behind dark-theme text. The light theme mirrors it. */
private const val POPUP_MAX_LIGHT = 0.36f

/**
 * Deepens the colours, then presses highlights down (or lifts shadows in the light theme). Any cover can then
 * sit behind plain text without a heavy tint greying it out.
 */
internal fun tonePixels(pixels: IntArray, dark: Boolean, saturation: Float) {
    val press = 1f / (POPUP_MAX_LIGHT * POPUP_MAX_LIGHT) - 1f
    for (i in pixels.indices) {
        val color = if (dark) pixels[i] else pixels[i] xor 0xFFFFFF
        var r = ((color shr 16) and 0xFF) / 255f
        var g = ((color shr 8) and 0xFF) / 255f
        var b = (color and 0xFF) / 255f
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        r = (luma + (r - luma) * saturation).coerceIn(0f, 1f)
        g = (luma + (g - luma) * saturation).coerceIn(0f, 1f)
        b = (luma + (b - luma) * saturation).coerceIn(0f, 1f)
        // Squared channels are close enough to real light, so strong blues and reds keep more of their colour.
        val light = 0.2126f * r * r + 0.7152f * g * g + 0.0722f * b * b
        val keep = 255f / sqrt(1f + light * press)
        val toned = (color and 0xFF000000.toInt()) or
            ((r * keep).roundToInt() shl 16) or ((g * keep).roundToInt() shl 8) or (b * keep).roundToInt()
        pixels[i] = if (dark) toned else toned xor 0xFFFFFF
    }
}

/** Three box-blur rounds, close to a Gaussian. The picture is tiny, so this takes a few milliseconds. */
internal fun softenPixels(pixels: IntArray, width: Int, height: Int, radius: Int) {
    val line = IntArray(maxOf(width, height))
    repeat(3) {
        for (y in 0 until height) blurLine(pixels, y * width, 1, width, radius, line)
        for (x in 0 until width) blurLine(pixels, x, width, height, radius, line)
    }
}

private fun blurLine(pixels: IntArray, start: Int, stride: Int, count: Int, radius: Int, line: IntArray) {
    for (i in 0 until count) line[i] = pixels[start + i * stride]
    val window = radius * 2 + 1
    var a = 0
    var r = 0
    var g = 0
    var b = 0
    fun add(color: Int, sign: Int) {
        a += sign * (color ushr 24)
        r += sign * ((color shr 16) and 0xFF)
        g += sign * ((color shr 8) and 0xFF)
        b += sign * (color and 0xFF)
    }
    for (i in -radius..radius) add(line[i.coerceIn(0, count - 1)], 1)
    for (i in 0 until count) {
        pixels[start + i * stride] =
            ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
        add(line[(i + radius + 1).coerceAtMost(count - 1)], 1)
        add(line[(i - radius).coerceAtLeast(0)], -1)
    }
}
