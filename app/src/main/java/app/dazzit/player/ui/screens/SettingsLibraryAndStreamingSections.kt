package app.dazzit.player.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.data.formatRescanInterval
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.canPlayOffline
import androidx.compose.foundation.lazy.LazyListScope

internal fun LazyListScope.settingsStreamingSection(
    uiState: DazzitUiState,
    settings: app.dazzit.player.data.UserSettings,
    expandedSubmenuId: String?,
    onToggleSubmenu: (String) -> Unit,
    onSetStreamQualityWifi: (app.dazzit.player.data.StreamQuality) -> Unit,
    onSetStreamQualityCellular: (app.dazzit.player.data.StreamQuality) -> Unit,
    onSetMergeListeningStats: (Boolean) -> Unit,
    onEditRecentLimit: (RecentLimitKind) -> Unit,
    onOpenSpotifyLogin: () -> Unit,
    onOpenModuleDetails: (String) -> Unit,
) {
    item(key = "g_stream") {
        SettingsGroup("Playback") {
            SettingsSubmenuGroupCard(
                title = "Streaming quality",
                valueBadge = "${settings.streamQualityWifi.label}, ${settings.streamQualityCellular.label}",
                icon = Icons.Outlined.GraphicEq,
                expanded = expandedSubmenuId == "stream_quality",
                tag = "settings_group_stream_quality",
                onClick = { onToggleSubmenu("stream_quality") },
            ) {
                StreamQualitySettings(settings, onSetStreamQualityWifi, onSetStreamQualityCellular)
            }
            SettingsSubmenuGroupCard(
                groupRows = true,
                title = "Listening Stats",
                valueBadge = if (settings.mergeListeningStats) "Merged" else "Local",
                icon = Icons.AutoMirrored.Outlined.CompareArrows,
                expanded = expandedSubmenuId == "stream_stats",
                tag = "settings_group_stream_stats",
                onClick = { onToggleSubmenu("stream_stats") },
            ) {
                SettingsSwitchRow(
                    icon = Icons.AutoMirrored.Outlined.CompareArrows,
                    title = "Merge Stats",
                    checked = settings.mergeListeningStats,
                    tag = "settings_merge_stats_toggle",
                    onToggle = onSetMergeListeningStats,
                )
                SettingsNavRow(
                    icon = Icons.Outlined.Schedule,
                    title = "Recently Added Limit",
                    value = "${settings.streamingRecentlyAddedLimit} tracks",
                    onClick = { onEditRecentLimit(RecentLimitKind.STREAMING) },
                    tag = "settings_streaming_recently_added_limit",
                )
            }
        }
    }
    item(key = "streaming_services") {
        StreamingSettings(
            options = uiState.streaming,
            report = uiState.opusReport,
            onOpenSpotifyLogin = onOpenSpotifyLogin,
            onOpenModuleDetails = onOpenModuleDetails,
        )
    }
    item(key = "grp_secure_dns") {
        SecureDnsSettings(vm = playerModel())
    }
}

internal fun DazzitUiState.indexedDeviceTrackCount(): Int = queue.count { track ->
    !track.isReferenceTone && track.videoId == null && track.canPlayOffline() &&
        !track.id.startsWith("yt:") && !track.id.startsWith("sp_") &&
        !track.id.startsWith("byos:") && !app.dazzit.player.stream.isCatalogOnlyTrackId(track.id)
}

