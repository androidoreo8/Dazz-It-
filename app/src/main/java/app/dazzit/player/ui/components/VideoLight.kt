package app.dazzit.player.ui.components

import android.graphics.Bitmap
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.delay
import kotlin.math.hypot

private const val GRID = 8
private const val CAPTURE = 48
private const val WASH = 32
private const val STEP_MS = 40L

/**
 * The light a playing clip throws on the glass around it: an 8 by 8 picture of the clip, softened over time.
 * Only drawing reads it, so a changing scene repaints the glass and never lays anything out again.
 */
@Stable
class VideoLight {
    private val target = FloatArray(GRID * GRID * 3)
    private val cells = FloatArray(GRID * GRID * 3)
    private val washPixels = IntArray(WASH * WASH)
    private val washBitmap by lazy(LazyThreadSafetyMode.NONE) {
        Bitmap.createBitmap(WASH, WASH, Bitmap.Config.ARGB_8888)
    }
    private var owner: Any? = null

    var strength by mutableFloatStateOf(0f)
        private set
    var frame by mutableIntStateOf(0)
        private set
    var bounds by mutableStateOf(Rect.Zero)
        private set

    val active: Boolean get() = strength > 0.01f

    /** Averages [pixels], a [side] by [side] picture, into the grid. The first picture shows at once. */
    internal fun take(source: Any, pixels: IntArray, side: Int, onScreen: Rect) {
        val fresh = owner !== source
        owner = source
        bounds = onScreen
        averageInto(target, pixels, side)
        if (fresh) target.copyInto(cells)
    }

    /** Moves a little toward the latest picture. */
    internal fun step(source: Any) {
        if (owner !== source) return
        for (i in cells.indices) cells[i] += (target[i] - cells[i]) * 0.2f
        strength += (1f - strength) * 0.14f
        paintWash()
        frame++
    }

    internal fun release(source: Any) {
        if (owner !== source) return
        owner = null
        strength = 0f
        frame++
    }

    /** The colour of the clip nearest to a point on the screen. */
    fun near(x: Float, y: Float): Color {
        val box = bounds
        if (box.width <= 0f || box.height <= 0f) return Color.Black
        val u = ((x - box.left) / box.width).coerceIn(0f, 1f) * (GRID - 1)
        val v = ((y - box.top) / box.height).coerceIn(0f, 1f) * (GRID - 1)
        val x0 = u.toInt().coerceAtMost(GRID - 2)
        val y0 = v.toInt().coerceAtMost(GRID - 2)
        val fx = u - x0
        val fy = v - y0
        fun channel(c: Int): Float {
            val top = cells[(y0 * GRID + x0) * 3 + c] * (1f - fx) + cells[(y0 * GRID + x0 + 1) * 3 + c] * fx
            val low = cells[((y0 + 1) * GRID + x0) * 3 + c] * (1f - fx) + cells[((y0 + 1) * GRID + x0 + 1) * 3 + c] * fx
            return (top * (1f - fy) + low * fy).coerceIn(0f, 1f)
        }
        return Color(channel(0), channel(1), channel(2))
    }

    private val washImage by lazy(LazyThreadSafetyMode.NONE) { washBitmap.asImageBitmap() }

    internal fun wash() = washImage

    private fun paintWash() {
        for (py in 0 until WASH) for (px in 0 until WASH) {
            val gx = px / (WASH - 1f) * (GRID - 1)
            val gy = py / (WASH - 1f) * (GRID - 1)
            var r = 0f
            var g = 0f
            var b = 0f
            for (j in -1..2) {
                val cy = gy.toInt() + j
                val wy = softWeight(gy - cy)
                if (wy == 0f) continue
                val row = cy.coerceIn(0, GRID - 1) * GRID
                for (i in -1..2) {
                    val cx = gx.toInt() + i
                    val w = wy * softWeight(gx - cx)
                    if (w == 0f) continue
                    val at = (row + cx.coerceIn(0, GRID - 1)) * 3
                    r += cells[at] * w
                    g += cells[at + 1] * w
                    b += cells[at + 2] * w
                }
            }
            washPixels[py * WASH + px] = (0xFF shl 24) or
                (washLevel(r) shl 16) or (washLevel(g) shl 8) or washLevel(b)
        }
        washBitmap.setPixels(washPixels, 0, WASH, 0, 0, WASH, WASH)
    }
}

/** Keeps the background dark enough for white text, whatever the clip shows. */
private fun washLevel(value: Float): Int = (value.coerceIn(0f, 1f) * 0.62f * 255f).toInt()

