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
import androidx.compose.ui.graphics.Brush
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
 * Sony PS3 / PSP Go XrossMediaBar flowing silk-ribbon wallpaper.
 * Renders canonical Sony gradient backdrops (14 XMB color swatches × 5 canonical gradient styles),
 * wide 3D translucent silk-ribbon folds with luminous white crests, and drifting PS3 3.00+ bokeh
 * sparkle particles. Shifts phase directionally when swiping between pages and surges on launch.
 */
@Composable
fun XmbPspGoWallpaper(
    pageIndex: Float,
    darkTheme: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    waveState: XmbWaveState = rememberXmbWaveState(),
    xmbColorTheme: app.dazzit.player.ui.theme.XmbColorTheme = app.dazzit.player.ui.theme.XmbColorTheme.DEFAULT,
    xmbGradientVariant: app.dazzit.player.ui.theme.XmbGradientVariant = app.dazzit.player.ui.theme.XmbGradientVariant.PS3_SILK_HORIZON,
) {
    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val prevPage = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(pageIndex) }

    androidx.compose.runtime.LaunchedEffect(pageIndex, motion.enabled) {
        val delta = pageIndex - prevPage.floatValue
        prevPage.floatValue = pageIndex
        if (kotlin.math.abs(delta) > 0.01f) {
            if (motion.enabled) {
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
                    val splashRate = if (waveState.splashBoostActive) 7.5f else 1.85f
                    val nextSplashFactor = waveState.splashSpeedFactor +
                        (targetSplash - waveState.splashSpeedFactor) * (1f - kotlin.math.exp(-splashRate * dt))
                    waveState.splashSpeedFactor = if (nextSplashFactor < 0.002f && !waveState.splashBoostActive) 0f else nextSplashFactor

                    val baseSpeed = if (isPlaying) 0.48f else 0.22f
                    val splashBoostVelocity = 4.25f * waveState.splashSpeedFactor
                    val impulse = waveState.directionalVelocity
                    waveState.travelPhase = (waveState.travelPhase + (baseSpeed + splashBoostVelocity + impulse) * dt * motion.clampedSpeed)
                    waveState.directionalVelocity = impulse * kotlin.math.exp(-3.1f * dt * motion.clampedSpeed)
                }
                lastNanos = now
            }
        }
    }

    val palette = androidx.compose.runtime.remember(xmbColorTheme, xmbGradientVariant, darkTheme) {
        app.dazzit.player.ui.theme.XmbBackdropResolver.resolve(
            colorTheme = xmbColorTheme,
            variant = xmbGradientVariant,
            darkTheme = darkTheme,
        )
    }

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // 1) Canonical Sony XMB gradient background
            when (xmbGradientVariant) {
                app.dazzit.player.ui.theme.XmbGradientVariant.CLASSIC_VIGNETTE -> {
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                            0.0f to palette.midSweep,
                            0.58f to palette.cornerBottomRight.copy(alpha = 0.88f),
                            1.0f to palette.cornerTopLeft,
                            center = androidx.compose.ui.geometry.Offset(w * 0.56f, h * 0.52f),
                            radius = maxOf(w, h) * 0.92f,
                        ),
                    )
                }
                app.dazzit.player.ui.theme.XmbGradientVariant.PS3_PRE3_MIDNIGHT -> {
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                            0.0f to palette.cornerTopLeft,
                            0.48f to palette.midSweep,
                            1.0f to palette.cornerBottomRight,
                        ),
                    )
                }
                app.dazzit.player.ui.theme.XmbGradientVariant.PSP_DUAL_TONE -> {
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.linearGradient(
                            0.0f to palette.cornerTopLeft,
                            0.52f to palette.midSweep,
                            1.0f to palette.cornerBottomRight,
                            start = androidx.compose.ui.geometry.Offset(0f, h * 0.15f),
                            end = androidx.compose.ui.geometry.Offset(w, h * 0.85f),
                        ),
                    )
                }
                app.dazzit.player.ui.theme.XmbGradientVariant.PS3_SILK_HORIZON,
                app.dazzit.player.ui.theme.XmbGradientVariant.PS3_ORIGINAL_DYNAMIC,
                -> {
                    // Authentic PS3 Silk Horizon: obsidian upper-left sweeping diagonally into radiant theme light
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.linearGradient(
                            0.0f to palette.cornerTopLeft,
                            0.42f to palette.midSweep,
                            0.78f to palette.cornerBottomRight,
                            1.0f to palette.cornerBottomRight,
                            start = androidx.compose.ui.geometry.Offset(w * 0.08f, 0f),
                            end = androidx.compose.ui.geometry.Offset(w * 0.96f, h),
                        ),
                    )
                }
            }

            val travelRad = waveState.travelPhase + animatedPageOffset * 1.12f
            val flare = (
                kotlin.math.abs(waveState.directionalVelocity) * 0.055f +
                    waveState.splashSpeedFactor * 0.24f
                ).coerceAtMost(0.34f)
            val samples = 64

            fun buildPs3SilkRibbon(
                centerFrac: Float,
                diagonalSlope: Float,
                ampFrac: Float,
                freq: Float,
                phaseOffset: Float,
                upperThicknessPx: Float,
                lowerThicknessPx: Float,
                twistFreq: Float,
            ): Triple<Path, Path, Path> {
                val crestPath = Path()
                val bodyFillPath = Path()
                val lowerFoldPath = Path()
                val upperPts = ArrayList<androidx.compose.ui.geometry.Offset>(samples + 1)
                val lowerPts = ArrayList<androidx.compose.ui.geometry.Offset>(samples + 1)

                for (i in 0..samples) {
                    val u = i.toFloat() / samples.toFloat()
                    val x = -w * 0.06f + u * (w * 1.12f)
                    val slopeOffset = (u - 0.5f) * diagonalSlope * h
                    val baseY = sampleXmbRibbonY(
                        u = u,
                        heightPx = h,
                        centerFrac = centerFrac,
                        ampFrac = ampFrac * (1f + flare),
                        freq = freq,
                        phaseOffset = phaseOffset,
                        travelRad = travelRad,
                    ) + slopeOffset

                    // 3D twisted silk ribbon width modulation (pinches & swells smoothly like PS3 GLSL ribbon)
                    val twist = kotlin.math.sin((u * twistFreq * kotlin.math.PI.toFloat()) - travelRad * 0.36f + phaseOffset * 3.1f)
                    val upperSpread = upperThicknessPx * (0.28f + 0.72f * kotlin.math.abs(twist))
                    val lowerSpread = lowerThicknessPx * (0.35f + 0.65f * kotlin.math.abs(kotlin.math.cos((u * twistFreq * 0.75f * kotlin.math.PI.toFloat()) + travelRad * 0.24f)))

                    val upY = baseY - upperSpread
                    val loY = baseY + lowerSpread
                    upperPts.add(androidx.compose.ui.geometry.Offset(x, upY))
                    lowerPts.add(androidx.compose.ui.geometry.Offset(x, loY))

                    if (i == 0) {
                        crestPath.moveTo(x, upY)
                        lowerFoldPath.moveTo(x, loY)
                    } else {
                        crestPath.lineTo(x, upY)
                        lowerFoldPath.lineTo(x, loY)
                    }
                }

                bodyFillPath.moveTo(upperPts.first().x, upperPts.first().y)
                for (i in 1 until upperPts.size) {
                    bodyFillPath.lineTo(upperPts[i].x, upperPts[i].y)
                }
                for (i in lowerPts.indices.reversed()) {
                    bodyFillPath.lineTo(lowerPts[i].x, lowerPts[i].y)
                }
                bodyFillPath.close()
                return Triple(crestPath, bodyFillPath, lowerFoldPath)
            }

            // 2) Atmospheric lower-right silk bloom behind the main wave
            drawCircle(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    0.0f to palette.ribbonCore.copy(alpha = if (palette.isSoftWhiteMode) 0.14f else 0.24f),
                    0.55f to palette.ribbonCore.copy(alpha = if (palette.isSoftWhiteMode) 0.05f else 0.08f),
                    1.0f to Color.Transparent,
                    center = androidx.compose.ui.geometry.Offset(w * 0.66f, h * 0.64f),
                    radius = maxOf(w, h) * 0.68f,
                ),
                radius = maxOf(w, h) * 0.68f,
                center = androidx.compose.ui.geometry.Offset(w * 0.66f, h * 0.64f),
            )

            val veilAlpha = if (palette.isSoftWhiteMode) 0.26f else if (darkTheme) 0.24f else 0.18f
            val silkAlpha = if (palette.isSoftWhiteMode) 0.32f else if (darkTheme) 0.28f else 0.22f
            val crestAlpha = if (palette.isSoftWhiteMode) 0.55f else if (darkTheme) 0.42f else 0.36f

            // 3) Back broad diaphanous silk curtain (wide sweeping S-fold)
            val (backCrest, backFill, _) = buildPs3SilkRibbon(
                centerFrac = 0.47f,
                diagonalSlope = 0.08f,
                ampFrac = 0.115f,
                freq = 0.62f,
                phaseOffset = 0.12f,
                upperThicknessPx = h * 0.095f,
                lowerThicknessPx = h * 0.135f,
                twistFreq = 1.05f,
            )
            drawPath(
                path = backFill,
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    0.0f to palette.ribbonCrest.copy(alpha = veilAlpha * 0.55f),
                    0.35f to palette.ribbonBody.copy(alpha = veilAlpha),
                    1.0f to palette.ribbonCore.copy(alpha = 0.02f),
                    startY = h * 0.24f,
                    endY = h * 0.78f,
                ),
            )
            drawPath(
                path = backCrest,
                color = palette.ribbonCrest.copy(alpha = crestAlpha * 0.38f),
                style = Stroke(width = 3.2f, cap = StrokeCap.Round),
            )

            // 4) Primary hero PS3 silk ribbon (crisp luminous specular crest + sculpted translucent fold)
            val (heroCrest, heroFill, heroLower) = buildPs3SilkRibbon(
                centerFrac = 0.52f,
                diagonalSlope = -0.05f,
                ampFrac = 0.095f,
                freq = 0.78f,
                phaseOffset = 0.38f,
                upperThicknessPx = h * 0.058f,
                lowerThicknessPx = h * 0.098f,
                twistFreq = 1.32f,
            )
            drawPath(
                path = heroFill,
                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    0.0f to palette.ribbonCrest.copy(alpha = silkAlpha * 0.95f),
                    0.28f to palette.ribbonBody.copy(alpha = silkAlpha * 0.72f),
                    0.72f to palette.ribbonCore.copy(alpha = silkAlpha * 0.38f),
                    1.0f to palette.ribbonCore.copy(alpha = 0.04f),
                    start = androidx.compose.ui.geometry.Offset(w * 0.15f, h * 0.32f),
                    end = androidx.compose.ui.geometry.Offset(w * 0.85f, h * 0.74f),
                ),
            )
            // Soft outer halo along the silk ridge
            drawPath(
                path = heroCrest,
                color = palette.ribbonCrest.copy(alpha = crestAlpha * 0.36f),
                style = Stroke(width = 6.5f, cap = StrokeCap.Round),
            )
            // Crisp specular silk edge
            drawPath(
                path = heroCrest,
                color = palette.ribbonCrest.copy(alpha = crestAlpha),
                style = Stroke(width = 2.1f, cap = StrokeCap.Round),
            )
            drawPath(
                path = heroLower,
                color = palette.ribbonBody.copy(alpha = crestAlpha * 0.30f),
                style = Stroke(width = 1.3f, cap = StrokeCap.Round),
            )

            // 5) Foreground fine harmonic silk filament weaving through the hero fold
            val (fineCrest, fineFill, _) = buildPs3SilkRibbon(
                centerFrac = 0.57f,
                diagonalSlope = -0.10f,
                ampFrac = 0.068f,
                freq = 1.06f,
                phaseOffset = 0.71f,
                upperThicknessPx = h * 0.022f,
                lowerThicknessPx = h * 0.042f,
                twistFreq = 1.65f,
            )
            drawPath(
                path = fineFill,
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(
                        palette.ribbonCrest.copy(alpha = silkAlpha * 0.14f),
                        palette.ribbonCrest.copy(alpha = silkAlpha * 0.42f),
                        palette.ribbonBody.copy(alpha = silkAlpha * 0.22f),
                        palette.ribbonCore.copy(alpha = 0.03f),
                    ),
                ),
            )
            drawPath(
                path = fineCrest,
                color = palette.ribbonCrest.copy(alpha = crestAlpha * 0.62f),
                style = Stroke(width = 1.4f, cap = StrokeCap.Round),
            )

            // 6) Signature Sony PS3 3.00+ drifting bokeh sparkle particles along the wave corridor
            val particleCount = 18
            for (idx in 0 until particleCount) {
                val seed = idx * 1.618034f
                val uBase = ((seed * 0.37f + travelRad * (0.018f + (idx % 4) * 0.004f)) % 1.12f + 1.12f) % 1.12f - 0.06f
                val px = uBase * w
                val waveY = sampleXmbRibbonY(
                    u = uBase.coerceIn(0f, 1f),
                    heightPx = h,
                    centerFrac = 0.52f,
                    ampFrac = 0.095f,
                    freq = 0.78f,
                    phaseOffset = 0.38f,
                    travelRad = travelRad,
                )
                val driftY = kotlin.math.sin(seed * 3.1f + travelRad * 0.32f) * h * 0.16f
                val py = (waveY + driftY).coerceIn(h * 0.12f, h * 0.88f)
                val twinkle = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin(seed * 2.4f + travelRad * 0.55f))
                val radiusPx = (2.2f + (idx % 5) * 1.65f) * (size.minDimension / 900f).coerceIn(0.65f, 1.55f)
                val baseAlpha = (if (palette.isSoftWhiteMode) 0.24f else 0.32f) * twinkle

                // Soft bokeh halo
                drawCircle(
                    color = palette.bokehColor.copy(alpha = baseAlpha * 0.36f),
                    radius = radiusPx * 2.4f,
                    center = androidx.compose.ui.geometry.Offset(px, py),
                )
                // Bright sparkle core
                drawCircle(
                    color = palette.bokehColor.copy(alpha = baseAlpha),
                    radius = radiusPx * 0.75f,
                    center = androidx.compose.ui.geometry.Offset(px, py),
                )
            }
        }
    }
}

