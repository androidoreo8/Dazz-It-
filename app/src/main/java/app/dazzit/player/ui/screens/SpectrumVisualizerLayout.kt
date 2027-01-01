package app.dazzit.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.dazzit.player.ui.components.runVisualizerFrames
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.components.visualizerVisible
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LiveAudioTelemetrySnapshot
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

internal const val SPECTRUM_BAND_COUNT = 32
private const val PEAK_HOLD_SECONDS = 0.35f
private const val BAR_RELEASE_PER_SEC = 5.5f
private const val PEAK_FALL_PER_SEC = 0.58f
private const val MAX_FRAME_DT_SEC = 0.05f

private val ObsidianStage = Color(0xFF0B0D13)
private val ObsidianBackdrop = Color(0xFF06070B)
private val ObsidianBorder = Color(0x26FFFFFF)
private val ObsidianLabel = Color(0xFFFFFFFF)
private val ObsidianSecondaryLabel = Color(0xA6EBEBF5)
private val ObsidianTertiaryLabel = Color(0x66EBEBF5)
private val ObsidianGridLine = Color(0x24FFFFFF)
private val ObsidianControlFill = Color(0xFF171923)

/**
 * Graphic 32-band logarithmic spectrum visualizer Now Playing layout.
 *
 * - Reads real PCM FFT data from [LiveAudioTelemetryBus] with zero fake audio data when stopped
 *   and a flat quiet baseline when paused.
 * - Strictly freezes animation and renders flat low-cost bars when [LocalDeepPerformanceMode] is
 *   active or [LocalDazzitMotion] is disabled.
 */
