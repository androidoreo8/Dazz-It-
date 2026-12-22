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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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

// Multi-harmonic sampleXmbRibbonY removed; all XMB waves use pure single-sine XmbRibbonMath.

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

    val topPath = remember { Path() }
    val bottomPath = remember { Path() }
    val ribbonPath = remember { Path() }

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // 1) Dynamic Sony XMB gradient background when a custom theme is chosen, otherwise
            // seamless midnight sapphire (#04153b) -> deep cobalt (#0a2e73) radial atmosphere.
            val useDefaultRoyalBlue = xmbColorTheme == app.dazzit.player.ui.theme.XmbColorTheme.DEFAULT && darkTheme
            if (useDefaultRoyalBlue) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            XmbRibbonMath.DEEP_COBALT,
                            XmbRibbonMath.MIDNIGHT_SAPPHIRE,
                        ),
                        center = androidx.compose.ui.geometry.Offset(w * 0.50f, h * 0.48f),
                        radius = kotlin.math.max(w, h) * 0.85f,
                    ),
                )
            } else when (xmbGradientVariant) {
                app.dazzit.player.ui.theme.XmbGradientVariant.CLASSIC_VIGNETTE -> {
                    drawRect(
                        brush = Brush.radialGradient(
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
                        brush = Brush.verticalGradient(
                            0.0f to palette.cornerTopLeft,
                            0.48f to palette.midSweep,
                            1.0f to palette.cornerBottomRight,
                        ),
                    )
                }
                app.dazzit.player.ui.theme.XmbGradientVariant.PSP_DUAL_TONE -> {
                    drawRect(
                        brush = Brush.linearGradient(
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
                    drawRect(
                        brush = Brush.linearGradient(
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

            // 2) Clean-slate 4-layer twisting single-frequency silk ribbon + 32 upward light motes
            val tSec = waveState.travelPhase.toDouble() + animatedPageOffset.toDouble() * 1.12
            drawXmbTwistingSilkRibbonsAndMotes(
                t = tSec,
                opacityMul = if (palette.isSoftWhiteMode) 0.95f else 1.0f,
                topPath = topPath,
                bottomPath = bottomPath,
                ribbonPath = ribbonPath,
                tint = if (palette.isSoftWhiteMode) Color.White else palette.ribbonCrest,
            )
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
internal data class XmbRibbonLayer(
    val layerPhase: Double,
    val speed: Double,
    val fillAlpha: Float,
    val edgeAlpha: Float,
    val amplitudeFrac: Float,
    val baseTwistRad: Double,
)

internal data class XmbLightMote(
    val xFrac: Float,
    val yOffsetFrac: Float,
    val radiusPx: Float,
    val alpha: Float,
    val driftSpeed: Float,
    val swayAmpFrac: Float,
    val swayFreq: Float,
    val seedPhase: Float,
)

/**
 * Pure analytical PS3/PSP XrossMediaBar (XMB) twisting silk ribbon geometry.
 * Uses zero harmonics, zero noise, and zero audio reactivity.
 */
object XmbRibbonMath {
    /** Single constant wavenumber shared across all 4 ribbons (strictly in 0.0015..0.003). */
    const val SHARED_K: Double = 0.0022
    const val LAYER_COUNT: Int = 4
    const val LAYER_PHASE_STEP_RAD: Double = 0.3
    const val MOTE_COUNT: Int = 32

    val MIDNIGHT_SAPPHIRE = Color(0xFF04153B)
    val DEEP_COBALT = Color(0xFF0A2E73)

    internal val ribbonLayers: List<XmbRibbonLayer> = listOf(
        XmbRibbonLayer(layerPhase = 0.0, speed = 0.19, fillAlpha = 0.065f, edgeAlpha = 0.18f, amplitudeFrac = 0.175f, baseTwistRad = 0.55),
        XmbRibbonLayer(layerPhase = 0.3, speed = 0.22, fillAlpha = 0.090f, edgeAlpha = 0.22f, amplitudeFrac = 0.185f, baseTwistRad = 0.85),
        XmbRibbonLayer(layerPhase = 0.6, speed = 0.25, fillAlpha = 0.115f, edgeAlpha = 0.26f, amplitudeFrac = 0.165f, baseTwistRad = 1.15),
        XmbRibbonLayer(layerPhase = 0.9, speed = 0.28, fillAlpha = 0.135f, edgeAlpha = 0.30f, amplitudeFrac = 0.195f, baseTwistRad = 1.45),
    )

    internal val motes: List<XmbLightMote> = List(MOTE_COUNT) { idx ->
        val rng = java.util.Random(0x584D42L + idx * 7919L)
        XmbLightMote(
            xFrac = rng.nextFloat(),
            yOffsetFrac = rng.nextFloat(),
            radiusPx = 1.0f + rng.nextFloat(), // strictly 1px..2px
            alpha = 0.08f + rng.nextFloat() * 0.16f,
            driftSpeed = 0.008f + rng.nextFloat() * 0.014f,
            swayAmpFrac = 0.004f + rng.nextFloat() * 0.008f,
            swayFreq = 0.25f + rng.nextFloat() * 0.45f,
            seedPhase = rng.nextFloat() * (Math.PI * 2.0).toFloat(),
        )
    }

    /** Slowly oscillating twist phase offset so top & bottom edges gently cross over each other. */
    fun twistPhaseOffset(t: Double, baseTwistRad: Double): Double =
        baseTwistRad + 0.68 * kotlin.math.sin(0.14 * t + baseTwistRad * 0.5)

    fun sampleTopY(centerY: Float, amplitudePx: Float, x: Float, t: Double, layerPhase: Double, speed: Double): Float =
        centerY + (amplitudePx * kotlin.math.sin(SHARED_K * x - speed * t + layerPhase)).toFloat()

    fun sampleBottomY(
        centerY: Float,
        amplitudePx: Float,
        x: Float,
        t: Double,
        layerPhase: Double,
        speed: Double,
        phaseOffset: Double,
    ): Float = centerY + (amplitudePx * kotlin.math.sin(SHARED_K * x - speed * t + layerPhase + phaseOffset)).toFloat()
}

/**
 * Clean-slate PS3/PSP XrossMediaBar (XMB) twisting 3D silk ribbon backdrop.
 *
 * - Strictly 4 overlapping ribbon layers sharing identical wavenumber `k = 0.0022`.
 * - Each layer shifts phase by `+0.3 rad` with ultra-slow speed variations.
 * - Pure single-frequency top/bottom sine edges whose animated `phaseOffset` crosses over
 *   to create the illusion of a flat satin sheet twisting in 3D space.
 * - Translucent luminous silk fill (`0.065..0.135`) with specular edge highlights and
 *   additive (`BlendMode.Screen`) overlap glow.
 * - Optional seamless radial atmosphere (`#04153b` midnight sapphire -> `#0a2e73` deep cobalt)
 *   when no dynamic theme overrides the backdrop.
 * - 32 microscopic (`1–2 px`) out-of-focus light motes drifting slowly upward.
 * - Locked 60 fps animation cadence (frozen cleanly under [LocalDeepPerformanceMode]).
 * - Non-interactive background layer (`pointer-events: none` equivalent — zero pointer modifiers).
 */
@Composable
fun XmbSilkWaveBackdrop(
    modifier: Modifier = Modifier,
    alpha: Float = 0.28f,
    phaseOffset: Float = 0f,
    showRoyalBlueBackdrop: Boolean = false,
) {
    val perfMode = LocalDeepPerformanceMode.current
    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val frozen = perfMode || !motion.enabled
    var clockSec by remember { androidx.compose.runtime.mutableDoubleStateOf(phaseOffset.toDouble()) }

    LaunchedEffect(frozen) {
        if (frozen) return@LaunchedEffect
        var lastNs = 0L
        var accumNs = 0L
        val frameStepNs = 16_666_666L // locked ~60 fps cadence
        while (true) {
            androidx.compose.runtime.withFrameNanos { ns ->
                if (lastNs == 0L) {
                    lastNs = ns
                } else {
                    val delta = (ns - lastNs).coerceIn(0L, 100_000_000L)
                    lastNs = ns
                    accumNs += delta
                    if (accumNs >= frameStepNs) {
                        clockSec += accumNs / 1_000_000_000.0
                        accumNs = 0L
                    }
                }
            }
        }
    }

    val opacityMul = (alpha / 0.28f).coerceIn(0.45f, 1.15f)

    val topPath = remember { Path() }
    val bottomPath = remember { Path() }
    val ribbonPath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val t = if (frozen) 1.35 + phaseOffset.toDouble() * 0.25 else clockSec + phaseOffset.toDouble() * 0.25

        if (showRoyalBlueBackdrop) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        XmbRibbonMath.DEEP_COBALT,
                        XmbRibbonMath.MIDNIGHT_SAPPHIRE,
                    ),
                    center = androidx.compose.ui.geometry.Offset(w * 0.50f, h * 0.48f),
                    radius = kotlin.math.max(w, h) * 0.85f,
                ),
            )
        }

        drawXmbTwistingSilkRibbonsAndMotes(
            t = t,
            opacityMul = opacityMul,
            topPath = topPath,
            bottomPath = bottomPath,
            ribbonPath = ribbonPath,
            tint = Color.White,
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawXmbTwistingSilkRibbonsAndMotes(
    t: Double,
    opacityMul: Float,
    topPath: Path,
    bottomPath: Path,
    ribbonPath: Path,
    tint: Color,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val samples = 112
    val startX = -w * 0.03f
    val endX = w * 1.03f
    val spanX = endX - startX
    val centerY = h * 0.50f
    val bottomYs = FloatArray(samples + 1)

    for (layer in XmbRibbonMath.ribbonLayers) {
        val ampPx = (h * layer.amplitudeFrac).coerceAtLeast(18f)
        val twist = XmbRibbonMath.twistPhaseOffset(t, layer.baseTwistRad)
        val fillAlpha = (layer.fillAlpha * opacityMul).coerceIn(0.06f, 0.14f)
        val edgeAlpha = (layer.edgeAlpha * opacityMul).coerceIn(0.08f, 0.34f)

        topPath.reset()
        bottomPath.reset()
        ribbonPath.reset()

        var minY = Float.MAX_VALUE
        var maxY = Float.MIN_VALUE

        for (i in 0..samples) {
            val u = i.toFloat() / samples.toFloat()
            val x = startX + spanX * u
            val yTop = XmbRibbonMath.sampleTopY(centerY, ampPx, x, t, layer.layerPhase, layer.speed)
            val yBot = XmbRibbonMath.sampleBottomY(centerY, ampPx, x, t, layer.layerPhase, layer.speed, twist)
            bottomYs[i] = yBot
            if (yTop < minY) minY = yTop
            if (yTop > maxY) maxY = yTop
            if (yBot < minY) minY = yBot
            if (yBot > maxY) maxY = yBot
            if (i == 0) {
                topPath.moveTo(x, yTop)
                bottomPath.moveTo(x, yBot)
                ribbonPath.moveTo(x, yTop)
            } else {
                topPath.lineTo(x, yTop)
                bottomPath.lineTo(x, yBot)
                ribbonPath.lineTo(x, yTop)
            }
        }

        for (i in samples downTo 0) {
            val u = i.toFloat() / samples.toFloat()
            val x = startX + spanX * u
            ribbonPath.lineTo(x, bottomYs[i])
        }
        ribbonPath.close()

        drawPath(
            path = ribbonPath,
            brush = Brush.verticalGradient(
                0.00f to tint.copy(alpha = fillAlpha * 1.15f),
                0.50f to tint.copy(alpha = fillAlpha * 0.72f),
                1.00f to tint.copy(alpha = fillAlpha * 1.10f),
                startY = minY,
                endY = maxY.coerceAtLeast(minY + 1f),
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.Screen,
        )

        val edgeStroke = Stroke(
            width = 1.35.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawPath(
            path = topPath,
            color = tint.copy(alpha = edgeAlpha),
            style = edgeStroke,
            blendMode = androidx.compose.ui.graphics.BlendMode.Screen,
        )
        drawPath(
            path = bottomPath,
            color = tint.copy(alpha = edgeAlpha * 0.85f),
            style = edgeStroke,
            blendMode = androidx.compose.ui.graphics.BlendMode.Screen,
        )
    }

    for (mote in XmbRibbonMath.motes) {
        val wrappedY = ((mote.yOffsetFrac - (t.toFloat() * mote.driftSpeed)) % 1f + 1f) % 1f
        val swayX = kotlin.math.sin(t.toDouble() * mote.swayFreq + mote.seedPhase).toFloat() * mote.swayAmpFrac
        val cx = ((mote.xFrac + swayX) % 1f + 1f) % 1f * w
        val cy = wrappedY * h
        val moteAlpha = (mote.alpha * opacityMul).coerceIn(0.03f, 0.28f)
        drawCircle(
            color = tint.copy(alpha = moteAlpha * 0.26f),
            radius = mote.radiusPx * 3.0f,
            center = androidx.compose.ui.geometry.Offset(cx, cy),
            blendMode = androidx.compose.ui.graphics.BlendMode.Screen,
        )
        drawCircle(
            color = tint.copy(alpha = moteAlpha),
            radius = mote.radiusPx,
            center = androidx.compose.ui.geometry.Offset(cx, cy),
            blendMode = androidx.compose.ui.graphics.BlendMode.Screen,
        )
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSecs = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}
