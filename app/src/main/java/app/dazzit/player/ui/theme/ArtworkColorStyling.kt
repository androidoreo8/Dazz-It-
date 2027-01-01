package app.dazzit.player.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.data.PlayerBackgroundStyle
import app.dazzit.player.data.PlayerElementColorStyle
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.components.EmbeddedArtCache
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Palette sampled from the active track's album artwork for player background and element styling.
 */
@Immutable
data class ArtworkPaletteColors(
    val dominant: Color = Color(0xFF282B36),
    val vibrant: Color = Color(0xFF7FA6FF),
    val secondary: Color = Color(0xFF4F648C),
    val deepAmbient: Color = Color(0xFF101218),
    val isSampled: Boolean = false,
) {
    val onDominant: Color
        get() = if (dominant.luminance() > 0.45f) Color(0xFF111318) else Color(0xFFF6F7FB)

    val onVibrant: Color
        get() = if (vibrant.luminance() > 0.52f) Color(0xFF111318) else Color(0xFFFFFFFF)
}

@Immutable
data class ResolvedPlayerElementColors(
    val primaryAccent: Color,
    val secondaryAccent: Color,
    val onPrimary: Color,
    val containerTint: Color,
    val trackActiveBrush: Brush,
    val buttonBrush: Brush,
)

private val PaletteCache = LruCache<String, ArtworkPaletteColors>(48)

internal fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val l = (cMax + cMin) * 0.5f
    val s = if (delta == 0f) 0f else delta / (1f - kotlin.math.abs(2f * l - 1f))
    val h = when {
        delta == 0f -> 0f
        cMax == r -> 60f * (((g - b) / delta) % 6f)
        cMax == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    return floatArrayOf(if (h < 0f) h + 360f else h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
    val x = c * (1f - kotlin.math.abs(((h / 60f) % 2f) - 1f))
    val m = l - c * 0.5f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f,
    )
}

/**
 * Pure fast quantized hue/luminance extractor operating on a tiny downsampled bitmap.
 */