@Composable
fun SpectrumVisualizerLayout(
    uiState: DazzitUiState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    onMinimize: (() -> Unit)? = null,
) {
    val hig = rememberHigColors()
    val adaptive = LocalDazzitAdaptive.current
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val visible = visualizerVisible()
    val freezeMotion = deepPerf || !motion.enabled || systemMotionOff()
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = if (accent.luminance() > 0.55f) Color(0xFF0A0B0E) else Color.White
    val hairline = higHairline()
    val haptics = LocalHapticFeedback.current

    val isStopped = uiState.playbackState is PlaybackState.Stopped
    val isLivePlaying = uiState.isPlaying && !isStopped

    val backgroundColor = if (hig.isDark) hig.groupedBackground else ObsidianBackdrop
    val stageShape = remember { ContinuousRoundedShape(HigRadius.sheet) }

    val trackTitle = uiState.activeTrack?.title?.takeIf { it.isNotBlank() } ?: "No Track"
    val trackArtist = uiState.activeTrack?.artist?.takeIf { it.isNotBlank() } ?: ""

    // Reusable buffers reset cleanly on track/state transitions; zero per-frame allocations.
    val barLevels = remember(isLivePlaying, freezeMotion, uiState.activeTrack?.id) {
        FloatArray(SPECTRUM_BAND_COUNT)
    }
    val peakHolds = remember(isLivePlaying, freezeMotion, uiState.activeTrack?.id) {
        FloatArray(SPECTRUM_BAND_COUNT)
    }
    val peakTimers = remember(isLivePlaying, freezeMotion, uiState.activeTrack?.id) {
        FloatArray(SPECTRUM_BAND_COUNT)
    }
    var liveMinFreqHz by remember { mutableFloatStateOf(LiveAudioTelemetrySnapshot.MIN_FREQ_HZ) }
    var liveMaxFreqHz by remember { mutableFloatStateOf(24_000f) }
    var frameRevision by remember { mutableIntStateOf(0) }

    // Single static snapshot in frozen mode; null (flat quiet baseline) when paused/stopped.
    val frozenSnapshot = remember(visible, freezeMotion, isLivePlaying, uiState.activeTrack?.id) {
        if (visible && freezeMotion && isLivePlaying) {
            LiveAudioTelemetryBus.computeSnapshot(binCount = SPECTRUM_BAND_COUNT)
                .takeIf { it.isActive }
        } else {
            null
        }
    }

    // Live animation loop runs strictly while playing and motion is permitted.
    LaunchedEffect(isLivePlaying, freezeMotion, uiState.activeTrack?.id, visible) {
        if (!visible || !isLivePlaying || freezeMotion) return@LaunchedEffect
        var lastNanos = 0L
        val display = LiveAudioTelemetryBus.Display(SPECTRUM_BAND_COUNT)
        runVisualizerFrames { nowNanos ->
            val dtSec = if (lastNanos == 0L) {
                1f / 60f
            } else {
                ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, MAX_FRAME_DT_SEC)
            }
            lastNanos = nowNanos

            val snap = LiveAudioTelemetryBus.readFrame(display)
            liveMinFreqHz = snap.minFreqHz
            liveMaxFreqHz = snap.maxFreqHz
            stepSpectrumBallistics(
                binsDb = if (snap.isActive) snap.spectrumBinsDb else null,
                barLevels = barLevels,
                peakHolds = peakHolds,
                peakTimers = peakTimers,
                dtSec = dtSec,
            )
            frameRevision++
        }
    }

    val activeMinFreqHz = if (freezeMotion || !isLivePlaying) {
        frozenSnapshot?.minFreqHz ?: LiveAudioTelemetrySnapshot.MIN_FREQ_HZ
    } else {
        liveMinFreqHz
    }
    val activeMaxFreqHz = if (freezeMotion || !isLivePlaying) {
        frozenSnapshot?.maxFreqHz ?: 24_000f
    } else {
        liveMaxFreqHz
    }
    val rulerTicks = remember(activeMinFreqHz, activeMaxFreqHz) {
        spectrumRulerTicks(activeMinFreqHz, activeMaxFreqHz)
    }

    val verticalPadding = if (adaptive.isTinyScreen || (adaptive.isLandscape && adaptive.heightDp < 500.dp)) {
        HigSpacing.x1
    } else {
        HigSpacing.x2
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor)
            .safeDrawingPadding()
            .testTag("spectrum_visualizer_layout"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.stageMaxWidth)
                .padding(horizontal = adaptive.horizontalPadding, vertical = verticalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) HigSpacing.x1 else HigSpacing.x2),
        ) {
            // Minimal header: optional minimize chevron and honest Rust-derived fidelity pill.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onMinimize != null) {
                    Box(
                        modifier = Modifier
                            .size(HigSpacing.minTouch)
                            .clip(CircleShape)
                            .background(ObsidianControlFill)
                            .border(hairline, ObsidianBorder, CircleShape)
                            .higPressable(onClick = onMinimize, role = Role.Button)
                            .semantics { contentDescription = "Minimize player" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = ObsidianLabel,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(1.dp))
                }

                FidelityStatusPill(status = uiState.outputStatus)
            }

            // Main 32-band logarithmic spectrum stage.
            app.dazzit.player.ui.components.FreeformEditableModule(id = app.dazzit.player.core.FreeformModuleId.STAGE, modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .heightIn(min = if (adaptive.isTinyScreen) 120.dp else 180.dp)
                    .clip(stageShape)
                    .background(ObsidianStage)
                    .border(hairline, ObsidianBorder, stageShape)
                    .padding(
                        horizontal = if (adaptive.isTinyScreen) HigSpacing.x1 else HigSpacing.x2,
                        vertical = if (adaptive.isTinyScreen) HigSpacing.x1 else HigSpacing.x2,
                    ),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                if (visible && !freezeMotion && isLivePlaying) {
                    app.dazzit.player.ui.components.ArtworkVideoLayer(opacity = 0.22f)
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("spectrum_bars_canvas")
                        .semantics {
                            contentDescription = when {
                                isStopped -> "Spectrum analyzer stopped"
                                !isLivePlaying -> "Spectrum analyzer paused at quiet baseline"
                                freezeMotion -> "Spectrum analyzer static snapshot"
                                else -> "Live 32-band spectrum analyzer"
                            }
                        },
                ) {
                    @Suppress("UNUSED_VARIABLE")
                    val rev = frameRevision

                    val w = size.width
                    val h = size.height
                    val baselineY = h - 2.dp.toPx()
                    val usableH = (baselineY - 4.dp.toPx()).coerceAtLeast(1f)

                    // Subtle horizontal amplitude guide lines (-12, -24, -48 dB).
                    val guideDbs = floatArrayOf(-12f, -24f, -48f)
                    for (db in guideDbs) {
                        val y = baselineY - usableH * spectrumDbToLevel(db)
                        drawLine(
                            color = ObsidianGridLine,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1f,
                        )
                    }

                    // Flat quiet baseline always drawn along the bottom edge.
                    drawLine(
                        color = if (isLivePlaying) accent.copy(alpha = 0.45f) else ObsidianTertiaryLabel,
                        start = Offset(0f, baselineY),
                        end = Offset(w, baselineY),
                        strokeWidth = if (freezeMotion) 1.5f else 2f,
                    )

                    val slotW = w / SPECTRUM_BAND_COUNT.toFloat()
                    val gapPx = (slotW * 0.22f).coerceIn(1.5f, 4.dp.toPx())
                    val barW = (slotW - gapPx).coerceAtLeast(1f)
                    val cornerPx = if (freezeMotion) 0f else (barW * 0.22f).coerceAtMost(3.dp.toPx())
                    val peakH = 2.dp.toPx()
                    val activeBrush = if (!freezeMotion) {
                        Brush.verticalGradient(
                            0.0f to accent,
                            0.65f to accent.copy(alpha = 0.86f),
                            1.0f to accent.copy(alpha = 0.42f),
                            startY = baselineY - usableH,
                            endY = baselineY,
                        )
                    } else {
                        null
                    }
                    val peakColor = if (freezeMotion) accent else ObsidianLabel.copy(alpha = 0.92f)

                    val frozenBins = frozenSnapshot?.spectrumBinsDb
                    for (i in 0 until SPECTRUM_BAND_COUNT) {
                        val x = i * slotW + gapPx * 0.5f
                        val level = when {
                            !isLivePlaying -> 0f
                            freezeMotion -> spectrumDbToLevel(
                                frozenBins?.getOrElse(i) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
                                    ?: LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB,
                            )
                            else -> barLevels[i].coerceIn(0f, 1f)
                        }
                        val barH = level * usableH

                        if (barH > 0.5f) {
                            val topY = baselineY - barH
                            if (freezeMotion || activeBrush == null) {
                                drawRect(
                                    color = accent,
                                    topLeft = Offset(x, topY),
                                    size = Size(barW, barH),
                                )
                            } else {
                                drawRoundRect(
                                    brush = activeBrush,
                                    topLeft = Offset(x, topY),
                                    size = Size(barW, barH),
                                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                                )
                            }
                        }

                        val peak = when {
                            !isLivePlaying -> 0f
                            freezeMotion -> level
                            else -> peakHolds[i].coerceIn(0f, 1f)
                        }
                        if (peak > 0.015f) {
                            val peakTopY = (baselineY - peak * usableH - peakH * 0.5f)
                                .coerceIn(0f, baselineY - peakH)
                            drawRect(
                                color = peakColor,
                                topLeft = Offset(x, peakTopY),
                                size = Size(barW, peakH),
                            )
                        }
                    }
                }

                }

                // Log-spaced bottom frequency axis ruler aligned with telemetry bins.
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp),
                ) {
                    val density = LocalDensity.current
                    val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val labelHalfPx = with(density) { 16.dp.toPx() }
                    val maxOffsetPx = (widthPx - labelHalfPx * 2f).coerceAtLeast(0f)
                    rulerTicks.forEach { (frac, label) ->
                        val xPx = (frac * widthPx - labelHalfPx).coerceIn(0f, maxOffsetPx).roundToInt()
                        Text(
                            text = label,
                            style = MonoSmStyle,
                            color = ObsidianTertiaryLabel,
                            maxLines = 1,
                            modifier = Modifier.offset { IntOffset(xPx, 0) },
                        )
                    }
                }
            }
            }

            // Track title & artist.
            app.dazzit.player.ui.components.FreeformEditableModule(id = app.dazzit.player.core.FreeformModuleId.TITLE) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HigSpacing.x1),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Text(
                    text = trackTitle,
                    style = if (adaptive.isTinyScreen) HigType.title3 else HigType.title2,
                    color = ObsidianLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("spectrum_track_title"),
                )
                if (trackArtist.isNotEmpty()) {
                    Text(
                        text = trackArtist,
                        style = if (adaptive.isTinyScreen) HigType.footnote else HigType.subheadline,
                        color = ObsidianSecondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("spectrum_track_artist"),
                    )
                }
            }
            }

            // Basic transport controls (Previous / Play-Pause / Next).
            app.dazzit.player.ui.components.FreeformEditableModule(id = app.dazzit.player.core.FreeformModuleId.CONTROLS) {
            Box(Modifier.fillMaxWidth().padding(bottom = adaptive.footerBottomPadding)) {
            Box(Modifier.align(Alignment.CenterStart)) {
                app.dazzit.player.ui.components.ArtworkEntryButton(tint = ObsidianLabel)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(
                    space = if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3,
                    alignment = Alignment.CenterHorizontally,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportIconCircle(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous track",
                    size = adaptive.transportButtonSize,
                    iconSize = if (adaptive.isTinyScreen) 24.dp else 28.dp,
                    tint = ObsidianLabel,
                    testTag = "spectrum_prev_button",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipPrevious()
                    },
                )
                TransportIconCircle(
                    icon = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                    size = adaptive.playButtonSize,
                    iconSize = if (adaptive.isTinyScreen) 28.dp else 32.dp,
                    fill = accent,
                    tint = onAccent,
                    testTag = "spectrum_play_pause_button",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    },
                )
                TransportIconCircle(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Next track",
                    size = adaptive.transportButtonSize,
                    iconSize = if (adaptive.isTinyScreen) 24.dp else 28.dp,
                    tint = ObsidianLabel,
                    testTag = "spectrum_next_button",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipNext()
                    },
                )
            }
            }
            }
        }
    }
}

