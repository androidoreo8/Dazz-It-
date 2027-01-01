package app.dazzit.player.ui.components

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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
    covered: () -> Boolean = { false },
    waveState: XmbWaveState = rememberXmbWaveState(),
    xmbColorTheme: app.dazzit.player.ui.theme.XmbColorTheme = app.dazzit.player.ui.theme.XmbColorTheme.DEFAULT,
    xmbGradientVariant: app.dazzit.player.ui.theme.XmbGradientVariant = app.dazzit.player.ui.theme.XmbGradientVariant.PS3_SILK_HORIZON,
) {
    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val perfMode = LocalDeepPerformanceMode.current
    val strength = LocalWaveStrength.current
    val animateWaves = motion.enabled && !perfMode && !systemMotionOff() && strength > 0f
    val prevPage = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(pageIndex) }

    androidx.compose.runtime.LaunchedEffect(pageIndex, animateWaves) {
        val delta = pageIndex - prevPage.floatValue
        prevPage.floatValue = pageIndex
        if (kotlin.math.abs(delta) > 0.01f) {
            if (animateWaves) {
                val impulse = delta.coerceIn(-2.5f, 2.5f) * 2.4f
                waveState.directionalVelocity = (waveState.directionalVelocity + impulse).coerceIn(-6.5f, 6.5f)
            } else {
                waveState.travelPhase += delta * 1.2f
            }
        }
    }

    val beat = remember { WaveBeat() }
    val following by androidx.compose.runtime.rememberUpdatedState(LocalWavesFollowMusic.current)
    val weakChip = rememberWeakChip()
    val latestCovered by androidx.compose.runtime.rememberUpdatedState(covered)
    val latestPlaying by androidx.compose.runtime.rememberUpdatedState(isPlaying)
    val animatedPageOffsetState = androidx.compose.animation.core.animateFloatAsState(
        targetValue = pageIndex,
        animationSpec = if (animateWaves) {
            androidx.compose.animation.core.spring(
                dampingRatio = 0.90f,
                stiffness = app.dazzit.player.ui.theme.higSpringStiffness(0.55f, motion.clampedSpeed),
            )
        } else {
            androidx.compose.animation.core.snap()
        },
        label = "xmbPagePhase",
    )

    androidx.compose.runtime.LaunchedEffect(animateWaves, weakChip) {
        if (!animateWaves) {
            waveState.splashSpeedFactor = 0f
            waveState.splashPulse = 0f
            return@LaunchedEffect
        }
        // Cap steady ambient drift at ~30 fps so the root wallpaper does not burn 60/120 Hz GPU cycles
        // behind scrolling lists; allow ~60 fps bursts during launch splash or tab-swipe impulses.
        val isBurst = {
            waveState.splashBoostActive || waveState.splashSpeedFactor > 0f ||
                kotlin.math.abs(waveState.directionalVelocity) >= 0.1f
        }
        val relaxed = { weakChip || !isBurst() }
        var waited = 0f
        runAmbientFrames(relaxed = relaxed, hidden = { latestCovered() }) { seconds ->
            waited += seconds
            val minStep = if (!weakChip && isBurst()) 0.016f else 0.032f
            if (waited < minStep) return@runAmbientFrames
            val dt = waited.coerceAtMost(0.05f)
            waited = 0f
            val targetSplash = computeTargetSplashWaveFactor(
                splashBoostActive = waveState.splashBoostActive,
                splashPulse = waveState.splashPulse,
            )
            val splashRate = if (waveState.splashBoostActive) 7.5f else 1.85f
            val nextSplashFactor = waveState.splashSpeedFactor +
                (targetSplash - waveState.splashSpeedFactor) * (1f - kotlin.math.exp(-splashRate * dt))
            waveState.splashSpeedFactor = if (nextSplashFactor < 0.002f && !waveState.splashBoostActive) 0f else nextSplashFactor

            beat.step(dt, following)
            val baseSpeed = beat.pace(dt, latestPlaying, 0.42f, 0.90f)
            val splashBoostVelocity = 4.25f * waveState.splashSpeedFactor
            val impulse = waveState.directionalVelocity
            waveState.travelPhase = (waveState.travelPhase + (baseSpeed + splashBoostVelocity + impulse) * dt * motion.clampedSpeed)
            waveState.directionalVelocity = impulse * kotlin.math.exp(-3.1f * dt * motion.clampedSpeed)
        }
    }

    val customAccent = app.dazzit.player.ui.theme.LocalCustomAccent.current
    val palette = androidx.compose.runtime.remember(xmbColorTheme, xmbGradientVariant, darkTheme, customAccent) {
        app.dazzit.player.ui.theme.XmbBackdropResolver.resolve(
            colorTheme = xmbColorTheme,
            variant = xmbGradientVariant,
            darkTheme = darkTheme,
            customAccent = customAccent,
        )
    }
    val opacityMul = (if (palette.isSoftWhiteMode) 0.70f else 0.75f) * strength
    val scratch = remember { XmbSilkScratch() }

    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
                return@drawWithCache onDrawBehind { }
            }
            val backdropBrush = when (xmbGradientVariant) {
                app.dazzit.player.ui.theme.XmbGradientVariant.CLASSIC_VIGNETTE -> Brush.radialGradient(
                    0.0f to palette.midSweep,
                    0.58f to palette.cornerBottomRight.copy(alpha = 0.88f),
                    1.0f to palette.cornerTopLeft,
                    center = Offset(w * 0.56f, h * 0.52f),
                    radius = maxOf(w, h) * 0.92f,
                )
                app.dazzit.player.ui.theme.XmbGradientVariant.PS3_PRE3_MIDNIGHT -> Brush.verticalGradient(
                    0.0f to palette.cornerTopLeft,
                    0.48f to palette.midSweep,
                    1.0f to palette.cornerBottomRight,
                )
                app.dazzit.player.ui.theme.XmbGradientVariant.PSP_DUAL_TONE -> Brush.linearGradient(
                    0.0f to palette.cornerTopLeft,
                    0.52f to palette.midSweep,
                    1.0f to palette.cornerBottomRight,
                    start = Offset(0f, h * 0.15f),
                    end = Offset(w, h * 0.85f),
                )
                app.dazzit.player.ui.theme.XmbGradientVariant.PS3_SILK_HORIZON,
                app.dazzit.player.ui.theme.XmbGradientVariant.PS3_ORIGINAL_DYNAMIC,
                -> Brush.linearGradient(
                    0.0f to palette.cornerTopLeft,
                    0.42f to palette.midSweep,
                    0.78f to palette.cornerBottomRight,
                    1.0f to palette.cornerBottomRight,
                    start = Offset(w * 0.08f, 0f),
                    end = Offset(w * 0.96f, h),
                )
            }
            val silkSpec = buildXmbSilkDrawSpec(
                width = w,
                height = h,
                dpPx = 1.dp.toPx(),
                opacityMul = opacityMul,
                tint = palette.ribbonBody,
            )
            onDrawBehind {
                drawRect(brush = backdropBrush)
                if (strength <= 0f) return@onDrawBehind
                val tSec = waveState.travelPhase.toDouble() + animatedPageOffsetState.value.toDouble() * 1.12
                drawXmbTwistingSilkRibbonsAndMotes(
                    t = tSec,
                    spec = silkSpec,
                    scratch = scratch,
                    beat = beat,
                )
            }
        },
    )
}

