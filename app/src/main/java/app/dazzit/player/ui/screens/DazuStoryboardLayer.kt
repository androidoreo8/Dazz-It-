package app.dazzit.player.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.dazzit.player.core.EvaluatedStoryboardSprite
import app.dazzit.player.core.OsuStoryboard
import app.dazzit.player.core.StoryboardOrigin
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Normalized anchor pivot `(anchorX, anchorY)` in `0..1` for each osu! [StoryboardOrigin].
 */
internal fun StoryboardOrigin.anchorFactors(): Pair<Float, Float> = when (this) {
    StoryboardOrigin.TopLeft -> 0f to 0f
    StoryboardOrigin.TopCentre -> 0.5f to 0f
    StoryboardOrigin.TopRight -> 1f to 0f
    StoryboardOrigin.CentreLeft -> 0f to 0.5f
    StoryboardOrigin.Centre -> 0.5f to 0.5f
    StoryboardOrigin.CentreRight -> 1f to 0.5f
    StoryboardOrigin.BottomLeft -> 0f to 1f
    StoryboardOrigin.BottomCentre -> 0.5f to 1f
    StoryboardOrigin.BottomRight -> 1f to 1f
}

/**
 * Cached bitmap paired with its original unscaled pixel dimensions so power-of-two downsampling
 * saves RAM on DAPs without shrinking sprites or shifting origin anchors in `640x480` space.
 */
internal data class CachedStoryboardBitmap(
    val image: ImageBitmap,
    val originalWidth: Int,
    val originalHeight: Int,
)

/**
 * Lazy byte-bounded LRU bitmap cache tuned for DAPs and low-memory Android devices.
 * Decodes off the UI thread with power-of-two downsampling and tracks missing paths so
 * repeated frames never stall on disk I/O.
 */
class StoryboardBitmapCache(
    maxBytes: Int = defaultCacheBudgetBytes(),
    private val maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
) {
    private val cache = object : LruCache<String, CachedStoryboardBitmap>(maxBytes.coerceAtLeast(MIN_CACHE_BYTES)) {
        override fun sizeOf(key: String, value: CachedStoryboardBitmap): Int =
            (value.image.width.toLong() * value.image.height.toLong() * 4L)
                .coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }
    private val inflight = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val missing = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    /**
     * Returns the cached bitmap immediately if resident, or schedules a background decode and
     * invokes [onLoaded] once available.
     */
    internal fun getOrLoadAsync(
        key: String,
        resolveFile: (String) -> File?,
        scope: CoroutineScope,
        onLoaded: () -> Unit,
    ): CachedStoryboardBitmap? {
        cache.get(key)?.let { return it }
        if (key in missing) return null
        if (!inflight.add(key)) return null

        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val file = resolveFile(key) ?: return@runCatching null
                    decodeSampledBitmap(file, maxDimensionPx)
                }.getOrNull()
            }
            inflight.remove(key)
            if (decoded != null) {
                cache.put(key, decoded)
                onLoaded()
            } else if (missing.size < MAX_MISSING_ENTRIES) {
                missing.add(key)
            }
        }
        return null
    }

    fun clear() {
        cache.evictAll()
        inflight.clear()
        missing.clear()
    }

    companion object {
        private const val MIN_CACHE_BYTES = 4 * 1024 * 1024
        private const val MAX_CACHE_BYTES = 24 * 1024 * 1024
        private const val DEFAULT_MAX_DIMENSION_PX = 960
        private const val MAX_MISSING_ENTRIES = 256

        fun defaultCacheBudgetBytes(): Int {
            val heapBudget = (Runtime.getRuntime().maxMemory() / 12L).toInt()
            return heapBudget.coerceIn(MIN_CACHE_BYTES, MAX_CACHE_BYTES)
        }

        internal fun computeInSampleSize(rawWidth: Int, rawHeight: Int, maxDimPx: Int): Int {
            if (rawWidth <= 0 || rawHeight <= 0 || maxDimPx <= 0) return 1
            var sample = 1
            while (max(rawWidth / sample, rawHeight / sample) > maxDimPx) {
                sample *= 2
            }
            return sample.coerceAtLeast(1)
        }

        private fun decodeSampledBitmap(file: File, maxDimPx: Int): CachedStoryboardBitmap? {
            if (!file.isFile) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) return null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(rawW, rawH, maxDimPx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = try {
                BitmapFactory.decodeFile(file.absolutePath, opts)
            } catch (_: OutOfMemoryError) {
                null
            } ?: return null
            return CachedStoryboardBitmap(
                image = bitmap.asImageBitmap(),
                originalWidth = rawW,
                originalHeight = rawH,
            )
        }
    }
}

