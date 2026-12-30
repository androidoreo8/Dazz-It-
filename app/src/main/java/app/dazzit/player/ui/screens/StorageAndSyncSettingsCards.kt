package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.StorageVisibilityMode
import app.dazzit.player.hardware.StreamDownloadManager
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.theme.MonoSmStyle

/**
 * Settings card showing exactly where cached streams and downloaded tracks are stored,
 * whether they are hidden in App Data or shown in public Storage, optional custom SAF folders,
 * and individual download bundling defaults (Album Art, Metadata Tags, Lyrics).
 */
@Composable
internal fun StorageAndDownloadsSettingsCard(
    vm: DazzitViewModel,
    options: StreamSettings,
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val summary = uiState.storageSummary

    LaunchedEffect(Unit) {
        vm.refreshStorageSummary()
    }

    val pickDownloadFolder = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) vm.setCustomDownloadFolderUri(uri)
    }

    val pickCacheFolder = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) vm.setCustomCacheFolderUri(uri)
    }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_storage_downloads_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.SdStorage,
                    contentDescription = "Storage and Downloads",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Storage & Downloads",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = "Where cached streams & high-quality downloads live",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Live paths & sizes for Cached Songs and Downloaded Songs
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        0.75.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        RoundedCornerShape(12.dp),
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StoragePathRow(
                    label = "Cached Songs",
                    pathText = summary?.cacheDisplayPath ?: "App Data (Hidden) · internal/cache/songs",
                    statText = summary?.let {
                        "${it.cacheItemCount} · ${StreamDownloadManager.formatByteSize(it.cacheBytes)}"
                    } ?: "—",
                    testTag = "settings_cache_location_value",
                )
                HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                StoragePathRow(
                    label = "Downloaded Songs",
                    pathText = summary?.downloadDisplayPath ?: "App Data (Hidden) · internal/downloads",
                    statText = summary?.let {
                        "${it.downloadItemCount} · ${StreamDownloadManager.formatByteSize(it.downloadBytes)}"
                    } ?: "—",
                    testTag = "settings_download_location_value",
                )
                HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                StoragePathRow(
                    label = "Cover Cache",
                    pathText = "App Data (Hidden) · internal/cache/artwork_cache",
                    statText = summary?.let { StreamDownloadManager.formatByteSize(it.coverCacheBytes) } ?: "—",
                    testTag = "settings_cover_cache_value",
                )
                StoragePathRow(
                    label = "Online Covers",
                    pathText = "App Data (Hidden) · internal/cache/artwork_auto_online",
                    statText = summary?.let { StreamDownloadManager.formatByteSize(it.onlineCoverCacheBytes) } ?: "—",
                    testTag = "settings_online_cover_cache_value",
                )
                StoragePathRow(
                    label = "Lyrics Cache",
                    pathText = "App Data (Hidden) · internal/cache/lyrics_cache",
                    statText = summary?.let { StreamDownloadManager.formatByteSize(it.lyricsCacheBytes) } ?: "—",
                    testTag = "settings_lyrics_cache_value",
                )
                if ((summary?.artworkVideoCacheBytes ?: 0L) > 0L) {
                    StoragePathRow(
                        label = "Moving Artwork",
                        pathText = "App Data (Hidden) · internal/cache/artwork_video",
                        statText = StreamDownloadManager.formatByteSize(summary?.artworkVideoCacheBytes ?: 0L),
                        testTag = "settings_artwork_video_cache_value",
                    )
                }
            }

            // Visibility mode selector: Hidden (App Data) vs. Shown in Storage
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Storage Visibility",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StorageVisibilityMode.entries.forEach { mode ->
                        val selected = settings.storageVisibilityMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { vm.setStorageVisibilityMode(mode) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (mode == StorageVisibilityMode.HIDDEN_APP_DATA) {
                                        Icons.Outlined.Lock
                                    } else {
                                        Icons.Outlined.Public
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(mode.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_storage_visibility_${mode.name.lowercase()}"),
                        )
                    }
                }
                Text(
                    text = settings.storageVisibilityMode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Optional custom SAF folder pickers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { pickDownloadFolder.launch(null) },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("settings_pick_download_folder_btn"),
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Download Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { pickCacheFolder.launch(null) },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("settings_pick_cache_folder_btn"),
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cache Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!settings.customDownloadFolderUri.isNullOrBlank() || !settings.customCacheFolderUri.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        vm.setCustomDownloadFolderUri(null)
                        vm.setCustomCacheFolderUri(null)
                    },
                    modifier = Modifier.testTag("settings_reset_storage_folders_btn"),
                ) {
                    Text("Reset Custom Folders to Default")
                }
            }

            HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Individual Download Bundle Toggles (all default ON)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (settings.preferCdQuality) "Downloads (CD Quality)" else "Downloads (Max Quality)",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = "Uses your web modules and YouTube Music",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DownloadBundleToggleRow(
                    icon = Icons.Outlined.Image,
                    title = "Include Album Art",
                    subtitle = "Embed & save high-res cover artwork",
                    checked = settings.downloadIncludeArt,
                    tag = "settings_dl_include_art_toggle",
                    onCheckedChange = vm::setDownloadIncludeArt,
                )
                DownloadBundleToggleRow(
                    icon = Icons.Outlined.Tag,
                    title = "Include Metadata Tags",
                    subtitle = "Write title, artist & album container tags",
                    checked = settings.downloadIncludeMetadata,
                    tag = "settings_dl_include_metadata_toggle",
                    onCheckedChange = vm::setDownloadIncludeMetadata,
                )
                DownloadBundleToggleRow(
                    icon = Icons.Outlined.Lyrics,
                    title = "Include Lyrics",
                    subtitle = "Fetch & bundle synced .lrc lyrics with track",
                    checked = settings.downloadIncludeLyrics,
                    tag = "settings_dl_include_lyrics_toggle",
                    onCheckedChange = vm::setDownloadIncludeLyrics,
                )
                DownloadBundleToggleRow(
                    icon = Icons.Outlined.FolderOpen,
                    title = "Album & Playlist Folders",
                    subtitle = if (settings.storageVisibilityMode == app.dazzit.player.data.StorageVisibilityMode.PUBLIC_STORAGE) {
                        "Adds a playlist file other players can open"
                    } else {
                        "Works when downloads are shown in storage"
                    },
                    checked = settings.downloadFolders,
                    tag = "settings_dl_folders_toggle",
                    onCheckedChange = vm::setDownloadFolders,
                )
                DownloadBundleToggleRow(
                    icon = Icons.Outlined.Album,
                    title = "Prefer CD Quality",
                    subtitle = "Picks CD over Hi-Res to save data and space",
                    checked = settings.preferCdQuality,
                    tag = "settings_dl_prefer_cd_toggle",
                    onCheckedChange = vm::setPreferCdQuality,
                )
            }

            HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Cache limit (slider to ∞ + custom MB input) & clear cache
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val maxSliderMb = 10_240f
                val unlimitedNotch = 10_500f
                val sliderValue = if (options.isUnlimitedCache()) {
                    unlimitedNotch
                } else {
                    options.limitMb.toFloat().coerceIn(50f, maxSliderMb)
                }
                val customInputState = androidx.compose.runtime.remember(options.limitMb) {
                    androidx.compose.runtime.mutableStateOf(if (options.isUnlimitedCache()) "" else options.limitMb.toString())
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Stream Cache Limit", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = options.formattedCacheLimit(),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("stream_cache_limit_label"),
                    )
                }
                HigSlider(
                    value = sliderValue,
                    onValueChange = { raw ->
                        val nextMb = if (raw >= unlimitedNotch - 120f) {
                            app.dazzit.player.stream.UNLIMITED_STREAM_CACHE_MB
                        } else {
                            (raw / 50f).toInt().coerceAtLeast(1) * 50
                        }
                        vm.streamOptions(options.copy(limitMb = nextMb))
                    },
                    valueRange = 50f..unlimitedNotch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stream_cache_limit_slider"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = customInputState.value,
                        onValueChange = { text: String ->
                            val digits = text.filter { ch -> ch.isDigit() }.take(7)
                            customInputState.value = digits
                            val parsed = digits.toIntOrNull()
                            if (parsed != null && parsed >= 10) {
                                vm.streamOptions(options.copy(limitMb = parsed))
                            }
                        },
                        label = { Text("Custom (MB)") },
                        singleLine = true,
                        placeholder = { Text("e.g. 500") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stream_cache_custom_mb_input"),
                    )
                    FilterChip(
                        selected = options.isUnlimitedCache(),
                        onClick = {
                            vm.streamOptions(options.copy(limitMb = app.dazzit.player.stream.UNLIMITED_STREAM_CACHE_MB))
                        },
                        label = { Text("∞") },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("stream_cache_unlimited_chip"),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = vm::clearStreamCacheStorage,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("settings_clear_stream_cache_btn"),
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Cached Streams")
                    }
                }
            }
        }
    }
}

