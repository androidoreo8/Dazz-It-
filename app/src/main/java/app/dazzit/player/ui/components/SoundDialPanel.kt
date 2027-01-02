package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.EasyEqPrefs
import app.dazzit.player.core.EasyEqRouteProfile
import app.dazzit.player.core.EasyEqState
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.*
import app.dazzit.player.ui.hig.*
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SoundDialPanel(state: EasyEqState, rate: Int, bypass: Boolean) {
    val context = LocalContext.current
    val profile = state.activeProfile
    val short = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current.isShortWindow
    val colors = rememberHigColors()
    val active = profile.activeCopy
    var draft by remember(profile) { mutableStateOf(profile.strength) }
    var conversion by remember(profile, rate) { mutableStateOf<Boolean?>(null) }
    fun update(edit: (EasyEqRouteProfile) -> EasyEqRouteProfile) {
        // Ignore a gesture finishing on a profile that is no longer visible.
        if (EasyEqPrefs.state.value == state) EasyEqPrefs.updateActiveProfile(context, edit)
    }
    HigListSection(header = "Sound Dial for ${state.activeRoute.label}") {
        Column(Modifier.fillMaxWidth().padding(if (short) 8.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 6.dp)) {
            if (bypass) Text(
                if (app.dazzit.player.core.dsp.PureModeGate.active) "Paused by Pure Mode"
                else "Paused during listening test",
                style = HigType.footnote,
                color = colors.secondaryLabel,
            )
            if (active == null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    SoundIntent.entries.forEach { intent ->
                        val chosen = profile.intent == intent
                        HigButton(
                            text = intent.label,
                            onClick = { update { it.copy(intent = intent, baseline = false) } },
                            style = if (chosen) HigButtonStyle.Filled else HigButtonStyle.Gray,
                            modifier = Modifier.semantics { selected = chosen },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                        HigSlider(
                            value = draft.toFloat(), valueRange = 0f..100f, steps = 19, rotary = true,
                            modifier = Modifier.semantics {
                                contentDescription = "${profile.intent.label} strength"
                                stateDescription = if (draft == 0) "Off" else "$draft percent"
                            },
                            onValueChange = { draft = it.roundToInt() },
                            onValueChangeFinished = {
                                if (draft != profile.strength) update { it.copy(strength = draft, baseline = false) }
                            },
                        )
                        Text(if (draft == 0) "Off" else "$draft%", style = HigType.headline, color = colors.label)
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(profile.intent.label, style = HigType.headline, color = colors.label)
                        Text(if (short) "Slide to set, tap for off" else "Slide across and release to set. Tap for off.", style = HigType.footnote, color = colors.secondaryLabel)
                        val band = profile.intent.band(if (profile.baseline && draft == profile.strength) 0 else draft, rate)
                        DialCurve(remember(band) { PeqPreset("Dial", 0f, listOfNotNull(band)) }, rate)
                        Text(if (profile.baseline && draft == profile.strength) "Baseline" else "Dial before preamp", style = HigType.caption1, color = colors.secondaryLabel)
                    }
                }
                if (profile.strength > 0) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(true, false).forEach { dry ->
                            HigButton(
                                text = if (dry) "A Baseline" else "B Dial",
                                onClick = { update { it.copy(baseline = dry) } },
                                style = if (profile.baseline == dry) HigButtonStyle.Filled else HigButtonStyle.Gray,
                                modifier = Modifier.semantics { selected = profile.baseline == dry },
                            )
                        }
                    }
                    Text("Both use the same preamp.", style = HigType.caption1, color = colors.secondaryLabel)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HigButton("Convert to PEQ", { conversion = false }, style = HigButtonStyle.Tinted)
                    HigButton("Convert to GEQ", { conversion = true }, style = HigButtonStyle.Tinted)
                }
                conversion?.let { graphic ->
                    key(profile, rate, graphic) {
                        val result by produceState<DialConversion?>(null) {
                            value = withContext(Dispatchers.Default) { SoundDial.convert(profile, rate, graphic) }
                        }
                        result?.let { preview ->
                            val copy = preview.copy
                            val target = remember { SoundDial.source(profile, rate) }
                            DialCurve(target, rate, copy)
                            Text("Source in colour, copy in gray", style = HigType.caption1, color = colors.secondaryLabel)
                            SelectionContainer {
                                Text(remember(copy) { copy.exportText() }, style = HigType.footnote, color = colors.label)
                            }
                            if (!graphic && preview.peakDb > .001f) Text(
                                "Same filters, %.2f dB extra headroom".format(preview.peakDb),
                                style = HigType.footnote, color = colors.label,
                            )
                            if (graphic) Text(
                                "GEQ approximation, %.2f dB RMS, %.2f dB peak error".format(preview.rmsDb, preview.peakDb),
                                style = HigType.footnote, color = colors.label,
                            )
                            Text("EasyEQ at $rate Hz, preamp %.2f → %.2f dB".format(target.preampDb, copy.preamp),
                                style = HigType.footnote, color = colors.label)
                            Text("Apply replaces this profile’s copy and pauses the dial and mood EQ. Manual EQ stays separate. Playback may add headroom.",
                                style = HigType.footnote, color = colors.secondaryLabel)
                            FlowRow {
                                HigButton("Apply copy", { update { it.copy(converted = copy, useCopy = true) } })
                                HigButton("Cancel", { conversion = null }, style = HigButtonStyle.Plain)
                            }
                        } ?: Text("Fitting response…", style = HigType.footnote)
                    }
                }
            }
            profile.converted?.let { copy ->
                val name = if (copy.isGraphic) "GEQ" else "PEQ"
                HigButton(
                    if (active == null) "Use saved $name copy" else "Return to Sound Dial",
                    { update { it.copy(useCopy = active == null) } }, style = HigButtonStyle.Gray,
                )
                if (active != null) {
                    Text("$name copy, ${copy.rate} Hz, %.2f dB preamp".format(copy.preamp),
                        style = HigType.headline, color = colors.label)
                    if (rate != copy.rate) Text("Bands above the current range are skipped.", style = HigType.footnote)
                    SelectionContainer {
                        Text(remember(copy) { copy.exportText() }, style = HigType.footnote, color = colors.secondaryLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun DialCurve(preset: PeqPreset, rate: Int, copy: SoundCopy? = null) {
    val tint = MaterialTheme.colorScheme.primary
    val line = rememberHigColors().secondaryLabel
    val curves = remember(preset, copy, rate) {
        listOfNotNull(preset, copy?.let { PeqPreset("Copy", it.preamp, it.bands(rate)) }).map {
            val response = PeqEngine.Response(it, rate)
            List(97) { i -> response.responseDbForChannel(0, 20f * (minOf(rate * .48f, 20000f) / 20f).pow(i / 96f)) }
        }
    }
    val scale = remember(curves) { curves.maxOf { it.maxOf { db -> kotlin.math.abs(db) } }.coerceAtLeast(6f) }
    Canvas(Modifier.fillMaxWidth().height(if (copy == null) 38.dp else 76.dp)) {
        drawLine(line.copy(alpha = .4f), Offset(0f, center.y), Offset(size.width, center.y))
        curves.forEachIndexed { index, points ->
            fun point(i: Int) = Offset(size.width * i / points.lastIndex, center.y * (1f - .9f * points[i] / scale))
            for (i in 1..points.lastIndex) drawLine(if (index == 0) tint else line,
                point(i - 1), point(i), if (index == 0) 2.dp.toPx() else 1.dp.toPx())
        }
    }
}
