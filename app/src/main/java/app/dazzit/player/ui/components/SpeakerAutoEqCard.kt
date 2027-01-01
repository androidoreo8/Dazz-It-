package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.HigSlider
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.ui.screens.PeqNumericField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.dazzit.player.core.SPEAKER_OCTAVE_BANDS_HZ
import app.dazzit.player.core.SpeakerAutoEqEngine
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import kotlinx.coroutines.launch

@Composable
fun SpeakerAutoEqCard(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = rememberHigColors()
    remember(context) { SpeakerAutoEqEngine.ensureLoaded(context) }
    val state by SpeakerAutoEqEngine.state.collectAsState()
    var showFullscreenPeq by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scope.launch { SpeakerAutoEqEngine.runMicSweepMeasurement(context) }
        }
    }

    fun startMeasurement() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            scope.launch { SpeakerAutoEqEngine.runMicSweepMeasurement(context) }
        } else {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    HigListSection(
        header = "Speaker AutoEQ & Custom Profile",
        footer = "Uses opt-in microphone measurement (uncalibrated estimate, best for 60–500 Hz room modes). Separate from headphone/IEM presets.",
        modifier = modifier,
    ) {
        HigToggleRow(
            title = "Enable Speaker EQ Profile",
            subtitle = state.lastMeasuredAtLabel.ifBlank { "Independent PEQ & 10-band GEQ" },
            checked = state.speakerProfileEnabled,
            onCheckedChange = { SpeakerAutoEqEngine.setEnabled(context, it) },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = state.statusMessage,
                style = HigType.caption1,
                color = colors.secondaryLabel,
            )

            if (state.isMeasuring) {
                HigProgressBar(
                    progress = state.measureProgress,
                    height = 6.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val chartCurve = if (state.lastDisplayMeasuredDb.size == 12) state.lastDisplayMeasuredDb else state.lastMeasuredDb
            if (chartCurve.size >= 10) {
                val primary = MaterialTheme.colorScheme.primary
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(82.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.25f))
                        .padding(8.dp),
                ) {
                    val midY = size.height / 2f
                    drawLine(
                        color = Color.White.copy(alpha = 0.16f),
                        start = Offset(0f, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 1f,
                    )
                    val path = Path()
                    val corrPath = Path()
                    val corr = SpeakerAutoEqEngine.computeCorrections(state.lastMeasuredDb)
                    val maxIdx = (chartCurve.size - 1).coerceAtLeast(1)
                    chartCurve.forEachIndexed { idx, db ->
                        val x = (idx.toFloat() / maxIdx.toFloat()) * size.width
                        val y = (midY - (db.coerceIn(-12f, 12f) / 12f) * (size.height * 0.45f))
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        val eqIdx = if (chartCurve.size == 12) (idx - 1).coerceIn(0, corr.lastIndex) else idx.coerceIn(0, corr.lastIndex)
                        val cy = (midY - (corr[eqIdx].coerceIn(-12f, 12f) / 12f) * (size.height * 0.45f))
                        if (idx == 0) corrPath.moveTo(x, cy) else corrPath.lineTo(x, cy)
                    }
                    drawPath(path = path, color = Color(0xFFFFD166).copy(alpha = 0.85f), style = Stroke(width = 3f))
                    drawPath(path = corrPath, color = primary, style = Stroke(width = 3f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("20 Hz", style = HigType.caption2, color = colors.secondaryLabel)
                    Text("100 Hz", style = HigType.caption2, color = colors.secondaryLabel)
                    Text("1 kHz", style = HigType.caption2, color = colors.secondaryLabel)
                    Text("10 kHz", style = HigType.caption2, color = colors.secondaryLabel)
                    Text("20 kHz", style = HigType.caption2, color = colors.secondaryLabel)
                }
                Text(
                    text = "Yellow: 20 Hz–20 kHz measured curve  ·  Accent: conservative EQ (40 Hz–12 kHz)",
                    style = HigType.caption2,
                    color = colors.secondaryLabel,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HigButton(
                    text = if (state.isMeasuring) "Measuring…" else "Measure",
                    leadingIcon = Icons.Outlined.Mic,
                    enabled = !state.isMeasuring,
                    onClick = { startMeasurement() },
                    modifier = Modifier.weight(1f),
                )
                HigButton(
                    text = "Apply",
                    leadingIcon = Icons.Outlined.GraphicEq,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    enabled = state.lastMeasuredDb.size == 10 && !state.isMeasuring,
                    onClick = { SpeakerAutoEqEngine.applyMeasuredCorrections(context) },
                    modifier = Modifier.weight(1f),
                )
                HigButton(
                    text = "Reset",
                    leadingIcon = Icons.Outlined.RestartAlt,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    enabled = !state.isMeasuring,
                    onClick = { SpeakerAutoEqEngine.resetProfile(context) },
                )
            }

            // Fullscreen interactive PEQ curve (exact same View Drag / Touch Edit dialog as Squig PEQ)
            HigButton(
                text = "Open Fullscreen Speaker PEQ Curve",
                leadingIcon = Icons.Outlined.OpenInFull,
                style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                onClick = { showFullscreenPeq = true },
                modifier = Modifier.fillMaxWidth(),
            )

            // Speaker PEQ numeric stepper/scrub fields (same controls as Squig PEQ)
            Text(
                text = "Speaker Parametric EQ (PEQ)",
                style = HigType.subheadline,
                color = colors.label,
            )
            state.speakerPeqBands.forEachIndexed { idx, band ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (idx > 0) {
                        androidx.compose.material3.HorizontalDivider(
                            thickness = app.dazzit.player.ui.hig.higHairline(),
                            color = colors.separator,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    Text(
                        text = "Band ${idx + 1}",
                        style = HigType.caption2,
                        color = colors.secondaryLabel,
                    )
                    PeqNumericField(
                        label = "Freq Hz",
                        valueText = String.format(java.util.Locale.US, "%.0f", band.freqHz),
                        allowNegative = false,
                        onCommit = { SpeakerAutoEqEngine.updatePeqBand(context, idx, it, band.gainDb, band.q) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PeqNumericField(
                        label = "Gain dB",
                        valueText = String.format(java.util.Locale.US, "%+.1f", band.gainDb),
                        allowNegative = true,
                        onCommit = { SpeakerAutoEqEngine.updatePeqBand(context, idx, band.freqHz, it, band.q) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PeqNumericField(
                        label = "Q",
                        valueText = String.format(java.util.Locale.US, "%.2f", band.q),
                        allowNegative = false,
                        onCommit = { SpeakerAutoEqEngine.updatePeqBand(context, idx, band.freqHz, band.gainDb, it) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Custom Speaker 10-band GEQ (compact rows)
            Text(
                text = "Speaker 10-Band GEQ",
                style = HigType.subheadline,
                color = colors.label,
            )
            SPEAKER_OCTAVE_BANDS_HZ.forEachIndexed { idx, hz ->
                val label = if (hz >= 1000f) "${(hz / 1000f).toInt()} kHz" else "${hz.toInt()} Hz"
                val gain = state.speakerGeqBands.getOrElse(idx) { 0f }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = label,
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                        modifier = Modifier.fillMaxWidth(0.18f),
                    )
                    HigSlider(
                        value = gain,
                        onValueChange = { SpeakerAutoEqEngine.updateGeqBand(context, idx, it) },
                        valueRange = -12f..12f,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = String.format(java.util.Locale.US, "%+.1f", gain),
                        style = HigType.caption1,
                        color = colors.label,
                        modifier = Modifier.fillMaxWidth(0.16f),
                    )
                }
            }
        }
    }

    if (showFullscreenPeq) {
        val mappedBands = state.speakerPeqBands.map { b ->
            PeqBand(
                enabled = true,
                kind = FilterKind.PEAKING,
                freqHz = b.freqHz,
                gainDb = b.gainDb,
                q = b.q,
            )
        }
        FullscreenPeqCurveDialog(
            bands = mappedBands,
            preampDb = 0f,
            onUpdateBand = { index, freqHz, gainDb, q ->
                SpeakerAutoEqEngine.updatePeqBand(context, index, freqHz, gainDb, q)
            },
            onResetFlat = { SpeakerAutoEqEngine.resetProfile(context) },
            onDismiss = { showFullscreenPeq = false },
        )
    }
}
