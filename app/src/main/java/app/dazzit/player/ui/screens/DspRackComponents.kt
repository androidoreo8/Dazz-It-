package app.dazzit.player.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun GraphicEqDeckCard(
    enabled: Boolean,
    bandsDb: List<Float>,
    onToggle: (Boolean) -> Unit,
    onUpdateBand: (Int, Float) -> Unit,
    onApplyPreset: (List<Float>) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("10-Band ISO Graphic EQ", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (enabled) "31 Hz – 16 kHz octave faders active" else "Bypassed · Zero gain modification",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("geq_enable_switch"),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DspToneAndGraphicState.GRAPHIC_PRESETS.forEach { (label, gains) ->
                val active = bandsDb.size == gains.size && bandsDb.indices.all {
                    kotlin.math.abs(bandsDb[it] - gains[it]) < 0.15f
                }
                val bg by animateColorAsState(
                    targetValue = if (active) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    animationSpec = motion.tweenSpec(200),
                    label = "geqPresetBg_$label",
                )
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onApplyPreset(gains) }
                        .testTag("geq_preset_${label.lowercase(Locale.US).replace(' ', '_')}"),
                    color = bg,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        // 10 vertical faders arranged in a scrollable console rack
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DspToneAndGraphicState.GRAPHIC_EQ_LABELS.forEachIndexed { index, freqLabel ->
                val gain = (bandsDb.getOrNull(index) ?: 0f).coerceIn(-12f, 12f)
                VerticalFaderColumn(
                    freqLabel = freqLabel,
                    gainDb = gain,
                    enabled = enabled,
                    onGainChange = { newGain -> onUpdateBand(index, newGain) },
                    modifier = Modifier.testTag("geq_band_$index"),
                )
            }
        }
    }
}

@Composable
private fun VerticalFaderColumn(
    freqLabel: String,
    gainDb: Float,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val trackBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val currentGain by rememberUpdatedState(gainDb)
    val latestCallback by rememberUpdatedState(onGainChange)
    var trackHeightPx = 1f

    Column(
        modifier = modifier
            .width(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = String.format(Locale.US, "%+.0f", gainDb),
            style = MonoSmStyle,
            color = if (enabled && kotlin.math.abs(gainDb) > 0.1f) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box(
            modifier = Modifier
                .width(48.dp)
                .height(148.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val dbPerPx = 24f / trackHeightPx
                        val next = (currentGain - dragAmount * dbPerPx).coerceIn(-12f, 12f)
                        val snapped = (next * 2f).roundToInt() / 2f
                        latestCallback(snapped)
                    }
                }
                .clickable { latestCallback(0f) },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .width(24.dp)
                    .height(132.dp),
            ) {
                val w = size.width
                val h = size.height
                val centerX = w * 0.5f
                val midY = h * 0.5f
                val railW = 5.dp.toPx()

                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(centerX - railW * 0.5f, 0f),
                    size = Size(railW, h),
                    cornerRadius = CornerRadius(railW * 0.5f, railW * 0.5f),
                )

                // Zero center tick
                drawLine(
                    color = activeColor.copy(alpha = 0.4f),
                    start = Offset(2.dp.toPx(), midY),
                    end = Offset(w - 2.dp.toPx(), midY),
                    strokeWidth = 1.5f,
                )

                val norm = ((currentGain + 12f) / 24f).coerceIn(0f, 1f)
                val thumbY = h * (1f - norm)
                val topY = kotlin.math.min(midY, thumbY)
                val fillH = kotlin.math.abs(thumbY - midY)
                if (fillH > 0.5f) {
                    drawRoundRect(
                        color = activeColor.copy(alpha = 0.7f),
                        topLeft = Offset(centerX - railW * 0.5f, topY),
                        size = Size(railW, fillH),
                        cornerRadius = CornerRadius(railW * 0.5f, railW * 0.5f),
                    )
                }

                drawCircle(
                    color = activeColor,
                    radius = 8.dp.toPx(),
                    center = Offset(centerX, thumbY.coerceIn(8.dp.toPx(), h - 8.dp.toPx())),
                )
            }
        }

        Text(
            text = freqLabel,
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun ToneAndDitherCard(
    toneEnabled: Boolean,
    bassDb: Float,
    trebleDb: Float,
    ditherMode: DitherMode,
    onToggleTone: (Boolean) -> Unit,
    onBassChange: (Float) -> Unit,
    onTrebleChange: (Float) -> Unit,
    onSelectDitherMode: (DitherMode) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Bass & Treble Shelves
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Bass & Treble Tone Controls", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "100 Hz Low Shelf & 10 kHz High Shelf",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = toneEnabled,
                    onCheckedChange = onToggleTone,
                    modifier = Modifier.testTag("tone_enable_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Bass (100 Hz)", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = String.format(Locale.US, "%+.1f dB", bassDb),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = bassDb.coerceIn(-12f, 12f),
                onValueChange = { onBassChange(((it * 2f).roundToInt() / 2f)) },
                valueRange = -12f..12f,
                modifier = Modifier.testTag("tone_bass_slider"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Treble (10 kHz)", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = String.format(Locale.US, "%+.1f dB", trebleDb),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = trebleDb.coerceIn(-12f, 12f),
                onValueChange = { onTrebleChange(((it * 2f).roundToInt() / 2f)) },
                valueRange = -12f..12f,
                modifier = Modifier.testTag("tone_treble_slider"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = {
                        onBassChange(0f)
                        onTrebleChange(0f)
                    },
                    modifier = Modifier.testTag("tone_reset_button"),
                ) {
                    Text("Reset Tone")
                }
            }
        }

        // TPDF Dither Quantizer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("TPDF Output Dither", style = MaterialTheme.typography.titleMedium)
            Text(
                text = ditherMode.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DitherMode.entries.forEach { mode ->
                    val selected = ditherMode == mode
                    val bg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        animationSpec = motion.tweenSpec(200),
                        label = "ditherBg_${mode.name}",
                    )
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onSelectDitherMode(mode) }
                            .testTag("dither_mode_${mode.name.lowercase(Locale.US)}"),
                        color = bg,
                    ) {
                        Text(
                            text = mode.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}