/**
 * Native Jetpack Compose Canvas recreation of the classic PS3 XrossMediaBar (XMB)
 * silk ribbon background.
 *
 * Strict math constraints:
 * - Zero multi-octave noise, zero Perlin noise, zero Fourier series, zero high harmonics.
 * - Each ribbon uses ONLY a single low-frequency traveling sine wave:
 *   `y = A * sin(k * x - speed * t)`
 * - Wide wavelength (`k` in `0.002..0.004`) so only 1 to 1.5 gentle curves span the width.
 * - 5 overlapping translucent white silk ribbons (`alpha = 0.08`) slightly offset in phase
 *   and amplitude with a soft vertical top-and-bottom linear gradient fade (no sharp edges).
 * - Deep, smooth royal blue radial gradient background.
 * - Freezes cleanly to a single static frame when [LocalDeepPerformanceMode] is active.
 */
@Composable
fun XmbSilkWaveBackdrop(
    modifier: Modifier = Modifier,
    alpha: Float = 0.28f,
    phaseOffset: Float = 0f,
    showRoyalBlueBackdrop: Boolean = false,
) {
    val perfMode = LocalDeepPerformanceMode.current
    val effectivePhase = if (perfMode) 0.42f else phaseOffset
    // Keep ribbon opacity faithful to the satin sheet spec (`rgba(255, 255, 255, 0.08)`),
    // gently scaled only if a caller explicitly requests a much dimmer overlay.
    val ribbonBaseAlpha = (0.08f * (alpha / 0.28f).coerceIn(0.65f, 1.35f)).coerceIn(0.05f, 0.12f)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        if (showRoyalBlueBackdrop) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF1442A8),
                        Color(0xFF0A2468),
                        Color(0xFF040F33),
                    ),
                    center = androidx.compose.ui.geometry.Offset(w * 0.50f, h * 0.46f),
                    radius = kotlin.math.max(w, h) * 0.92f,
                ),
            )
        }

        // 5 overlapping pure single-sine silk ribbons (k strictly in [0.0020, 0.0040]).
        data class RibbonSpec(
            val baseYFrac: Float,
            val amplitudeFrac: Float,
            val k: Double,
            val speed: Double,
            val phase: Double,
            val halfThicknessFrac: Float,
        )

        val ribbons = listOf(
            RibbonSpec(0.46f, 0.095f, 0.0023, 0.34, 0.00, 0.115f),
            RibbonSpec(0.50f, 0.105f, 0.0028, 0.42, 0.85, 0.105f),
            RibbonSpec(0.53f, 0.088f, 0.0033, 0.29, 1.75, 0.095f),
            RibbonSpec(0.56f, 0.112f, 0.0025, 0.48, 2.55, 0.110f),
            RibbonSpec(0.48f, 0.078f, 0.0037, 0.38, 3.40, 0.085f),
        )

        val samples = 96
        val startX = -w * 0.04f
        val endX = w * 1.04f
        val spanX = endX - startX
        val t = effectivePhase.toDouble()

        for (r in ribbons) {
            val ampPx = h * r.amplitudeFrac
            val centerBaseY = h * r.baseYFrac
            val halfBand = h * r.halfThicknessFrac
            val ribbonPath = Path()

            var minTopY = Float.MAX_VALUE
            var maxBotY = Float.MIN_VALUE

            // Top edge of the satin ribbon: pure single traveling sine wave.
            for (i in 0..samples) {
                val u = i.toFloat() / samples.toFloat()
                val x = startX + spanX * u
                val yCenter = centerBaseY + (ampPx * kotlin.math.sin(r.k * x - r.speed * t + r.phase)).toFloat()
                val yTop = yCenter - halfBand
                if (yTop < minTopY) minTopY = yTop
                if (i == 0) ribbonPath.moveTo(x, yTop) else ribbonPath.lineTo(x, yTop)
            }
            // Bottom edge mirrored smoothly back across the screen.
            for (i in samples downTo 0) {
                val u = i.toFloat() / samples.toFloat()
                val x = startX + spanX * u
                val yCenter = centerBaseY + (ampPx * kotlin.math.sin(r.k * x - r.speed * t + r.phase)).toFloat()
                val yBot = yCenter + halfBand
                if (yBot > maxBotY) maxBotY = yBot
                ribbonPath.lineTo(x, yBot)
            }
            ribbonPath.close()

            // Soft vertical linear gradient fading cleanly to transparent at both top and bottom.
            drawPath(
                path = ribbonPath,
                brush = Brush.verticalGradient(
                    0.00f to Color.Transparent,
                    0.30f to Color.White.copy(alpha = ribbonBaseAlpha * 0.65f),
                    0.50f to Color.White.copy(alpha = ribbonBaseAlpha),
                    0.70f to Color.White.copy(alpha = ribbonBaseAlpha * 0.65f),
                    1.00f to Color.Transparent,
                    startY = minTopY,
                    endY = maxBotY,
                ),
            )
        }
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSecs = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}
