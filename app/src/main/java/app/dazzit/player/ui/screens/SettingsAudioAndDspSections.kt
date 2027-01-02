package app.dazzit.player.ui.screens

import app.dazzit.player.ui.dacLabel
import app.dazzit.player.ui.saveStartupVolume

import app.dazzit.player.ui.hig.HigSlider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.outlined.Memory
import app.dazzit.player.core.dsp.R2rDacSettings
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.UsbPolicy
import app.dazzit.player.data.UsbRelease
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyListScope

internal fun LazyListScope.settingsAudioDacSection(
    uiState: DazzitUiState,
    settings: app.dazzit.player.data.UserSettings,
    expandedSubmenuId: String?,
    onToggleSubmenu: (String) -> Unit,
    onOpenProbe: () -> Unit,
    onOpenStreamReceiver: () -> Unit,
    onOpenDixxitSheet: () -> Unit,
    onSetPlayAlongsideOtherApps: (Boolean) -> Unit,
    onSetSeamlessQualityUpgrade: (Boolean) -> Unit,
    onSetDirectSourceStream: (Boolean) -> Unit,
    onSetTierABitPerfectEnabled: (Boolean) -> Unit,
    onSetTierBUsbExclusiveEnabled: (Boolean) -> Unit,
    onUsbPolicy: (UsbPolicy) -> Unit,
    onReleaseUsb: () -> Unit,
    onSetDsdOutputMode: (DsdOutputMode) -> Unit,
) {
    item(key = "g_sound") {
        SettingsGroup("Transitions") {
            SettingsNavRow(
                icon = Icons.Outlined.GraphicEq,
                title = "MixxIt!",
                value = if (settings.pureMode) PAUSED_BY_PURE_MODE else "Auto & Custom",
                onClick = { onOpenDixxitSheet() },
                tag = "settings_open_dixxit_button",
            )
        }
    }
    item(key = "stem_any_time") {
        val pack by app.dazzit.player.core.stems.StemPacks.state.collectAsStateWithLifecycle()
        val vm = LocalAudioTools.current
        if (pack.model != null && vm != null) {
            SettingsGroup("Mixxit+") {
                app.dazzit.player.ui.hig.HigToggleRow(
                    "Prepare on battery", settings.stemAnyTime, vm::setStemAnyTime,
                    subtitle = "On slower devices this may slow other apps and drain the battery.",
                )
            }
        }
    }
    item(key = "g_playback") {
        SettingsGroup("Playback") {
            SettingsSubmenuGroupCard(
                title = "Better copies",
                valueBadge = if (settings.seamlessQualityUpgradeEnabled) "On" else "Off",
                icon = Icons.Outlined.AutoAwesome,
                expanded = expandedSubmenuId == "quality_upgrade",
                tag = "settings_group_quality_upgrade",
                onClick = { onToggleSubmenu("quality_upgrade") },
            ) {
                app.dazzit.player.ui.components.QualityUpgradeSettingsCard(
                    seamlessUpgradeEnabled = settings.seamlessQualityUpgradeEnabled,
                    directSourceEnabled = settings.directSourceStreamEnabled,
                    onToggleSeamlessUpgrade = onSetSeamlessQualityUpgrade,
                    onToggleDirectSource = onSetDirectSourceStream,
                )
            }
            SettingsSubmenuGroupCard(
                groupRows = true,
                title = "Gapless playback",
                valueBadge = if (settings.gaplessPlaybackEnabled) "On" else "Off",
                icon = Icons.Outlined.LinearScale,
                expanded = expandedSubmenuId == "gapless",
                tag = "settings_group_gapless",
                onClick = { onToggleSubmenu("gapless") },
            ) {
                SettingsSwitchRow(
                    icon = Icons.Outlined.LinearScale,
                    title = "Preload the next track",
                    checked = settings.gaplessPlaybackEnabled,
                    tag = "settings_gapless_toggle",
                    onToggle = playerModel()::setGaplessPlaybackEnabled,
                )
            }
        }
    }
    item(key = "g_output") {
        SettingsGroup("Output") {
            val owner = playerModel()
            SettingsSwitchRow(
                icon = Icons.Outlined.LinearScale,
                title = "Startup Volume",
                checked = settings.startupVolumeEnabled,
                tag = "settings_startup_volume",
                onToggle = { owner.saveStartupVolume(enabled = it) },
            )
            if (settings.startupVolumeEnabled) {
                var level by remember(settings.startupVolumePercent) {
                    androidx.compose.runtime.mutableFloatStateOf(settings.startupVolumePercent.toFloat())
                }
                Text("Android media at ${level.roundToInt()}% on a fresh start",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 16.dp))
                HigSlider(
                    value = level,
                    onValueChange = { level = it },
                    valueRange = 0f..100f,
                    steps = 99,
                    onValueChangeFinished = { owner.saveStartupVolume(percent = level.roundToInt()) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            run {
                val policy = settings.usbPolicy
                SettingsSubmenuGroupCard(
                    title = "Output & USB",
                    valueBadge = if (settings.tierBUsbExclusiveEnabled) "Direct USB" else if (settings.tierABitPerfectEnabled) "On" else "Default",
                    icon = Icons.Outlined.Verified,
                    expanded = expandedSubmenuId == "dac_routing",
                    tag = "settings_group_dac_routing",
                    onClick = { onToggleSubmenu("dac_routing") },
                ) {
                    val dapCtx = androidx.compose.ui.platform.LocalContext.current
                    val dapAudioMgr = remember(dapCtx) {
                        dapCtx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                    }
                    var dapCfg by remember(dapCtx) {
                        mutableStateOf(app.dazzit.player.hardware.DapDirectOutput.loadConfig(dapCtx))
                    }
                    val dapReport = remember(dapCfg.enabled, dapCfg.vendorHint) {
                        app.dazzit.player.hardware.DapDirectOutput.buildReport(dapCtx, dapAudioMgr)
                    }
                    SettingsGroup("Output") {
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Verified,
                            title = "Bit-Perfect Mode",
                            checked = settings.tierABitPerfectEnabled,
                            tag = "settings_tier_a_toggle",
                            onToggle = onSetTierABitPerfectEnabled,
                        )
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Apps,
                            title = "Play Alongside Other Apps",
                            subtitle = "Does not work with bit-perfect output.",
                            checked = settings.playAlongsideOtherApps,
                            tag = "settings_audio_play_alongside_other_apps",
                            onToggle = onSetPlayAlongsideOtherApps,
                        )
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Usb,
                            title = "Direct USB",
                            checked = settings.tierBUsbExclusiveEnabled,
                            tag = "settings_tier_b_toggle",
                            onToggle = onSetTierBUsbExclusiveEnabled,
                        )
                        if (settings.tierBUsbExclusiveEnabled) DacAppVolumeRow(playerModel())
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Usb,
                            title = "DAP Direct Output",
                            checked = dapCfg.enabled,
                            tag = "settings_dap_direct_toggle",
                            onToggle = { enabled ->
                                val updated = dapCfg.copy(enabled = enabled)
                                dapCfg = updated
                                app.dazzit.player.hardware.DapDirectOutput.saveConfig(dapCtx, updated)
                            },
                        )
                        SettingsSwitchRow(
                            icon = Icons.Outlined.Usb,
                            title = androidx.compose.ui.res.stringResource(app.dazzit.player.R.string.usb_open_on_connect),
                            subtitle = if (!settings.tierBUsbExclusiveEnabled || policy.prompt == app.dazzit.player.data.UsbPrompt.PLAYBACK)
                                "Auto-open is paused while Direct USB is off or permission waits for playback."
                            else "Android may show an app chooser on attach. USB access can require permission again after unplugging.",
                            checked = policy.autoOpen,
                            tag = "usb_auto_open",
                            onToggle = { onUsbPolicy(policy.copy(autoOpen = it)) },
                        )
                    }
                    SettingsGroup("Audio path") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            app.dazzit.player.ui.components.AudioPathStatusAndControlsCard(
                                tierABitPerfectEnabled = settings.tierABitPerfectEnabled,
                                tierBUsbExclusiveEnabled = uiState.outputFacts?.mixerBehaviorGranted == app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT,
                                usbDacConnected = uiState.usbDacName != null,
                                dapDirectEnabled = dapCfg.enabled,
                                playAlongsideOtherApps = settings.playAlongsideOtherApps,
                            )
                            if (dapCfg.enabled) {
                                FactLine(
                                    "DAP Status",
                                    "${dapReport.deviceLabel}, ${dapReport.androidVersionLabel}, ${dapReport.activeWiredOutput}",
                                )
                                FactLine("Output Truth", dapReport.summary)
                                var draftHint by remember(dapCfg.vendorHint) { mutableStateOf(dapCfg.vendorHint) }
                                OutlinedTextField(
                                    value = draftHint,
                                    onValueChange = { draftHint = it },
                                    label = { Text("Vendor HAL hint (optional, e.g. key=value)") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_dap_vendor_hint_input"),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            val updated = dapCfg.copy(vendorHint = draftHint.trim())
                                            dapCfg = updated
                                            app.dazzit.player.hardware.DapDirectOutput.saveConfig(dapCtx, updated)
                                            app.dazzit.player.hardware.DapDirectOutput.applyVendorDirectHint(dapAudioMgr, updated)
                                        },
                                        modifier = Modifier.testTag("settings_dap_vendor_hint_apply"),
                                    ) {
                                        Text("Apply Hint")
                                    }
                                }
                            }
                        }
                    }
                    if (settings.tierBUsbExclusiveEnabled) {
                        SettingsGroup("USB Permission") {
                            app.dazzit.player.data.UsbPrompt.entries.forEach { timing ->
                                SelectableOptionCard(
                                    icon = Icons.Outlined.Usb,
                                    title = timing.label,
                                    badge = null,
                                    selected = policy.prompt == timing,
                                    tag = timing.tag,
                                    onClick = { onUsbPolicy(policy.copy(prompt = timing)) },
                                )
                            }
                        }
                        SettingsGroup("Release USB") {
                            UsbRelease.entries.forEach { rule ->
                                SelectableOptionCard(
                                    icon = Icons.Outlined.Usb,
                                    title = rule.label,
                                    subtitle = rule.hint,
                                    badge = null,
                                    selected = policy.release == rule,
                                    tag = "usb_release_${rule.name}",
                                    onClick = { onUsbPolicy(policy.copy(release = rule)) },
                                )
                            }
                            if (policy.release == UsbRelease.PAUSE || policy.release == UsbRelease.BACKGROUND) {
                                var seconds by remember(policy.delaySeconds) {
                                    androidx.compose.runtime.mutableFloatStateOf(policy.delaySeconds.toFloat())
                                }
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text("Delay ${seconds.roundToInt()} s", style = app.dazzit.player.ui.hig.HigType.body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    HigSlider(
                                        value = seconds,
                                        onValueChange = { seconds = it },
                                        valueRange = 0f..120f,
                                        steps = 119,
                                        onValueChangeFinished = { onUsbPolicy(policy.copy(delaySeconds = seconds.roundToInt())) },
                                        modifier = Modifier.fillMaxWidth().padding(end = 36.dp),
                                    )
                                }
                            }
                            androidx.compose.material3.OutlinedButton(onClick = onReleaseUsb, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                Text("Release USB")
                            }
                        }
                    }
                }
            }
            SettingsSubmenuGroupCard(
                groupRows = true,
                title = "DSD Output",
                valueBadge = settings.dsdOutputMode.badge ?: "DSD",
                icon = Icons.Outlined.GraphicEq,
                expanded = expandedSubmenuId == "dsd_mode",
                tag = "settings_group_dsd_mode",
                onClick = { onToggleSubmenu("dsd_mode") },
            ) {
                DsdOutputMode.entries.forEach { mode ->
                    SelectableOptionCard(
                        icon = Icons.Outlined.GraphicEq,
                        title = mode.title,
                        subtitle = mode.subtitle,
                        badge = mode.badge,
                        selected = settings.dsdOutputMode == mode,
                        tag = "settings_dsd_mode_${mode.name.lowercase()}",
                        onClick = { onSetDsdOutputMode(mode) },
                    )
                }
                val dsdModCtx = androidx.compose.ui.platform.LocalContext.current
                val dsdModPrefs = remember { dsdModCtx.getSharedPreferences("dazzit_dsd_mod", android.content.Context.MODE_PRIVATE) }
                val dsdRatios = listOf(0, 64, 128, 256, 512, 1024)
                val dsdLabels = listOf("Off", "64", "128", "256", "512", "1024")
                var pcmToDsdRatio by remember { mutableIntStateOf(dsdModPrefs.getInt("pcm_to_dsd_ratio", 0)) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "PCM to DSD is saved only and has no effect yet",
                        style = app.dazzit.player.ui.hig.HigType.body,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    app.dazzit.player.ui.hig.HigSegmentedControl(
                        options = dsdLabels,
                        selectedIndex = dsdRatios.indexOf(pcmToDsdRatio).coerceAtLeast(0),
                        onSelect = { idx ->
                            val ratio = dsdRatios.getOrNull(idx) ?: 0
                            pcmToDsdRatio = ratio
                            dsdModPrefs.edit()
                                .putInt("pcm_to_dsd_ratio", ratio)
                                .putBoolean("pcm_to_dsd64", ratio > 0)
                                .apply()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_pcm_to_dsd_segmented"),
                    )
                }
            }
            SettingsNavRow(
                icon = Icons.Outlined.Usb,
                title = "USB DAC Probe",
                value = uiState.usbDacName ?: uiState.outputFacts?.deviceType?.name ?: "Scan",
                onClick = onOpenProbe,
                tag = "settings_open_probe",
            )
            SettingsNavRow(
                icon = Icons.Outlined.WifiTethering,
                title = "DAC It!",
                value = if (uiState.receiverSnapshot.listening) {
                    uiState.receiverSnapshot.connectedPeerName?.let { dacLabel(it, "Sender") } ?: "Listening"
                } else {
                    "Off"
                },
                onClick = onOpenStreamReceiver,
                tag = "settings_open_stream_receiver",
            )
            run {
                val facts = uiState.outputFacts
                SettingsSubmenuGroupCard(
                    groupRows = true,
                    title = "Audio Facts",
                    valueBadge = facts?.verification?.name ?: "ASSUMED",
                    icon = Icons.Outlined.Analytics,
                    expanded = expandedSubmenuId == "hw_facts",
                    tag = "settings_group_hw_facts",
                    onClick = { onToggleSubmenu("hw_facts") },
                ) {
                    FactLine("Device", facts?.deviceType?.name ?: "Unprobed")
                    FactLine("Mixer", facts?.mixerBehaviorGranted?.name ?: "DEFAULT")
                    FactLine("Format", facts?.actualFormat?.formatted() ?: "—")
                    FactLine("Verification", facts?.verification?.name ?: "ASSUMED")
                    FactLine("Stream Buffer", "${uiState.streamBufferMs} ms, ${uiState.streamUnderruns} underruns")
                    uiState.usbSelectedAltSummary?.let { alt ->
                        FactLine("USB Alt Setting", alt)
                    }
                }
            }
        }
    }
    item(key = "grp_cast_speakers") {
        app.dazzit.player.ui.components.CastSpeakerSection(vm = playerModel())
    }
}