fun extractArtworkPalette(bitmap: Bitmap?): ArtworkPaletteColors {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) {
        return ArtworkPaletteColors()
    }
    val scaled = if (bitmap.width > 40 || bitmap.height > 40) {
        Bitmap.createScaledBitmap(bitmap, 32, 32, true)
    } else {
        bitmap
    }
    val buckets = IntArray(12)
    val sumR = FloatArray(12)
    val sumG = FloatArray(12)
    val sumB = FloatArray(12)
    var bestVibScore = -1f
    var vibR = 0.45f
    var vibG = 0.58f
    var vibB = 0.92f
    var totalR = 0f
    var totalG = 0f
    var totalB = 0f
    var count = 0

    for (y in 0 until scaled.height) {
        for (x in 0 until scaled.width) {
            val px = scaled.getPixel(x, y)
            val a = (px ushr 24) and 0xFF
            if (a < 128) continue
            val r = ((px shr 16) and 0xFF) / 255f
            val g = ((px shr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            totalR += r
            totalG += g
            totalB += b
            count++

            val hsl = rgbToHsl(r, g, b)
            val bucket = ((hsl[0] / 30f).toInt()).coerceIn(0, 11)
            val weight = if (hsl[1] > 0.16f && hsl[2] in 0.12f..0.86f) 2 else 1
            buckets[bucket] += weight
            sumR[bucket] += r * weight
            sumG[bucket] += g * weight
            sumB[bucket] += b * weight

            val vibScore = hsl[1] * (1f - kotlin.math.abs(hsl[2] - 0.52f) * 1.4f)
            if (vibScore > bestVibScore) {
                bestVibScore = vibScore
                vibR = r
                vibG = g
                vibB = b
            }
        }
    }
    if (scaled !== bitmap) scaled.recycle()
    if (count == 0) return ArtworkPaletteColors()

    var topBucket = 0
    var secondBucket = 0
    for (i in 1 until 12) {
        if (buckets[i] > buckets[topBucket]) {
            secondBucket = topBucket
            topBucket = i
        } else if (i != topBucket && (secondBucket == topBucket || buckets[i] > buckets[secondBucket])) {
            secondBucket = i
        }
    }

    val domColor = if (buckets[topBucket] > 0) {
        Color(
            red = (sumR[topBucket] / buckets[topBucket]).coerceIn(0f, 1f),
            green = (sumG[topBucket] / buckets[topBucket]).coerceIn(0f, 1f),
            blue = (sumB[topBucket] / buckets[topBucket]).coerceIn(0f, 1f),
            alpha = 1f,
        )
    } else {
        Color(totalR / count, totalG / count, totalB / count, 1f)
    }

    val domHsl = rgbToHsl(domColor.red, domColor.green, domColor.blue)
    val vibHsl = rgbToHsl(vibR, vibG, vibB)
    val secondaryColor = if (buckets[secondBucket] > 0 && secondBucket != topBucket) {
        val sr = (sumR[secondBucket] / buckets[secondBucket]).coerceIn(0f, 1f)
        val sg = (sumG[secondBucket] / buckets[secondBucket]).coerceIn(0f, 1f)
        val sb = (sumB[secondBucket] / buckets[secondBucket]).coerceIn(0f, 1f)
        val sh = rgbToHsl(sr, sg, sb)
        hslToColor(sh[0], sh[1].coerceIn(0.28f, 0.78f), sh[2].coerceIn(0.32f, 0.62f))
    } else {
        hslToColor((domHsl[0] + 38f) % 360f, domHsl[1].coerceIn(0.30f, 0.75f), 0.44f)
    }

    val tunedVibrant = hslToColor(vibHsl[0], vibHsl[1].coerceIn(0.42f, 0.90f), vibHsl[2].coerceIn(0.48f, 0.72f))
    val deepAmbient = hslToColor(domHsl[0], domHsl[1].coerceIn(0.25f, 0.68f), 0.11f)
    val tunedDominant = hslToColor(domHsl[0], domHsl[1].coerceIn(0.24f, 0.68f), domHsl[2].coerceIn(0.18f, 0.42f))

    return ArtworkPaletteColors(
        dominant = tunedDominant,
        vibrant = tunedVibrant,
        secondary = secondaryColor,
        deepAmbient = deepAmbient,
        isSampled = true,
    )
}

/**
 * Deterministic fallback palette synthesized from a string key when artwork bytes are unavailable.
 */
fun fallbackPaletteForKey(key: String?): ArtworkPaletteColors {
    if (key.isNullOrBlank()) return ArtworkPaletteColors()
    val hash = key.hashCode().toUInt().toInt() and 0x7FFFFFFF
    val hue = (hash % 360).toFloat()
    return ArtworkPaletteColors(
        dominant = hslToColor(hue, 0.36f, 0.24f),
        vibrant = hslToColor((hue + 14f) % 360f, 0.72f, 0.60f),
        secondary = hslToColor((hue + 46f) % 360f, 0.56f, 0.42f),
        deepAmbient = hslToColor(hue, 0.42f, 0.09f),
        isSampled = false,
    )
}

/** The colour a player already sampled for this song, or null. Never loads artwork. */
internal fun cachedArtworkColor(artworkUri: Uri?, coverUrl: String?, fallbackKey: String?): Color? =
    PaletteCache.get(paletteCacheKey(artworkUri, coverUrl, fallbackKey))?.takeIf { it.isSampled }?.dominant

private fun paletteCacheKey(artworkUri: Uri?, coverUrl: String?, fallbackKey: String?): String = when {
    !coverUrl.isNullOrBlank() -> "url:$coverUrl"
    artworkUri != null -> "uri:$artworkUri"
    !fallbackKey.isNullOrBlank() -> "key:$fallbackKey"
    else -> "empty"
}

@Composable
fun rememberArtworkPalette(
    artworkUri: Uri?,
    coverUrl: String?,
    fallbackKey: String? = null,
): ArtworkPaletteColors {
    val context = LocalContext.current
    val cacheKey = remember(artworkUri, coverUrl, fallbackKey) {
        paletteCacheKey(artworkUri, coverUrl, fallbackKey)
    }
    var palette by remember(cacheKey) {
        mutableStateOf(PaletteCache.get(cacheKey) ?: fallbackPaletteForKey(fallbackKey ?: cacheKey))
    }

    LaunchedEffect(cacheKey) {
        val cached = PaletteCache.get(cacheKey)
        if (cached != null) {
            palette = cached
            return@LaunchedEffect
        }
        val sampled = withContext(Dispatchers.IO) {
            val bitmap: Bitmap? = when {
                artworkUri != null -> runCatching {
                    EmbeddedArtCache.load(context, artworkUri, maxDimPx = 64)?.asAndroidBitmap()
                        ?: context.contentResolver.openInputStream(artworkUri)?.use { stream ->
                            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                            BitmapFactory.decodeStream(stream, null, opts)
                        }
                }.getOrNull()
                !coverUrl.isNullOrBlank() -> runCatching {
                    val loader = coil.Coil.imageLoader(context)
                    val request = ImageRequest.Builder(context)
                        .data(upgradeYouTubeArtworkUrl(coverUrl))
                        .size(64, 64)
                        .allowHardware(false)
                        .build()
                    val result = loader.execute(request)
                    if (result is SuccessResult) {
                        val drawable = result.drawable
                        val bmp = Bitmap.createBitmap(
                            drawable.intrinsicWidth.coerceIn(1, 64),
                            drawable.intrinsicHeight.coerceIn(1, 64),
                            Bitmap.Config.ARGB_8888,
                        )
                        val canvas = android.graphics.Canvas(bmp)
                        drawable.setBounds(0, 0, canvas.width, canvas.height)
                        drawable.draw(canvas)
                        bmp
                    } else null
                }.getOrNull()
                else -> null
            }
            if (bitmap != null) {
                extractArtworkPalette(bitmap)
            } else {
                null
            }
        }
        if (sampled != null && sampled.isSampled) {
            PaletteCache.put(cacheKey, sampled)
            app.dazzit.player.ui.components.coverColorRevision.update { it + 1 }
            palette = sampled
        }
    }
    return palette
}

private fun androidx.compose.ui.graphics.ImageBitmap.asAndroidBitmap(): Bitmap? {
    return try {
        val bmp = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val buffer = IntArray(bmp.width * bmp.height)
        readPixels(buffer, 0, 0, bmp.width, bmp.height)
        bmp.setPixels(buffer, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        bmp
    } catch (_: Throwable) {
        null
    }
}

/**
 * Applies user-selected [PlayerBackgroundStyle] tinted by extracted artwork palette colors.
 */
fun Modifier.playerBackgroundStyled(
    style: PlayerBackgroundStyle,
    palette: ArtworkPaletteColors,
    baseSurface: Color,
): Modifier = composed {
    when (style) {
        PlayerBackgroundStyle.DEFAULT -> this.background(baseSurface)
        PlayerBackgroundStyle.SHADED -> this.background(
            Brush.verticalGradient(
                listOf(
                    lerpColor(baseSurface, palette.deepAmbient, 0.72f),
                    baseSurface.copy(alpha = 0.96f),
                    Color(0xFF07080C),
                ),
            ),
        )
        PlayerBackgroundStyle.COLORED -> this.background(
            Brush.verticalGradient(
                listOf(
                    lerpColor(palette.dominant, palette.deepAmbient, 0.25f),
                    palette.deepAmbient,
                ),
            ),
        )
        PlayerBackgroundStyle.GRADIENT -> this.background(
            Brush.linearGradient(
                listOf(
                    palette.dominant,
                    lerpColor(palette.secondary, palette.deepAmbient, 0.55f),
                    palette.deepAmbient,
                ),
            ),
        )
        PlayerBackgroundStyle.APPLE_BLURRED -> this.background(
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to lerpColor(palette.vibrant, palette.dominant, 0.58f),
                    0.38f to palette.dominant,
                    0.76f to lerpColor(palette.secondary, palette.deepAmbient, 0.65f),
                    1.0f to palette.deepAmbient,
                ),
            ),
        )
    }
}