/** One sheet of silk. Lengths are fractions of [XmbRibbonMath.span]; waves and twist count cycles per span. */
internal data class XmbSilkRibbon(
    val centerYFrac: Float,
    val waves: Double,
    val speed: Double,
    val phase: Double,
    val amplitude: Double,
    val rippleWaves: Double,
    val rippleSpeed: Double,
    val ripplePhase: Double,
    val rippleAmplitude: Double,
    val twistWaves: Double,
    val twistSpeed: Double,
    val twistPhase: Double,
    val thickness: Double,
    val fillAlpha: Float,
    val crestAlpha: Float,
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
 * Shape of the flowing silk band. Each sheet hangs from a bright crest made of two slow waves, and its
 * signed thickness passes through zero, so the sheet narrows, folds over and opens again.
 */
object XmbRibbonMath {
    const val MOTE_COUNT: Int = 32

    val MIDNIGHT_SAPPHIRE = Color(0xFF04153B)
    val DEEP_COBALT = Color(0xFF0A2E73)

    internal val ribbons: List<XmbSilkRibbon> = listOf(
        XmbSilkRibbon(0.50f, 0.80, 0.45, 0.0, 0.075, 1.35, 0.30, 1.1, 0.028, 0.70, 0.25, 0.4, 0.150, 0.26f, 0.55f),
        XmbSilkRibbon(0.53f, 0.80, 0.40, 0.7, 0.085, 1.25, 0.35, 2.3, 0.030, 0.85, 0.30, 2.2, 0.130, 0.20f, 0.38f),
        XmbSilkRibbon(0.56f, 0.65, 0.35, 1.5, 0.070, 1.10, 0.25, 0.2, 0.034, 0.60, 0.20, 4.0, 0.170, 0.15f, 0.26f),
    )

    /** Reference length shared by both orientations, so the curves keep their size when the screen turns. */
    fun span(width: Float, height: Float): Float = ((width + height) / 2.4f).coerceAtLeast(1f)

    internal fun crestOffset(r: XmbSilkRibbon, x: Float, t: Double, span: Float): Float {
        val u = x / span * 2.0 * Math.PI
        return (
            span * (
                r.amplitude * kotlin.math.sin(r.waves * u - r.speed * t + r.phase) +
                    r.rippleAmplitude * kotlin.math.sin(r.rippleWaves * u - r.rippleSpeed * t + r.ripplePhase)
                )
            ).toFloat()
    }

    /** Shorter, quicker waves that ride on the crest while the silk is stormy. */
    internal fun chop(r: XmbSilkRibbon, x: Float, t: Double, span: Float): Float {
        val u = x / span * 2.0 * Math.PI
        return (
            span * r.rippleAmplitude * (
                0.62 * kotlin.math.sin(r.rippleWaves * 1.7 * u - r.rippleSpeed * 2.6 * t + r.ripplePhase * 1.9) +
                    0.26 * kotlin.math.sin(r.rippleWaves * 2.6 * u + r.rippleSpeed * 1.7 * t + r.phase)
                )
            ).toFloat()
    }

    /** Signed: negative means the sheet has folded above its crest. */
    internal fun sheetDepth(r: XmbSilkRibbon, x: Float, t: Double, span: Float): Float {
        val u = x / span * 2.0 * Math.PI
        return (span * r.thickness * (0.30 + 0.70 * kotlin.math.sin(r.twistWaves * u - r.twistSpeed * t + r.twistPhase))).toFloat()
    }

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
}

/** How strongly every background wave is drawn. 0 draws nothing and stops its clock. */
internal val LocalWaveStrength = androidx.compose.runtime.staticCompositionLocalOf { 1f }

/** The opacity slider under Background Waves. */
@Composable
internal fun WaveStrengthRow(value: Float, onChange: (Float) -> Unit) {
    TransparencyRow(
        title = "Wave opacity",
        hint = "100% is the normal look.",
        value = value,
        onChange = onChange,
        testTag = "wave_strength_slider",
        range = app.dazzit.player.data.MIN_WAVE_STRENGTH..app.dazzit.player.data.MAX_WAVE_STRENGTH,
    )
}

/**
 * The silk band as a backdrop for headers and cards: about 30 fps, resting while the open player covers it,
 * and a still picture under [LocalDeepPerformanceMode] or reduced motion.
 */
@Composable
fun XmbSilkWaveBackdrop(
    modifier: Modifier = Modifier,
    alpha: Float = 0.28f,
    phaseOffset: Float = 0f,
    showRoyalBlueBackdrop: Boolean = false,
    paused: Boolean = false,
) {
    val perfMode = LocalDeepPerformanceMode.current
    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val strength = LocalWaveStrength.current
    val frozen = paused || perfMode || !motion.enabled || systemMotionOff() || strength <= 0f
    val clockSec = remember { androidx.compose.runtime.mutableDoubleStateOf(1.35) }

    val beat = remember { WaveBeat() }
    val following by androidx.compose.runtime.rememberUpdatedState(LocalWavesFollowMusic.current)
    val covered = LocalPlayerCovers.current
    LaunchedEffect(frozen) {
        if (frozen) return@LaunchedEffect
        var waited = 0f
        runAmbientFrames(relaxed = { true }, hidden = covered) { seconds ->
            waited += seconds
            if (waited >= 0.032f) { // cap ambient backdrop at ~30 fps
                beat.step(waited, following)
                clockSec.doubleValue += waited * beat.pace(waited, following, 0.42f, 0.60f)
                waited = 0f
            }
        }
    }

    val opacityMul = silkOpacity(alpha) * strength
    val scratch = remember { XmbSilkScratch() }

    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
                return@drawWithCache onDrawBehind { }
            }
            val royalBlueBrush = if (showRoyalBlueBackdrop) {
                Brush.radialGradient(
                    colors = listOf(
                        XmbRibbonMath.DEEP_COBALT,
                        XmbRibbonMath.MIDNIGHT_SAPPHIRE,
                    ),
                    center = Offset(w * 0.50f, h * 0.48f),
                    radius = kotlin.math.max(w, h) * 0.85f,
                )
            } else {
                null
            }
            val silkSpec = buildXmbSilkDrawSpec(
                width = w,
                height = h,
                dpPx = 1.dp.toPx(),
                opacityMul = opacityMul,
                tint = Color.White,
            )
            val phaseAdd = phaseOffset.toDouble() * 0.25
            onDrawBehind {
                if (royalBlueBrush != null) {
                    drawRect(brush = royalBlueBrush)
                }
                if (strength <= 0f) return@onDrawBehind
                drawXmbTwistingSilkRibbonsAndMotes(
                    t = clockSec.doubleValue + phaseAdd,
                    spec = silkSpec,
                    scratch = scratch,
                    beat = beat,
                )
            }
        },
    )
}

