package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.dazzit.player.core.dsp.Iso226LoudnessSettings
import app.dazzit.player.core.dsp.LookaheadLimiterSettings
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import app.dazzit.player.ui.hig.HigType
import kotlin.math.roundToInt

@Composable
internal fun Iso226LoudnessControls(
    settings: Iso226LoudnessSettings,
    attenuationDb: Float,
    pureMode: Boolean,
    onUpdate: (Iso226LoudnessSettings) -> Unit,
) {
    val promptOff = rememberPureModeOffPrompt()
    SettingsGroup(null, Modifier.testTag("dsp_iso226_card")) {
        SettingsSwitchRow(
            icon = Icons.Outlined.GraphicEq,
            title = "Equal-loudness",
            checked = settings.enabled,
            onToggle = { if (promptOff != null) promptOff() else onUpdate(settings.copy(enabled = it)) },
            subtitle = when {
                pureMode -> PAUSED_BY_PURE_MODE
                settings.enabled && attenuationDb >= -0.5f -> "Bypassed near full volume."
                else -> "Gently lifts bass and treble at quiet listening levels."
            },
            tag = "dsp_iso226_toggle",
            modifier = Modifier.pureModeDim(pureMode),
        )
        if (settings.enabled) {
            LabeledDspSlider(
                label = "Reference level",
                readout = "${settings.referenceDb.roundToInt()} dB",
                value = settings.referenceDb,
                range = 65f..90f,
                tag = "dsp_iso226_ref_slider",
                onChange = { onUpdate(settings.copy(referenceDb = it)) },
            )
            LabeledDspSlider(
                label = "Strength",
                readout = "${(settings.strength * 100f).roundToInt()}%",
                value = settings.strength,
                range = 0f..1f,
                tag = "dsp_iso226_strength_slider",
                onChange = { onUpdate(settings.copy(strength = it)) },
            )
        }
    }
}

@Composable
internal fun LookaheadLimiterControls(
    settings: LookaheadLimiterSettings,
    pureMode: Boolean,
    onUpdate: (LookaheadLimiterSettings) -> Unit,
) {
    val promptOff = rememberPureModeOffPrompt()
    SettingsGroup(null, Modifier.testTag("dsp_limiter_card")) {
        SettingsSwitchRow(
            icon = Icons.Outlined.GraphicEq,
            title = "Peak limiter",
            checked = settings.enabled,
            onToggle = { if (promptOff != null) promptOff() else onUpdate(settings.copy(enabled = it)) },
            subtitle = if (pureMode) PAUSED_BY_PURE_MODE
            else "Prevents clipping with a short lookahead buffer.",
            tag = "dsp_limiter_toggle",
            modifier = Modifier.pureModeDim(pureMode),
        )
        if (settings.enabled) {
            LabeledDspSlider(
                label = "Ceiling",
                readout = "${formatOneDecimal(settings.ceilingDb)} dB",
                value = settings.ceilingDb,
                range = -6f..-0.1f,
                tag = "dsp_limiter_ceiling_slider",
                onChange = { onUpdate(settings.copy(ceilingDb = it)) },
            )
        }
    }
}

@Composable
private fun LabeledDspSlider(
    label: String,
    readout: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tag: String,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = readout,
                style = HigType.footnote,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        HigSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag),
        )
    }
}

private fun formatOneDecimal(value: Float): String {
    val tenths = (value * 10f).roundToInt()
    val sign = if (tenths < 0) "-" else ""
    val absTenths = kotlin.math.abs(tenths)
    return "$sign${absTenths / 10}.${absTenths % 10}"
}
