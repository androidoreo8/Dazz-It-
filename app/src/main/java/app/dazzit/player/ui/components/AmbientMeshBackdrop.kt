package app.dazzit.player.ui.components

import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Slow-drifting GPU-friendly ambient mesh gradient sampled from active album artwork accent hues.
 */
@Composable
fun AmbientAlbumMeshBackdrop(
    trackUri: Uri?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val motion = LocalDazzitMotion.current
    val primaryFallback = MaterialTheme.colorScheme.primary
    val tertiaryFallback = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surface

    val uriKey = trackUri?.toString()
    var sampledAccent by remember(uriKey) {
        mutableStateOf(trackUri?.let { EmbeddedArtCache.getAccentColor(it) })
    }
    LaunchedEffect(uriKey) {
        if (trackUri != null && sampledAccent == null && !EmbeddedArtCache.isKnownMiss(trackUri)) {
            EmbeddedArtCache.load(context, trackUri, maxDimPx = 160)
            sampledAccent = EmbeddedArtCache.getAccentColor(trackUri)
        }
    }

    val rawAccent = sampledAccent ?: primaryFallback
    val colorA by animateColorAsState(
        targetValue = lerp(rawAccent, primaryFallback, 0.24f),
        animationSpec = motion.smoothSpringSpec(),
        label = "meshColorA",
    )
    val colorB by animateColorAsState(
        targetValue = Color(
            red = ((rawAccent.red * 0.65f + tertiaryFallback.red * 0.55f)).coerceIn(0f, 1f),
            green = ((rawAccent.green * 0.50f + tertiaryFallback.green * 0.65f)).coerceIn(0f, 1f),
            blue = ((rawAccent.blue * 0.72f + surfaceColor.blue * 0.28f)).coerceIn(0f, 1f),
        ),
        animationSpec = motion.smoothSpringSpec(),
        label = "meshColorB",
    )
    val colorC by animateColorAsState(
        targetValue = lerp(rawAccent, surfaceColor, 0.45f),
        animationSpec = motion.smoothSpringSpec(),
        label = "meshColorC",
    )

    val phase = if (motion.enabled) {
        val driftTransition = rememberInfiniteTransition(label = "ambientMeshDrift")
        val driftPhase by driftTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isPlaying) 14000 else 24000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "ambientMeshPhase",
        )
        driftPhase
    } else {
        0.7f
    }

    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        modifier.blur(36.dp)
    } else {
        modifier
    }

    Canvas(modifier = blurMod.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val orbAlpha = if (isPlaying) 0.42f else 0.24f

        val p1 = Offset(
            x = w * (0.28f + 0.14f * cos(phase)),
            y = h * (0.22f + 0.11f * sin(phase * 0.9f)),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colorA.copy(alpha = orbAlpha), Color.Transparent),
                center = p1,
                radius = size.maxDimension * 0.62f,
            ),
            center = p1,
            radius = size.maxDimension * 0.62f,
        )

        val p2 = Offset(
            x = w * (0.76f + 0.14f * sin(phase + 1.8f)),
            y = h * (0.38f + 0.13f * cos(phase * 1.1f)),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colorB.copy(alpha = orbAlpha * 0.92f), Color.Transparent),
                center = p2,
                radius = size.maxDimension * 0.58f,
            ),
            center = p2,
            radius = size.maxDimension * 0.58f,
        )

        val p3 = Offset(
            x = w * (0.48f + 0.16f * cos(phase * 0.75f + 3.1f)),
            y = h * (0.72f + 0.10f * sin(phase + 2.4f)),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colorC.copy(alpha = orbAlpha * 0.85f), Color.Transparent),
                center = p3,
                radius = size.maxDimension * 0.64f,
            ),
            center = p3,
            radius = size.maxDimension * 0.64f,
        )
    }
}