private const val SILK_SAMPLES = 64
private const val SILK_COLUMNS = SILK_SAMPLES + 1

private class XmbSilkScratch {
    val crestPath = Path()
    val hemPath = Path()
    val sheetPath = Path()
    val crestYs = FloatArray(SILK_COLUMNS)
    val depths = FloatArray(SILK_COLUMNS)
    val strip = FloatArray(SILK_COLUMNS * 4)
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        if (android.os.Build.VERSION.SDK_INT >= 29) blendMode = android.graphics.BlendMode.SCREEN
    }
}

private class XmbSilkDrawSpec(
    val tint: Color,
    val opacityMul: Float,
    val span: Float,
    val glowPx: Float,
    val crestStroke: Stroke,
    val hemStroke: Stroke,
    val glowStroke: Stroke,
    val crestBrushes: List<Brush>,
    val nearColors: List<IntArray>,
    val farColors: List<IntArray>,
    val glowUpColors: List<IntArray>,
    val glowDownColors: List<IntArray>,
)

/** Colours of a strip whose upper and lower edges have different strengths. */
private fun silkStripColors(tint: Color, upper: Float, lower: Float): IntArray {
    val a = tint.copy(alpha = upper.coerceIn(0f, 1f)).toArgb()
    val b = tint.copy(alpha = lower.coerceIn(0f, 1f)).toArgb()
    return IntArray(SILK_COLUMNS * 2) { if (it % 2 == 0) a else b }
}