@Composable
private fun StoragePathRow(
    label: String,
    pathText: String,
    statText: String,
    testTag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = statText,
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = pathText,
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.searchTarget(testTag).testTag(testTag),
        )
    }
}

@Composable
private fun DownloadBundleToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        app.dazzit.player.ui.hig.HigSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.searchTarget(tag).testTag(tag),
        )
    }
}

/**
 * Two-way YouTube Music Playlist Sync & Auto-Sync card (default OFF).
 */
@Composable
internal fun YoutubeMusicPlaylistSyncCard(
    vm: DazzitViewModel,
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val isSignedIn = vm.musicLogin.isSignedIn
    val isSyncing = uiState.isSyncingYoutubePlaylists

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_ytm_playlist_sync_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = "YouTube Music Playlist Sync",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "YouTube Music Playlist Sync",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = if (isSignedIn) {
                            "Signed in as ${vm.musicLogin.accountName ?: "YouTube Music"}"
                        } else {
                            "Sign in on Home to sync playlists"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            text = if (settings.youtubeMusicAutoSyncPlaylists) "Auto" else "Manual",
                            style = MonoSmStyle,
                        )
                    },
                )
            }

            if (isSyncing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Syncing YouTube Music playlists…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            uiState.lastYoutubeSyncSummary?.let { summary ->
                Text(
                    text = summary,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("ytm_sync_last_summary"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { vm.syncYoutubeMusicPlaylists(silent = false) },
                    enabled = isSignedIn && !isSyncing,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("ytm_import_playlists_button"),
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { vm.exportPlaylistsToYoutubeMusic(silent = false) },
                    enabled = isSignedIn && !isSyncing,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("ytm_export_playlists_button"),
                ) {
                    Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export", maxLines = 1)
                }
            }

            HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Sync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Sync Playlists (Import & Export)",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Sync YouTube Music playlists on launch",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.youtubeMusicAutoSyncPlaylists,
                    onCheckedChange = vm::setYoutubeMusicAutoSyncPlaylists,
                    modifier = Modifier.testTag("ytm_auto_sync_toggle"),
                )
            }
        }
    }
}

