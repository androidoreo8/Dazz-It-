package app.dazzit.player.ui.components

import app.dazzit.player.core.AppPowerPolicy
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LiveAudioTelemetrySnapshot
import app.dazzit.player.core.TrackSpectrogramAnalyzer
import app.dazzit.player.core.TrackSpectrogramData
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

private const val LIVE_SPECTRUM_BINS = 320
private const val STATIC_ROLLING_COLUMNS = 72
private const val STATIC_SPECTROGRAM_BINS = 256

/**
 * Stacked real-time Stereo dBFS Level Meter (with tappable CLIP latch) above a
 * 160-bin Logarithmic Thermal Frequency Spectrum Analyzer (FL Studio Wave Candy / PEQ2 style)
 * and a 2D Static Track Spectrogram directly below it.
 *
 * Polls [LiveAudioTelemetryBus] ONLY while composed inside [XmbAudioPipelineSheet].
 */
@Composable
fun AudioPipelineLiveVisualizers(
    track: LibraryTrack?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val motion = LocalDazzitMotion.current
    val lowMotion = !motion.enabled || LocalDeepPerformanceMode.current || systemMotionOff()
    val visible = visualizerVisible()
    var snapshot by remember(track?.id) {
        mutableStateOf(LiveAudioTelemetrySnapshot())
    }

    // Smooth UI ballistics for meter peaks & 160-bin spectrum peak-hold + fast-transient trace
    var leftHoldDb by remember(track?.id) { mutableFloatStateOf(LiveAudioTelemetrySnapshot.MIN_DB) }
    var rightHoldDb by remember(track?.id) { mutableFloatStateOf(LiveAudioTelemetrySnapshot.MIN_DB) }
    val spectrumPeakHold = remember(track?.id) {
        FloatArray(LIVE_SPECTRUM_BINS) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
    }
    val spectrumFastTrace = remember(track?.id) {
        FloatArray(LIVE_SPECTRUM_BINS) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
    }
    var envelopeRevision by remember { mutableIntStateOf(0) }

    // Static spectrogram data (offline MediaCodec analysis for local tracks; live rolling columns fallback for streams)
    var staticSpectrogram by remember(track?.id) {
        mutableStateOf(track?.id?.let { TrackSpectrogramAnalyzer.getCached(it) })
    }
    var isComputingStatic by remember(track?.id) { mutableStateOf(false) }

    val rolling = remember(track?.id) {
        FloatArray(STATIC_ROLLING_COLUMNS * STATIC_SPECTROGRAM_BINS) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
    }
    var rollingRevision by remember(track?.id) { mutableIntStateOf(0) }

    LaunchedEffect(track?.id, track?.uri, track?.videoId, track?.isReferenceTone, visible) {
        if (!visible || staticSpectrogram != null) return@LaunchedEffect
        if (track != null && track.uri != null && track.videoId == null && !track.isReferenceTone) {
            isComputingStatic = true
            val analyzed = TrackSpectrogramAnalyzer.analyzeLocalTrack(
                context = context,
                track = track,
                columns = STATIC_ROLLING_COLUMNS,
                freqBins = STATIC_SPECTROGRAM_BINS,
            )
            if (analyzed != null) {
                staticSpectrogram = analyzed
            }
            isComputingStatic = false
        } else {
            isComputingStatic = false
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(isPlaying, lowMotion, track?.id, lifecycle, visible) {
        if (!visible) return@LaunchedEffect
        // Reduced motion still needs fresh readings. The first poll can precede the first PCM block.
        val frameDelayMs = if (lowMotion) 250L else AppPowerPolicy.visualizerMinIntervalMs(false).coerceAtLeast(33L)
        val displays = Array(2) { LiveAudioTelemetryBus.Display(LIVE_SPECTRUM_BINS) }
        var rollingCounter = 0
        var finalPublished = false
        // Let the last audio samples expire, then publish a final reading and stop polling.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!isPlaying) {
                if (finalPublished) return@repeatOnLifecycle
                delay(500L)
            }
            while (AppPowerPolicy.isUiActivelyVisible()) {
                val index = rollingCounter and 1
                val next = withContext(Dispatchers.Default) {
                    LiveAudioTelemetryBus.readFrame(displays[index])
                }
                snapshot = next
                if (!isPlaying) {
                    spectrumPeakHold.fill(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB)
                    spectrumFastTrace.fill(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB)
                    leftHoldDb = next.leftPeakDb
                    rightHoldDb = next.rightPeakDb
                    envelopeRevision++
                    finalPublished = true
                    break
                }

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

                // Mountain-range ice-blue peak hold + fast inner transient trace for 160-bin thermal spectrum
                val bins = displays[index].bins
                for (i in 0 until LIVE_SPECTRUM_BINS) {
                    val cur = bins[i]
                    spectrumFastTrace[i] = spectrumFastTrace[i] * 0.46f + cur * 0.54f
                    spectrumPeakHold[i] = if (cur >= spectrumPeakHold[i]) {
                        cur
                    } else {
                        (spectrumPeakHold[i] - 0.34f).coerceAtLeast(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB)
                    }
                }

                // When decoding isn't available (stream/reference tone), accumulate rolling columns for static spectrogram view
                if (staticSpectrogram == null && next.isActive && (rollingCounter % 2 == 0)) {
                    rolling.copyInto(rolling, startIndex = STATIC_SPECTROGRAM_BINS)
                    val offset = rolling.size - STATIC_SPECTROGRAM_BINS
                    for (b in 0 until STATIC_SPECTROGRAM_BINS) {
                        rolling[offset + b] = bins[b * LIVE_SPECTRUM_BINS / STATIC_SPECTROGRAM_BINS]
                    }
                    rollingRevision++
                }
                rollingCounter++
                envelopeRevision++
                delay(frameDelayMs)
            }
        }
    }

    val effectiveStaticSpec = remember(staticSpectrogram, rollingRevision > 0, snapshot.sampleRateHz, track?.id) {
        staticSpectrogram ?: if (rollingRevision > 0) {
            TrackSpectrogramData(
                trackId = track?.id ?: "stream",
                columns = STATIC_ROLLING_COLUMNS,
                freqBins = STATIC_SPECTROGRAM_BINS,
                matrixDb = rolling,
                minFreqHz = LiveAudioTelemetrySnapshot.MIN_FREQ_HZ,
                maxFreqHz = snapshot.maxFreqHz,
                sampleRateHz = snapshot.sampleRateHz,
                durationMs = durationMs,
                estimatedCutoffHz = snapshot.estimatedCutoffHz,
                isLiveRolling = true,
            )
        } else {
            null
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
            fastTraceEnvelope = spectrumFastTrace,
            envelopeRevision = envelopeRevision,
            accent = accent,
        )
        StaticSpectrogramCard(
            spectrogram = effectiveStaticSpec,
            revision = if (staticSpectrogram == null) rollingRevision else 0,
            isAnalyzing = isComputingStatic,
            positionMs = positionMs,
            durationMs = durationMs,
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

/**
 * High-resolution 160-bin thermal real-time spectrograph inspired by FL Studio Parametric EQ 2 /
 * Wave Candy: obsidian canvas with decade/sub-decade vertical gridlines, inset `100Hz/1kHz/10kHz`
 * labels, decaying pale ice-blue peak-hold silhouette, continuous molten crimson-orange-gold-white
 * thermal vertical columns, bright white ridge contour, and dark slate bottom studio ruler.
 */
@Composable
private fun FrequencySpectrumAnalyzerCard(
    snapshot: LiveAudioTelemetrySnapshot,
    peakHoldEnvelope: FloatArray,
    fastTraceEnvelope: FloatArray,
    envelopeRevision: Int,
    accent: Color,
) {
    val cutoffColor = Color(0xFFFFD166)
    val cutoffText = remember(snapshot.isActive, snapshot.estimatedCutoffHz, snapshot.maxFreqHz) {
        val hz = snapshot.estimatedCutoffHz
        when {
            !snapshot.isActive || hz == null -> "Idle"
            hz >= 24_000f -> String.format(Locale.US, "Hi-Res ~%.1f kHz", hz / 1000f)
            hz >= 1000f -> String.format(Locale.US, "HF ~%.1f kHz", hz / 1000f)
            else -> String.format(Locale.US, "HF ~%.0f Hz", hz)
        }
    }

    val subDecadeFreqs = remember(snapshot.maxFreqHz) {
        buildList {
            for (f in 20..90 step 10) add(f.toFloat())
            for (f in 100..900 step 100) add(f.toFloat())
            for (f in 1000..9000 step 1000) add(f.toFloat())
            add(10_000f)
            add(20_000f)
            if (snapshot.maxFreqHz >= 40_000f) add(40_000f)
            if (snapshot.maxFreqHz >= 80_000f) add(80_000f)
        }.filter { it <= snapshot.maxFreqHz }
    }
    val decadeAnchors = remember(snapshot.maxFreqHz) {
        listOf(
            100f to "100Hz",
            1_000f to "1kHz",
            10_000f to "10kHz",
        ).filter { it.first <= snapshot.maxFreqHz }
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
                        text = "LIVE SPECTROGRAPH",
                        style = MonoSmStyle,
                        color = accent,
                    )
                    Text(
                        text = "20 Hz – ${formatFreqKhz(snapshot.maxFreqHz)} · 160-Band Thermal Log FFT",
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

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFF283546), RoundedCornerShape(12.dp)),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(142.dp)
                        .background(Color(0xFF06090E)),
                ) {
                    val density = LocalDensity.current
                    val canvasW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val minF = snapshot.minFreqHz
                    val maxF = max(snapshot.maxFreqHz, minF * 2f)
                    val logMin = ln(minF.toDouble())
                    val logSpan = ln(maxF.toDouble()) - logMin

                    Canvas(modifier = Modifier.fillMaxWidth().height(142.dp)) {
                        @Suppress("UNUSED_VARIABLE")
                        val rev = envelopeRevision
                        val w = size.width
                        val h = size.height

                        // Deep studio dark radial vignette backdrop
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color(0xFF05070B),
                                0.65f to Color(0xFF090E15),
                                1.0f to Color(0xFF0C121B),
                            ),
                        )

                        // Faint horizontal amplitude gridlines
                        for (frac in listOf(0.25f, 0.50f, 0.75f)) {
                            val gy = h * frac
                            drawLine(
                                color = Color(0xFF1A2330).copy(alpha = 0.45f),
                                start = Offset(0f, gy),
                                end = Offset(w, gy),
                                strokeWidth = 1f,
                            )
                        }

                        // Logarithmic decade & sub-decade vertical gridlines (100Hz, 1kHz, 10kHz highlighted)
                        subDecadeFreqs.forEach { freq ->
                            val x = (((ln(freq.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)) * w
                            val isMajor = freq == 100f || freq == 1_000f || freq == 10_000f
                            drawLine(
                                color = if (isMajor) {
                                    Color(0xFF425268).copy(alpha = 0.62f)
                                } else {
                                    Color(0xFF202B3A).copy(alpha = 0.55f)
                                },
                                start = Offset(x, 0f),
                                end = Offset(x, h),
                                strokeWidth = if (isMajor) 1.3f else 0.9f,
                            )
                        }

                        val bins = snapshot.spectrumBinsDb
                        val count = bins.size.coerceAtLeast(1)
                        val stepW = w / count.toFloat()

                        // 1) Jagged pale ice-blue/periwinkle decaying peak-hold silhouette behind the thermal fill
                        if (snapshot.isActive || peakHoldEnvelope.any { it > LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB + 1f }) {
                            val holdFillPath = Path().apply {
                                moveTo(0f, h)
                                for (i in 0 until count) {
                                    val holdDb = peakHoldEnvelope.getOrElse(i) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
                                    val y = (h * (1f - dbToSpectrumFraction(holdDb))).coerceIn(2f, h)
                                    val cx = i * stepW + stepW * 0.5f
                                    if (i == 0) lineTo(0f, y)
                                    lineTo(cx, y)
                                }
                                lineTo(w, h)
                                close()
                            }
                            val holdEdgePath = Path().apply {
                                for (i in 0 until count) {
                                    val holdDb = peakHoldEnvelope.getOrElse(i) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
                                    val y = (h * (1f - dbToSpectrumFraction(holdDb))).coerceIn(2f, h)
                                    val cx = i * stepW + stepW * 0.5f
                                    if (i == 0) moveTo(0f, y) else lineTo(cx, y)
                                }
                            }
                            drawPath(
                                path = holdFillPath,
                                brush = Brush.verticalGradient(
                                    0.0f to Color(0xFFD5E4FF).copy(alpha = 0.90f),
                                    0.42f to Color(0xFFA7C1F0).copy(alpha = 0.78f),
                                    1.0f to Color(0xFF4D6287).copy(alpha = 0.45f),
                                ),
                            )
                            drawPath(
                                path = holdEdgePath,
                                color = Color(0xFFECF3FF).copy(alpha = 0.92f),
                                style = Stroke(width = 1.4f, join = StrokeJoin.Round, cap = StrokeCap.Round),
                            )
                        }

                        // 2) Continuous vertical thermal heat-column fill (deep crimson -> orange -> gold -> yellow-white)
                        val ridgePath = Path()
                        val fastTracePath = Path()
                        for (i in 0 until count) {
                            val ampFrac = dbToSpectrumFraction(bins[i])
                            val colH = (h * ampFrac).coerceAtLeast(0f)
                            val topY = (h - colH).coerceIn(1f, h)
                            val colX = i * stepW
                            val colMidX = colX + stepW * 0.5f

                            if (colH > 1.5f) {
                                val topHeatColor = thermalColorForIntensity(ampFrac)
                                val midHeatColor = thermalColorForIntensity((ampFrac * 0.72f).coerceIn(0f, 1f))
                                val baseHeatColor = thermalColorForIntensity((ampFrac * 0.44f).coerceIn(0f, 1f))
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.0f to topHeatColor,
                                        0.48f to midHeatColor,
                                        1.0f to baseHeatColor,
                                        startY = topY,
                                        endY = h,
                                    ),
                                    topLeft = Offset(colX, topY),
                                    // Slight +0.8f horizontal overlap removes sub-pixel dark seams between adjacent columns
                                    size = Size(stepW + 0.85f, colH),
                                )
                            }

                            if (i == 0) {
                                ridgePath.moveTo(0f, topY)
                            } else {
                                ridgePath.lineTo(colMidX, topY)
                            }

                            val fastFrac = dbToSpectrumFraction(
                                fastTraceEnvelope.getOrElse(i) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB },
                            )
                            val fastY = (h * (1f - fastFrac * 0.84f)).coerceIn(2f, h)
                            if (i == 0) fastTracePath.moveTo(0f, fastY) else fastTracePath.lineTo(colMidX, fastY)
                        }

                        // Subtle translucent inner transient curve inside the thermal flame
                        if (snapshot.isActive) {
                            drawPath(
                                path = fastTracePath,
                                color = Color.White.copy(alpha = 0.28f),
                                style = Stroke(width = 1.2f, cap = StrokeCap.Round),
                            )
                            // Crisp bright white top spectral ridge contour
                            drawPath(
                                path = ridgePath,
                                color = Color.White.copy(alpha = 0.90f),
                                style = Stroke(width = 1.65f, join = StrokeJoin.Round, cap = StrokeCap.Round),
                            )
                        }

                        // Estimated HF brickwall cutoff dashed indicator
                        val cutoffHz = snapshot.estimatedCutoffHz
                        if (snapshot.isActive && cutoffHz != null && cutoffHz in minF..maxF) {
                            val cx = (((ln(cutoffHz.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)) * w
                            drawLine(
                                color = cutoffColor.copy(alpha = 0.88f),
                                start = Offset(cx, 0f),
                                end = Offset(cx, h),
                                strokeWidth = 1.8f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f),
                            )
                        }
                    }

                    // Inset top frequency decade labels (matching screenshot's 100Hz / 1kHz / 10kHz)
                    decadeAnchors.forEach { (freq, label) ->
                        val fracX = ((ln(freq.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0.05f, 0.92f)
                        val xPx = (fracX * canvasW - with(density) { 14.dp.toPx() }).roundToInt()
                            .coerceIn(4, (canvasW - with(density) { 44.dp.toPx() }).roundToInt().coerceAtLeast(4))
                        Text(
                            text = label,
                            style = MonoSmStyle.copy(fontSize = 11.sp),
                            color = Color(0xFFA7B3C4).copy(alpha = 0.82f),
                            modifier = Modifier.offset { IntOffset(xPx, with(density) { 5.dp.toPx() }.roundToInt()) },
                        )
                    }
                }

                // Dark slate studio bottom frequency ruler bar
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .background(Color(0xFF1D2836)),
                ) {
                    val w = size.width
                    val h = size.height
                    val minF = snapshot.minFreqHz
                    val maxF = max(snapshot.maxFreqHz, minF * 2f)
                    val logMin = ln(minF.toDouble())
                    val logSpan = ln(maxF.toDouble()) - logMin

                    drawLine(
                        color = Color(0xFF42556B),
                        start = Offset(0f, 0.8f),
                        end = Offset(w, 0.8f),
                        strokeWidth = 1.4f,
                    )
                    subDecadeFreqs.forEach { freq ->
                        val x = (((ln(freq.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)) * w
                        val isMajor = freq == 100f || freq == 1_000f || freq == 10_000f
                        drawLine(
                            color = if (isMajor) Color(0xFF7B93B0) else Color(0xFF334458),
                            start = Offset(x, 1.5f),
                            end = Offset(x, if (isMajor) h * 0.72f else h * 0.44f),
                            strokeWidth = if (isMajor) 1.5f else 1f,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Static 2D time x logarithmic frequency spectrogram placed directly beneath the live spectrograph.
 * Shows full-track Hann-FFT thermal energy for local tracks (cached per track ID) and seamlessly
 * displays rolling telemetry history for active network streams.
 */
@Composable
private fun StaticSpectrogramCard(
    spectrogram: TrackSpectrogramData?,
    revision: Int,
    isAnalyzing: Boolean,
    positionMs: Long,
    durationMs: Long,
    accent: Color,
) {
    val effectiveDuration = max(durationMs, spectrogram?.durationMs ?: 0L)
    val playheadFraction = if (spectrogram?.isLiveRolling == true) {
        0.985f
    } else if (effectiveDuration > 0L) {
        (positionMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val statusBadge = when {
        spectrogram == null && isAnalyzing -> "Scanning..."
        spectrogram?.isLiveRolling == true -> "Live History"
        spectrogram?.estimatedCutoffHz != null -> {
            val hz = spectrogram.estimatedCutoffHz
            if (hz >= 1000f) String.format(Locale.US, "Full · %.1f kHz", hz / 1000f)
            else String.format(Locale.US, "Full · %.0f Hz", hz)
        }
        spectrogram != null -> "Full Track"
        else -> "Awaiting Audio"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
            .testTag("pipeline_static_spectrogram"),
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
                        text = "TRACK SPECTROGRAM",
                        style = MonoSmStyle,
                        color = accent,
                    )
                    Text(
                        text = "Time × Frequency Heatmap (20 Hz – ${formatFreqKhz(spectrogram?.maxFreqHz ?: 24_000f)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("pipeline_static_spectrogram_badge"),
                ) {
                    Text(
                        text = statusBadge,
                        style = MonoSmStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = if (spectrogram != null) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF06090E))
                    .border(1.dp, Color(0xFF283546), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (spectrogram != null) {
                    val pixels = remember(spectrogram) { IntArray(spectrogram.columns * spectrogram.freqBins) }
                    val bitmap = remember(spectrogram) {
                        Bitmap.createBitmap(spectrogram.columns, spectrogram.freqBins, Bitmap.Config.ARGB_8888)
                    }
                    val heatmap = remember(bitmap) { bitmap.asImageBitmap() }
                    val rendered = remember(bitmap) { intArrayOf(-1) }
                    Canvas(modifier = Modifier.fillMaxWidth().height(104.dp)) {
                        if (rendered[0] != revision) {
                            spectrogramPixels(spectrogram, pixels)
                            bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            rendered[0] = revision
                        }
                        val w = size.width
                        val h = size.height
                        if (w < 3f || h < 1f) return@Canvas
                        drawImage(
                            image = heatmap,
                            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                            filterQuality = FilterQuality.None,
                        )

                        // Subtle log frequency guide lines (100Hz, 1kHz, 10kHz)
                        val minF = spectrogram.minFreqHz
                        val maxF = max(spectrogram.maxFreqHz, minF * 2f)
                        val logMin = ln(minF.toDouble())
                        val logSpan = ln(maxF.toDouble()) - logMin
                        listOf(100f, 1_000f, 10_000f)
                            .filter { it in minF..maxF }
                            .forEach { freq ->
                                val frac = ((ln(freq.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)
                                val y = h * (1f - frac)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.16f),
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = 1f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f),
                                )
                            }

                        // Live playhead cursor
                        val cursorX = (w * playheadFraction).coerceIn(1.5f, w - 1.5f)
                        drawLine(
                            color = Color.White.copy(alpha = 0.90f),
                            start = Offset(cursorX, 0f),
                            end = Offset(cursorX, h),
                            strokeWidth = 2f,
                        )
                    }
                } else {
                    Text(
                        text = if (isAnalyzing) "Analyzing frequency spectrum..." else "Start playback to view spectrogram",
                        style = MonoSmStyle,
                        color = Color(0xFF93A1B5),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (spectrogram?.isLiveRolling == true) "History" else "0:00",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                )
                Text(
                    text = "20Hz · 100Hz · 1kHz · 10kHz",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
                Text(
                    text = if (spectrogram?.isLiveRolling == true) {
                        "Now"
                    } else if (effectiveDuration > 0L) {
                        formatDurationMs(effectiveDuration)
                    } else {
                        "--:--"
                    },
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                )
            }
        }
    }
}

/**
 * Thermal color curve matching the reference spectrograph photo:
 * deep crimson-red -> vivid red-orange -> glowing orange -> bright gold -> incandescent yellow-white.
 */
private fun thermalColorForIntensity(intensity: Float): Color {
    val t = intensity.coerceIn(0f, 1f)
    return when {
        t < 0.25f -> lerp(Color(0xFF280303), Color(0xFF8C0E07), t / 0.25f)
        t < 0.52f -> lerp(Color(0xFF8C0E07), Color(0xFFDF3207), (t - 0.25f) / 0.27f)
        t < 0.74f -> lerp(Color(0xFFDF3207), Color(0xFFFF8C14), (t - 0.52f) / 0.22f)
        t < 0.90f -> lerp(Color(0xFFFF8C14), Color(0xFFFFD83B), (t - 0.74f) / 0.16f)
        else -> lerp(Color(0xFFFFD83B), Color(0xFFFFFBC2), (t - 0.90f) / 0.10f)
    }
}

private val spectrogramPalette by lazy {
    IntArray(256) { staticSpectrogramHeatColor(it / 255f).toArgb() }
}

internal fun spectrogramPixels(data: TrackSpectrogramData): IntArray =
    spectrogramPixels(data, IntArray(data.columns * data.freqBins))

private fun spectrogramPixels(data: TrackSpectrogramData, pixels: IntArray): IntArray {
    val palette = spectrogramPalette
    pixels.fill(0)
    for (column in 0 until data.columns) {
        for (bin in 0 until data.freqBins) {
            val level = dbToSpectrumFraction(data.getDb(column, bin))
            if (level > 0.03f) {
                val row = data.freqBins - 1 - bin
                pixels[row * data.columns + column] = palette[(level * 255f).roundToInt()]
            }
        }
    }
    return pixels
}

private fun staticSpectrogramHeatColor(intensity: Float): Color {
    val t = intensity.coerceIn(0f, 1f)
    return when {
        t < 0.22f -> lerp(Color(0xFF0A0D18), Color(0xFF53092B), t / 0.22f)
        t < 0.48f -> lerp(Color(0xFF53092B), Color(0xFFB81B09), (t - 0.22f) / 0.26f)
        t < 0.72f -> lerp(Color(0xFFB81B09), Color(0xFFF7680D), (t - 0.48f) / 0.24f)
        t < 0.88f -> lerp(Color(0xFFF7680D), Color(0xFFFFCF33), (t - 0.72f) / 0.16f)
        else -> lerp(Color(0xFFFFCF33), Color(0xFFFFFCD6), (t - 0.88f) / 0.12f)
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