internal fun LazyListScope.settingsLibraryUiSection(
    onScanMetadataConflicts: () -> Unit,
    onOpenConflictsSheet: () -> Unit,
    onScanPotentialDuplicates: () -> Unit,
    onOpenDuplicatesSheet: () -> Unit,
    onOpenBatchEnrichSheet: () -> Unit,
    uiState: DazzitUiState,
    settings: app.dazzit.player.data.UserSettings,
    expandedSubmenuId: String?,
    onToggleSubmenu: (String) -> Unit,
    onOpenLibraryUiStudio: () -> Unit,
    onEditRescanInterval: () -> Unit,
    onOpenIndexingScanSheet: () -> Unit,
    onSetOnlineMetadataAndArtEnabled: (Boolean) -> Unit,
    onEditRecentLimit: (RecentLimitKind) -> Unit,
    onSetUiSoundsEnabled: (Boolean) -> Unit,
    onSetLibraryUiSoundChannel: (UiSoundOutputChannel) -> Unit,
    onSetUiSoundPreset: (UiSoundPreset) -> Unit,
    onPickCustomUiSound: () -> Unit,
    onSetUiSoundVolume: (Float) -> Unit,
    onSetMuteUiSoundsWhilePlaying: (Boolean) -> Unit,
) {
    item(key = "g_library") {
        SettingsGroup(null) {
            SettingsNavRow(
                icon = Icons.Outlined.Tune,
                title = "Library UI Studio",
                value = settings.libraryTheme.title,
                onClick = onOpenLibraryUiStudio,
                tag = "settings_open_library_ui_studio",
            )
            run {
                val realCount = uiState.indexedDeviceTrackCount()
                SettingsSubmenuGroupCard(
                    groupRows = true,
                    title = "Library Indexing",
                    valueBadge = "$realCount tracks",
                    icon = Icons.Outlined.ManageSearch,
                    expanded = expandedSubmenuId == "indexing",
                    tag = "settings_group_indexing",
                    onClick = { onToggleSubmenu("indexing") },
                ) {
                    SettingsNavRow(
                        icon = Icons.Outlined.Schedule,
                        title = "Auto-Rescan",
                        value = formatRescanInterval(
                            settings.rescanIntervalValue,
                            settings.rescanIntervalUnit,
                        ),
                        onClick = { onEditRescanInterval() },
                        tag = "settings_rescan_interval",
                    )
                    SettingsNavRow(
                        icon = Icons.Outlined.ManageSearch,
                        title = "Add & Scan",
                        value = if (uiState.isScanningLibrary) "Scanning..." else "$realCount tracks",
                        onClick = { onOpenIndexingScanSheet() },
                        tag = "settings_rescan_now",
                    )
                    SettingsSwitchRow(
                        icon = Icons.Outlined.AutoAwesome,
                        title = "Auto Online Art & Tags",
                        checked = settings.onlineMetadataAndArtEnabled,
                        tag = "settings_online_metadata_art_toggle",
                        onToggle = onSetOnlineMetadataAndArtEnabled,
                    )
                    SettingsNavRow(
                        icon = Icons.Outlined.Schedule,
                        title = "Recently Added Limit",
                        value = "${settings.localRecentlyAddedLimit} tracks",
                        onClick = { onEditRecentLimit(RecentLimitKind.LOCAL) },
                        tag = "settings_local_recently_added_limit",
                    )
                }
            }
            run {
                var open by rememberSaveable { mutableStateOf(false) }
                SettingsNavRow(
                    icon = Icons.Outlined.HealthAndSafety,
                    title = "Library health",
                    value = "Copies, covers, tags",
                    onClick = { open = true },
                    tag = "settings_open_library_health",
                )
                if (open) LibraryHealthSheet(playerModel(), actions = {
                    LibraryReviewActions(
                        uiState, onScanMetadataConflicts, { open = false; onOpenConflictsSheet() },
                        onScanPotentialDuplicates, { open = false; onOpenDuplicatesSheet() },
                        { open = false; onOpenBatchEnrichSheet() },
                    )
                }) { open = false }
            }
            SettingsSubmenuGroupCard(
                groupRows = true,
                title = "Library UI Sounds",
                valueBadge = if (settings.libraryUiSoundsEnabled) {
                    "${settings.uiSoundPreset.title}, ${settings.libraryUiSoundChannel.badge}"
                } else {
                    "Off"
                },
                icon = Icons.Outlined.VolumeUp,
                expanded = expandedSubmenuId == "ui_sounds",
                tag = "settings_group_ui_sounds",
                onClick = { onToggleSubmenu("ui_sounds") },
            ) {
                SettingsSwitchRow(
                    icon = Icons.Outlined.VolumeUp,
                    title = "Library UI Sounds",
                    checked = settings.libraryUiSoundsEnabled,
                    tag = "settings_ui_sounds_toggle",
                    onToggle = onSetUiSoundsEnabled,
                )
                UiSoundOutputChannelRow(
                    title = "Library Sound Output",
                    selected = settings.libraryUiSoundChannel,
                    tagPrefix = "settings_library_ui_sound_channel",
                    onSelect = onSetLibraryUiSoundChannel,
                )
                UiSoundPreset.entries.forEach { preset ->
                    val badgeText = if (preset == UiSoundPreset.CUSTOM) {
                        settings.customUiSoundName
                    } else {
                        null
                    }
                    SelectableOptionCard(
                        icon = if (preset == UiSoundPreset.CUSTOM) {
                            Icons.Outlined.AudioFile
                        } else {
                            Icons.Outlined.VolumeUp
                        },
                        title = preset.title,
                        badge = badgeText,
                        selected = settings.uiSoundPreset == preset,
                        tag = "settings_ui_sound_${preset.name.lowercase()}",
                        onClick = { onSetUiSoundPreset(preset) },
                    )
                }
                SettingsNavRow(
                    icon = Icons.Outlined.FolderOpen,
                    title = "Custom Sound",
                    value = settings.customUiSoundName ?: "Pick audio",
                    onClick = onPickCustomUiSound,
                    tag = "settings_ui_sound_import",
                )
                UiSoundVolumeSliderCard(
                    enabled = settings.libraryUiSoundsEnabled || settings.interfaceSoundsEnabled,
                    volume = settings.uiSoundVolume,
                    onVolumeChange = onSetUiSoundVolume,
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.VolumeOff,
                    title = "Mute while music plays",
                    checked = settings.muteUiSoundsWhilePlaying,
                    tag = "settings_ui_sounds_mute_playing",
                    onToggle = onSetMuteUiSoundsWhilePlaying,
                )
            }
        }
    }
    item(key = "content_and_background") {
        AiMusicFilterSettings()
    }
}
