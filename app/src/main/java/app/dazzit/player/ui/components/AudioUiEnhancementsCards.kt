package app.dazzit.player.ui.components

import app.dazzit.player.ui.screens.searchTarget

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.core.GLASS_VOLUME_HUD_FINISHES
import app.dazzit.player.core.HeadphoneJackOverride
import app.dazzit.player.core.resolveVolumeHudFinish
import app.dazzit.player.stream.QobuzClient
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.screens.SettingsGroup
import app.dazzit.player.ui.screens.SettingsSwitchRow
import app.dazzit.player.ui.hig.LocalSurfaceFinish
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.launch

/**
 * Displays the active audio path clearly (Direct USB Exclusive / Android 14+ Bit-Perfect Mixer /
 * DAP Internal Direct / Shared Android Mixer) and greys out toggles that don't apply to it.
 */
@Composable
fun AudioPathStatusAndControlsCard(
    tierABitPerfectEnabled: Boolean,
    tierBUsbExclusiveEnabled: Boolean,
    usbDacConnected: Boolean,
    dapDirectEnabled: Boolean,
    playAlongsideOtherApps: Boolean,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val colors = rememberHigColors()
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()

    val isDirectUsbActive = tierBUsbExclusiveEnabled && usbDacConnected
    val isAndroid14BitPerfect = !isDirectUsbActive && tierABitPerfectEnabled && Build.VERSION.SDK_INT >= 34
    val isDapDirectActive = !isDirectUsbActive && !isAndroid14BitPerfect && dapDirectEnabled
    val pathTitle = when {
        isDirectUsbActive -> "Direct USB"
        isAndroid14BitPerfect -> "Android 14+ unmixed output"
        isDapDirectActive -> "DAP Internal Direct Output"
        else -> "Shared Android Mixer"
    }
    val pathDetail = when {
        isDirectUsbActive -> "Sends audio straight to the USB DAC, past Android's mixer."
        isAndroid14BitPerfect -> "Asks Android not to mix. The player shows what was confirmed."
        isDapDirectActive -> "Routes to internal wired output for vendor SRC-free DAP paths."
        else -> "Standard Android audio path (resampling/mixing may occur)."
    }

    val jackOverrideApplies = !isDirectUsbActive
    val mqaApplies = isDirectUsbActive || isDapDirectActive || isAndroid14BitPerfect

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("audio_path_status_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "SELECTED PATH · $pathTitle",
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = pathDetail,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryLabel,
        )
        if (playAlongsideOtherApps && (isDirectUsbActive || isAndroid14BitPerfect)) {
            Text(
                text = "Play Alongside Other Apps does not apply to this path.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (jackOverrideApplies) 1f else 0.45f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (jackOverrideApplies) {
                    "Headphone Jack Route Override"
                } else {
                    "Headphone Jack Route Override (inactive on Direct USB)"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.label,
            )
            HigSegmentedControl(
                options = HeadphoneJackOverride.entries.map { it.label },
                selectedIndex = prefs.headphoneJackOverride.ordinal,
                onSelect = { idx ->
                    if (jackOverrideApplies) {
                        AudioUiEnhancementPrefs.update(ctx) {
                            it.copy(headphoneJackOverride = HeadphoneJackOverride.entries[idx])
                        }
                        app.dazzit.player.hardware.DapDirectOutput.refreshRoute(
                            ctx, ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager, reset = true,
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_headphone_jack_override"),
            )
            if (jackOverrideApplies && prefs.headphoneJackOverride == HeadphoneJackOverride.JACK) {
                Text(
                    text = "Choose a specific jack in Output if your player lists multiple ports.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryLabel,
                )
            }
        }

        HigToggleRow(
            title = if (mqaApplies) {
                "MQA Passthrough Reporting"
            } else {
                "MQA Passthrough Reporting (requires direct path)"
            },
            checked = prefs.mqaPassthroughReporting,
            onCheckedChange = { on ->
                if (mqaApplies) {
                    AudioUiEnhancementPrefs.update(ctx) { it.copy(mqaPassthroughReporting = on) }
                }
            },
            modifier = Modifier
                .alpha(if (mqaApplies) 1f else 0.45f)
                .testTag("settings_mqa_passthrough_toggle"),
        )
    }
}

@Composable
fun DisplayArtworkAndVolumeTogglesCard(
    modifier: Modifier = Modifier,
    artwork: @Composable () -> Unit = {},
) {
    val ctx = LocalContext.current
    val colors = rememberHigColors()
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroup("Artwork") {
            artwork()
            SettingsSwitchRow(
                icon = Icons.Outlined.Album,
                title = "Fit Artwork (No Crop)",
                subtitle = "Shows the whole cover.",
                checked = prefs.fitArtworkNoCrop,
                onToggle = { on ->
                    AudioUiEnhancementPrefs.update(ctx) { it.copy(fitArtworkNoCrop = on) }
                },
                tag = "settings_fit_artwork_toggle",
            )
        }
        SettingsGroup("Volume") {
            SettingsSwitchRow(
                icon = Icons.Outlined.VolumeUp,
                title = "Drag-Only Volume Sliders",
                subtitle = "Requires horizontal drag to change volume, ignoring stray taps.",
                checked = prefs.dragOnlyVolumeSliders,
                onToggle = { on ->
                    AudioUiEnhancementPrefs.update(ctx) { it.copy(dragOnlyVolumeSliders = on) }
                },
                tag = "settings_drag_only_volume_toggle",
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.VolumeUp,
                title = "Custom Volume HUD",
                subtitle = "Use the in-app volume bar in place of the system popup.",
                checked = prefs.customVolumeHudEnabled,
                onToggle = { on ->
                    AudioUiEnhancementPrefs.update(ctx) { it.copy(customVolumeHudEnabled = on) }
                },
                tag = "settings_custom_volume_hud_toggle",
                modifier = if (prefs.customVolumeHudEnabled) Modifier else Modifier.searchTarget("volume_bar_side"),
            )
            if (prefs.customVolumeHudEnabled) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    VolumeHudPositionControls(prefs.volumeHudPlacement)
                }
            }
            val appFinish = LocalSurfaceFinish.current
            val activeVolumeFinish = resolveVolumeHudFinish(prefs.volumeHudFinish, appFinish)
            val isMatchAppOpaqueFallback = prefs.volumeHudFinish == null && appFinish !in GLASS_VOLUME_HUD_FINISHES
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .alpha(if (prefs.customVolumeHudEnabled) 1f else 0.55f)
                    .searchTarget("settings_volume_hud_finish_picker").testTag("settings_volume_hud_finish_picker"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Volume Bar Surface",
                    style = HigType.body,
                    color = colors.label,
                )
                Text(
                    text = "Glass finishes only; opaque app textures use Translucent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryLabel,
                )
                if (isMatchAppOpaqueFallback) {
                    Text(
                        text = "Active: ${activeVolumeFinish.title}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HigButton(
                        text = "Match App",
                        style = if (prefs.volumeHudFinish == null) HigButtonStyle.Filled else HigButtonStyle.Gray,
                        size = HigButtonSize.Small,
                        enabled = prefs.customVolumeHudEnabled,
                        onClick = {
                            AudioUiEnhancementPrefs.update(ctx) { it.copy(volumeHudFinish = null) }
                        },
                        modifier = Modifier.testTag("settings_volume_hud_finish_match_app"),
                    )
                    GLASS_VOLUME_HUD_FINISHES.forEach { finish ->
                        HigButton(
                            text = finish.title,
                            style = if (prefs.volumeHudFinish == finish) HigButtonStyle.Filled else HigButtonStyle.Gray,
                            size = HigButtonSize.Small,
                            enabled = prefs.customVolumeHudEnabled,
                            onClick = {
                                AudioUiEnhancementPrefs.update(ctx) { it.copy(volumeHudFinish = finish) }
                            },
                            modifier = Modifier.testTag("settings_volume_hud_finish_${finish.name.lowercase()}"),
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    modifier = Modifier.searchTarget("seekbar_volume_dist"),
                    text = "Seekbar Volume Drag Distance · ${prefs.seekbarVolumeDragDistancePx.toInt()} px",
                    style = HigType.body,
                    color = colors.label,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(360f to "Short", 620f to "Normal", 900f to "Long", 1200f to "Very Long").forEach { (px, label) ->
                        HigButton(
                            text = label,
                            style = if (kotlin.math.abs(prefs.seekbarVolumeDragDistancePx - px) < 40f) HigButtonStyle.Filled else HigButtonStyle.Gray,
                            size = HigButtonSize.Small,
                            onClick = {
                                AudioUiEnhancementPrefs.update(ctx) { it.copy(seekbarVolumeDragDistancePx = px) }
                            },
                        )
                    }
                }
                Text(
                    text = "Seekbar Volume Sensitivity · ${String.format(java.util.Locale.US, "%.2f", prefs.seekbarVolumeSensitivity)}×",
                    style = HigType.body,
                    color = colors.label,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.5f to "0.5×", 1.0f to "1.0×", 1.5f to "1.5×").forEach { (sens, label) ->
                        HigButton(
                            text = label,
                            style = if (kotlin.math.abs(prefs.seekbarVolumeSensitivity - sens) < 0.05f) HigButtonStyle.Filled else HigButtonStyle.Gray,
                            size = HigButtonSize.Small,
                            onClick = {
                                AudioUiEnhancementPrefs.update(ctx) { it.copy(seekbarVolumeSensitivity = sens) }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QobuzStreamingSettingsCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = rememberHigColors()
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    var tokenDraft by remember(prefs.qobuzAuthToken) { mutableStateOf(prefs.qobuzAuthToken) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_qobuz_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HigToggleRow(
            title = "Direct Qobuz Hi-Res",
            subtitle = "Stream lossless up to 24-bit/192 kHz with your Qobuz auth token.",
            checked = prefs.qobuzEnabled,
            onCheckedChange = { on ->
                AudioUiEnhancementPrefs.update(ctx) { it.copy(qobuzEnabled = on) }
            },
            modifier = Modifier.testTag("settings_qobuz_toggle"),
        )
        if (prefs.qobuzEnabled) {
            OutlinedTextField(
                value = tokenDraft,
                onValueChange = { tokenDraft = it },
                label = { Text("Qobuz Auth Token") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_qobuz_token_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HigButton(
                    text = if (checking) "Checking…" else "Save & Verify",
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Small,
                    onClick = {
                        AudioUiEnhancementPrefs.update(ctx) { it.copy(qobuzAuthToken = tokenDraft.trim()) }
                        checking = true
                        scope.launch {
                            val res = QobuzClient.verifyAuthToken(tokenDraft)
                            checking = false
                            statusText = when {
                                res.valid -> "Signed in as ${res.displayName} (${res.subscriptionLabel})"
                                !res.regionNotice.isNullOrBlank() -> res.regionNotice
                                else -> res.error ?: "Verification failed."
                            }
                        }
                    },
                )
            }
            statusText?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
            }
        }
    }
}

/**
 * Setup card for Serein / Ephemera manifest-driven streaming addons (https://serein.gaury.dev/).
 * Users sign in with Discord on serein.gaury.dev to generate a personal manifest URL, then paste it here.
 */
@Composable
fun SereinAddonSetupCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val colors = rememberHigColors()
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    var urlDraft by remember(prefs.sereinManifestUrl) { mutableStateOf(prefs.sereinManifestUrl) }
    var statusText by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_serein_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Serein Addon Directory (Ephemera)",
            style = MaterialTheme.typography.titleSmall,
            color = colors.label,
        )
        Text(
            text = "Sign in with Discord at serein.gaury.dev to get your private manifest URL, then paste it below.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryLabel,
        )
        OutlinedTextField(
            value = urlDraft,
            onValueChange = { urlDraft = it.trim() },
            label = { Text("Serein / Ephemera Manifest URL") },
            placeholder = { Text("https://serein.gaury.dev/...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_serein_url_input"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HigButton(
                text = "Open Serein",
                style = HigButtonStyle.Gray,
                size = HigButtonSize.Small,
                onClick = {
                    runCatching {
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://serein.gaury.dev/"),
                        )
                        ctx.startActivity(intent)
                    }
                },
            )
            HigButton(
                text = "Save URL",
                style = HigButtonStyle.Filled,
                size = HigButtonSize.Small,
                onClick = {
                    val trimmed = urlDraft.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("https://")) {
                        AudioUiEnhancementPrefs.update(ctx) { it.copy(sereinManifestUrl = trimmed) }
                        statusText = if (trimmed.isEmpty()) "Cleared Serein manifest URL." else "Saved Serein manifest URL."
                    } else {
                        statusText = "Enter a valid https:// manifest URL."
                    }
                },
            )
        }
        statusText?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
        }
    }
}

@Composable
fun TidalStreamingSettingsCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = rememberHigColors()
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    var tokenDraft by remember(prefs.tidalAccessToken) { mutableStateOf(prefs.tidalAccessToken) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_tidal_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HigToggleRow(
            title = "Direct TIDAL Hi-Res",
            subtitle = "Stream Lossless & Hi-Res FLAC with your TIDAL access token.",
            checked = prefs.tidalEnabled,
            onCheckedChange = { on ->
                AudioUiEnhancementPrefs.update(ctx) { it.copy(tidalEnabled = on) }
            },
            modifier = Modifier.testTag("settings_tidal_toggle"),
        )
        if (prefs.tidalEnabled) {
            OutlinedTextField(
                value = tokenDraft,
                onValueChange = { tokenDraft = it },
                label = { Text("TIDAL Access Token") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_tidal_token_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HigButton(
                    text = if (checking) "Checking…" else "Save & Verify",
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Small,
                    onClick = {
                        AudioUiEnhancementPrefs.update(ctx) { it.copy(tidalAccessToken = tokenDraft.trim()) }
                        checking = true
                        scope.launch {
                            val res = app.dazzit.player.stream.TidalClient.verifyToken(tokenDraft)
                            checking = false
                            statusText = if (res.valid) {
                                "Signed in as ${res.displayName} (${res.countryCode})"
                            } else {
                                res.error ?: "Verification failed."
                            }
                        }
                    },
                )
            }
            statusText?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
            }
        }
    }
}

/**
 * Gaming Mode card (for Valorant Mobile & competitive mobile games):
 * - Music mix / duck level slider with quick presets (Mute / 15% / 25% / 40%)
 * - Low-latency DSP bypass + Deep Performance Mode toggles
 * - Per-app background trigger list (only fires while Dazz It! is actively playing in background)
 */
@Composable
fun GamingModeCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val colors = rememberHigColors()
    remember(ctx) { app.dazzit.player.core.GamingModePrefs.ensureLoaded(ctx) }
    val cfg by app.dazzit.player.core.GamingModePrefs.state.collectAsStateWithLifecycle()
    var pkgDraft by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_gaming_mode_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HigToggleRow(
            title = "Gaming Mode",
            subtitle = "Optimized for game SFX, team comms, FPS, and accidental-touch safety.",
            checked = cfg.enabled,
            onCheckedChange = { on ->
                app.dazzit.player.core.GamingModePrefs.update(ctx) { it.copy(enabled = on) }
            },
            modifier = Modifier.testTag("settings_gaming_mode_toggle"),
        )
        Text(
            text = "Music Mix Level · ${cfg.musicDuckPercent}%",
            style = MonoSmStyle,
            color = colors.label,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "Mute", 15 to "15%", 25 to "25%", 40 to "40%").forEach { (pct, label) ->
                HigButton(
                    text = label,
                    style = if (cfg.musicDuckPercent == pct) HigButtonStyle.Filled else HigButtonStyle.Gray,
                    size = HigButtonSize.Small,
                    onClick = {
                        app.dazzit.player.core.GamingModePrefs.update(ctx) { it.copy(musicDuckPercent = pct) }
                    },
                )
            }
        }
        HigToggleRow(
            title = "Bypass Heavy DSP In-Game",
            subtitle = "Reduces audio latency and CPU overhead while playing.",
            checked = cfg.bypassDspInGame,
            onCheckedChange = { on ->
                app.dazzit.player.core.GamingModePrefs.update(ctx) { it.copy(bypassDspInGame = on) }
            },
        )
        HigToggleRow(
            title = "Auto Deep Performance Mode",
            subtitle = "Drops blurs and pauses visualizers for maximum FPS.",
            checked = cfg.enableDeepPerfMode,
            onCheckedChange = { on ->
                app.dazzit.player.core.GamingModePrefs.update(ctx) { it.copy(enableDeepPerfMode = on) }
            },
        )
        HigToggleRow(
            title = "Only Trigger When Playing in Background",
            subtitle = "Prevents hijacking game audio when Dazz It! is paused or idle.",
            checked = cfg.onlyWhenPlayingInBackground,
            onCheckedChange = { on ->
                app.dazzit.player.core.GamingModePrefs.update(ctx) { it.copy(onlyWhenPlayingInBackground = on) }
            },
        )
        OutlinedTextField(
            value = pkgDraft,
            onValueChange = { pkgDraft = it.trim() },
            label = { Text("Per-app trigger package name") },
            placeholder = { Text(app.dazzit.player.core.GamingModePrefs.VALORANT_MOBILE_PKG) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_gaming_mode_pkg_input"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HigButton(
                text = "Add App",
                style = HigButtonStyle.Filled,
                size = HigButtonSize.Small,
                onClick = {
                    val trimmed = pkgDraft.trim()
                    if (trimmed.contains('.')) {
                        app.dazzit.player.core.GamingModePrefs.update(ctx) {
                            it.copy(triggerPackages = it.triggerPackages + trimmed)
                        }
                        pkgDraft = ""
                    }
                },
            )
            if (!cfg.triggerPackages.contains(app.dazzit.player.core.GamingModePrefs.VALORANT_MOBILE_PKG)) {
                HigButton(
                    text = "+ Valorant Mobile",
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Small,
                    onClick = {
                        app.dazzit.player.core.GamingModePrefs.update(ctx) {
                            it.copy(triggerPackages = it.triggerPackages + app.dazzit.player.core.GamingModePrefs.VALORANT_MOBILE_PKG)
                        }
                    },
                )
            }
        }
        cfg.triggerPackages.forEach { pkg ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(pkg, style = MonoSmStyle, color = colors.secondaryLabel)
                HigButton(
                    text = "Remove",
                    style = HigButtonStyle.Plain,
                    size = HigButtonSize.Small,
                    onClick = {
                        app.dazzit.player.core.GamingModePrefs.update(ctx) {
                            it.copy(triggerPackages = it.triggerPackages - pkg)
                        }
                    },
                )
            }
        }
    }
}
