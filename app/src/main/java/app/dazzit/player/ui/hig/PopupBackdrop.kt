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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.ceil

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
    content: @Composable () -> Unit,
) {
    if (!popupCustomSurfaceActive()) {
        Box(modifier.higMaterial(HigMaterial.Thick, shape)) {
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
    val optics = usesSnapshot && !policy.skipBlur && !weakChip
    val lens = if (optics && finish == SurfaceFinish.LIQUID && Build.VERSION.SDK_INT >= 33) {
        remember { createLiquidLensShader() }
    } else null
    val tint = popupTintForFinish(finish, dark, policy.cardTransparency, finishColors, lens != null)
    val style = LiquidGlassStyle.Overlay
    val rim = when (finish) {
        SurfaceFinish.LIQUID -> Modifier.border(1.dp, liquidRimBrush(dark), shape)
        SurfaceFinish.TRANSLUCENT -> Modifier.border(higHairline(), palette.onSurface.copy(alpha = 0.16f), shape)
        else -> {
            val brush = remember(finish, finishColors) {
                finishRim(finish, finishColors, style.specularTopAlpha, style.specularBottomAlpha)
            }
            Modifier.border(1.dp, brush, shape)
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
            val host = LocalPopupHost.current
            val configuration = LocalConfiguration.current
            val shrink = popupCaptureShrink(weakChip)
            val blurPx = with(LocalDensity.current) { popupBlurRadiusDp(finish).toPx() / shrink }
            val backdrop by produceState<PopupBackdrop?>(null, host, configuration, shrink, blurPx) {
                value = host?.let { runCatching { capture(it, shrink, blurPx) }.getOrNull() }
            }
            val base = glassSceneColor()
            val quality = if (weakChip) FilterQuality.Low else FilterQuality.Medium
            val layer = Modifier.matchParentSize()
            val sceneLayer = when {
                Build.VERSION.SDK_INT >= 33 && lens != null -> layer.refract(
                    lens, shape, corner = null, isDark = dark,
                    transparency = 0.7f,
                    lightVelocity = lightVelocity,
                )
                Build.VERSION.SDK_INT >= 31 && optics &&
                    (finish == SurfaceFinish.LIQUID || finish == SurfaceFinish.PRISM) -> layer.vibrantBackdrop()
                else -> layer.graphicsLayer()
            }
            Box(sceneLayer.drawBehind {
                drawRect(base)
                backdrop?.let { scene ->
                    translate(scene.x - positionX, scene.y - positionY) {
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
            finish == SurfaceFinish.TRANSLUCENT ||
            finish == SurfaceFinish.BRUSHED ||
            finish == SurfaceFinish.Y2K
        CompositionLocalProvider(LocalInPopupGlass provides translucentInnerCards) {
            content()
        }
    }
}

/** Finishes that show the scene through frosted glass. The still picture is cheap enough for weak chips too. */
@Composable
internal fun popupGlassActive(): Boolean =
    LocalSurfaceFinish.current.usesBlur && !rememberHigSurfacePolicy().solidSurface

@Composable
internal fun popupCustomSurfaceActive(): Boolean =
    popupGlassActive() ||
        (!LocalDeepPerformanceMode.current && LocalLiquidGlassEnabled.current && !LocalSurfaceFinish.current.isSolid)

/** Strong enough to read plain text over bright artwork, so popups need no text shadows. */
internal fun popupTint(dark: Boolean, transparency: Float): Color =
    if (dark) Color(0xFF121216).copy(alpha = cardOpacity(0.55f, transparency).coerceAtLeast(0.45f))
    else Color(0xFFF7F7FC).copy(alpha = cardOpacity(0.64f, transparency).coerceAtLeast(0.5f))

private fun popupVeilAlpha(designed: Float, transparency: Float, minimum: Float): Float =
    cardOpacity(designed, transparency).coerceAtLeast(ceil(minimum * 255f) / 255f)

internal fun popupTintForFinish(
    finish: SurfaceFinish,
    dark: Boolean,
    transparency: Float,
    colors: FinishColors,
    agslLensActive: Boolean,
): Color = when (finish) {
    SurfaceFinish.LIQUID -> when {
        !agslLensActive -> popupTint(dark, transparency)
        dark -> Color(0xFF121216).copy(alpha = cardOpacity(0.42f, transparency).coerceAtLeast(0.34f))
        else -> Color(0xFFF7F7FC).copy(alpha = cardOpacity(0.48f, transparency).coerceAtLeast(0.40f))
    }
    SurfaceFinish.ACRYLIC -> finishTint(finish, colors, 1f).copy(
        alpha = popupVeilAlpha(if (dark) 0.52f else 0.60f, transparency, if (dark) 0.42f else 0.48f),
    )
    SurfaceFinish.FROST -> finishTint(finish, colors, 1f).copy(
        alpha = popupVeilAlpha(if (dark) 0.60f else 0.68f, transparency, if (dark) 0.48f else 0.54f),
    )
    SurfaceFinish.PRISM -> finishTint(finish, colors, 1f).copy(
        alpha = popupVeilAlpha(if (dark) 0.48f else 0.56f, transparency, if (dark) 0.42f else 0.48f),
    )
    SurfaceFinish.TRANSLUCENT -> finishTint(finish, colors, cardOpacity(0.72f, transparency))
    SurfaceFinish.BRUSHED, SurfaceFinish.Y2K -> finishTint(
        finish, colors, cardOpacity(if (dark) 0.78f else 0.84f, transparency).coerceAtLeast(0.55f),
    )
    SurfaceFinish.WOOD, SurfaceFinish.ANODIZED, SurfaceFinish.CARBON,
    SurfaceFinish.TONAL, SurfaceFinish.MATTE -> finishTint(finish, colors, 1f).copy(alpha = 1f)
}

private suspend fun capture(host: View, shrink: Int, blurPx: Float): PopupBackdrop? {
    val window = host.hostWindow() ?: return null
    val decor = window.decorView
    val size = IntSize(decor.width, decor.height)
    if (size.width < shrink || size.height < shrink) return null
    val at = IntArray(2).also(decor::getLocationOnScreen)
    val bitmap = withContext(Dispatchers.Default) {
        Bitmap.createBitmap(size.width / shrink, size.height / shrink, Bitmap.Config.ARGB_8888)
    }
    val copied = suspendCancellableCoroutine { continuation ->
        PixelCopy.request(window, bitmap, { continuation.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
    }
    if (!copied) {
        bitmap.recycle()
        return null
    }
    withContext(Dispatchers.Default) {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        softenPixels(pixels, bitmap.width, bitmap.height, blurPx.toInt().coerceAtLeast(1))
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }
    return PopupBackdrop(bitmap.asImageBitmap(), at[0], at[1], size)
}

private fun View.hostWindow(): Window? {
    (parent as? DialogWindowProvider)?.let { return it.window }
    var context = context
    while (context is ContextWrapper) {
        if (context is Activity) return context.window
        context = context.baseContext
    }
    return null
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
