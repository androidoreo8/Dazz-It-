package app.dazzit.player.ui.components

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.CardGradientStyle
import kotlin.math.abs

internal fun libraryCardArtPx(style: CardGradientStyle, resolutionPx: Int): Int =
    if (style == CardGradientStyle.PIXELATED) 28 else resolutionPx

/**
 * Shared artwork + customizable gradient overlay backdrop for Library cards.
 * Supports Default, Blur, Black, White, Pixelated, Frosted Glass, Liquid Glass, and Album Color.
 */
@Composable
fun LibraryCardArtworkLayer(
    uri: Uri?,
    trackKey: String,
    contentDescription: String?,
    gradientStyle: CardGradientStyle,
    resolutionPx: Int,
    isHorizontalGradient: Boolean,
    isFocused: Boolean = true,
    shape: Shape = RoundedCornerShape(12.dp),
    modifier: Modifier = Modifier,
    coverUrl: String = "",
) {
    val surface = MaterialTheme.colorScheme.surface
    val albumAccent = if (gradientStyle == CardGradientStyle.ALBUM_COLOR || gradientStyle == CardGradientStyle.PIXELATED) {
        uri?.let { EmbeddedArtCache.getAccentColor(it) } ?: remember(trackKey) {
            val h = abs(trackKey.hashCode())
            val hue = (h % 360).toFloat()
            Color.hsl(hue = hue, saturation = 0.62f, lightness = 0.42f)
        }
    } else Color.Unspecified

    val skipBlur = LocalDeepPerformanceMode.current || rememberWeakChip()
    Box(modifier = modifier) {
        val artMod = when {
            !skipBlur && gradientStyle == CardGradientStyle.BLUR && Build.VERSION.SDK_INT >= 31 -> {
                Modifier
                    .fillMaxSize()
                    .blur(12.dp)
            }
            !skipBlur && gradientStyle == CardGradientStyle.FROSTED_GLASS && Build.VERSION.SDK_INT >= 31 -> {
                Modifier
                    .fillMaxSize()
                    .blur(6.dp)
            }
            else -> Modifier.fillMaxSize()
        }

        StitchTrackArtwork(
            uri = uri,
            contentDescription = contentDescription,
            maxDimPx = libraryCardArtPx(gradientStyle, resolutionPx),
            coverUrl = coverUrl,
            modifier = artMod,
        )

        when (gradientStyle) {
            CardGradientStyle.DEFAULT -> {
                val brush = remember(isHorizontalGradient, isFocused, surface) {
                    if (isHorizontalGradient) {
                        Brush.horizontalGradient(
                            0.0f to surface.copy(alpha = if (isFocused) 0.96f else 0.88f),
                            0.55f to surface.copy(alpha = 0.78f),
                            1.0f to surface.copy(alpha = 0.34f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to surface.copy(alpha = 0.16f),
                            0.52f to surface.copy(alpha = 0.78f),
                            1.0f to surface,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(brush),
                )
            }

            CardGradientStyle.BLUR -> {
                val veilAlpha = if (!skipBlur && Build.VERSION.SDK_INT >= 31) 0.62f else 0.78f
                val brush = remember(isHorizontalGradient, veilAlpha, surface) {
                    if (isHorizontalGradient) {
                        Brush.horizontalGradient(
                            0.0f to surface.copy(alpha = 0.88f),
                            0.58f to surface.copy(alpha = veilAlpha),
                            1.0f to surface.copy(alpha = 0.24f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to surface.copy(alpha = 0.18f),
                            0.55f to surface.copy(alpha = veilAlpha),
                            1.0f to surface.copy(alpha = 0.92f),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(brush),
                )
            }

            CardGradientStyle.BLACK -> {
                val brush = remember(isHorizontalGradient) {
                    if (isHorizontalGradient) {
                        Brush.horizontalGradient(
                            0.0f to Color.Black,
                            0.58f to Color.Black.copy(alpha = 0.82f),
                            1.0f to Color.Black.copy(alpha = 0.22f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.14f),
                            0.52f to Color.Black.copy(alpha = 0.80f),
                            1.0f to Color.Black,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(brush),
                )
            }

            CardGradientStyle.WHITE -> {
                val brush = remember(isHorizontalGradient) {
                    if (isHorizontalGradient) {
                        Brush.horizontalGradient(
                            0.0f to Color(0xFFF6F8FC).copy(alpha = 0.96f),
                            0.58f to Color(0xFFF6F8FC).copy(alpha = 0.80f),
                            1.0f to Color(0xFFF6F8FC).copy(alpha = 0.24f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to Color(0xFFF6F8FC).copy(alpha = 0.14f),
                            0.50f to Color(0xFFF6F8FC).copy(alpha = 0.78f),
                            1.0f to Color(0xFFF6F8FC).copy(alpha = 0.96f),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(brush),
                )
            }

            CardGradientStyle.PIXELATED -> {
                PixelatedGradientMask(
                    baseColor = surface,
                    accentColor = albumAccent,
                    horizontal = isHorizontalGradient,
                )
            }

            CardGradientStyle.FROSTED_GLASS -> {
                val brush = remember(surface) {
                    Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.24f),
                        0.55f to surface.copy(alpha = 0.62f),
                        1.0f to surface.copy(alpha = 0.86f),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(brush)
                        .border(1.dp, Color.White.copy(alpha = 0.28f), shape),
                )
            }

            CardGradientStyle.LIQUID_GLASS -> {
                val brush = remember(surface) {
                    Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.34f),
                        0.22f to Color.Transparent,
                        0.60f to surface.copy(alpha = 0.56f),
                        1.0f to surface.copy(alpha = 0.90f),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(brush),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val sheen = Brush.linearGradient(
                                0.0f to Color.White.copy(alpha = 0.28f),
                                0.35f to Color.Transparent,
                                start = Offset.Zero,
                                end = Offset(size.width * 0.8f, size.height * 0.45f),
                            )
                            onDrawBehind { drawRect(brush = sheen) }
                        },
                )
            }

            CardGradientStyle.ALBUM_COLOR -> {
                val brush = remember(isHorizontalGradient, albumAccent, surface) {
                    val darkAccent = Color(
                        red = albumAccent.red * 0.52f,
                        green = albumAccent.green * 0.52f,
                        blue = albumAccent.blue * 0.52f,
                        alpha = 0.96f,
                    )
                    if (isHorizontalGradient) {
                        Brush.horizontalGradient(
                            0.0f to darkAccent,
                            0.55f to albumAccent.copy(alpha = 0.72f),
                            1.0f to surface.copy(alpha = 0.24f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to albumAccent.copy(alpha = 0.14f),
                            0.48f to albumAccent.copy(alpha = 0.68f),
                            1.0f to darkAccent,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(brush),
                )
            }
        }
    }
}

@Composable
private fun BoxScope.PixelatedGradientMask(
    baseColor: Color,
    accentColor: Color,
    horizontal: Boolean,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cols = 12
        val rows = 8
        val cellW = size.width / cols
        val cellH = size.height / rows
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val t = if (horizontal) {
                    1f - (c.toFloat() / (cols - 1).coerceAtLeast(1))
                } else {
                    r.toFloat() / (rows - 1).coerceAtLeast(1)
                }
                val alpha = (0.14f + t * 0.80f).coerceIn(0.14f, 0.94f)
                val mix = if ((r + c) % 3 == 0) accentColor.copy(alpha = alpha * 0.35f) else baseColor.copy(alpha = alpha)
                drawRect(
                    color = mix,
                    topLeft = Offset(c * cellW, r * cellH),
                    size = Size(cellW + 0.5f, cellH + 0.5f),
                )
            }
        }
    }
}

@Composable
fun cardTitleColorForGradient(style: CardGradientStyle): Color = when (style) {
    CardGradientStyle.BLACK -> Color(0xFFF6F7FB)
    CardGradientStyle.WHITE -> Color(0xFF12151C)
    CardGradientStyle.ALBUM_COLOR -> Color(0xFFF7F8FC)
    else -> MaterialTheme.colorScheme.onSurface
}

@Composable
fun cardSubtitleColorForGradient(style: CardGradientStyle): Color = when (style) {
    CardGradientStyle.BLACK -> Color(0xFFBDC3D1)
    CardGradientStyle.WHITE -> Color(0xFF3E4554)
    CardGradientStyle.ALBUM_COLOR -> Color(0xFFE0E5F0)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
