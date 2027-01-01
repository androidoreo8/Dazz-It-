package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.AppleMusicPlayerConfig
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.CdPlayerConfig
import app.dazzit.player.data.CdTrayPlayerConfig
import app.dazzit.player.data.CoverFlowPlayerConfig
import app.dazzit.player.data.DefaultPlayerConfig
import app.dazzit.player.data.PlayerBackdropStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.data.DazhuVisualizerConfig
import app.dazzit.player.data.DazuVisualizerConfig
import app.dazzit.player.data.VinylRecordFinish
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun PlayerUiStudioStyleControls(
    uiState: DazzitUiState,
    settings: UserSettings,
    activeStyle: PlayerUiStyle,
    activeTrack: LibraryTrack?,
    emitPlayerSfx: (PlayerUiSfx) -> Unit,
    onUpdateDefaultPlayerConfig: (DefaultPlayerConfig) -> Unit,
    onUpdateCoverFlowPlayerConfig: (CoverFlowPlayerConfig) -> Unit,
    onUpdateCassettePlayerConfig: (CassettePlayerConfig) -> Unit,
    onUpdateVinylPlayerConfig: (VinylPlayerConfig) -> Unit,
    onUpdateCdPlayerConfig: (CdPlayerConfig) -> Unit,
    onSelectCdTray: (Boolean) -> Unit,
    onUpdateCdTrayPlayerConfig: (CdTrayPlayerConfig) -> Unit,
    onUpdateDazuVisualizerConfig: (DazuVisualizerConfig) -> Unit,
    onUpdateDazhuVisualizerConfig: (DazhuVisualizerConfig) -> Unit,
    onUpdateAppleMusicPlayerConfig: (AppleMusicPlayerConfig) -> Unit,
    onSetPlayerBackdropStyle: (PlayerBackdropStyle) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (activeStyle == PlayerUiStyle.CD_PLAYER || activeStyle == PlayerUiStyle.CD_TRAY) SegmentedOptionRow(
            label = "Deck variation",
            options = listOf(false to "Lid", true to "Tray"),
            selected = activeStyle == PlayerUiStyle.CD_TRAY,
            tagPrefix = "cd_deck_variation",
            onSelect = onSelectCdTray,
        )
        when (activeStyle) {
            PlayerUiStyle.SPECTRUM -> Unit

            PlayerUiStyle.DEFAULT -> {
                val cfg = settings.defaultPlayerConfig
                SegmentedOptionRow(
                    label = "Artwork",
                    options = listOf(false to "Cover", true to "Drum"),
                    selected = cfg.coverDrum,
                    tagPrefix = "default_player_artwork",
                    onSelect = { onUpdateDefaultPlayerConfig(cfg.copy(coverDrum = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Waves in Player",
                    checked = cfg.showArtworkWaveOverlay,
                    tag = "default_player_wave_toggle",
                    onToggle = { onUpdateDefaultPlayerConfig(cfg.copy(showArtworkWaveOverlay = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.BlurOn,
                    title = "Artwork Bleed",
                    checked = cfg.showArtworkBleed,
                    tag = "default_player_bleed_toggle",
                    onToggle = { onUpdateDefaultPlayerConfig(cfg.copy(showArtworkBleed = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.BlurOn,
                    title = "Background Arc Guide",
                    checked = cfg.showBackgroundArcGuide,
                    tag = "player_studio_bg_arc_guide_toggle",
                    onToggle = { onUpdateDefaultPlayerConfig(cfg.copy(showBackgroundArcGuide = it)) },
                )
                StudioSliderCard(
                    title = "Artwork Corner Radius",
                    valueText = "${cfg.artworkCornerDp.roundToInt()} dp",
                    value = cfg.artworkCornerDp,
                    range = 0f..44f,
                    tag = "default_player_corner_slider",
                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(artworkCornerDp = it)) },
                )
                StudioSliderCard(
                    title = "UI Size",
                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                    value = cfg.uiSize,
                    range = 0.50f..1.0f,
                    tag = "default_player_ui_size_slider",
                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(uiSize = it)) },
                )
                StudioSliderCard(
                    title = "UI Scale",
                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                    value = cfg.uiScale,
                    range = 0.70f..1.15f,
                    tag = "default_player_ui_scale_slider",
                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(uiScale = it)) },
                )
                StudioSliderCard(
                    title = "Artwork Scale",
                    valueText = "${(cfg.artworkScale * 100f).roundToInt()}%",
                    value = cfg.artworkScale,
                    range = 0.65f..1.25f,
                    tag = "default_player_scale_slider",
                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(artworkScale = it)) },
                )
                StudioSliderCard(
                    title = "Ambient Mesh Opacity",
                    valueText = "${(cfg.ambientBackdropAlpha * 100f).roundToInt()}%",
                    value = cfg.ambientBackdropAlpha,
                    range = 0f..1f,
                    tag = "default_player_ambient_slider",
                    onValueChange = { onUpdateDefaultPlayerConfig(cfg.copy(ambientBackdropAlpha = it)) },
                )
                LiveBackdropSelectorRow(
                    selected = settings.playerBackdropStyle,
                    onSelect = { style ->
                        onSetPlayerBackdropStyle(style)
                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                    },
                )
            }

            PlayerUiStyle.COVERFLOW -> {
                val cfg = settings.coverFlowPlayerConfig
                SettingsSwitchRow(
                    icon = Icons.Outlined.BlurOn,
                    title = "Floor Reflection",
                    checked = cfg.showReflection,
                    tag = "coverflow_player_reflection_toggle",
                    onToggle = { onUpdateCoverFlowPlayerConfig(cfg.copy(showReflection = it)) },
                )
                StudioSliderCard(
                    title = "UI Size",
                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                    value = cfg.uiSize,
                    range = 0.50f..1.0f,
                    tag = "coverflow_player_ui_size_slider",
                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(uiSize = it)) },
                )
                StudioSliderCard(
                    title = "UI Scale",
                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                    value = cfg.uiScale,
                    range = 0.70f..1.15f,
                    tag = "coverflow_player_ui_scale_slider",
                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(uiScale = it)) },
                )
                StudioSliderCard(
                    title = "Cover Size",
                    valueText = "${cfg.coverSizeDp.roundToInt()} dp",
                    value = cfg.coverSizeDp,
                    range = 160f..360f,
                    tag = "coverflow_player_size_slider",
                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(coverSizeDp = it)) },
                )
                StudioSliderCard(
                    title = "Side Cover Tilt",
                    valueText = "${cfg.sideTiltDeg.roundToInt()}°",
                    value = cfg.sideTiltDeg,
                    range = 24f..74f,
                    tag = "coverflow_player_tilt_slider",
                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(sideTiltDeg = it)) },
                )
                StudioSliderCard(
                    title = "Reflection Intensity",
                    valueText = "${(cfg.reflectionAlpha * 100f).roundToInt()}%",
                    value = cfg.reflectionAlpha,
                    range = 0f..0.70f,
                    tag = "coverflow_player_reflection_slider",
                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(reflectionAlpha = it)) },
                )
                StudioSliderCard(
                    title = "Ambient Backdrop",
                    valueText = "${(cfg.ambientBackdropAlpha * 100f).roundToInt()}%",
                    value = cfg.ambientBackdropAlpha,
                    range = 0f..1f,
                    tag = "coverflow_player_ambient_slider",
                    onValueChange = { onUpdateCoverFlowPlayerConfig(cfg.copy(ambientBackdropAlpha = it)) },
                )
            }

            PlayerUiStyle.CASSETTE -> {
                val cfg = settings.cassettePlayerConfig
                TapeDeckAppearanceCard(
                    cfg = cfg,
                    onUpdate = { next ->
                        onUpdateCassettePlayerConfig(next)
                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                    },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Tune,
                    title = "Cassette Piano Keys",
                    checked = cfg.showWalkmanKeys,
                    tag = "cassette_walkman_keys_toggle",
                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(showWalkmanKeys = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Corner Micro-Screws",
                    checked = cfg.showMicroScrews,
                    tag = "cassette_micro_screws_toggle",
                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(showMicroScrews = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.GraphicEq,
                    title = "Dual LED VU Meter",
                    checked = cfg.showVuMeter,
                    tag = "cassette_vu_meter_toggle",
                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(showVuMeter = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Speed,
                    title = "Motor Backlash Kick",
                    checked = cfg.enableMotorBacklash,
                    tag = "cassette_motor_backlash_toggle",
                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(enableMotorBacklash = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.RestartAlt,
                    title = "Simulation Mode",
                    checked = cfg.simulationModeEnabled,
                    tag = "cassette_simulation_mode_toggle",
                    onToggle = { onUpdateCassettePlayerConfig(cfg.copy(simulationModeEnabled = it)) },
                )
                if (cfg.simulationModeEnabled) {
                    StudioSliderCard(
                        title = "Remembered Tape History",
                        valueText = "${cfg.simulationHistoryLimit} songs",
                        value = cfg.simulationHistoryLimit.toFloat(),
                        range = 1f..50f,
                        tag = "cassette_simulation_history_slider",
                        onValueChange = {
                            onUpdateCassettePlayerConfig(
                                cfg.copy(simulationHistoryLimit = it.roundToInt().coerceIn(1, 50)),
                            )
                        },
                    )
                    SettingsSwitchRow(
                        icon = Icons.Outlined.RestartAlt,
                        title = "Auto-Rewind Remembered Tapes",
                        checked = cfg.simulationAutoRewind,
                        tag = "cassette_simulation_auto_rewind_toggle",
                        onToggle = { onUpdateCassettePlayerConfig(cfg.copy(simulationAutoRewind = it)) },
                    )
                    if (cfg.simulationAutoRewind) {
                        SettingsSwitchRow(
                            icon = Icons.Filled.PlayArrow,
                            title = "Auto-Play After Rewind",
                            checked = cfg.simulationAutoPlayAfterRewind,
                            tag = "cassette_simulation_auto_play_toggle",
                            onToggle = {
                                onUpdateCassettePlayerConfig(
                                    cfg.copy(simulationAutoPlayAfterRewind = it),
                                )
                            },
                        )
                    }
                }
                StudioSliderCard(
                    title = "Center Artwork Opacity",
                    valueText = "${(cfg.windowArtOpacity * 100f).roundToInt()}%",
                    value = cfg.windowArtOpacity,
                    range = 0.10f..1.0f,
                    tag = "cassette_window_art_slider",
                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(windowArtOpacity = it)) },
                )
                StudioSliderCard(
                    title = "UI Size",
                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                    value = cfg.uiSize,
                    range = 0.50f..1.0f,
                    tag = "cassette_player_ui_size_slider",
                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(uiSize = it)) },
                )
                StudioSliderCard(
                    title = "UI Scale",
                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                    value = cfg.uiScale,
                    range = 0.70f..1.15f,
                    tag = "cassette_player_ui_scale_slider",
                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(uiScale = it)) },
                )
                StudioSliderCard(
                    title = "Reel Spin Speed",
                    valueText = String.format(Locale.US, "%.2fx", cfg.reelSpinSpeed),
                    value = cfg.reelSpinSpeed,
                    range = 0.55f..1.75f,
                    tag = "cassette_reel_speed_slider",
                    onValueChange = { onUpdateCassettePlayerConfig(cfg.copy(reelSpinSpeed = it)) },
                )
            }

            PlayerUiStyle.VINYL -> {
                val cfg = settings.vinylPlayerConfig
                VinylAppearanceCard(
                    cfg = cfg,
                    onUpdate = { next ->
                        onUpdateVinylPlayerConfig(next)
                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                    },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                    title = "Full-Disc Artwork",
                    checked = cfg.fullDiscArtwork,
                    tag = "vinyl_full_disc_artwork_toggle",
                    onToggle = { enabled ->
                        onUpdateVinylPlayerConfig(cfg.copy(
                            fullDiscArtwork = enabled,
                            recordFinish = if (enabled && cfg.recordFinish == VinylRecordFinish.TRANSLUCENT)
                                VinylRecordFinish.PLAIN else cfg.recordFinish,
                        ))
                    },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.TouchApp,
                    title = "Disable Tonearm Seekbar",
                    checked = cfg.disableTonearmSeekbar,
                    tag = "vinyl_disable_tonearm_seekbar_toggle",
                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(disableTonearmSeekbar = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Platter Strobe Rim Ticks",
                    checked = cfg.showStrobeTicks,
                    tag = "vinyl_strobe_ticks_toggle",
                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(showStrobeTicks = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Speed,
                    title = "Motor Backlash Kick",
                    checked = cfg.enableMotorBacklash,
                    tag = "vinyl_motor_backlash_toggle",
                    onToggle = { onUpdateVinylPlayerConfig(cfg.copy(enableMotorBacklash = it)) },
                )
                StudioSliderCard(
                    title = "Center Artwork Opacity",
                    valueText = "${(cfg.artworkOpacity * 100f).roundToInt()}%",
                    value = cfg.artworkOpacity,
                    range = 0.10f..1.0f,
                    tag = "vinyl_artwork_opacity_slider",
                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(artworkOpacity = it)) },
                )
                StudioSliderCard(
                    title = "Platter Speed",
                    valueText = String.format(Locale.US, "%.1f RPM", cfg.platterRpm),
                    value = cfg.platterRpm,
                    range = 33.3f..45.0f,
                    tag = "vinyl_rpm_slider",
                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(platterRpm = it)) },
                )
                StudioSliderCard(
                    title = "UI Size",
                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                    value = cfg.uiSize,
                    range = 0.50f..1.0f,
                    tag = "vinyl_player_ui_size_slider",
                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(uiSize = it)) },
                )
                StudioSliderCard(
                    title = "UI Scale",
                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                    value = cfg.uiScale,
                    range = 0.70f..1.15f,
                    tag = "vinyl_player_ui_scale_slider",
                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(uiScale = it)) },
                )
                StudioSliderCard(
                    title = "Groove Sheen Intensity",
                    valueText = "${(cfg.grooveSheenIntensity * 100f).roundToInt()}%",
                    value = cfg.grooveSheenIntensity,
                    range = 0f..1.6f,
                    tag = "vinyl_sheen_slider",
                    onValueChange = { onUpdateVinylPlayerConfig(cfg.copy(grooveSheenIntensity = it)) },
                )
            }

            PlayerUiStyle.CD_PLAYER -> {
                val cfg = settings.cdPlayerConfig
                SettingsSwitchRow(
                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                    title = "Full-Disc Artwork",
                    checked = cfg.fullDiscArtwork,
                    tag = "cd_full_disc_artwork_toggle",
                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(fullDiscArtwork = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Optical Laser Beam Glow",
                    checked = cfg.showLaserBeam,
                    tag = "cd_laser_beam_toggle",
                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(showLaserBeam = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Tune,
                    title = "Lid Keys",
                    checked = cfg.showDiscmanKeys,
                    tag = "cd_discman_keys_toggle",
                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(showDiscmanKeys = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Speed,
                    title = "Spindle Motor Coast",
                    checked = cfg.enableMotorBacklash,
                    tag = "cd_motor_backlash_toggle",
                    onToggle = { onUpdateCdPlayerConfig(cfg.copy(enableMotorBacklash = it)) },
                )
                StudioSliderCard(
                    title = "Center Artwork Opacity",
                    valueText = "${(cfg.artworkOpacity * 100f).roundToInt()}%",
                    value = cfg.artworkOpacity,
                    range = 0.10f..1.0f,
                    tag = "cd_artwork_opacity_slider",
                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(artworkOpacity = it)) },
                )
                StudioSliderCard(
                    title = "Holographic Sheen",
                    valueText = "${(cfg.rainbowSheenIntensity * 100f).roundToInt()}%",
                    value = cfg.rainbowSheenIntensity,
                    range = 0f..1.6f,
                    tag = "cd_rainbow_sheen_slider",
                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(rainbowSheenIntensity = it)) },
                )
                StudioSliderCard(
                    title = "UI Size",
                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                    value = cfg.uiSize,
                    range = 0.50f..1.0f,
                    tag = "cd_player_ui_size_slider",
                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(uiSize = it)) },
                )
                StudioSliderCard(
                    title = "UI Scale",
                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                    value = cfg.uiScale,
                    range = 0.70f..1.15f,
                    tag = "cd_player_ui_scale_slider",
                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(uiScale = it)) },
                )
                StudioSliderCard(
                    title = "Smoked Lid Tint",
                    valueText = "${(cfg.lidTintAlpha * 100f).roundToInt()}%",
                    value = cfg.lidTintAlpha,
                    range = 0.06f..0.55f,
                    tag = "cd_lid_tint_slider",
                    onValueChange = { onUpdateCdPlayerConfig(cfg.copy(lidTintAlpha = it)) },
                )
            }

            PlayerUiStyle.CD_TRAY -> {
                val cfg = settings.cdTrayPlayerConfig
                SettingsSwitchRow(
                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                    title = "Full-Disc Artwork",
                    checked = cfg.fullDiscArtwork,
                    tag = "cd_tray_full_disc_artwork_toggle",
                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(fullDiscArtwork = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Optical Laser Beam Glow",
                    checked = cfg.showLaserBeam,
                    tag = "cd_tray_laser_beam_toggle",
                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(showLaserBeam = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.TouchApp,
                    title = "Auto-Pan Camera on Eject",
                    checked = cfg.autoPanOnTrayOpen,
                    tag = "cd_tray_auto_pan_toggle",
                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(autoPanOnTrayOpen = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Tune,
                    title = "Front-Panel Deck Keys",
                    checked = cfg.showDeckKeys,
                    tag = "cd_tray_deck_keys_toggle",
                    onToggle = { onUpdateCdTrayPlayerConfig(cfg.copy(showDeckKeys = it)) },
                )
                StudioSliderCard(
                    title = "Center Artwork Opacity",
                    valueText = "${(cfg.artworkOpacity * 100f).roundToInt()}%",
                    value = cfg.artworkOpacity,
                    range = 0.10f..1.0f,
                    tag = "cd_tray_artwork_opacity_slider",
                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(artworkOpacity = it)) },
                )
                StudioSliderCard(
                    title = "Holographic Sheen",
                    valueText = "${(cfg.rainbowSheenIntensity * 100f).roundToInt()}%",
                    value = cfg.rainbowSheenIntensity,
                    range = 0f..1.6f,
                    tag = "cd_tray_rainbow_sheen_slider",
                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(rainbowSheenIntensity = it)) },
                )
                StudioSliderCard(
                    title = "UI Size",
                    valueText = "${(cfg.uiSize * 100f).roundToInt()}%",
                    value = cfg.uiSize,
                    range = 0.50f..1.0f,
                    tag = "cd_tray_ui_size_slider",
                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(uiSize = it)) },
                )
                StudioSliderCard(
                    title = "UI Scale",
                    valueText = "${(cfg.uiScale * 100f).roundToInt()}%",
                    value = cfg.uiScale,
                    range = 0.70f..1.15f,
                    tag = "cd_tray_ui_scale_slider",
                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(uiScale = it)) },
                )
                StudioSliderCard(
                    title = "Smoked Glass Tint",
                    valueText = "${(cfg.glassTintAlpha * 100f).roundToInt()}%",
                    value = cfg.glassTintAlpha,
                    range = 0.06f..0.50f,
                    tag = "cd_tray_glass_tint_slider",
                    onValueChange = { onUpdateCdTrayPlayerConfig(cfg.copy(glassTintAlpha = it)) },
                )
            }

            PlayerUiStyle.DAZU_OSU -> {
                val cfg = settings.dazuVisualizerConfig
                val importCtx = androidx.compose.ui.platform.LocalContext.current
                val beatmapPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        runCatching {
                            val name = uri.lastPathSegment.orEmpty().lowercase()
                            importCtx.contentResolver.openInputStream(uri)?.use { stream ->
                                if (name.endsWith(".osz")) {
                                    val pkg = app.dazzit.player.core.OsuBeatmapImporter.parseOszPackage(stream)
                                    app.dazzit.player.core.ImportedOsuStore.savePackage(importCtx, pkg)
                                    val first = pkg.maps.firstOrNull()
                                    val sbSuffix = if (pkg.storyboardTexts.isNotEmpty()) {
                                        " + storyboard (${pkg.assets.size} asset(s))"
                                    } else ""
                                    val msg = if (first != null) {
                                        "Saved ${pkg.maps.size} map(s) for dazu!: ${first.title} (${first.objects.size} objects)$sbSuffix"
                                    } else "No beatmaps found in archive"
                                    android.widget.Toast.makeText(importCtx, msg, android.widget.Toast.LENGTH_LONG).show()
                                } else {
                                    val text = stream.bufferedReader(Charsets.UTF_8).readText()
                                    val map = app.dazzit.player.core.OsuBeatmapImporter.parseOsuText(text)
                                    app.dazzit.player.core.ImportedOsuStore.save(importCtx, map)
                                    android.widget.Toast.makeText(
                                        importCtx,
                                        "Saved for dazu!: ${map.title} [${map.version}] (${map.objects.size} objects)",
                                        android.widget.Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                        }.onFailure { err ->
                            android.widget.Toast.makeText(
                                importCtx,
                                "Import failed: ${err.message}",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = { beatmapPicker.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dazu_import_beatmap_button"),
                ) {
                    Text("Import beatmap")
                }
                SettingsSwitchRow(
                    icon = Icons.Outlined.TouchApp,
                    title = "Playable dazu! (Tap Circles)",
                    checked = cfg.interactiveMode,
                    tag = "dazu_interactive_mode_toggle",
                    onToggle = {
                        onUpdateDazuVisualizerConfig(
                            cfg.copy(interactiveMode = it),
                        )
                    },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.FavoriteBorder,
                    title = "Health Drain (HP)",
                    checked = cfg.hpDrainEnabled,
                    tag = "dazu_hp_drain_toggle",
                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(hpDrainEnabled = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.FavoriteBorder,
                    title = "Fail on 0% HP (Visual)",
                    checked = cfg.failEnabled,
                    tag = "dazu_fail_enabled_toggle",
                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(failEnabled = it)) },
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Game Sounds",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    app.dazzit.player.ui.hig.HigSegmentedControl(
                        options = app.dazzit.player.data.DazuFeedbackSoundMode.entries.map { it.label },
                        selectedIndex = app.dazzit.player.data.DazuFeedbackSoundMode.entries.indexOf(cfg.soundMode).coerceAtLeast(0),
                        onSelect = { idx ->
                            val next = app.dazzit.player.data.DazuFeedbackSoundMode.entries.getOrNull(idx) ?: return@HigSegmentedControl
                            onUpdateDazuVisualizerConfig(
                                cfg.copy(
                                    soundMode = next,
                                    hitSoundsEnabled = next == app.dazzit.player.data.DazuFeedbackSoundMode.BOTH ||
                                        next == app.dazzit.player.data.DazuFeedbackSoundMode.HIT_ONLY,
                                ),
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dazu_game_sounds_segmented"),
                    )
                }
                StudioSliderCard(
                    title = "Game Sounds Volume",
                    valueText = "${(cfg.hitSoundVolume * 100f).roundToInt()}%",
                    value = cfg.hitSoundVolume,
                    range = 0f..1f,
                    tag = "dazu_hit_sound_volume_slider",
                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(hitSoundVolume = it)) },
                )
                StudioSegmentedChoiceRow(
                    title = "Skin",
                    options = app.dazzit.player.data.DazuSkin.entries.map { it.title },
                    selectedIndex = cfg.skin.ordinal,
                    tagPrefix = "dazu_skin",
                    onSelect = { idx ->
                        onUpdateDazuVisualizerConfig(
                            cfg.copy(skin = app.dazzit.player.data.DazuSkin.entries[idx]),
                        )
                    },
                )
                StudioSegmentedChoiceRow(
                    title = "Difficulty",
                    options = app.dazzit.player.data.DazuDifficultyTier.entries.map { it.title },
                    selectedIndex = cfg.difficultyTier.ordinal,
                    tagPrefix = "dazu_diff",
                    onSelect = { idx ->
                        onUpdateDazuVisualizerConfig(
                            cfg.copy(difficultyTier = app.dazzit.player.data.DazuDifficultyTier.entries[idx]),
                        )
                    },
                )
                StudioSegmentedChoiceRow(
                    title = "Auto-Cursor Skill",
                    options = app.dazzit.player.data.DazuProficiencyPreset.entries.map { it.shortLabel },
                    selectedIndex = cfg.proficiencyPreset.ordinal,
                    tagPrefix = "dazu_skill",
                    onSelect = { idx ->
                        onUpdateDazuVisualizerConfig(
                            cfg.copy(proficiencyPreset = app.dazzit.player.data.DazuProficiencyPreset.entries[idx]),
                        )
                    },
                )
                VisualizerBlurControlsCard(
                    title = "dazu!",
                    autoBlurOnSongStart = cfg.autoBlurOnSongStart,
                    blurStrengthDp = cfg.blurStrengthDp,
                    blurEffect = cfg.blurEffect,
                    dimAlpha = cfg.backgroundDimAlpha,
                    tagPrefix = "dazu",
                    onAutoBlurChange = { onUpdateDazuVisualizerConfig(cfg.copy(autoBlurOnSongStart = it)) },
                    onBlurStrengthChange = { onUpdateDazuVisualizerConfig(cfg.copy(blurStrengthDp = it)) },
                    onBlurEffectChange = { onUpdateDazuVisualizerConfig(cfg.copy(blurEffect = it)) },
                    onDimAlphaChange = { onUpdateDazuVisualizerConfig(cfg.copy(backgroundDimAlpha = it)) },
                )
                StudioSliderCard(
                    title = "Approach Speed (AR)",
                    valueText = String.format(Locale.US, "%.2fx", cfg.approachSpeed),
                    value = cfg.approachSpeed,
                    range = 0.6f..1.6f,
                    tag = "dazu_approach_speed_slider",
                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(approachSpeed = it)) },
                )
                StudioSliderCard(
                    title = "Circle Size",
                    valueText = "${(cfg.circleScale * 100f).roundToInt()}%",
                    value = cfg.circleScale,
                    range = 0.7f..1.35f,
                    tag = "dazu_circle_size_slider",
                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(circleScale = it)) },
                )
                StudioSliderCard(
                    title = "Note Density",
                    valueText = "${(cfg.beatDensity * 100f).roundToInt()}%",
                    value = cfg.beatDensity,
                    range = 0.4f..1.5f,
                    tag = "dazu_density_slider",
                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(beatDensity = it)) },
                )
                StudioSliderCard(
                    title = "Visual offset",
                    valueText = "${if (cfg.visualOffsetMs > 0) "+" else ""}${cfg.visualOffsetMs} ms",
                    value = cfg.visualOffsetMs.toFloat(),
                    range = -150f..150f,
                    tag = "dazu_visual_offset_slider",
                    onValueChange = { onUpdateDazuVisualizerConfig(cfg.copy(visualOffsetMs = it.roundToInt())) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Show Auto-Cursor Trail",
                    checked = cfg.showCursorTrail,
                    tag = "dazu_cursor_trail_toggle",
                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(showCursorTrail = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.GraphicEq,
                    title = "Combo & Accuracy HUD",
                    checked = cfg.showComboHud,
                    tag = "dazu_combo_hud_toggle",
                    onToggle = { onUpdateDazuVisualizerConfig(cfg.copy(showComboHud = it)) },
                )
            }

            PlayerUiStyle.DAZHU_GD -> {
                val cfg = settings.dazhuVisualizerConfig
                SettingsSwitchRow(
                    icon = Icons.Outlined.TouchApp,
                    title = "Play by tapping",
                    checked = cfg.interactiveMode,
                    tag = "dazhu_interactive_mode_toggle",
                    onToggle = { onUpdateDazhuVisualizerConfig(cfg.copy(interactiveMode = it)) },
                )
                VisualizerBlurControlsCard(
                    title = "dazhu",
                    autoBlurOnSongStart = cfg.autoBlurOnSongStart,
                    blurStrengthDp = cfg.blurStrengthDp,
                    blurEffect = cfg.blurEffect,
                    dimAlpha = cfg.backgroundDimAlpha,
                    tagPrefix = "dazhu",
                    onAutoBlurChange = { onUpdateDazhuVisualizerConfig(cfg.copy(autoBlurOnSongStart = it)) },
                    onBlurStrengthChange = { onUpdateDazhuVisualizerConfig(cfg.copy(blurStrengthDp = it)) },
                    onBlurEffectChange = { onUpdateDazhuVisualizerConfig(cfg.copy(blurEffect = it)) },
                    onDimAlphaChange = { onUpdateDazhuVisualizerConfig(cfg.copy(backgroundDimAlpha = it)) },
                )
                StudioSliderCard(
                    title = "Scroll Speed",
                    valueText = String.format(Locale.US, "%.2fx", cfg.scrollSpeed),
                    value = cfg.scrollSpeed,
                    range = 0.65f..1.65f,
                    tag = "dazhu_scroll_speed_slider",
                    onValueChange = { onUpdateDazhuVisualizerConfig(cfg.copy(scrollSpeed = it)) },
                )
                StudioSliderCard(
                    title = "Obstacle Intensity",
                    valueText = "${(cfg.obstacleDensity * 100f).roundToInt()}%",
                    value = cfg.obstacleDensity,
                    range = 0.4f..1.5f,
                    tag = "dazhu_obstacle_density_slider",
                    onValueChange = { onUpdateDazhuVisualizerConfig(cfg.copy(obstacleDensity = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Beat-Synced Ground & Grid Pulse",
                    checked = cfg.showGroundPulse,
                    tag = "dazhu_ground_pulse_toggle",
                    onToggle = { onUpdateDazhuVisualizerConfig(cfg.copy(showGroundPulse = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Layers,
                    title = "Mode portals",
                    checked = cfg.enableModePortals,
                    tag = "dazhu_mode_portals_toggle",
                    onToggle = { onUpdateDazhuVisualizerConfig(cfg.copy(enableModePortals = it)) },
                )
                val dazhuCtx = androidx.compose.ui.platform.LocalContext.current
                val dazhuCoursePicker = androidx.activity.compose.rememberLauncherForActivityResult(
                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        runCatching {
                            dazhuCtx.contentResolver.openInputStream(uri)?.use { stream ->
                                val text = stream.bufferedReader(Charsets.UTF_8).readText()
                                val title = uiState.activeTrack?.title ?: "default"
                                val artist = uiState.activeTrack?.artist ?: ""
                                val count = app.dazzit.player.core.DazhuCourseImporter.saveForTrack(dazhuCtx, title, artist, text)
                                val msg = if (count > 0) {
                                    "Saved $count dazhu elements for $title"
                                } else "No valid dazhu elements found (.json or .csv)"
                                android.widget.Toast.makeText(dazhuCtx, msg, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }.onFailure { err ->
                            android.widget.Toast.makeText(
                                dazhuCtx,
                                "Course import failed: ${err.message}",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
                app.dazzit.player.ui.hig.HigButton(
                    text = "Import dazhu course",
                    onClick = { dazhuCoursePicker.launch(arrayOf("*/*")) },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.fillMaxWidth().testTag("dazhu_import_course_button"),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Export dazhu Course (.json)",
                    onClick = {
                        val title = uiState.activeTrack?.title ?: "default"
                        val artist = uiState.activeTrack?.artist ?: ""
                        val payload = """{"title":"$title","artist":"$artist","elements":[]}"""
                        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(android.content.Intent.EXTRA_SUBJECT, "dazhu course: $title")
                            putExtra(android.content.Intent.EXTRA_TEXT, payload)
                        }
                        dazhuCtx.startActivity(android.content.Intent.createChooser(intent, "Export dazhu Course"))
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.fillMaxWidth().testTag("dazhu_export_course_button"),
                )
            }

            PlayerUiStyle.APPLE_MUSIC -> {
                val cfg = settings.appleMusicPlayerConfig
                val artworkStyles = app.dazzit.player.data.DazzleArtworkStyle.entries
                StudioSegmentedChoiceRow(
                    title = "Artwork",
                    options = artworkStyles.map { it.title },
                    selectedIndex = cfg.artworkStyle.ordinal,
                    tagPrefix = "dazzle_artwork",
                    onSelect = { onUpdateAppleMusicPlayerConfig(cfg.copy(artworkStyle = artworkStyles[it])) },
                )
                if (cfg.artworkStyle == app.dazzit.player.data.DazzleArtworkStyle.FLOW) {
                StudioSliderCard(
                    title = "Progressive Blur Dissolve",
                    valueText = "${(cfg.blurDissolveHeightFraction * 100f).roundToInt()}%",
                    value = cfg.blurDissolveHeightFraction,
                    range = 0.14f..0.45f,
                    tag = "apple_music_blur_slider",
                    onValueChange = { onUpdateAppleMusicPlayerConfig(cfg.copy(blurDissolveHeightFraction = it)) },
                )
                StudioSliderCard(
                    title = "Top Artwork Height Ratio",
                    valueText = "${(cfg.artworkTopFraction * 100f).roundToInt()}%",
                    value = cfg.artworkTopFraction,
                    range = 0.42f..0.68f,
                    tag = "apple_music_artwork_height_slider",
                    onValueChange = { onUpdateAppleMusicPlayerConfig(cfg.copy(artworkTopFraction = it)) },
                )
                }
                SettingsSwitchRow(
                    icon = Icons.Outlined.VolumeUp,
                    title = "Volume Bar",
                    checked = cfg.showQuickVolumeSlider,
                    tag = "apple_music_volume_toggle",
                    onToggle = { onUpdateAppleMusicPlayerConfig(cfg.copy(showQuickVolumeSlider = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Show Lossless Badge",
                    checked = cfg.showLosslessBadge,
                    tag = "apple_music_lossless_badge_toggle",
                    onToggle = { onUpdateAppleMusicPlayerConfig(cfg.copy(showLosslessBadge = it)) },
                )
                LiveBackdropSelectorRow(
                    selected = settings.playerBackdropStyle,
                    onSelect = { style ->
                        onSetPlayerBackdropStyle(style)
                        emitPlayerSfx(PlayerUiSfx.UI_TICK)
                    },
                )
            }
        }
    }
}
