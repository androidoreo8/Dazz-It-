package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.components.NumericReadout
import app.dazzit.player.ui.components.rememberSliderDetent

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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.dsp.DitherBitDepth
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DitherShape
import app.dazzit.player.core.dsp.DspLatencySnapshot
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.R2rTopology
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.TubeTopology
import app.dazzit.player.core.dsp.Tuning432Settings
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
    otherDspActiveSummary: String = "",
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
                Text("${bandsDb.size}-Band Graphic EQ", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = when {
                        enabled -> "${bandsDb.size}-band active"
                        otherDspActiveSummary.isNotBlank() -> "GEQ off · Other DSP active: $otherDspActiveSummary"
                        else -> "Bypassed"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled || otherDspActiveSummary.isNotBlank()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            TextButton(
                onClick = { onApplyPreset(List(bandsDb.size) { 0f }) },
                modifier = Modifier.testTag("geq_reset_flat_button"),
            ) {
                Text("Reset Flat")
            }
            app.dazzit.player.ui.hig.HigSwitch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("geq_enable_switch"),
            )
        }

        var count by remember(bandsDb.size) { mutableStateOf(bandsDb.size) }
        Text("Bands · $count", style = MaterialTheme.typography.labelMedium)
        HigSlider(
            value = count.toFloat(),
            onValueChange = { count = it.roundToInt() },
            onValueChangeFinished = { onApplyPreset(DspToneAndGraphicState.resize(bandsDb, count)) },
            valueRange = 1f..64f,
            steps = 62,
            modifier = Modifier.testTag("geq_band_count"),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DspToneAndGraphicState.frequencies(bandsDb.size).forEachIndexed { index, hz ->
                val freqLabel = when {
                    bandsDb.size == 10 -> DspToneAndGraphicState.GRAPHIC_EQ_LABELS[index]
                    hz >= 1000 -> String.format(Locale.US, "%.1fk", hz / 1000)
                    else -> hz.roundToInt().toString()
                }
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
    val neutral = rememberSliderDetent(0f, 0.45f)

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
        NumericReadout(
            text = String.format(Locale.US, "%+.0f", gainDb),
            style = MonoSmStyle,
            color = if (enabled && kotlin.math.abs(gainDb) > 0.1f) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box(
            modifier = Modifier
                .width(48.dp)
                .height(148.dp)
                .pointerInput(neutral) {
                    var raw = 0f
                    detectVerticalDragGestures(
                        onDragStart = { raw = currentGain },
                        onDragCancel = neutral::release,
                        onDragEnd = neutral::release,
                    ) { change, dragAmount ->
                        change.consume()
                        raw = (raw - dragAmount * 24f / size.height.coerceAtLeast(1)).coerceIn(-12f, 12f)
                        val next = (neutral.snap(raw) * 2f).roundToInt() / 2f
                        latestCallback(next)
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
    ditherSettings: DitherSettings = DitherSettings.fromLegacyMode(ditherMode),
    tuning432: Tuning432Settings = Tuning432Settings(),
    tubeAmp: TubeAmpSettings = TubeAmpSettings(),
    r2rDac: R2rDacSettings = R2rDacSettings(),
    onToggleTone: (Boolean) -> Unit,
    onBassChange: (Float) -> Unit,
    onTrebleChange: (Float) -> Unit,
    onSelectDitherMode: (DitherMode) -> Unit,
    onUpdateDitherSettings: (DitherSettings) -> Unit = { onSelectDitherMode(it.toLegacyMode()) },
    onUpdateTuning432: (Tuning432Settings) -> Unit = {},
    onUpdateTubeAmp: (TubeAmpSettings) -> Unit = {},
    onUpdateR2rDac: (R2rDacSettings) -> Unit = {},
    eqActiveInChain: Boolean? = null,
) {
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
                    Text("Bass and Treble", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "100 Hz · 10 kHz",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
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
                NumericReadout(
                    text = String.format(Locale.US, "%+.1f dB", bassDb),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            val bassNeutral = rememberSliderDetent(0f, 0.45f)
            HigSlider(
                value = bassDb.coerceIn(-12f, 12f),
                onValueChange = { onBassChange((bassNeutral.snap(it) * 2f).roundToInt() / 2f) },
                onValueChangeFinished = bassNeutral::release,
                valueRange = -12f..12f,
                modifier = Modifier.testTag("tone_bass_slider"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Treble (10 kHz)", style = MaterialTheme.typography.labelLarge)
                NumericReadout(
                    text = String.format(Locale.US, "%+.1f dB", trebleDb),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            val trebleNeutral = rememberSliderDetent(0f, 0.45f)
            HigSlider(
                value = trebleDb.coerceIn(-12f, 12f),
                onValueChange = { onTrebleChange((trebleNeutral.snap(it) * 2f).roundToInt() / 2f) },
                onValueChangeFinished = trebleNeutral::release,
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

        // Concert pitch and playback speed
        Tuning432Card(
            settings = tuning432,
            onUpdate = onUpdateTuning432,
            eqActiveInChain = eqActiveInChain,
        )

        // Vacuum Tube Amplifier Simulator
        TubeAmpSimulatorCard(
            settings = tubeAmp,
            onUpdate = onUpdateTubeAmp,
            eqActiveInChain = eqActiveInChain,
        )

        // R2R DAC Sound Effect Simulator (directly underneath Tube Amplifier Simulator)
        R2rDacSimulatorCard(
            settings = r2rDac,
            onUpdate = onUpdateR2rDac,
            eqActiveInChain = eqActiveInChain,
        )

        // Customizable Output Dither (default OFF)
        DitherCustomizableCard(
            settings = ditherSettings,
            onUpdate = onUpdateDitherSettings,
        )
    }
}

@Composable
fun DitherCustomizableCard(
    settings: DitherSettings,
    onUpdate: (DitherSettings) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("dsp_dither_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Output Dither", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (settings.enabled) {
                        "${settings.shape.title} · ${settings.bitDepth.title}"
                    } else {
                        "Off (Bit-Perfect safe)"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            app.dazzit.player.ui.hig.HigSwitch(
                checked = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(enabled = it)) },
                modifier = Modifier.testTag("dither_enable_switch"),
            )
        }

        Text(
            text = settings.shape.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("Dither Shape", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DitherShape.entries.forEach { shape ->
                val selected = settings.shape == shape
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    animationSpec = motion.tweenSpec(200),
                    label = "ditherShape_${shape.name}",
                )
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onUpdate(settings.copy(shape = shape)) }
                        .testTag("dither_shape_${shape.name.lowercase(Locale.US)}"),
                    color = bg,
                ) {
                    Text(
                        text = shape.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        Text("Quantization Target", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DitherBitDepth.entries.forEach { depth ->
                val selected = settings.bitDepth == depth
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    animationSpec = motion.tweenSpec(200),
                    label = "ditherDepth_${depth.name}",
                )
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onUpdate(settings.copy(bitDepth = depth)) }
                        .testTag("dither_depth_${depth.name.lowercase(Locale.US)}"),
                    color = bg,
                ) {
                    Text(
                        text = depth.title,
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

@Composable
fun Tuning432Card(
    settings: Tuning432Settings,
    onUpdate: (Tuning432Settings) -> Unit,
    eqActiveInChain: Boolean? = null,
) {
    app.dazzit.player.ui.components.SpeedPitchPanel(settings, onUpdate)
}

@Composable
fun TubeAmpSimulatorCard(
    settings: TubeAmpSettings,
    onUpdate: (TubeAmpSettings) -> Unit,
    eqActiveInChain: Boolean? = null,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("dsp_tube_amp_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Tube Amplifier Simulator", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (settings.isAudiblyChanging()) {
                        "${settings.topology.title} · ${(settings.wetMix * 100f).roundToInt()}% mix"
                    } else {
                        "Bypassed (Asymmetric harmonic & transformer voicing)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            app.dazzit.player.ui.hig.HigSwitch(
                checked = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(enabled = it)) },
                modifier = Modifier.testTag("tube_amp_enable_switch"),
            )
        }
        val eqRelationTube = when (eqActiveInChain) {
            true -> "Does not use EQ bands · Applied after active EQ in DSP chain"
            false -> "Does not use EQ bands · Running standalone (EQ is off)"
            null -> "Independent of EQ · Works with or without PEQ/GEQ"
        }
        Text(
            text = eqRelationTube,
            style = MaterialTheme.typography.labelSmall,
            color = if (settings.isAudiblyChanging()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { onUpdate(TubeAmpSettings()) }) { Text("Reset to defaults") }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TubeTopology.entries.forEach { topo ->
                val selected = settings.topology == topo
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    animationSpec = motion.tweenSpec(200),
                    label = "tubeTopo_${topo.name}",
                )
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onUpdate(settings.copy(topology = topo)) }
                        .testTag("tube_amp_topo_${topo.name.lowercase(Locale.US)}"),
                    color = bg,
                ) {
                    Text(
                        text = topo.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        Text(
            text = settings.topology.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        @Composable
        fun pctSlider(label: String, value: Float, tag: String, onChange: (Float) -> Unit) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge)
                Text(
                    text = "${(value * 100f).roundToInt()}%",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            HigSlider(
                value = value.coerceIn(0f, 1f),
                onValueChange = { onChange(((it * 20f).roundToInt() / 20f)) },
                valueRange = 0f..1f,
                modifier = Modifier.testTag(tag),
            )
        }

        pctSlider("Saturation Drive", settings.drive, "tube_amp_drive_slider") {
            onUpdate(settings.copy(drive = it))
        }
        pctSlider("Grid Bias Asymmetry", settings.biasAsymmetry, "tube_amp_bias_slider") {
            onUpdate(settings.copy(biasAsymmetry = it))
        }
        pctSlider("Transformer Warmth", settings.transformerWarmth, "tube_amp_warmth_slider") {
            onUpdate(settings.copy(transformerWarmth = it))
        }
        pctSlider("Dry / Wet Mix", settings.wetMix, "tube_amp_mix_slider") {
            onUpdate(settings.copy(wetMix = it))
        }
    }
}

@Composable
fun R2rDacSimulatorCard(
    settings: R2rDacSettings,
    onUpdate: (R2rDacSettings) -> Unit,
    eqActiveInChain: Boolean? = null,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("dsp_r2r_dac_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("R2R DAC Simulator", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (settings.isAudiblyChanging()) {
                        "${settings.topology.title} · ${(settings.wetMix * 100f).roundToInt()}% mix"
                    } else {
                        "Bypassed (Discrete resistor-ladder NOS / OS voicing)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            app.dazzit.player.ui.hig.HigSwitch(
                checked = settings.enabled,
                onCheckedChange = { onUpdate(settings.copy(enabled = it)) },
                modifier = Modifier.testTag("r2r_dac_enable_switch"),
            )
        }
        val eqRelationR2r = when (eqActiveInChain) {
            true -> "Does not use EQ bands · Applied after active EQ in DSP chain"
            false -> "Does not use EQ bands · Running standalone (EQ is off)"
            null -> "Independent of EQ · Works with or without PEQ/GEQ"
        }
        Text(
            text = eqRelationR2r,
            style = MaterialTheme.typography.labelSmall,
            color = if (settings.isAudiblyChanging()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { onUpdate(R2rDacSettings()) }) { Text("Reset to defaults") }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            R2rTopology.entries.forEach { topo ->
                val selected = settings.topology == topo
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    animationSpec = motion.tweenSpec(200),
                    label = "r2rTopo_${topo.name}",
                )
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onUpdate(settings.copy(topology = topo)) }
                        .testTag("r2r_dac_topo_${topo.name.lowercase(Locale.US)}"),
                    color = bg,
                ) {
                    Text(
                        text = topo.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        Text(
            text = settings.topology.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        @Composable
        fun r2rSlider(label: String, value: Float, tag: String, onChange: (Float) -> Unit) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge)
                Text(
                    text = "${(value * 100f).roundToInt()}%",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            HigSlider(
                value = value.coerceIn(0f, 1f),
                onValueChange = { onChange(((it * 20f).roundToInt() / 20f)) },
                valueRange = 0f..1f,
                modifier = Modifier.testTag(tag),
            )
        }

        r2rSlider("Resistor Ladder Texture", settings.ladderTexture, "r2r_dac_ladder_slider") {
            onUpdate(settings.copy(ladderTexture = it))
        }
        r2rSlider("NOS HF Roll-Off", settings.nosRolloff, "r2r_dac_rolloff_slider") {
            onUpdate(settings.copy(nosRolloff = it))
        }
        r2rSlider("Analog Stage Warmth", settings.analogWarmth, "r2r_dac_warmth_slider") {
            onUpdate(settings.copy(analogWarmth = it))
        }
        r2rSlider("Dry / Wet Mix", settings.wetMix, "r2r_dac_mix_slider") {
            onUpdate(settings.copy(wetMix = it))
        }
    }
}

@Composable
fun DspLatencyLoadCard(
    snapshot: DspLatencySnapshot,
    modifier: Modifier = Modifier,
) {
    val maxStageMs = snapshot.stageBreakdown.maxOfOrNull { it.second }?.coerceAtLeast(0.1f) ?: 1f
    val loadColor = when {
        snapshot.estimatedLoadPercent >= 75 -> MaterialTheme.colorScheme.error
        snapshot.estimatedLoadPercent >= 45 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("dsp_latency_load_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("DSP Latency & Load", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${snapshot.activeStageCount} active stage${if (snapshot.activeStageCount == 1) "" else "s"} · est. only",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                NumericReadout(
                    text = String.format(Locale.US, "%.1f ms", snapshot.estimatedLatencyMs),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                NumericReadout(
                    text = "${snapshot.estimatedLoadPercent}% load",
                    style = MonoSmStyle,
                    color = loadColor,
                )
            }
        }

        if (snapshot.stageBreakdown.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                snapshot.stageBreakdown.forEach { (label, ms) ->
                    val fraction = (ms / maxStageMs).coerceIn(0.04f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(72.dp),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        NumericReadout(
                            text = String.format(Locale.US, "%.2f ms", ms),
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(64.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DspProjectBundleRow(
    onExportBundle: () -> Unit,
    onImportBundle: () -> Unit,
    statusMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("dsp_project_bundle_row"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("DSP Project Bundle", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onExportBundle)
                    .testTag("dsp_bundle_export_button"),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Export Bundle",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onImportBundle)
                    .testTag("dsp_bundle_import_button"),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Import Bundle",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        if (!statusMessage.isNullOrBlank()) {
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
