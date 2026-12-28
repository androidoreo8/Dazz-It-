package app.dazzit.player.ui.hig

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** The window that popups open over. Each sheet provides its own, so a menu inside a sheet frosts that sheet. */
internal val LocalPopupHost = staticCompositionLocalOf<View?> { null }

private const val SHRINK = 8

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
    content: @Composable () -> Unit,
) {
    if (!popupGlassActive()) {
        Box(modifier.higMaterial(HigMaterial.Thick, shape)) { content() }
        return
    }
    val host = LocalPopupHost.current
    val configuration = LocalConfiguration.current
    val blurPx = with(LocalDensity.current) { 14.dp.toPx() / SHRINK }
    val backdrop by produceState<PopupBackdrop?>(null, host, configuration) {
        value = host?.let { runCatching { capture(it, blurPx) }.getOrNull() }
    }
    val dark = rememberHigColors().isDark
    val base = glassSceneColor()
    val tint = popupTint(dark, LocalGlassTransparency.current)
    var position by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .clip(shape)
            .onGloballyPositioned { position = it.positionOnScreen() }
            .drawBehind {
                drawRect(base)
                backdrop?.let { scene ->
                    translate(scene.x - position.x, scene.y - position.y) {
                        drawImage(scene.image, dstSize = scene.size, filterQuality = FilterQuality.Low)
                    }
                }
                drawRect(tint)
            }
            .border(1.dp, liquidRimBrush(dark), shape),
    ) { content() }
}

/** Finishes that show the scene through frosted glass. The still picture is cheap enough for weak chips too. */
@Composable
internal fun popupGlassActive(): Boolean =
    LocalSurfaceFinish.current.usesBlur && !rememberHigSurfacePolicy().solidSurface

/** Strong enough to read plain text over bright artwork, so popups need no text shadows. */
internal fun popupTint(dark: Boolean, transparency: Float): Color {
    val strength = 0.55f + 0.45f * transparency.coerceIn(0.2f, 1f)
    return if (dark) Color(0xFF121216).copy(alpha = 0.76f * strength)
    else Color(0xFFF7F7FC).copy(alpha = 0.86f * strength)
}

private suspend fun capture(host: View, blurPx: Float): PopupBackdrop? {
    val window = host.hostWindow() ?: return null
    val decor = window.decorView
    if (decor.width < SHRINK || decor.height < SHRINK) return null
    val bitmap = Bitmap.createBitmap(decor.width / SHRINK, decor.height / SHRINK, Bitmap.Config.ARGB_8888)
    val copied = suspendCancellableCoroutine { continuation ->
        PixelCopy.request(window, bitmap, { continuation.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
    }
    if (!copied) return null
    withContext(Dispatchers.Default) {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        softenPixels(pixels, bitmap.width, bitmap.height, blurPx.toInt().coerceAtLeast(1))
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }
    val at = IntArray(2).also(decor::getLocationOnScreen)
    return PopupBackdrop(bitmap.asImageBitmap(), at[0], at[1], IntSize(decor.width, decor.height))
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