internal fun LazyListScope.settingsDspPeqSection(
    uiState: DazzitUiState,
    settings: app.dazzit.player.data.UserSettings,
    expandedSubmenuId: String?,
    onToggleSubmenu: (String) -> Unit,
    onOpenEq: () -> Unit,
    onSetTuning432: (Tuning432Settings) -> Unit,
    onSetTubeAmp: (TubeAmpSettings) -> Unit,
    onSetR2rDac: (R2rDacSettings) -> Unit,
    onSetDitherSettings: (DitherSettings) -> Unit,
) {
    item(key = "g_eq") {
        SettingsGroup(null) {
            run {
                val easy by app.dazzit.player.core.EasyEqPrefs.state.collectAsStateWithLifecycle()
                val modeSummary = when {
                    uiState.eqAudition != null -> "Listening test"
                    settings.pureMode -> "Pure Mode"
                    easy.activeProfile.dialActive -> easyEqSummary(easy.activeProfile).orEmpty()
                    settings.graphicEqEnabled -> "Graphic EQ"
                    uiState.eqEnabled -> uiState.eqPreset.name
                    else -> "Bypass"
                }
                SettingsNavRow(
                    icon = Icons.Outlined.GraphicEq,
                    title = "Equalizer",
                    value = modeSummary,
                    onClick = onOpenEq,
                    tag = "settings_open_eq",
                )
            }
        }
    }
    item(key = "dsp_listening_effects") {
        ListeningEffects()
    }
    item(key = "g_character") {
        SettingsGroup("Character") {
            SettingsSubmenuGroupCard(
                title = "Speed and pitch",
                valueBadge = if (settings.pureMode) PAUSED_BY_PURE_MODE else settings.tuning432.summaryLabel,
                icon = Icons.Outlined.Tune,
                expanded = expandedSubmenuId == "dsp_432",
                tag = "settings_group_dsp_432",
                onClick = { onToggleSubmenu("dsp_432") },
            ) {
                Tuning432Card(
                    settings = settings.tuning432,
                    onUpdate = onSetTuning432,
                )
            }
            SettingsSubmenuGroupCard(
                title = "Tube amplifier",
                valueBadge = if (settings.pureMode) PAUSED_BY_PURE_MODE else if (settings.tubeAmp.enabled) settings.tubeAmp.topology.title else "Off",
                icon = Icons.Outlined.LightMode,
                expanded = expandedSubmenuId == "dsp_tube",
                tag = "settings_group_dsp_tube",
                onClick = { onToggleSubmenu("dsp_tube") },
            ) {
                TubeAmpSimulatorCard(
                    settings = settings.tubeAmp,
                    onUpdate = onSetTubeAmp,
                )
            }
            SettingsSubmenuGroupCard(
                title = "R2R DAC",
                valueBadge = if (settings.pureMode) PAUSED_BY_PURE_MODE else if (settings.r2rDac.enabled) "On" else "Off",
                icon = Icons.Outlined.Memory,
                expanded = expandedSubmenuId == "dsp_r2r",
                tag = "settings_group_dsp_r2r",
                onClick = { onToggleSubmenu("dsp_r2r") },
            ) {
                R2rDacSimulatorCard(
                    settings = settings.r2rDac,
                    onUpdate = onSetR2rDac,
                )
            }
            SettingsSubmenuGroupCard(
                title = "Dither",
                valueBadge = if (settings.pureMode) PAUSED_BY_PURE_MODE else if (settings.ditherSettings.enabled) settings.ditherSettings.shape.title else "Off",
                icon = Icons.Outlined.BlurOn,
                expanded = expandedSubmenuId == "dsp_dither",
                tag = "settings_group_dsp_dither",
                onClick = { onToggleSubmenu("dsp_dither") },
            ) {
                DitherCustomizableCard(
                    settings = settings.ditherSettings,
                    onUpdate = onSetDitherSettings,
                )
            }
        }
    }
    item(key = "g_safety") {
        val isoSettings by app.dazzit.player.data.Iso226LoudnessPrefs.state.collectAsStateWithLifecycle()
        val limiterSettings by app.dazzit.player.data.LookaheadLimiterPrefs.state.collectAsStateWithLifecycle()
        val vol01 = uiState.volume.coerceIn(0f, 1f)
        val attenuationDb = when {
            vol01 >= 0.995f -> 0f
            vol01 <= 0.001f -> -48f
            else -> (20.0 * kotlin.math.log10(vol01.toDouble())).toFloat().coerceAtLeast(-48f)
        }
        val safetyCtx = androidx.compose.ui.platform.LocalContext.current
        SettingsGroup("Loudness & Safety") {
            SettingsSubmenuGroupCard(
                title = "ReplayGain",
                valueBadge = if (settings.pureMode) PAUSED_BY_PURE_MODE else settings.replayGainMode,
                icon = Icons.Outlined.LinearScale,
                expanded = expandedSubmenuId == "replaygain",
                tag = "settings_group_replaygain",
                onClick = { onToggleSubmenu("replaygain") },
            ) {
                ReplayGainCard(vm = playerModel())
            }
            SettingsSubmenuGroupCard(
                title = "ISO 226 Loudness",
                valueBadge = if (settings.pureMode) PAUSED_BY_PURE_MODE else if (isoSettings.enabled) "${isoSettings.referenceDb.toInt()} dB" else "Off",
                icon = Icons.Outlined.GraphicEq,
                expanded = expandedSubmenuId == "dsp_iso226",
                tag = "settings_group_dsp_iso226",
                onClick = { onToggleSubmenu("dsp_iso226") },
            ) {
                Iso226LoudnessControls(
                    settings = isoSettings,
                    attenuationDb = attenuationDb,
                    pureMode = settings.pureMode,
                    onUpdate = { app.dazzit.player.data.Iso226LoudnessPrefs.update(safetyCtx, it) },
                )
            }
            SettingsSubmenuGroupCard(
                title = "Lookahead Limiter",
                valueBadge = if (settings.pureMode) PAUSED_BY_PURE_MODE else if (limiterSettings.enabled) "${limiterSettings.ceilingDb} dB" else "Off",
                icon = Icons.Outlined.Tune,
                expanded = expandedSubmenuId == "dsp_limiter",
                tag = "settings_group_dsp_limiter",
                onClick = { onToggleSubmenu("dsp_limiter") },
            ) {
                LookaheadLimiterControls(
                    settings = limiterSettings,
                    pureMode = settings.pureMode,
                    onUpdate = { app.dazzit.player.data.LookaheadLimiterPrefs.update(safetyCtx, it) },
                )
            }
        }
    }
    item(key = "g_gaming") {
        SettingsGroup("Gaming") {
            app.dazzit.player.ui.components.GamingModeCard(Modifier.searchTarget("settings_gaming_mode_card"))
        }
    }
    item(key = "g_chain") {
        val heard = uiState.dspExtras()
        val isoStatus by app.dazzit.player.data.Iso226LoudnessPrefs.state.collectAsStateWithLifecycle()
        val limiterStatus by app.dazzit.player.data.LookaheadLimiterPrefs.state.collectAsStateWithLifecycle()
        SettingsGroup(null) {
            run {
                val ditherSummary = if (settings.ditherSettings.enabled) {
                    "${settings.ditherSettings.shape.title}, ${settings.ditherSettings.bitDepth.title}"
                } else {
                    "Off"
                }
                SettingsSubmenuGroupCard(
                    groupRows = true,
                    title = "DSP Chain Status",
                    valueBadge = listOfNotNull(
                        if (settings.tuning432.enabled) settings.tuning432.referenceLabel else null,
                        if (settings.tubeAmp.enabled) "Tube" else null,
                        if (settings.r2rDac.enabled) "R2R" else null,
                        if (settings.ditherSettings.enabled) "Dither" else null,
                        if (isoStatus.enabled) "Loudness" else null,
                        if (limiterStatus.enabled) "Limiter" else null,
                        if (heard.dazzmosphere.enabled) "Dazzmosphere" else null,
                        if (heard.dazzhhh != null) "Dazzhhh" else null,
                        if (heard.crossfeed != app.dazzit.player.core.dsp.CrossfeedLevel.OFF) "Crossfeed" else null,
                        if (settings.impulseEnabled) "Correction" else null,
                    ).ifEmpty { listOf("Off") }.let { if (settings.pureMode) listOf("Pure Mode") else it }.joinToString(", "),
                    icon = Icons.Outlined.Tune,
                    expanded = expandedSubmenuId == "dsp_summary",
                    tag = "settings_group_dsp_summary",
                    onClick = { onToggleSubmenu("dsp_summary") },
                ) {
                    FactLine("10-Band GEQ", if (settings.graphicEqEnabled) "Active" else "Off")
                    FactLine("PEQ", if (uiState.eqEnabled) uiState.eqPreset.name else "Off")
                    FactLine("Tone", if (settings.toneEnabled) "Active" else "Flat")
                    FactLine(
                        "Concert Tuning",
                        settings.tuning432.summaryLabel,
                    )
                    FactLine("Tube Amp Sim", if (settings.tubeAmp.enabled) settings.tubeAmp.topology.title else "Off")
                    FactLine("ISO 226 Loudness", if (isoStatus.enabled) "${isoStatus.referenceDb.toInt()} dB" else "Off")
                    FactLine("Lookahead Limiter", if (limiterStatus.enabled) "${limiterStatus.ceilingDb} dB" else "Off")
                    FactLine("Dazzmosphere", if (heard.dazzmosphere.enabled) "On" else "Off")
                    FactLine("Dazzhhh", if (heard.dazzhhh != null) "On" else "Off")
                    FactLine("Dither", ditherSummary)
                }
            }
        }
    }
}
