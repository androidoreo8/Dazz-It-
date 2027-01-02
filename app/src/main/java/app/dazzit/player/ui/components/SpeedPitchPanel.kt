package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.HigSlider
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigSwitch
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.screens.PAUSED_BY_PURE_MODE
import app.dazzit.player.ui.screens.pureModeDim
import app.dazzit.player.ui.screens.rememberPureModeOffPrompt
import app.dazzit.player.ui.screens.settingsRowSurface
import kotlin.math.roundToInt

private val concertTunings = listOf(
    "A4 440" to 440.0,
    "A4 432" to 432.0,
    "C5 528" to Tuning432Settings.C5_528_AS_A4,
    "A4 415" to 415.0,
    "A4 442" to 442.0,
    "A4 444" to 444.0,
)

@Composable
fun SpeedPitchPanel(settings: Tuning432Settings, onChange: (Tuning432Settings) -> Unit) {
    val colors = rememberHigColors()
    val promptOff = rememberPureModeOffPrompt()
    val pure = promptOff != null
    var custom by remember(settings.referenceHz) {
        mutableStateOf(concertTunings.none { it.second == settings.referenceHz })
    }
    Column(
        modifier = Modifier.fillMaxWidth()
            .settingsRowSurface()
            .padding(HigSpacing.x2)
            .testTag("dsp_tuning_432_card"),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Speed & Pitch", style = HigType.headline, color = colors.label)
                Text(if (pure) PAUSED_BY_PURE_MODE else settings.summaryLabel, style = HigType.footnote, color = colors.secondaryLabel)
            }
            HigSwitch(
                checked = settings.enabled,
                onCheckedChange = { if (promptOff != null) promptOff() else onChange(settings.copy(enabled = it)) },
                modifier = Modifier.pureModeDim(pure).testTag("tuning_432_enable_switch"),
            )
        }
        if (settings.enabled) {
            Text("Concert pitch (Hz)", style = HigType.subheadline, color = colors.secondaryLabel)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                concertTunings.forEach { (name, hz) ->
                    val active = !custom && settings.referenceHz == hz
                    HigButton(
                        text = name,
                        onClick = {
                            custom = false
                            onChange(settings.copy(referenceHz = hz))
                        },
                        modifier = Modifier.heightIn(min = HigSpacing.minTouch).semantics { selected = active },
                        style = if (active) HigButtonStyle.Tinted else HigButtonStyle.Gray,
                    )
                }
                HigButton(
                    text = "Custom",
                    onClick = { custom = true },
                    modifier = Modifier.heightIn(min = HigSpacing.minTouch).semantics { selected = custom },
                    style = if (custom) HigButtonStyle.Tinted else HigButtonStyle.Gray,
                )
            }
            if (custom) {
                CustomConcertPitch(settings.referenceHz) { hz -> onChange(settings.copy(referenceHz = hz)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Varispeed", style = HigType.body, color = colors.label)
                    Text(
                        if (settings.speedChangeEnabled) "Tempo follows pitch." else "Adjust tempo independently of pitch.",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                }
                HigSwitch(
                    checked = settings.speedChangeEnabled,
                    onCheckedChange = { onChange(settings.copy(speedChangeEnabled = it)) },
                    modifier = Modifier.testTag("tuning_432_speed_change_switch"),
                )
            }
            if (!settings.speedChangeEnabled) {
                val normalSpeed = rememberSliderDetent(100f, 0.8f)
                var percent by remember(settings.tempo) { mutableStateOf((settings.tempo * 100).roundToInt()) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumericReadout("Speed $percent%", style = HigType.subheadline, color = colors.label, modifier = Modifier.weight(1f))
                    HigButton(
                        text = "Reset",
                        style = HigButtonStyle.Plain,
                        modifier = Modifier.heightIn(min = HigSpacing.minTouch),
                        onClick = { onChange(settings.copy(tempo = 1f)) },
                        enabled = percent != 100,
                    )
                }
                HigSlider(
                    value = percent.toFloat(),
                    onValueChange = { percent = normalSpeed.snap(it).roundToInt() },
                    onValueChangeFinished = {
                        normalSpeed.release()
                        onChange(settings.copy(tempo = percent / 100f))
                    },
                    valueRange = 75f..125f,
                    modifier = Modifier.semantics { contentDescription = "Playback speed, percent" },
                )
            }
        }
    }
}

@Composable
private fun CustomConcertPitch(hz: Double, onApply: (Double) -> Unit) {
    val focus = LocalFocusManager.current
    var draft by remember(hz) {
        mutableStateOf(if (hz == Tuning432Settings.C5_528_AS_A4) "" else hz.toString().removeSuffix(".0"))
    }
    val value = draft.replace(',', '.').toDoubleOrNull()?.takeIf { it in 400.0..480.0 }
    val apply: () -> Unit = {
        if (value != null) {
            focus.clearFocus()
            onApply(value)
        }
    }
    OutlinedTextField(
        value = draft,
        onValueChange = { if (it.length <= 7) draft = it },
        label = { Text("A4 (400-480 Hz)") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        isError = draft.isNotEmpty() && value == null,
        shape = ContinuousRoundedShape(HigRadius.control),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { apply() }),
    )
    HigButton(
        text = "Apply tuning",
        onClick = apply,
        enabled = value != null && value != hz,
        style = HigButtonStyle.Tinted,
        modifier = Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch),
    )
}