/** A cubic B-spline: it blends neighbours without ever showing the grid. */
internal fun softWeight(distance: Float): Float {
    val d = kotlin.math.abs(distance)
    return when {
        d < 1f -> (4f - 6f * d * d + 3f * d * d * d) / 6f
        d < 2f -> (2f - d).let { it * it * it / 6f }
        else -> 0f
    }
}

internal fun averageInto(cells: FloatArray, pixels: IntArray, side: Int) {
    val span = side / GRID
    val count = (span * span * 255f).coerceAtLeast(1f)
    for (gy in 0 until GRID) for (gx in 0 until GRID) {
        var r = 0
        var g = 0
        var b = 0
        for (y in gy * span until (gy + 1) * span) for (x in gx * span until (gx + 1) * span) {
            val p = pixels[y * side + x]
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
        }
        val at = (gy * GRID + gx) * 3
        cells[at] = r / count
        cells[at + 1] = g / count
        cells[at + 2] = b / count
    }
}

val LocalVideoLight = staticCompositionLocalOf<VideoLight?> { null }

/** Reads the light from [view] while its clip moves. A paused clip keeps the light it had. */
@Composable
internal fun CastVideoLight(view: TextureView?, visible: Boolean, isPlaying: Boolean) {
    val light = LocalVideoLight.current ?: return
    if (view == null || !LocalDazzitMotion.current.enabled || LocalDeepPerformanceMode.current) return
    val context = LocalContext.current
    val everySteps = remember(context) { if (LowEndChipsetProfile.detect(context).disableHeavyBlur) 10 else 4 }
    DisposableEffect(light, view, visible) { onDispose { light.release(view) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(light, view, visible, isPlaying, lifecycle) {
        if (!visible) return@LaunchedEffect
        val picture = Bitmap.createBitmap(CAPTURE, CAPTURE, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(CAPTURE * CAPTURE)
        val place = IntArray(2)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var step = 0
            // After a pause the light settles for about a second, then the loop ends.
            while (isPlaying || step < 26) {
                if (step % everySteps == 0 && view.isAvailable && view.width > 0) {
                    runCatching {
                        view.getBitmap(picture)
                        picture.getPixels(pixels, 0, CAPTURE, 0, 0, CAPTURE, CAPTURE)
                        view.getLocationOnScreen(place)
                        val left = place[0].toFloat()
                        val top = place[1].toFloat()
                        light.take(view, pixels, CAPTURE, Rect(left, top, left + view.width, top + view.height))
                    }
                }
                light.step(view)
                step++
                delay(STEP_MS)
            }
        }
    }
}

/** Tints glass with the part of the clip closest to it, and brightens the edge that faces the clip. */
fun Modifier.litByVideo(shape: Shape): Modifier = composed {
    val light = LocalVideoLight.current ?: return@composed this
    var at by remember { mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { at = it.positionOnScreen() }
        .drawWithCache {
            val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
            val rim = Stroke(2.5.dp.toPx())
            onDrawWithContent {
                val strength = light.strength
                if (strength <= 0.01f) {
                    drawContent()
                    return@onDrawWithContent
                }
                light.frame
                val first = light.near(at.x, at.y)
                val last = light.near(at.x + size.width, at.y + size.height)
                val middle = center
                val away = light.bounds.center - (at + middle)
                val distance = hypot(away.x, away.y)
                val reach = hypot(size.width, size.height) / 2f
                val facing = if (distance < 1f) Offset(-0.7f, -0.7f) else away / distance
                val lit = light.near(at.x + middle.x, at.y + middle.y)
                val glow = lerp(lit, Color.White, 0.45f)
                val shine = (0.35f + lit.luminance() * 0.65f) * strength
                clipPath(path) {
                    drawRect(
                        Brush.linearGradient(
                            listOf(first.copy(alpha = 0.42f * strength), last.copy(alpha = 0.26f * strength)),
                        ),
                    )
                }
                drawContent()
                clipPath(path) {
                    drawPath(
                        path,
                        Brush.linearGradient(
                            0f to glow.copy(alpha = 0.9f * shine),
                            0.55f to glow.copy(alpha = 0.14f * shine),
                            1f to glow.copy(alpha = 0.34f * shine),
                            start = middle + facing * reach,
                            end = middle - facing * reach,
                        ),
                        style = rim,
                    )
                }
            }
        }
}

/** The clip spread softly over the whole background. Draws nothing without a clip. */
@Composable
internal fun VideoWash(modifier: Modifier = Modifier) {
    val light = LocalVideoLight.current ?: return
    if (LocalDeepPerformanceMode.current) return
    Canvas(modifier) {
        if (!light.active) return@Canvas
        light.frame
        drawImage(
            image = light.wash(),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            alpha = light.strength.coerceIn(0f, 1f) * 0.94f,
            filterQuality = FilterQuality.Low,
        )
    }
}