/**
 * Computes active button/seekbar/accent colors based on [PlayerElementColorStyle].
 */
fun resolvePlayerElementColors(
    style: PlayerElementColorStyle,
    palette: ArtworkPaletteColors,
    fallbackPrimary: Color,
    fallbackContainer: Color,
    fallbackOnPrimary: Color,
): ResolvedPlayerElementColors {
    return when (style) {
        PlayerElementColorStyle.DEFAULT -> ResolvedPlayerElementColors(
            primaryAccent = fallbackPrimary,
            secondaryAccent = fallbackPrimary.copy(alpha = 0.72f),
            onPrimary = fallbackOnPrimary,
            containerTint = fallbackContainer,
            trackActiveBrush = Brush.horizontalGradient(listOf(fallbackPrimary, fallbackPrimary)),
            buttonBrush = Brush.linearGradient(listOf(fallbackPrimary, fallbackPrimary)),
        )
        PlayerElementColorStyle.SHADED -> {
            val accent = lerpColor(fallbackPrimary, palette.dominant, 0.55f)
            val tint = lerpColor(fallbackContainer, palette.deepAmbient, 0.62f)
            ResolvedPlayerElementColors(
                primaryAccent = accent,
                secondaryAccent = palette.secondary,
                onPrimary = Color.White,
                containerTint = tint,
                trackActiveBrush = Brush.horizontalGradient(listOf(palette.secondary, accent)),
                buttonBrush = Brush.linearGradient(listOf(palette.dominant, accent)),
            )
        }
        PlayerElementColorStyle.COLORED -> ResolvedPlayerElementColors(
            primaryAccent = palette.vibrant,
            secondaryAccent = palette.dominant,
            onPrimary = palette.onVibrant,
            containerTint = palette.dominant.copy(alpha = 0.42f),
            trackActiveBrush = Brush.horizontalGradient(listOf(palette.vibrant, palette.vibrant)),
            buttonBrush = Brush.linearGradient(listOf(palette.vibrant, palette.vibrant)),
        )
        PlayerElementColorStyle.GRADIENT -> ResolvedPlayerElementColors(
            primaryAccent = palette.vibrant,
            secondaryAccent = palette.secondary,
            onPrimary = palette.onVibrant,
            containerTint = palette.dominant.copy(alpha = 0.48f),
            trackActiveBrush = Brush.horizontalGradient(listOf(palette.vibrant, palette.secondary)),
            buttonBrush = Brush.linearGradient(listOf(palette.vibrant, palette.secondary)),
        )
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = a.alpha + (b.alpha - a.alpha) * f,
    )
}