private fun buildXmbSilkDrawSpec(
    width: Float,
    height: Float,
    dpPx: Float,
    opacityMul: Float,
    tint: Color,
): XmbSilkDrawSpec {
    val ribbons = XmbRibbonMath.ribbons
    return XmbSilkDrawSpec(
        tint = tint,
        opacityMul = opacityMul,
        span = XmbRibbonMath.span(width, height),
        glowPx = 7f * dpPx,
        crestStroke = Stroke(width = 1.2f * dpPx, cap = StrokeCap.Round),
        hemStroke = Stroke(width = 0.8f * dpPx, cap = StrokeCap.Round),
        glowStroke = Stroke(width = 2.4f * dpPx, cap = StrokeCap.Round),
        crestBrushes = ribbons.map { r ->
            // Light catches the crest in two soft places that stay still while the silk moves under them.
            Brush.horizontalGradient(
                List(9) { i ->
                    val glint = kotlin.math.sin(Math.PI * (i / 8.0 * 1.6 + 0.15 + r.phase * 0.2)).toFloat()
                    tint.copy(alpha = (r.crestAlpha * opacityMul * (0.25f + 0.75f * glint * glint)).coerceIn(0f, 1f))
                },
                startX = 0f,
                endX = width,
            )
        },
        nearColors = ribbons.map { silkStripColors(tint, it.fillAlpha * opacityMul, it.fillAlpha * opacityMul * 0.42f) },
        farColors = ribbons.map { silkStripColors(tint, it.fillAlpha * opacityMul * 0.42f, 0f) },
        glowUpColors = ribbons.map { silkStripColors(tint, 0f, it.crestAlpha * opacityMul * 0.22f) },
        glowDownColors = ribbons.map { silkStripColors(tint, it.crestAlpha * opacityMul * 0.22f, 0f) },
    )
}