@Composable
private fun TransportIconCircle(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    tint: Color,
    testTag: String,
    fill: Color? = null,
    onClick: () -> Unit,
) {
    val safeSize = size.coerceAtLeast(HigSpacing.minTouch)
    Box(
        modifier = Modifier
            .size(safeSize)
            .clip(CircleShape)
            .then(if (fill != null) Modifier.background(fill, CircleShape) else Modifier.playerButtonPlate(tint))
            .higPressable(onClick = onClick, role = Role.Button)
            .testTag(testTag)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

internal fun spectrumDbToLevel(db: Float): Float {
    if (!db.isFinite()) return 0f
    val floor = LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
    return ((db - floor) / (0f - floor)).coerceIn(0f, 1f)
}

internal fun stepSpectrumBallistics(
    binsDb: List<Float>?,
    barLevels: FloatArray,
    peakHolds: FloatArray,
    peakTimers: FloatArray,
    dtSec: Float,
) {
    val safeDt = dtSec.coerceIn(0f, MAX_FRAME_DT_SEC)
    val count = barLevels.size
    for (i in 0 until count) {
        val target = if (binsDb != null) {
            spectrumDbToLevel(binsDb.getOrElse(i) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB })
        } else {
            0f
        }
        val current = barLevels[i]
        val next = if (target >= current) {
            target
        } else {
            (current - BAR_RELEASE_PER_SEC * safeDt).coerceAtLeast(target)
        }
        barLevels[i] = next

        val peak = peakHolds[i]
        if (next >= peak) {
            peakHolds[i] = next
            peakTimers[i] = PEAK_HOLD_SECONDS
        } else if (peakTimers[i] > 0f) {
            peakTimers[i] = (peakTimers[i] - safeDt).coerceAtLeast(0f)
        } else {
            peakHolds[i] = (peak - PEAK_FALL_PER_SEC * safeDt).coerceAtLeast(next)
        }
    }
}

internal fun spectrumRulerTicks(minFreqHz: Float, maxFreqHz: Float): List<Pair<Float, String>> {
    val safeMin = minFreqHz.coerceAtLeast(1f)
    val safeMax = max(maxFreqHz, safeMin * 2f)
    val logMin = ln(safeMin.toDouble())
    val logSpan = ln(safeMax.toDouble()) - logMin
    val candidates = listOf(
        32f to "32",
        125f to "125",
        500f to "500",
        2_000f to "2k",
        8_000f to "8k",
        20_000f to "20k",
    )
    return candidates
        .filter { (freq, _) -> freq in safeMin..safeMax }
        .map { (freq, label) ->
            val frac = ((ln(freq.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)
            frac to label
        }
}