@Composable
internal fun SpotifyPlaylistSyncCard(
    vm: DazzitViewModel,
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val isSignedIn = vm.spotify.isSignedIn
    val isSyncing = vm.spotify.isSyncing

    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("spotify_playlist_sync_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = "Spotify Playlist Sync",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Spotify Playlist Sync",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = if (isSignedIn) {
                            "Signed in to Spotify"
                        } else {
                            "Sign into Spotify in Streaming to import playlists"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            text = if (settings.spotifyAutoSyncPlaylists) "Auto" else "Manual",
                            style = MonoSmStyle,
                        )
                    },
                )
            }

            if (isSyncing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Syncing Spotify playlists…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            uiState.lastSpotifySyncSummary?.let { summary ->
                Text(
                    text = summary,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("spotify_sync_last_summary"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { vm.syncSpotifyAccount(silent = false) },
                    enabled = isSignedIn && !isSyncing,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("spotify_import_playlists_button"),
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("spotify_export_playlists_button"),
                ) {
                    Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export (Soon)", maxLines = 1)
                }
            }

            HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Sync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Sync Playlists",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Import Spotify playlists on launch",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyAutoSyncPlaylists,
                    onCheckedChange = vm::setSpotifyAutoSyncPlaylists,
                    modifier = Modifier.testTag("spotify_auto_sync_toggle"),
                )
            }
        }
    }
}
