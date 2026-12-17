package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LiveAudioTelemetrySnapshot
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

/**
 * Stacked real-time Stereo dBFS Level Meter (with tappable CLIP latch) directly above a
 * Logarithmic Frequency Spectrum Analyzer (20 Hz .. Nyquist with HF cutoff inspection).
 *
 * Polls [LiveAudioTelemetryBus] ONLY while composed inside [XmbAudioPipelineSheet].
 */
@Composable
fun AudioPipelineLiveVisualizers(
    isPlaying: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    var snapshot by remember { mutableStateOf(LiveAudioTelemetryBus.computeSnapshot()) }

    // Smooth UI ballistics for meter peaks & spectrum peak-hold envelope
    var leftHoldDb by remember { mutableFloatStateOf(LiveAudioTelemetrySnapshot.MIN_DB) }
    var rightHoldDb by remember { mutableFloatStateOf(LiveAudioTelemetrySnapshot.MIN_DB) }
    val spectrumPeakHold = remember {
        FloatArray(LiveAudioTelemetrySnapshot.SPECTRUM_BIN_COUNT) {
            LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
        }
    }
    var envelopeRevision by remember { mutableStateOf(0) }

    LaunchedEffect(isPlaying, motion.enabled) {
        val frameDelayMs = if (motion.enabled) 33L else 120L
        while (true) {
            val next = LiveAudioTelemetryBus.computeSnapshot()
            snapshot = next

            // Peak-hold decay for L/R stereo meters
            leftHoldDb = if (next.leftPeakDb >= leftHoldDb) {
                next.leftPeakDb
            } else {
                (leftHoldDb - 0.65f).coerceAtLeast(LiveAudioTelemetrySnapshot.MIN_DB)
            }
            rightHoldDb = if (next.rightPeakDb >= rightHoldDb) {
                next.rightPeakDb
            } else {
                (rightHoldDb - 0.65f).coerceAtLeast(LiveAudioTelemetrySnapshot.MIN_DB)
            }

            // Peak-hold envelope decay for spectrum analyzer
            val bins = next.spectrumBinsDb
            for (i in spectrumPeakHold.indices) {
                val cur = bins.getOrElse(i) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
                spectrumPeakHold[i] = if (cur >= spectrumPeakHold[i]) {
                    cur
                } else {
                    (spectrumPeakHold[i] - 0.85f).coerceAtLeast(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB)
                }
            }
            envelopeRevision++
            delay(frameDelayMs)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StereoAudioLevelMeterCard(
            snapshot = snapshot,
            leftHoldDb = leftHoldDb,
            rightHoldDb = rightHoldDb,
            accent = accent,
            onResetClip = {
                LiveAudioTelemetryBus.resetClips()
                snapshot = snapshot.copy(leftClipped = false, rightClipped = false)
            },
        )
        FrequencySpectrumAnalyzerCard(
            snapshot = snapshot,
            peakHoldEnvelope = spectrumPeakHold,
            envelopeRevision = envelopeRevision,
            accent = accent,
        )
    }
}

@Composable
private fun StereoAudioLevelMeterCard(
    snapshot: LiveAudioTelemetrySnapshot,
    leftHoldDb: Float,
    rightHoldDb: Float,
    accent: Color,
    onResetClip: () -> Unit,
) {
    val clipped = snapshot.leftClipped || snapshot.rightClipped
    val safeColor = Color(0xFF22C55E)
    val warnColor = Color(0xFFF59E0B)
    val clipColor = MaterialTheme.colorScheme.error
    val trackBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (clipped) clipColor.copy(alpha = 0.72f) else accent.copy(alpha = 0.30f),
                shape = RoundedCornerShape(18.dp),
            )
            .testTag("pipeline_stereo_level_meter"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "STEREO LEVEL METER",
                        style = MonoSmStyle,
                        color = accent,
                    )
                    Text(
                        text = if (snapshot.isActive) {
                            "Live PCM · ${formatSampleRateLabel(snapshot.sampleRateHz)}"
                        } else {
                            "Idle · Waiting for playback"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (clipped) clipColor.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        .border(
                            width = 1.dp,
                            color = if (clipped) clipColor else dividerColor,
                            shape = RoundedCornerShape(999.dp),
                        )
                        .clickable(onClick = onResetClip)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("pipeline_clip_indicator")
                        .semantics {
                            contentDescription = if (clipped) {
                                "Clipping detected. Tap to reset clip indicator."
                            } else {
                                "No clipping. Tap to reset clip hold."
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (clipped) "CLIP · RESET" else "NO CLIP",
                        style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                        color = if (clipped) clipColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            StereoMeterRow(
                channelLabel = "L",
                peakDb = snapshot.leftPeakDb,
                rmsDb = snapshot.leftRmsDb,
                holdDb = leftHoldDb,
                clipped = snapshot.leftClipped,
                safeColor = safeColor,
                warnColor = warnColor,
                clipColor = clipColor,
                trackBg = trackBg,
            )

            StereoMeterRow(
                channelLabel = "R",
                peakDb = snapshot.rightPeakDb,
                rmsDb = snapshot.rightRmsDb,
                holdDb = rightHoldDb,
                clipped = snapshot.rightClipped,
                safeColor = safeColor,
                warnColor = warnColor,
                clipColor = clipColor,
                trackBg = trackBg,
            )

            // Calibrated dBFS ruler
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 52.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("-60", "-36", "-18", "-12", "-6", "0 dB").forEach { tick ->
                    Text(
                        text = tick,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StereoMeterRow(
    channelLabel: String,
    peakDb: Float,
    rmsDb: Float,
    holdDb: Float,
    clipped: Boolean,
    safeColor: Color,
    warnColor: Color,
    clipColor: Color,
    trackBg: Color,
) {
    val peakFrac = dbToMeterFraction(peakDb)
    val rmsFrac = dbToMeterFraction(rmsDb)
    val holdFrac = dbToMeterFraction(holdDb)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = channelLabel,
            style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
            color = if (clipped) clipColor else MaterialTheme.colorScheme.onSurface,
        )

        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(14.dp)
                .clip(RoundedCornerShape(6.dp)),
        ) {
            val w = size.width
            val h = size.height
            val corner = CornerRadius(6f, 6f)

            drawRoundRect(color = trackBg, cornerRadius = corner)

            val meterBrush = Brush.horizontalGradient(
                0.0f to safeColor,
                0.78f to safeColor,
                0.88f to warnColor,
                0.96f to clipColor,
                1.0f to clipColor,
            )

            // Peak bar (subtle translucent tail) + RMS body (bright core)
            if (peakFrac > 0.005f) {
                drawRoundRect(
                    brush = meterBrush,
                    size = Size(w * peakFrac, h),
                    cornerRadius = corner,
                    alpha = 0.45f,
                )
            }
            if (rmsFrac > 0.005f) {
                drawRoundRect(
                    brush = meterBrush,
                    size = Size(w * rmsFrac, h),
                    cornerRadius = corner,
                    alpha = 0.95f,
                )
            }

            // Segmented ticks for clean analog/studio legibility
            val segments = 24
            for (s in 1 until segments) {
                val x = w * (s.toFloat() / segments.toFloat())
                drawLine(
                    color = trackBg.copy(alpha = 0.45f),
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = 1.5f,
                )
            }

            // Peak-hold marker
            if (holdFrac > 0.01f) {
                val holdX = (w * holdFrac).coerceIn(2f, w - 2f)
                val holdColor = when {
                    holdDb >= -3f -> clipColor
                    holdDb >= -12f -> warnColor
                    else -> Color.White
                }
                drawLine(
                    color = holdColor,
                    start = Offset(holdX, 1f),
                    end = Offset(holdX, h - 1f),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                )
            }
        }

        Text(
            text = if (peakDb <= LiveAudioTelemetrySnapshot.MIN_DB + 0.5f) {
                "  -∞"
            } else {
                String.format(Locale.US, "%5.1f", peakDb)
            },
            style = MonoSmStyle,
            color = if (clipped) clipColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FrequencySpectrumAnalyzerCard(
    snapshot: LiveAudioTelemetrySnapshot,
    peakHoldEnvelope: FloatArray,
    envelopeRevision: Int,
    accent: Color,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val secondaryColor = MaterialTheme.colorScheme.tertiary
    val cutoffColor = Color(0xFFF59E0B)
    val cutoffText = remember(snapshot.isActive, snapshot.estimatedCutoffHz, snapshot.maxFreqHz) {
        val hz = snapshot.estimatedCutoffHz
        when {
            !snapshot.isActive || hz == null -> "Idle"
            hz >= 24_000f -> String.format(Locale.US, "Hi-Res ~%.1f kHz", hz / 1000f)
            hz >= 1000f -> String.format(Locale.US, "HF ~%.1f kHz", hz / 1000f)
            else -> String.format(Locale.US, "HF ~%.0f Hz", hz)
        }
    }

    val gridFrequencies = remember(snapshot.maxFreqHz) {
        buildList {
            add(50f to "50")
            add(200f to "200")
            add(1_000f to "1k")
            add(5_000f to "5k")
            add(16_000f to "16k")
            if (snapshot.maxFreqHz >= 20_000f) add(20_000f to "20k")
            if (snapshot.maxFreqHz >= 44_000f) add(44_100f to "44k")
            if (snapshot.maxFreqHz >= 88_000f) add(88_200f to "88k")
        }.filter { it.first <= snapshot.maxFreqHz }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(18.dp))
            .testTag("pipeline_spectrum_analyzer"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SPECTRUM ANALYZER",
                        style = MonoSmStyle,
                        color = accent,
                    )
                    Text(
                        text = "20 Hz – ${formatFreqKhz(snapshot.maxFreqHz)} (Log FFT)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("pipeline_hf_cutoff_badge"),
                ) {
                    Text(
                        text = cutoffText,
                        style = MonoSmStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = if (snapshot.isActive && snapshot.estimatedCutoffHz != null) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f)),
            ) {
                // Consume revision so peak-hold envelope updates redraw smoothly
                @Suppress("UNUSED_VARIABLE")
                val rev = envelopeRevision
                val w = size.width
                val h = size.height
                val minF = snapshot.minFreqHz
                val maxF = max(snapshot.maxFreqHz, minF * 2f)
                val logMin = ln(minF.toDouble())
                val logSpan = ln(maxF.toDouble()) - logMin

                // Horizontal dB reference lines (-20, -40, -60 dB)
                for (dbLine in listOf(-20f, -40f, -60f)) {
                    val y = h * (1f - dbToSpectrumFraction(dbLine))
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f,
                    )
                }

                // Vertical logarithmic frequency gridlines
                gridFrequencies.forEach { (freq, _) ->
                    val x = (((ln(freq.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)) * w
                    drawLine(
                        color = gridColor,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 1f,
                    )
                }

                // Spectrum bars + peak-hold envelope path
                val bins = snapshot.spectrumBinsDb
                val count = bins.size.coerceAtLeast(1)
                val stepW = w / count.toFloat()
                val barW = (stepW * 0.72f).coerceAtLeast(1.5f)
                val barBrush = Brush.verticalGradient(
                    0.0f to secondaryColor,
                    0.45f to accent,
                    1.0f to accent.copy(alpha = 0.25f),
                )

                val peakPath = Path()
                for (i in 0 until count) {
                    val barFrac = dbToSpectrumFraction(bins[i])
                    val barH = (h * barFrac).coerceAtLeast(0f)
                    val x = i * stepW + (stepW - barW) * 0.5f
                    if (barH > 0.5f) {
                        drawRoundRect(
                            brush = barBrush,
                            topLeft = Offset(x, h - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(2f, 2f),
                        )
                    }

                    val holdDb = peakHoldEnvelope.getOrElse(i) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
                    val holdY = h * (1f - dbToSpectrumFraction(holdDb))
                    val cx = i * stepW + stepW * 0.5f
                    if (i == 0) peakPath.moveTo(cx, holdY) else peakPath.lineTo(cx, holdY)
                }

                if (snapshot.isActive) {
                    drawPath(
                        path = peakPath,
                        color = accent.copy(alpha = 0.85f),
                        style = Stroke(width = 1.6f, cap = StrokeCap.Round),
                    )
                }

                // Estimated high-frequency cutoff vertical dashed guide
                val cutoffHz = snapshot.estimatedCutoffHz
                if (snapshot.isActive && cutoffHz != null && cutoffHz in minF..maxF) {
                    val cx = (((ln(cutoffHz.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)) * w
                    drawLine(
                        color = cutoffColor.copy(alpha = 0.9f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, h),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
                    )
                }
            }

            // Bottom logarithmic frequency labels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                gridFrequencies.forEach { (_, label) ->
                    Text(
                        text = label,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

private fun dbToMeterFraction(db: Float): Float =
    ((db - LiveAudioTelemetrySnapshot.MIN_DB) / (0f - LiveAudioTelemetrySnapshot.MIN_DB)).coerceIn(0f, 1f)

private fun dbToSpectrumFraction(db: Float): Float =
    ((db - LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB) / (0f - LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB)).coerceIn(0f, 1f)

private fun formatSampleRateLabel(sr: Int): String =
    if (sr % 1000 == 0) "${sr / 1000} kHz" else String.format(Locale.US, "%.1f kHz", sr / 1000f)

private fun formatFreqKhz(hz: Float): String =
    if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f) else String.format(Locale.US, "%.0f Hz", hz)
