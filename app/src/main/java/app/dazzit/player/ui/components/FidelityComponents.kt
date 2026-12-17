package app.dazzit.player.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.ui.theme.MonoSmStyle

/**
 * Read-only fidelity pill driven strictly by [OutputStatus] from [FidelityEngine].
 */
@Composable
fun FidelityStatusPill(
    status: OutputStatus,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val label = when (status) {
        OutputStatus.BIT_PERFECT -> "BIT-PERFECT"
        OutputStatus.PROCESSING -> "PROCESSING"
        OutputStatus.LOSSY -> "LOSSY"
        OutputStatus.IDLE -> "IDLE"
    }
    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val tint by animateColorAsState(
        targetValue = when (status) {
            OutputStatus.BIT_PERFECT -> MaterialTheme.colorScheme.primary
            OutputStatus.PROCESSING -> MaterialTheme.colorScheme.secondary
            OutputStatus.LOSSY -> MaterialTheme.colorScheme.tertiary
            OutputStatus.IDLE -> MaterialTheme.colorScheme.outline
        },
        animationSpec = motion.tweenSpec(280),
        label = "fidelityTint",
    )
    val bg by animateColorAsState(
        targetValue = when (status) {
            OutputStatus.BIT_PERFECT -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            OutputStatus.PROCESSING -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            OutputStatus.LOSSY -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
            OutputStatus.IDLE -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = motion.tweenSpec(280),
        label = "fidelityBg",
    )
    val icon = when (status) {
        OutputStatus.BIT_PERFECT -> Icons.Outlined.Verified
        OutputStatus.PROCESSING -> Icons.Outlined.Tune
        OutputStatus.LOSSY -> Icons.Outlined.GraphicEq
        OutputStatus.IDLE -> Icons.Outlined.PauseCircle
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, tint.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("fidelity_status_pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(tint)
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MonoSmStyle,
            color = tint,
        )
    }
}

@Composable
fun RenegotiationStatusPill(
    playbackState: app.dazzit.player.core.PlaybackState,
    modifier: Modifier = Modifier,
) {
    val target = (playbackState as? app.dazzit.player.core.PlaybackState.RenegotiatingHardware)?.targetFormat
        ?: return
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
                RoundedCornerShape(999.dp),
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("renegotiation_status_pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "LOCK ${target.sampleRate / 1000}k/${target.bitDepth}b",
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/**
 * Shared wave clock state synchronizing startup wave splash and directional background ribbons.
 */
@androidx.compose.runtime.Stable
class XmbWaveState {
    var travelPhase by androidx.compose.runtime.mutableFloatStateOf(0f)
    var directionalVelocity by androidx.compose.runtime.mutableFloatStateOf(0f)
    var splashBoostActive by androidx.compose.runtime.mutableStateOf(true)
    var splashSpeedFactor by androidx.compose.runtime.mutableFloatStateOf(0.75f)
    var splashPulse by androidx.compose.runtime.mutableFloatStateOf(0.15f)
}

@Composable
fun rememberXmbWaveState(): XmbWaveState =
    androidx.compose.runtime.remember { XmbWaveState() }

internal fun computeTargetSplashWaveFactor(
    splashBoostActive: Boolean,
    splashPulse: Float,
): Float = if (splashBoostActive) {
    (0.72f + 0.53f * splashPulse.coerceIn(0f, 1f)).coerceIn(0.65f, 1.25f)
} else {
    0.0f
}

internal fun sampleXmbRibbonY(
    u: Float,
    heightPx: Float,
    centerFrac: Float,
    ampFrac: Float,
    freq: Float,
    phaseOffset: Float,
    travelRad: Float,
): Float {
    val envelope = 0.65f + 0.35f * kotlin.math.sin(u * kotlin.math.PI.toFloat())
    val theta = u * freq * 2.0f * kotlin.math.PI.toFloat() + phaseOffset * 2.0f * kotlin.math.PI.toFloat() - travelRad
    val primarySine = kotlin.math.sin(theta)
    val secondaryHarmonic = kotlin.math.cos(theta * 0.65f - phaseOffset * 1.4f)
    return heightPx * centerFrac + (primarySine * 0.72f + secondaryHarmonic * 0.28f) * heightPx * ampFrac * envelope
}

/**
 * Sony XrossMediaBar / PSP Go inspired multi-strand flowing silk ribbon wallpaper.
 * Shifts phase directionally when moving left or right between primary pages and accelerates smoothly
 * during the launch splash screen before settling back to idle wave velocity.
 */
@Composable
fun XmbPspGoWallpaper(
    pageIndex: Float,
    darkTheme: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    waveState: XmbWaveState = rememberXmbWaveState(),
) {
    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val prevPage = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(pageIndex) }

    androidx.compose.runtime.LaunchedEffect(pageIndex, motion.enabled) {
        val delta = pageIndex - prevPage.floatValue
        prevPage.floatValue = pageIndex
        if (kotlin.math.abs(delta) > 0.01f) {
            if (motion.enabled) {
                // Moving left (e.g. Library 1 -> Home 0, delta < 0) injects negative velocity (leftward sweep);
                // moving right (delta > 0) injects positive velocity (rightward sweep).
                val impulse = delta.coerceIn(-2.5f, 2.5f) * 2.4f
                waveState.directionalVelocity = (waveState.directionalVelocity + impulse).coerceIn(-6.5f, 6.5f)
            } else {
                waveState.travelPhase += delta * 1.2f
            }
        }
    }

    val animatedPageOffset by androidx.compose.animation.core.animateFloatAsState(
        targetValue = pageIndex,
        animationSpec = if (motion.enabled) {
            androidx.compose.animation.core.tween(
                durationMillis = motion.duration(820),
                easing = app.dazzit.player.ui.theme.AppleEase,
            )
        } else {
            androidx.compose.animation.core.snap()
        },
        label = "xmbPagePhase",
    )

    androidx.compose.runtime.LaunchedEffect(motion.enabled, isPlaying) {
        if (!motion.enabled) {
            waveState.splashSpeedFactor = 0f
            waveState.splashPulse = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val targetSplash = computeTargetSplashWaveFactor(
                        splashBoostActive = waveState.splashBoostActive,
                        splashPulse = waveState.splashPulse,
                    )
                    // Accelerate sharply in sync with the splash surge, then decelerate smoothly once app loads
                    val splashRate = if (waveState.splashBoostActive) 7.5f else 1.85f
                    val nextSplashFactor = waveState.splashSpeedFactor +
                        (targetSplash - waveState.splashSpeedFactor) * (1f - kotlin.math.exp(-splashRate * dt))
                    waveState.splashSpeedFactor = if (nextSplashFactor < 0.002f && !waveState.splashBoostActive) 0f else nextSplashFactor

                    val baseSpeed = if (isPlaying) 0.56f else 0.24f
                    val splashBoostVelocity = 4.25f * waveState.splashSpeedFactor
                    val impulse = waveState.directionalVelocity
                    waveState.travelPhase = (waveState.travelPhase + (baseSpeed + splashBoostVelocity + impulse) * dt * motion.clampedSpeed)
                    waveState.directionalVelocity = impulse * kotlin.math.exp(-3.1f * dt * motion.clampedSpeed)
                }
                lastNanos = now
            }
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val surface = MaterialTheme.colorScheme.surface
    val surfaceLow = MaterialTheme.colorScheme.surfaceContainerLow

    val topGlow = if (darkTheme) {
        Color(0xFF0E2630)
    } else {
        Color(0xFFCFF0F8)
    }
    val midWash = if (darkTheme) {
        surface
    } else {
        Color(0xFFE7F5FA)
    }
    val bottomGlow = if (darkTheme) {
        Color(0xFF071117)
    } else {
        Color(0xFFF5FBFD)
    }

    Box(
        modifier = modifier.background(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0.0f to topGlow,
                0.42f to midWash,
                0.82f to surfaceLow,
                1.0f to bottomGlow,
            ),
        ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val travelRad = waveState.travelPhase + animatedPageOffset * 1.15f
            val flare = (
                kotlin.math.abs(waveState.directionalVelocity) * 0.055f +
                    waveState.splashSpeedFactor * 0.22f
                ).coerceAtMost(0.32f)
            val samples = 48

            fun buildRibbonPaths(
                centerFrac: Float,
                ampFrac: Float,
                freq: Float,
                phaseOffset: Float,
                ribbonThicknessPx: Float,
            ): Pair<Path, Path> {
                val linePath = Path()
                val fillPath = Path()
                val upperPoints = ArrayList<androidx.compose.ui.geometry.Offset>(samples + 1)
                val lowerPoints = ArrayList<androidx.compose.ui.geometry.Offset>(samples + 1)

                for (i in 0..samples) {
                    val u = i.toFloat() / samples.toFloat()
                    val x = -w * 0.04f + u * (w * 1.08f)
                    val y = sampleXmbRibbonY(
                        u = u,
                        heightPx = h,
                        centerFrac = centerFrac,
                        ampFrac = ampFrac * (1f + flare),
                        freq = freq,
                        phaseOffset = phaseOffset,
                        travelRad = travelRad,
                    )
                    val localSpread = ribbonThicknessPx * (0.45f + 0.55f * kotlin.math.abs(kotlin.math.sin((u * 1.3f + travelRad * 0.14f) * kotlin.math.PI.toFloat())))
                    upperPoints.add(androidx.compose.ui.geometry.Offset(x, y - localSpread))
                    lowerPoints.add(androidx.compose.ui.geometry.Offset(x, y + localSpread))
                    if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                }

                fillPath.moveTo(upperPoints.first().x, upperPoints.first().y)
                for (i in 1 until upperPoints.size) {
                    fillPath.lineTo(upperPoints[i].x, upperPoints[i].y)
                }
                for (i in lowerPoints.indices.reversed()) {
                    fillPath.lineTo(lowerPoints[i].x, lowerPoints[i].y)
                }
                fillPath.close()
                return linePath to fillPath
            }

            val fillAlpha1 = if (darkTheme) 0.028f else 0.048f
            val fillAlpha2 = if (darkTheme) 0.018f else 0.032f
            val strokeAlpha1 = if (darkTheme) 0.095f else 0.125f
            val strokeAlpha2 = if (darkTheme) 0.058f else 0.078f

            val (line1, ribbon1) = buildRibbonPaths(
                centerFrac = 0.44f,
                ampFrac = 0.095f,
                freq = 0.85f,
                phaseOffset = 0.0f,
                ribbonThicknessPx = h * 0.065f,
            )
            drawPath(
                path = ribbon1,
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(
                        primary.copy(alpha = fillAlpha1 * 0.4f),
                        primary.copy(alpha = fillAlpha1),
                        secondary.copy(alpha = fillAlpha1 * 0.8f),
                    ),
                ),
            )
            drawPath(
                path = line1,
                color = primary.copy(alpha = strokeAlpha1),
                style = Stroke(width = 2.0f, cap = StrokeCap.Round),
            )

            val (line2, ribbon2) = buildRibbonPaths(
                centerFrac = 0.51f,
                ampFrac = 0.078f,
                freq = 1.05f,
                phaseOffset = 0.28f,
                ribbonThicknessPx = h * 0.048f,
            )
            drawPath(
                path = ribbon2,
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(
                        secondary.copy(alpha = fillAlpha2),
                        primary.copy(alpha = fillAlpha2 * 0.9f),
                        secondary.copy(alpha = fillAlpha2 * 0.4f),
                    ),
                ),
            )
            drawPath(
                path = line2,
                color = secondary.copy(alpha = strokeAlpha2),
                style = Stroke(width = 1.4f, cap = StrokeCap.Round),
            )

            val (line3, _) = buildRibbonPaths(
                centerFrac = 0.58f,
                ampFrac = 0.06f,
                freq = 0.72f,
                phaseOffset = 0.62f,
                ribbonThicknessPx = h * 0.02f,
            )
            drawPath(
                path = line3,
                color = primary.copy(alpha = strokeAlpha2 * 0.55f),
                style = Stroke(width = 1.0f, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Sony XMB-inspired atmospheric silk-wave lines drawn behind overlay cards/artwork.
 */
@Composable
fun XmbSilkWaveBackdrop(
    modifier: Modifier = Modifier,
    alpha: Float = 0.24f,
    phaseOffset: Float = 0f,
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val outline = MaterialTheme.colorScheme.outlineVariant

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val shift = kotlin.math.sin(phaseOffset) * 0.06f

        fun wavePath(yOffset: Float, amp: Float): Path = Path().apply {
            moveTo(-w * 0.05f, h * (yOffset + shift))
            cubicTo(
                w * 0.22f, h * (yOffset - amp - shift),
                w * 0.48f, h * (yOffset + amp * 1.1f + shift),
                w * 0.72f, h * (yOffset - amp * 0.35f - shift * 0.5f),
            )
            cubicTo(
                w * 0.86f, h * (yOffset - amp * 0.9f + shift * 0.4f),
                w * 0.95f, h * (yOffset - amp * 0.2f),
                w * 1.05f, h * (yOffset - amp * 0.45f - shift),
            )
        }

        drawPath(
            path = wavePath(0.46f, 0.16f),
            color = primary.copy(alpha = alpha),
            style = Stroke(width = 3.2f, cap = StrokeCap.Round),
        )
        drawPath(
            path = wavePath(0.55f, 0.13f),
            color = secondary.copy(alpha = alpha * 0.75f),
            style = Stroke(width = 2.0f, cap = StrokeCap.Round),
        )
        drawPath(
            path = wavePath(0.64f, 0.10f),
            color = outline.copy(alpha = alpha * 0.65f),
            style = Stroke(width = 1.5f, cap = StrokeCap.Round),
        )
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSecs = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}
