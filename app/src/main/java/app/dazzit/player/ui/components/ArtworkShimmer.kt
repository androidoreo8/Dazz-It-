package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.ui.theme.LocalDazzitMotion

/** What the shared artwork placeholder should do for one tile. */
internal enum class ArtworkPlaceholderEffect {
    /** Artwork is ready: draw nothing, the real image shows. */
    NONE,

    /** Artwork is still loading: keep sweeping until it arrives or is confirmed missing. */
    LOADING_SWEEP,

    /** Artwork is confirmed missing: sweep exactly once, then settle to the static note. */
    MISSING_SWEEP_ONCE,

    /** Reduced motion, Deep Performance Mode or a weak DAP: no sweep, static placeholder. */
    STATIC,
}

/**
 * Decides the placeholder effect. Loading and missing are mutually exclusive at the call
 * sites; if both were ever set, the confirmed miss wins so the tile settles instead of
 * sweeping forever.
 */
internal fun artworkPlaceholderEffect(
    loading: Boolean,
    artMissing: Boolean,
    motionEnabled: Boolean,
    deepPerf: Boolean,
    weakDevice: Boolean = false,
): ArtworkPlaceholderEffect {
    if (!loading && !artMissing) return ArtworkPlaceholderEffect.NONE
    if (!motionEnabled || deepPerf || weakDevice) return ArtworkPlaceholderEffect.STATIC
    return if (artMissing) ArtworkPlaceholderEffect.MISSING_SWEEP_ONCE else ArtworkPlaceholderEffect.LOADING_SWEEP
}

internal fun shouldAnimateArtworkShimmer(
    loading: Boolean,
    artMissing: Boolean,
    motionEnabled: Boolean,
    deepPerf: Boolean,
): Boolean =
    artworkPlaceholderEffect(loading, artMissing, motionEnabled, deepPerf) == ArtworkPlaceholderEffect.LOADING_SWEEP

/**
 * A plain ease in and out. CubicBezierEasing(0.35f, 0f, 0.65f, 1f) is almost this same curve, but so close to
 * a straight line in time that Compose cannot solve it just before the end and throws. 60 Hz screens land
 * exactly there (54 frames of 16,666,666 ns in 900 ms), which closed the app.
 */
internal val ArtworkSweepEase = Easing { it * it * (3f - 2f * it) }

/** The sweep band is offscreen once a one-shot sweep settles at 1f, so nothing animates after it. */
internal fun artworkSweepBandVisible(progress: Float): Boolean = progress < 1f

@Composable
internal fun Modifier.artworkLoadingShimmer(
    loading: Boolean,
    artMissing: Boolean,
    showMissingNote: Boolean,
): Modifier {
    if (!loading && !artMissing) return this
    val motion = LocalDazzitMotion.current
    val context = LocalContext.current
    val weakDevice = remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
    val effect = artworkPlaceholderEffect(
        loading = loading,
        artMissing = artMissing,
        motionEnabled = motion.enabled,
        deepPerf = LocalDeepPerformanceMode.current,
        weakDevice = weakDevice,
    )
    val loadingProgress = if (effect == ArtworkPlaceholderEffect.LOADING_SWEEP) {
        rememberInfiniteTransition(label = "artworkLoading").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(motion.duration(1300), easing = ArtworkSweepEase),
            ),
            label = "artworkSweep",
        )
    } else null
    // One bounded sweep for a confirmed miss. It settles at 1f (band offscreen) and never
    // restarts unless this placeholder leaves and re-enters composition, so a list of
    // missing tiles costs one short draw-phase pass each, not an endless animation.
    val missingSweep = if (effect == ArtworkPlaceholderEffect.MISSING_SWEEP_ONCE) {
        val anim = remember { Animatable(0f) }
        LaunchedEffect(anim) {
            anim.animateTo(1f, tween(motion.duration(900), easing = ArtworkSweepEase))
        }
        anim
    } else null
    val colors = MaterialTheme.colorScheme
    val base = colors.surfaceContainerHigh
    val accent = colors.primary
    val foreground = colors.onSurface
    val note = if (artMissing && showMissingNote) rememberVectorPainter(Icons.Outlined.MusicNote) else null
    val noteColor = colors.onSurfaceVariant.copy(alpha = 0.48f)
    return drawWithCache {
        val background = Brush.linearGradient(listOf(base, lerp(base, accent, 0.08f), base))
        val span = size.minDimension * 0.9f
        // The band spans x + y = 0..span. Move the cached brush entirely offscreen at both ends.
        val band = if ((loadingProgress != null || missingSweep != null) && span > 0f) {
            Brush.linearGradient(
                listOf(accent.copy(alpha = 0f), lerp(accent, foreground, 0.65f).copy(alpha = 0.16f), accent.copy(alpha = 0f)),
                start = Offset.Zero,
                end = Offset(span / 2f, span / 2f),
            )
        } else null
        val noteTint = if (note != null) ColorFilter.tint(noteColor) else null
        onDrawBehind {
            drawRect(background)
            // Read the sweep clock only while drawing so the tile never recomposes per frame.
            val progress = loadingProgress?.value ?: missingSweep?.value
            if (band != null && progress != null && artworkSweepBandVisible(progress)) {
                val x = progress * (size.width + size.height + span) - span
                clipRect {
                    translate(left = x) {
                        drawRect(band, topLeft = Offset(-size.height, 0f), size = Size(size.height + span, size.height))
                    }
                }
            }
            if (note != null) {
                val side = (size.minDimension * 0.4f).coerceAtMost(56.dp.toPx())
                translate((size.width - side) / 2f, (size.height - side) / 2f) {
                    with(note) { draw(Size(side, side), colorFilter = noteTint) }
                }
            }
        }
    }
}
