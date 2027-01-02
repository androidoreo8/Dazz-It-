package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.DetailedAudioAnalysis
import app.dazzit.player.core.DetailedAudioAnalyzer
import app.dazzit.player.core.SpectrogramChannelMode
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.MonoSmStyle
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Perceptually uniform Magma/Inferno spectrogram palette (-120 dB → 0 dB):
 * obsidian -> deep indigo -> violet -> magenta -> fiery orange -> incandescent yellow.
 */
fun magmaSpectrogramColor(intensity: Float): Color {
    val t = intensity.coerceIn(0f, 1f)
    return when {
        t < 0.22f -> lerp(Color(0xFF06050D), Color(0xFF3B0F70), t / 0.22f)
        t < 0.48f -> lerp(Color(0xFF3B0F70), Color(0xFF9C2963), (t - 0.22f) / 0.26f)
        t < 0.78f -> lerp(Color(0xFF9C2963), Color(0xFFF3761B), (t - 0.48f) / 0.30f)
        else -> lerp(Color(0xFFF3761B), Color(0xFFFCFFA4), (t - 0.78f) / 0.22f)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioAnalysisSheet(
    track: LibraryTrack?,
    positionMs: Long,
    durationMs: Long,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var analysis by remember(track?.id) {
        mutableStateOf(track?.id?.let { DetailedAudioAnalyzer.getCached(it) })
    }
    var loading by remember(track?.id) { mutableStateOf(analysis == null) }
    var channelMode by remember { mutableStateOf(SpectrogramChannelMode.ALL) }
    var infoTopic by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(track?.id) {
        if (track == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        analysis = DetailedAudioAnalyzer.analyzeTrack(context, track)
        loading = false
    }

    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("audio_analysis_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = null,
                        tint = Color(0xFF121212),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = "Audio Analysis",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }

            if (track == null) {
                Text(
                    text = "Start playing a track to inspect its spectrum and loudness report.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB5B5B5),
                )
            } else if (loading && analysis == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFFF3761B),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("Analyzing stereo audio…", color = Color(0xFFD0D0D0))
                }
            } else if (analysis == null) {
                Text(
                    text = "Audio analysis unavailable for this track.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB5B5B5),
                )
            } else {
                val data = analysis!!
                val effDuration = max(durationMs, data.durationMs)
                val playFrac = if (effDuration > 0L) (positionMs.toFloat() / effDuration.toFloat()).coerceIn(0f, 1f) else 0f

                Text(
                    text = "Estimates from sampled audio. Brief peaks and gaps may be missed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFB5B5B5),
                )

                // File path
                Text(
                    text = data.filePath,
                    style = MaterialTheme.typography.bodySmall.copy(
                        textDecoration = TextDecoration.Underline,
                        lineHeight = 18.sp,
                    ),
                    color = Color(0xFFE0E0E0),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = Color(0xFF333333))

                // Codec + Technical metadata grid (matching reference photo 3)
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Codec", style = MaterialTheme.typography.labelMedium, color = Color(0xFFA0A0A0))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = Color(0xFF2E2E2E),
                            ) {
                                Text(
                                    text = data.codecBadge,
                                    style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = data.codecLabel,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell(
                            label = "Sample Rate",
                            value = formatKhzTrim(data.sampleRateHz.toFloat()),
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Nyquist",
                            value = formatKhzTrim(data.nyquistHz),
                            modifier = Modifier.weight(1f),
                            onInfo = {
                                infoTopic = "Nyquist Frequency" to "Half the sample rate. It is the highest frequency this digital file can store without aliasing."
                            },
                        )
                        MetricCell(
                            label = "Spectral\nCutoff",
                            value = data.spectralCutoffLabel,
                            modifier = Modifier.weight(1f),
                            onInfo = {
                                infoTopic = "Spectral Cutoff" to "Estimated upper frequency where meaningful energy stops. Lossy encodes often show a sharp wall."
                            },
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell("Bit Depth", "${data.bitDepth} bit", Modifier.weight(1f))
                        MetricCell("Decoded\nFormat", data.decodedFormatLabel, Modifier.weight(1f))
                        MetricCell("Bitrate", "${data.bitrateKbps} kbps", Modifier.weight(1f))
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell(
                            label = "Channels",
                            value = if (data.channels == 1) "Mono" else if (data.channels == 2) "Stereo" else "${data.channels} ch",
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Stereo\nCorrelation",
                            value = String.format(Locale.US, "%.2f", data.stereoCorrelation),
                            modifier = Modifier.weight(1f),
                            onInfo = {
                                infoTopic = "Stereo Correlation" to "Measures phase similarity between L and R. +1 is mono, 0 is wide stereo, negative means phase cancellation."
                            },
                        )
                        Spacer(Modifier.weight(1f))
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell("Balance", data.balanceLabel, Modifier.weight(1f))
                        MetricCell(
                            label = "Side to mid",
                            value = String.format(Locale.US, "%.1f dB", data.sideMidDb),
                            modifier = Modifier.weight(1f),
                            onInfo = {
                                infoTopic = "Side to mid" to "Ratio of stereo difference energy to center energy. More negative values mean a tighter center image."
                            },
                        )
                        Spacer(Modifier.weight(1f))
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell("Duration", formatTimeShort(effDuration), Modifier.weight(1f))
                        MetricCell("Size", formatFileSizeMb(data.fileSizeBytes), Modifier.weight(1f))
                        MetricCell("Samples", NumberFormat.getIntegerInstance(Locale.US).format(data.totalSamples), Modifier.weight(1f))
                    }
                }

                HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = Color(0xFF333333))

                // Silence & gaps section (matching reference photo 1)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MetricCell("Leading Silence", String.format(Locale.US, "%.2f s", data.leadingSilenceSec), Modifier.weight(1f))
                        MetricCell("Trailing Silence", String.format(Locale.US, "%.2f s", data.trailingSilenceSec), Modifier.weight(1f))
                    }
                    MetricCell(
                        label = "Internal Gaps",
                        value = if (data.internalGaps.isEmpty()) "None" else "${data.internalGaps.size} detected",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = Color(0xFF333333))

                // Spectrogram section (matching reference photo 1)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Spectrogram", style = MaterialTheme.typography.titleSmall, color = Color(0xFFB5B5B5))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpectrogramChannelMode.entries.forEach { mode ->
                            val selected = channelMode == mode
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) Color(0xFF2B2B2B) else Color.Transparent,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) Color.White else Color(0xFF555555),
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { channelMode = mode }
                                    .testTag("analysis_channel_${mode.name.lowercase()}"),
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else Color(0xFFB0B0B0),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.wrapContentSize().padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    MagmaSpectrogramView(
                        analysis = data,
                        channelMode = channelMode,
                        playheadFraction = playFrac,
                        durationMs = effDuration,
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell(
                            label = "Bass",
                            value = String.format(Locale.US, "%.1f dB", data.bassDb),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Bass Energy" to "Average spectral level between 20 Hz and 250 Hz." },
                        )
                        MetricCell(
                            label = "Mid",
                            value = String.format(Locale.US, "%.1f dB", data.midDb),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Mid Energy" to "Average spectral level between 250 Hz and 4 kHz (vocals and core instruments)." },
                        )
                        MetricCell(
                            label = "Treble",
                            value = String.format(Locale.US, "%.1f dB", data.trebleDb),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Treble Energy" to "Average spectral level above 4 kHz (air, cymbals, harmonics)." },
                        )
                    }
                    MetricCell(
                        label = "Subsonic",
                        value = String.format(Locale.US, "%.1f dB", data.subsonicDb),
                        modifier = Modifier.fillMaxWidth(),
                        onInfo = { infoTopic = "Subsonic Energy" to "Energy below 30 Hz (sub-bass rumble and inaudible DC drift)." },
                    )
                }

                HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = Color(0xFF333333))

                // Peak, True Peak, DC Offset & Dynamics section (matching reference photo 2)
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell(
                            label = "Peak",
                            value = String.format(Locale.US, "%.2f dBFS\nat %s", data.peakDb, formatTimeTenths(data.peakAtMs)),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Sample Peak" to "Highest raw digital sample magnitude across the track and when it occurred." },
                        )
                        MetricCell(
                            label = "True Peak",
                            value = String.format(Locale.US, "%.2f dBTP\nat %s", data.truePeakDbtp, formatTimeTenths(data.truePeakAtMs)),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "True Peak (dBTP)" to "4× oversampled inter-sample peak estimate predicting analog reconstruction crests." },
                        )
                        MetricCell(
                            label = "DC Offset",
                            value = String.format(Locale.US, "%+.4f%%", data.dcOffsetPct),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "DC Offset" to "Average non-zero waveform bias. Values near 0.00% are ideal." },
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MetricCell(
                            label = "RMS",
                            value = String.format(Locale.US, "%.1f dBFS", data.rmsDb),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "RMS Level" to "Root-mean-square average power across the track relative to digital full scale." },
                        )
                        MetricCell(
                            label = "Dynamic Range",
                            value = "DR${data.dynamicRange}",
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Dynamic Range (DR)" to "Higher DR numbers mean more contrast between quiet and loud moments." },
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LabelWithInfo("Per Channel") {
                            infoTopic = "Per Channel Stats" to "Shows peak level, RMS average, crest factor (peak minus RMS), and DR for Left and Right independently."
                        }
                        Text(
                            text = String.format(
                                Locale.US,
                                "L: peak %.1f, RMS %.1f dBFS\ncrest %.1f dB, DR %d",
                                data.leftChannel.peakDb,
                                data.leftChannel.rmsDb,
                                data.leftChannel.crestDb,
                                data.leftChannel.dynamicRange,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = String.format(
                                Locale.US,
                                "R: peak %.1f, RMS %.1f dBFS\ncrest %.1f dB, DR %d",
                                data.rightChannel.peakDb,
                                data.rightChannel.rmsDb,
                                data.rightChannel.crestDb,
                                data.rightChannel.dynamicRange,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell(
                            label = "Est. loudness",
                            value = String.format(Locale.US, "%.1f LUFS", data.integratedLufs),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Integrated Loudness" to "Estimated from sampled RMS levels, without standard loudness weighting or gating." },
                        )
                        MetricCell(
                            label = "Range",
                            value = String.format(Locale.US, "%.1f LU", data.loudnessRangeLu),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Loudness Range (LRA)" to "Spread between quiet and loud sections in Loudness Units." },
                        )
                        MetricCell(
                            label = "PLR",
                            value = String.format(Locale.US, "%.1f dB", data.plrDb),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Peak-to-Loudness Ratio" to "Distance between peak level and integrated loudness. Higher PLR usually sounds less compressed." },
                        )
                    }

                    MetricCell(
                        label = "Loudest sampled block",
                        value = String.format(Locale.US, "~%.1f LUFS near %s", data.maxMomentaryLufs, formatTimeTenths(data.maxMomentaryAtMs)),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MetricCell(
                            label = "Suggested Track Gain",
                            value = String.format(Locale.US, "%+.2f dB", data.suggestedTrackGainDb),
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Tag Track Gain",
                            value = data.tagTrackGainDb?.let { String.format(Locale.US, "%+.2f dB", it) } ?: "No tag",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCell(
                            label = "Headroom",
                            value = String.format(Locale.US, "%.2f dB", data.headroomDb),
                            modifier = Modifier.weight(1f),
                            onInfo = { infoTopic = "Headroom" to "Room left below -1.0 dBTP before clipping can occur." },
                        )
                        MetricCell(
                            label = "After Suggested\nGain",
                            value = String.format(Locale.US, "%.2f dBTP", data.afterSuggestedGainDbtp),
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "After Tag Gain",
                            value = data.afterTagGainDbtp?.let { String.format(Locale.US, "%.2f dBTP", it) } ?: "No tag",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    MetricCell(
                        label = "Clipping",
                        value = if (data.clippingEvents == 0) "None sampled" else "${data.clippingEvents} samples",
                        modifier = Modifier.fillMaxWidth(),
                        onInfo = { infoTopic = "Clipping" to "Counts samples touching full scale (0 dBFS) which may introduce harsh distortion." },
                    )
                }
            }

            // Footer Close button
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("audio_analysis_close_button"),
                ) {
                    Text(
                        text = "Close",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
    }

    val topic = infoTopic
    if (topic != null) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { infoTopic = null },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(topic.first, style = MaterialTheme.typography.titleMedium)
                Text(topic.second, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                app.dazzit.player.ui.hig.HigButton(
                    text = "Got it",
                    onClick = { infoTopic = null },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private val magmaLut: IntArray by lazy {
    IntArray(512) { idx ->
        magmaSpectrogramColor(idx / 511f).toArgb()
    }
}

private fun bakeSpectrogramBitmap(
    analysis: DetailedAudioAnalysis,
    channelMode: SpectrogramChannelMode,
): ImageBitmap {
    val cols = analysis.columns.coerceAtLeast(1)
    val bins = analysis.freqBins.coerceAtLeast(1)
    val pixels = IntArray(cols * bins)
    val span = DetailedAudioAnalysis.MAX_SPEC_DB - DetailedAudioAnalysis.MIN_SPEC_DB
    val invSpan = 511f / span
    for (c in 0 until cols) {
        for (b in 0 until bins) {
            val db = analysis.getDb(channelMode, c, b)
            val lutIdx = ((db - DetailedAudioAnalysis.MIN_SPEC_DB) * invSpan).toInt().coerceIn(0, 511)
            val y = bins - 1 - b
            pixels[y * cols + c] = magmaLut[lutIdx]
        }
    }
    val bmp = android.graphics.Bitmap.createBitmap(cols, bins, android.graphics.Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, cols, 0, 0, cols, bins)
    return bmp.asImageBitmap()
}

@Composable
private fun MagmaSpectrogramView(
    analysis: DetailedAudioAnalysis,
    channelMode: SpectrogramChannelMode,
    playheadFraction: Float,
    durationMs: Long,
) {
    val freqLabels = remember(analysis.nyquistHz) {
        listOf(20_000f to "20k", 10_000f to "10k", 5_000f to "5k", 2_000f to "2k", 1_000f to "1k", 500f to "500", 200f to "200", 100f to "100", 50f to "50")
            .filter { it.first <= analysis.nyquistHz }
    }
    val specBitmap = remember(analysis.trackId, analysis.columns, analysis.freqBins, channelMode) {
        bakeSpectrogramBitmap(analysis, channelMode)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(228.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left log frequency axis
            Column(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight()
                    .padding(end = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                freqLabels.forEach { (_, lbl) ->
                    Text(
                        text = "$lbl -",
                        style = MonoSmStyle.copy(fontSize = 9.sp),
                        color = Color(0xFFB5B5B5),
                        maxLines = 1,
                    )
                }
            }

            // High-res cached Magma/Inferno ImageBitmap spectrogram (bilinear filtered)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color(0xFF06050D)),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    drawImage(
                        image = specBitmap,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(specBitmap.width, specBitmap.height),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)),
                        filterQuality = FilterQuality.High,
                    )

                    // Playhead triangle marker at bottom
                    val px = (playheadFraction * w).coerceIn(6f, w - 6f)
                    val tri = Path().apply {
                        moveTo(px, h - 10f)
                        lineTo(px - 5f, h)
                        lineTo(px + 5f, h)
                        close()
                    }
                    drawPath(tri, color = Color.White)
                }
            }

            Spacer(Modifier.width(8.dp))

            // Right dB colorbar (0 -> -60 -> -120)
            Canvas(
                modifier = Modifier
                    .width(10.dp)
                    .fillMaxHeight(),
            ) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0.00f to Color(0xFFFCFFA4),
                        0.28f to Color(0xFFF3761B),
                        0.55f to Color(0xFF9C2963),
                        0.78f to Color(0xFF3B0F70),
                        1.00f to Color(0xFF06050D),
                    ),
                )
            }
            Column(
                modifier = Modifier
                    .width(30.dp)
                    .fillMaxHeight()
                    .padding(start = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("0", style = MonoSmStyle.copy(fontSize = 9.sp), color = Color(0xFFB5B5B5))
                Text("-60", style = MonoSmStyle.copy(fontSize = 9.sp), color = Color(0xFFB5B5B5))
                Text("-120", style = MonoSmStyle.copy(fontSize = 9.sp), color = Color(0xFFB5B5B5))
            }
        }

        // Bottom time axis ticks
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 34.dp, end = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val steps = 4
            for (i in 0 until steps) {
                val tMs = if (durationMs > 0L) (durationMs * i / steps) else 0L
                Text(
                    text = formatTimeShort(tMs),
                    style = MonoSmStyle.copy(fontSize = 10.sp),
                    color = Color(0xFFB5B5B5),
                )
            }
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onInfo: (() -> Unit)? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (onInfo != null) {
            LabelWithInfo(label, onInfo)
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF9E9E9E),
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
        )
    }
}

@Composable
private fun LabelWithInfo(label: String, onInfo: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onInfo),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF9E9E9E),
        )
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = "Info about $label",
            tint = Color(0xFFB8B8B8),
            modifier = Modifier.size(14.dp),
        )
    }
}

private fun formatKhzTrim(hz: Float): String {
    val khz = hz / 1000f
    return if (abs(khz - khz.toInt()) < 0.05f) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
}

private fun formatFileSizeMb(bytes: Long): String {
    if (bytes <= 0L) return "Unknown"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.2f MB", mb)
}

private fun formatTimeShort(ms: Long): String {
    val s = (ms.coerceAtLeast(0L) / 1000L)
    return String.format(Locale.US, "%d:%02d", s / 60L, s % 60L)
}

private fun formatTimeTenths(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val totalSec = clamped / 1000L
    val tenths = (clamped % 1000L) / 100L
    return String.format(Locale.US, "%d:%02d.%d", totalSec / 60L, totalSec % 60L, tenths)
}
