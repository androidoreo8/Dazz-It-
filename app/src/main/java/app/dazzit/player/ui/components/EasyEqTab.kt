package app.dazzit.player.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SurroundSound
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.EasyEqOutputRoute
import app.dazzit.player.core.EasyEqPrefs
import app.dazzit.player.core.EasyEqPreset
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.screens.DazzUSoundProfileScreen
import kotlin.math.roundToInt

private data class EasyEqDoc(val title: String, val body: String)

@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EasyEqTab(
    onApplyDazzuApo: (name: String, apoText: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = rememberHigColors()
    remember(context) { EasyEqPrefs.ensureLoaded(context) }
    val state by EasyEqPrefs.state.collectAsState()
    val profile = state.activeProfile

    var activeDoc by remember { mutableStateOf<EasyEqDoc?>(null) }
    var showDazzu by remember { mutableStateOf(false) }

    val irFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val label = uri.lastPathSegment?.substringAfterLast('/') ?: "Custom IR file"
            EasyEqPrefs.updateActiveProfile(context) { it.copy(irConvolverLabel = label, enabled = true) }
        }
    }

    fun showInfo(title: String, body: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        activeDoc = EasyEqDoc(title, body)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. DazzU — Find My Target Graph (single clear hero card using ContinuousRoundedShape token)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(app.dazzit.player.ui.hig.ContinuousRoundedShape(app.dazzit.player.ui.hig.HigRadius.sheet))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                .border(
                    app.dazzit.player.ui.hig.higHairline(),
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                    app.dazzit.player.ui.hig.ContinuousRoundedShape(app.dazzit.player.ui.hig.HigRadius.sheet),
                )
                .higPressable(onClick = { showDazzu = true })
                .padding(horizontal = app.dazzit.player.ui.hig.HigSpacing.x2, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DazzU · Find My Target Graph",
                    style = HigType.headline.copy(fontWeight = FontWeight.Bold),
                    color = colors.label,
                )
                Text(
                    text = "Quick blind A/B test to build a personal sound profile",
                    style = HigType.footnote,
                    color = colors.secondaryLabel,
                )
            }
        }

        // 2. Per-Device Output Profile (Auto-Switching)
        HigListSection(
            header = "Per-Device Profile",
            footer = "Long-press any control below to see a plain-English explanation of what it does.",
        ) {
            HigToggleRow(
                title = "Auto-Switch by Output",
                subtitle = "Remember separate settings for Speaker, Wired & Bluetooth",
                checked = state.autoSwitchByDevice,
                onCheckedChange = { EasyEqPrefs.setAutoSwitch(context, it) },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EasyEqOutputRoute.entries.forEach { route ->
                    val selected = state.activeRoute == route
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else Color.White.copy(alpha = 0.08f),
                            )
                            .higPressable(onClick = { EasyEqPrefs.selectRoute(context, route) })
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = route.label,
                            style = HigType.caption1.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) Color(0xFF04060D) else colors.label,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // 3. 1-Tap Consumer Presets
        HigListSection(header = "Quick Sound Moods (${state.activeRoute.label})") {
            HigToggleRow(
                title = "Enable EasyEQ",
                subtitle = if (profile.enabled) "Active preset: ${profile.presetName.replace('_', ' ')}" else "Bypassed for ${state.activeRoute.label}",
                checked = profile.enabled,
                onCheckedChange = { en -> EasyEqPrefs.updateActiveProfile(context) { it.copy(enabled = en) } },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EasyEqPreset.entries.forEach { preset ->
                    val selected = profile.enabled && profile.presetName == preset.name
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                else Color.White.copy(alpha = 0.07f),
                            )
                            .border(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f),
                                RoundedCornerShape(999.dp),
                            )
                            .higPressable(onClick = { EasyEqPrefs.applyPreset(context, preset) })
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = preset.title,
                            style = HigType.caption1.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                            color = if (selected) MaterialTheme.colorScheme.primary else colors.label,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // 4. Easy 4-Knob Tuning (Long-press for plain-English docs!)
        HigListSection(header = "Simple Tuning") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EasyEqSliderRow(
                    title = "Bass Depth",
                    value = profile.bassDepth,
                    range = -1f..1f,
                    docText = "Adds punchy low-end warmth and subtle upper harmonics so even small speakers and earbuds feel fuller without booming.",
                    onLongPressDoc = { title, body -> showInfo(title, body) },
                    onValueChange = { v -> EasyEqPrefs.updateActiveProfile(context) { it.copy(enabled = true, presetName = "CUSTOM", bassDepth = v) } },
                )
                EasyEqSliderRow(
                    title = "Clarity & Air",
                    value = profile.clarityAir,
                    range = -1f..1f,
                    docText = "Brings vocals, acoustic detail, and sparkle forward gently without making treble sharp or fatiguing.",
                    onLongPressDoc = { title, body -> showInfo(title, body) },
                    onValueChange = { v -> EasyEqPrefs.updateActiveProfile(context) { it.copy(enabled = true, presetName = "CUSTOM", clarityAir = v) } },
                )
                EasyEqSliderRow(
                    title = "Room & Width",
                    value = profile.roomWidth,
                    range = 0f..1f,
                    docText = "Widens the stereo soundstage and adds subtle room ambiance for a bigger, more open listening feel.",
                    onLongPressDoc = { title, body -> showInfo(title, body) },
                    onValueChange = { v -> EasyEqPrefs.updateActiveProfile(context) { it.copy(enabled = true, presetName = "CUSTOM", roomWidth = v) } },
                )
                EasyEqSliderRow(
                    title = "Smooth Loudness",
                    value = profile.loudnessComfort,
                    range = 0f..1f,
                    docText = "Evens out loud explosions and quiet whispers — ideal for late-night listening or noisy commutes.",
                    onLongPressDoc = { title, body -> showInfo(title, body) },
                    onValueChange = { v -> EasyEqPrefs.updateActiveProfile(context) { it.copy(enabled = true, presetName = "CUSTOM", loudnessComfort = v) } },
                )
            }
        }

        // 5. Protection & Advanced ViPER-Inspired Modules (clean-room labels)
        HigListSection(header = "Dynamics & Room FX") {
            Box(
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = {
                        showInfo(
                            "Output Limiter",
                            "Prevents harsh digital clipping and protects your ears and drivers when bass or loudness boosts are turned up.",
                        )
                    },
                ),
            ) {
                HigToggleRow(
                    title = "Output Limiter",
                    subtitle = "Prevents clipping when boosting bass or EQ",
                    checked = profile.outputLimiter,
                    onCheckedChange = { en -> EasyEqPrefs.updateActiveProfile(context) { it.copy(outputLimiter = en) } },
                )
            }
            Box(
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = {
                        showInfo(
                            "Loudness Leveling (AGC)",
                            "Automatically balances quiet and loud songs toward a consistent perceived loudness target (LUFS).",
                        )
                    },
                ),
            ) {
                HigToggleRow(
                    title = "Loudness Leveling (AGC)",
                    subtitle = "Balances volume across different tracks",
                    checked = profile.loudnessLevelingAgc,
                    onCheckedChange = { en -> EasyEqPrefs.updateActiveProfile(context) { it.copy(loudnessLevelingAgc = en) } },
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            showInfo(
                                "5-Band Soft Compressor",
                                "Gently lifts quiet details and tames sudden loud peaks across 5 frequency bands. Night mode gives maximum comfort at low volume.",
                            )
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("5-Band Soft Compressor", style = HigType.body, color = colors.label)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EasyEqCompressorMode.entries.forEach { mode ->
                        val selected = profile.compressorMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else Color.White.copy(alpha = 0.08f),
                                )
                                .higPressable(
                                    onClick = {
                                        EasyEqPrefs.updateActiveProfile(context) { it.copy(compressorMode = mode) }
                                    },
                                )
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = mode.label,
                                style = HigType.caption1.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) Color(0xFF04060D) else colors.label,
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { irFilePicker.launch(arrayOf("audio/wav", "audio/x-wav", "*/*")) },
                        onLongClick = {
                            showInfo(
                                "Impulse-Response (IR) Convolver",
                                "Loads a local .wav or .irs impulse file to emulate real studio rooms, vintage amps, or speaker acoustics.",
                            )
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("IR Room / Convolver", style = HigType.body, color = colors.label)
                    Text(
                        text = profile.irConvolverLabel.ifBlank { "Tap to select a local .wav / .irs file (DSP hook pending)" },
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Outlined.Info, contentDescription = "Info", tint = colors.tertiaryLabel, modifier = Modifier.size(18.dp))
            }
        }

        // Reset button
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            HigButton(
                text = "Reset ${state.activeRoute.label} EasyEQ",
                leadingIcon = Icons.Outlined.RestartAlt,
                style = HigButtonStyle.Gray,
                onClick = { EasyEqPrefs.resetActiveProfile(context) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // Long-press effect documentation sheet
    activeDoc?.let { doc ->
        HigSheet(onDismissRequest = { activeDoc = null }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(doc.title, style = HigType.title3.copy(fontWeight = FontWeight.Bold), color = colors.label)
                Text(doc.body, style = HigType.body, color = colors.secondaryLabel)
                HigButton(
                    text = "Got it",
                    onClick = { activeDoc = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // DazzU — Find My Target Graph full-screen dialog
    if (showDazzu) {
        Dialog(
            onDismissRequest = { showDazzu = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            DazzUSoundProfileScreen(
                onBack = { showDazzu = false },
                onApplyProfile = { name, apoText ->
                    onApplyDazzuApo(name, apoText)
                    showDazzu = false
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EasyEqSliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    docText: String,
    onLongPressDoc: (String, String) -> Unit,
    onValueChange: (Float) -> Unit,
) {
    val colors = rememberHigColors()
    val pct = (value * 100f).roundToInt()
    val pctLabel = if (range.start < 0f && pct > 0) "+$pct%" else "$pct%"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = { onLongPressDoc(title, docText) },
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = HigType.subheadline, color = colors.label)
            Text(pctLabel, style = HigType.caption1.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
