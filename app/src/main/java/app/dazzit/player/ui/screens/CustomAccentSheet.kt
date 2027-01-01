package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.appColorScheme
import app.dazzit.player.ui.theme.contrastingInk
import app.dazzit.player.ui.theme.formatHexColor
import app.dazzit.player.ui.theme.parseHexColor
import app.dazzit.player.widget.argbOf
import app.dazzit.player.widget.hsvOf
import kotlin.math.abs
import kotlin.math.roundToInt

/** The preset accents and the user's own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeAccentCard(
    settings: UserSettings,
    onSelectPreset: (XmbColorTheme) -> Unit,
    onSelectCustom: (Long) -> Unit,
) {
    val custom = settings.customAccent
    var picking by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HigRadius.group))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Theme Colors",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (custom != 0L) "Custom" else settings.xmbColorTheme.title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = if (custom != 0L) "#${formatHexColor(custom)}" else settings.xmbColorTheme.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            XmbColorTheme.entries.forEach { preset ->
                AccentChip(
                    title = preset.title,
                    swatch = SolidColor(preset.swatchColor),
                    checkInk = contrastingInk(preset.swatchColor),
                    selected = custom == 0L && settings.xmbColorTheme == preset,
                    tag = "xmb_color_swatch_${preset.name.lowercase()}",
                ) { onSelectPreset(preset) }
            }
            AccentChip(
                title = "Custom",
                swatch = if (custom != 0L) SolidColor(Color(custom))
                    else Brush.sweepGradient((0..6).map { Color.hsv(it * 60f, 0.8f, 1f) }),
                checkInk = if (custom != 0L) contrastingInk(Color(custom)) else Color.Black,
                selected = custom != 0L,
                tag = "xmb_color_swatch_custom",
            ) { picking = true }
        }
    }
    if (picking) {
        // Start from what is on screen, so the first move is a small one.
        val current = if (custom != 0L) custom
            else MaterialTheme.colorScheme.primary.toArgb().toLong() and 0xFFFFFFFFL
        CustomAccentSheet(
            initial = current,
            preset = settings.xmbColorTheme,
            darkTheme = settings.darkTheme,
            onDone = { onSelectCustom(it); picking = false },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun AccentChip(
    title: String,
    swatch: Brush,
    checkInk: Color,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f),
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(swatch)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(12.dp), checkInk)
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** Nothing is saved until Done; the sheet itself wears the colour being picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomAccentSheet(
    initial: Long,
    preset: XmbColorTheme,
    darkTheme: Boolean,
    onDone: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var argb by remember { mutableLongStateOf(initial) }
    // Kept apart from [argb]: grey and black have no hue of their own to come back to.
    var hsv by remember { mutableStateOf(hsvOf(initial)) }
    var hex by remember { mutableStateOf(formatHexColor(initial)) }
    fun slide(index: Int, value: Float) {
        hsv = hsv.toMutableList().also { it[index] = value }
        argb = argbOf(hsv)
        hex = formatHexColor(argb)
    }
    val scheme = remember(darkTheme, preset, argb) { appColorScheme(darkTheme, preset, argb) }

    HigSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        MaterialTheme(colorScheme = scheme) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                // At the top, so both stay in reach on a short screen.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    HigButton("Cancel", onDismiss, style = HigButtonStyle.Plain)
                    Text(
                        "Custom", Modifier.weight(1f), style = HigType.headline,
                        color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
                    )
                    HigButton(
                        "Done", { onDone(argb) }, Modifier.testTag("custom_accent_done"),
                        style = HigButtonStyle.Plain,
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(HigRadius.group))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(HigSpacing.x2),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Accent text", style = HigType.headline, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "Button", style = HigType.headline, color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    )
                }
                if (abs(scheme.primary.luminance() - Color(argb).luminance()) > 0.01f) {
                    Text(
                        "Shade adjusted so it stays readable.", style = HigType.caption1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AccentSlider("Hue", "${hsv[0].roundToInt()}°", hsv[0], 0f..360f) { slide(0, it) }
                AccentSlider("Saturation", "${(hsv[1] * 100).roundToInt()}%", hsv[1], 0f..1f) { slide(1, it) }
                AccentSlider("Brightness", "${(hsv[2] * 100).roundToInt()}%", hsv[2], 0f..1f) { slide(2, it) }
                OutlinedTextField(
                    value = hex,
                    onValueChange = { typed ->
                        hex = typed.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                        parseHexColor(hex)?.let { argb = it; hsv = hsvOf(it) }
                    },
                    label = { Text("Hex") },
                    prefix = { Text("#") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_accent_hex")
                        .semantics { contentDescription = "Hex color" },
                )
            }
        }
    }
}

@Composable
private fun AccentSlider(
    label: String,
    shown: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = HigType.subheadline, color = MaterialTheme.colorScheme.onSurface)
            Text(shown, style = HigType.subheadline, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HigSlider(value, onChange, Modifier.semantics { contentDescription = label }, valueRange = range)
    }
}