private fun silkOpacity(alpha: Float) = (alpha / 0.28f).coerceIn(0.45f, 1.15f)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawXmbTwistingSilkRibbonsAndMotes(
    t: Double,
    spec: XmbSilkDrawSpec,
    scratch: XmbSilkScratch,
    beat: WaveBeat,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val startX = -w * 0.03f
    val stepX = w * 1.06f / SILK_SAMPLES
    val crestYs = scratch.crestYs
    val depths = scratch.depths
    val tint = spec.tint
    // A full chorus lifts the silk higher, and each beat sends one swell along it.
    val wind = beat.wind
    val rise = 0.88f + 0.42f * beat.storm + 0.10f * beat.glow
    val swellPx = spec.span * (0.018f + 0.024f * beat.fullness)
    val glow = beat.glow
    // Hardware canvases draw shaded meshes from Android 10. Older phones get a few flat layers instead.
    val meshes = android.os.Build.VERSION.SDK_INT >= 29

    fun mesh(colors: IntArray, upper: (Int) -> Float, lower: (Int) -> Float) {
        val strip = scratch.strip
        for (i in 0 until SILK_COLUMNS) {
            val x = startX + stepX * i
            strip[i * 4] = x
            strip[i * 4 + 1] = upper(i)
            strip[i * 4 + 2] = x
            strip[i * 4 + 3] = lower(i)
        }
        drawContext.canvas.nativeCanvas.drawVertices(
            android.graphics.Canvas.VertexMode.TRIANGLE_STRIP,
            strip.size, strip, 0, null, 0, colors, 0, null, 0, 0, scratch.paint,
        )
    }

    XmbRibbonMath.ribbons.forEachIndexed { index, ribbon ->
        val crestPath = scratch.crestPath
        val hemPath = scratch.hemPath
        crestPath.rewind()
        hemPath.rewind()
        for (i in 0 until SILK_COLUMNS) {
            val x = startX + stepX * i
            val crest = h * ribbon.centerYFrac + XmbRibbonMath.crestOffset(ribbon, x, t, spec.span) * rise +
                (if (wind > 0.005f) XmbRibbonMath.chop(ribbon, x, t, spec.span) * wind else 0f) -
                beat.swell(i / SILK_SAMPLES.toFloat() + index * 0.05f) * swellPx
            val depth = XmbRibbonMath.sheetDepth(ribbon, x, t, spec.span)
            crestYs[i] = crest
            depths[i] = depth
            if (i == 0) {
                crestPath.moveTo(x, crest)
                hemPath.moveTo(x, crest + depth)
            } else {
                crestPath.lineTo(x, crest)
                hemPath.lineTo(x, crest + depth)
            }
        }

        if (meshes) {
            mesh(spec.nearColors[index], { crestYs[it] }, { crestYs[it] + depths[it] * 0.38f })
            mesh(spec.farColors[index], { crestYs[it] + depths[it] * 0.38f }, { crestYs[it] + depths[it] })
            mesh(spec.glowUpColors[index], { crestYs[it] - spec.glowPx }, { crestYs[it] })
            mesh(spec.glowDownColors[index], { crestYs[it] }, { crestYs[it] + spec.glowPx })
        } else {
            val sheet = scratch.sheetPath
            for (layer in 1..3) {
                val reach = layer / 3f
                sheet.rewind()
                for (i in 0 until SILK_COLUMNS) {
                    val x = startX + stepX * i
                    if (i == 0) sheet.moveTo(x, crestYs[i]) else sheet.lineTo(x, crestYs[i])
                }
                for (i in SILK_SAMPLES downTo 0) {
                    sheet.lineTo(startX + stepX * i, crestYs[i] + depths[i] * reach)
                }
                sheet.close()
                drawPath(
                    path = sheet,
                    color = tint.copy(alpha = ribbon.fillAlpha * spec.opacityMul * 0.28f),
                    blendMode = BlendMode.Screen,
                )
            }
        }

        drawPath(
            path = hemPath,
            color = tint.copy(alpha = ribbon.crestAlpha * spec.opacityMul * 0.25f),
            style = spec.hemStroke,
            blendMode = BlendMode.Screen,
        )
        drawPath(
            path = crestPath,
            brush = spec.crestBrushes[index],
            style = spec.crestStroke,
            blendMode = BlendMode.Screen,
        )
        if (glow > 0.02f) {
            drawPath(
                path = crestPath,
                color = tint.copy(alpha = (ribbon.crestAlpha * spec.opacityMul * glow).coerceIn(0f, 1f)),
                style = spec.glowStroke,
                blendMode = BlendMode.Screen,
            )
        }
    }

    val opacityMul = spec.opacityMul
    val motes = XmbRibbonMath.motes
    for (idx in motes.indices) {
        val mote = motes[idx]
        val wrappedY = ((mote.yOffsetFrac - (t.toFloat() * mote.driftSpeed)) % 1f + 1f) % 1f
        val swayX = kotlin.math.sin(t * mote.swayFreq + mote.seedPhase).toFloat() * mote.swayAmpFrac
        val cx = ((mote.xFrac + swayX) % 1f + 1f) % 1f * w
        val cy = wrappedY * h
        val moteAlpha = (mote.alpha * opacityMul).coerceIn(0.03f, 0.28f)
        val center = Offset(cx, cy)
        drawCircle(
            color = tint.copy(alpha = moteAlpha * 0.26f),
            radius = mote.radiusPx * 3.0f,
            center = center,
            blendMode = BlendMode.Screen,
        )
        drawCircle(
            color = tint.copy(alpha = moteAlpha),
            radius = mote.radiusPx,
            center = center,
            blendMode = BlendMode.Screen,
        )
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSecs = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}