/**
 * Renders [EvaluatedStoryboardSprite] layers in `640x480` virtual coordinate space scaled cleanly
 * behind `dazu!`. Strictly bypassed when [LocalDeepPerformanceMode] is enabled.
 */
@Composable
fun DazuStoryboardLayer(
    sprites: List<EvaluatedStoryboardSprite>,
    resolveAssetFile: (String) -> File?,
    modifier: Modifier = Modifier,
    layerAlpha: Float = 1f,
    fillViewport: Boolean = false,
) {
    if (LocalDeepPerformanceMode.current || sprites.isEmpty() || layerAlpha <= 0.01f) return

    val scope = rememberCoroutineScope()
    val cache = remember(resolveAssetFile) { StoryboardBitmapCache() }
    var decodeRevision by remember(resolveAssetFile) { mutableIntStateOf(0) }

    DisposableEffect(cache) {
        onDispose { cache.clear() }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        // Read decodeRevision so newly decoded sprites trigger a redraw immediately.
        @Suppress("UNUSED_EXPRESSION")
        decodeRevision

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val virtualScale = if (fillViewport) {
            max(w / OsuStoryboard.STAGE_WIDTH, h / OsuStoryboard.STAGE_HEIGHT)
        } else {
            min(w / OsuStoryboard.STAGE_WIDTH, h / OsuStoryboard.STAGE_HEIGHT)
        }
        val offsetX = (w - OsuStoryboard.STAGE_WIDTH * virtualScale) * 0.5f
        val offsetY = (h - OsuStoryboard.STAGE_HEIGHT * virtualScale) * 0.5f

        for (sprite in sprites) {
            val alpha = (sprite.opacity * layerAlpha).coerceIn(0f, 1f)
            if (alpha <= 0.005f) continue
            if (abs(sprite.scaleX) <= 0.001f || abs(sprite.scaleY) <= 0.001f) continue

            val entry = cache.getOrLoadAsync(
                key = sprite.filePath,
                resolveFile = resolveAssetFile,
                scope = scope,
                onLoaded = { decodeRevision++ },
            ) ?: continue

            val srcW = entry.image.width
            val srcH = entry.image.height
            val dstW = entry.originalWidth
            val dstH = entry.originalHeight
            if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) continue

            val (anchorX, anchorY) = sprite.origin.anchorFactors()
            val pivotX = offsetX + sprite.x * virtualScale
            val pivotY = offsetY + sprite.y * virtualScale
            val sx = sprite.scaleX * virtualScale * (if (sprite.flipH) -1f else 1f)
            val sy = sprite.scaleY * virtualScale * (if (sprite.flipV) -1f else 1f)
            val degrees = (sprite.rotation * (180.0 / PI)).toFloat()

            val drawTopLeftX = -dstW * anchorX
            val drawTopLeftY = -dstH * anchorY

            val r = sprite.colorR.coerceIn(0, 255)
            val g = sprite.colorG.coerceIn(0, 255)
            val b = sprite.colorB.coerceIn(0, 255)
            val colorFilter = if (r < 255 || g < 255 || b < 255) {
                ColorFilter.tint(Color(r, g, b, 255), BlendMode.Modulate)
            } else {
                null
            }
            val blendMode = if (sprite.additive) BlendMode.Plus else BlendMode.SrcOver

            withTransform({
                translate(left = pivotX, top = pivotY)
                if (abs(degrees) > 0.01f) {
                    rotate(degrees = degrees, pivot = Offset.Zero)
                }
                scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero)
            }) {
                drawImage(
                    image = entry.image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(srcW, srcH),
                    dstOffset = IntOffset(drawTopLeftX.roundToInt(), drawTopLeftY.roundToInt()),
                    dstSize = IntSize(dstW, dstH),
                    alpha = alpha,
                    colorFilter = colorFilter,
                    blendMode = blendMode,
                )
            }
        }
    }
}
