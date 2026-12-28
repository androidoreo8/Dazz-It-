package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.stream.NetworkShareClient
import app.dazzit.player.stream.NetworkShareConfig
import app.dazzit.player.stream.NetworkShareEntry
import app.dazzit.player.stream.NetworkShareProtocol
import app.dazzit.player.stream.SubsonicClient
import app.dazzit.player.stream.SubsonicServerConfig
import app.dazzit.player.stream.UpnpDlnaClient
import app.dazzit.player.stream.UpnpMediaServer
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

private val networkServersJson = Json { ignoreUnknownKeys = true }

/**
 * Audiophile Playback Controls: True Gapless Pre-buffering & ReplayGain / LUFS Normalization
 * with automatic Bit-Perfect bypass notice (enforced in Rust `fidelity.rs`).
 */
@Composable
fun GaplessAndReplayGainCard(
    vm: DazzitViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val rgModes = listOf("OFF" to "Off", "TRACK" to "Track", "ALBUM" to "Album", "AUTO" to "Auto")

    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_gapless_replaygain_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Gapless and ReplayGain",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Gapless & ReplayGain / LUFS",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Continuous USB DAC lock & lossless volume normalization",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("True Gapless Pre-Buffering", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Pre-decode upcoming track & keep sample rate / USB DAC locked across live albums and .cue splits",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.gaplessPlaybackEnabled,
                    onCheckedChange = vm::setGaplessPlaybackEnabled,
                    modifier = Modifier.testTag("settings_gapless_toggle"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Text("ReplayGain / LUFS Normalization", style = MaterialTheme.typography.titleSmall)
            Text(
                text = if (settings.replayGainMode == "OFF") {
                    "Off · Bit-Perfect output eligible"
                } else {
                    "Active (${settings.replayGainMode}) · Bit-Perfect badge automatically bypassed in fidelity engine"
                },
                style = MonoSmStyle,
                color = if (settings.replayGainMode == "OFF") {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.tertiary
                },
                modifier = Modifier.testTag("settings_replaygain_status"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rgModes.forEach { (key, label) ->
                    FilterChip(
                        selected = settings.replayGainMode.equals(key, ignoreCase = true),
                        onClick = { vm.setReplayGainSettings(mode = key) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("settings_replaygain_mode_${key.lowercase()}"),
                    )
                }
            }

            if (!settings.replayGainMode.equals("OFF", ignoreCase = true)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Preamp Gain", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = "${if (settings.replayGainPreampDb >= 0f) "+" else ""}${"%.1f".format(settings.replayGainPreampDb)} dB",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    HigSlider(
                        value = settings.replayGainPreampDb.coerceIn(-12f, 12f),
                        onValueChange = { v ->
                            val snapped = (v * 2f).roundToInt() / 2f
                            vm.setReplayGainSettings(mode = settings.replayGainMode, preampDb = snapped)
                        },
                        valueRange = -12f..12f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_replaygain_preamp_slider"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Prevent Peak Clipping", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Clamp gain using track/album true peak tags",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    app.dazzit.player.ui.hig.HigSwitch(
                        checked = settings.replayGainPreventClipping,
                        onCheckedChange = { guard ->
                            vm.setReplayGainSettings(
                                mode = settings.replayGainMode,
                                preventClipping = guard,
                            )
                        },
                        modifier = Modifier.testTag("settings_replaygain_clipping_toggle"),
                    )
                }
            }
        }
    }
}

/**
 * Self-hosted & LAN Lossless Music Servers:
 * - Subsonic / Navidrome OpenSubsonic API (salted MD5 token auth, raw bit-perfect stream)
 * - UPnP / DLNA MediaServer discovery & ContentDirectory browse (Plex, Jellyfin, MinimServer)
 * - SMB / NFS / WebDAV home NAS browse & direct streaming
 */
@Composable
fun AudiophileNetworkServersCard(
    vm: DazzitViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // Subsonic / Navidrome state
    val savedSubsonic = remember(uiState.settings.subsonicServersJson) {
        runCatching {
            networkServersJson.decodeFromString<List<SubsonicServerConfig>>(uiState.settings.subsonicServersJson)
        }.getOrDefault(emptyList()).firstOrNull()
    }
    var subsonicUrl by rememberSaveable(savedSubsonic?.baseUrl) { mutableStateOf(savedSubsonic?.baseUrl.orEmpty()) }
    var subsonicUser by rememberSaveable(savedSubsonic?.username) { mutableStateOf(savedSubsonic?.username.orEmpty()) }
    var subsonicPass by rememberSaveable(savedSubsonic?.password) { mutableStateOf(savedSubsonic?.password.orEmpty()) }
    var subsonicStatus by remember { mutableStateOf<String?>(null) }
    var subsonicBusy by remember { mutableStateOf(false) }
    var subsonicTracks by remember { mutableStateOf<List<LibraryTrack>>(emptyList()) }
    var subsonicAlbums by remember { mutableStateOf<List<app.dazzit.player.stream.SubsonicAlbum>>(emptyList()) }
    var subsonicSession by remember { mutableStateOf<SubsonicServerConfig?>(null) }

    // UPnP / DLNA state
    var upnpBusy by remember { mutableStateOf(false) }
    var upnpStatus by remember { mutableStateOf<String?>(null) }
    var upnpServers by remember { mutableStateOf<List<UpnpMediaServer>>(emptyList()) }
    var upnpTracks by remember { mutableStateOf<List<LibraryTrack>>(emptyList()) }

    // SMB / NFS / WebDAV state
    val savedShare = remember(uiState.settings.networkSharesJson) {
        runCatching {
            networkServersJson.decodeFromString<List<NetworkShareConfig>>(uiState.settings.networkSharesJson)
        }.getOrDefault(emptyList()).firstOrNull()
    }
    var shareProtocol by rememberSaveable(savedShare?.protocol) {
        mutableStateOf(savedShare?.protocol ?: NetworkShareProtocol.WEBDAV)
    }
    var shareHost by rememberSaveable(savedShare?.host) { mutableStateOf(savedShare?.host.orEmpty()) }
    var sharePath by rememberSaveable(savedShare?.sharePath) { mutableStateOf(savedShare?.sharePath ?: "/") }
    var shareUser by rememberSaveable(savedShare?.username) { mutableStateOf(savedShare?.username.orEmpty()) }
    var sharePass by rememberSaveable(savedShare?.password) { mutableStateOf(savedShare?.password.orEmpty()) }
    var shareBusy by remember { mutableStateOf(false) }
    var shareStatus by remember { mutableStateOf<String?>(null) }
    var shareItems by remember { mutableStateOf<List<NetworkShareEntry>>(emptyList()) }

    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_network_servers_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Storage,
                    contentDescription = "Network Audio Servers",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "NAS, Subsonic & UPnP / DLNA",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Bit-perfect streaming from Navidrome, Plex, Jellyfin, SMB, NFS, or WebDAV",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ---- 1. Subsonic / Navidrome ----
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Album, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Subsonic / Navidrome Server", style = MaterialTheme.typography.titleSmall)
            }
            OutlinedTextField(
                value = subsonicUrl,
                onValueChange = { subsonicUrl = it },
                label = { Text("Server URL") },
                placeholder = { Text("https://music.example.com") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("subsonic_url_input"),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = subsonicUser,
                    onValueChange = { subsonicUser = it },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("subsonic_user_input"),
                )
                OutlinedTextField(
                    value = subsonicPass,
                    onValueChange = { subsonicPass = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("subsonic_pass_input"),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val cfg = SubsonicServerConfig(
                            id = savedSubsonic?.id ?: "subsonic_primary",
                            name = "Navidrome / Subsonic",
                            baseUrl = subsonicUrl.trim(),
                            username = subsonicUser.trim(),
                            password = subsonicPass,
                        )
                        vm.saveSubsonicServersJson(networkServersJson.encodeToString(listOf(cfg)))
                        subsonicBusy = true
                        subsonicStatus = "Connecting…"
                        scope.launch {
                            val ping = withContext(Dispatchers.IO) { SubsonicClient.ping(cfg) }
                            ping.onSuccess { ver ->
                                subsonicStatus = "Connected (Subsonic API $ver) · loading albums…"
                                val albums = withContext(Dispatchers.IO) { SubsonicClient.getRecentAlbums(cfg, size = 100) }
                                    .getOrDefault(emptyList())
                                subsonicSession = cfg
                                subsonicTracks = emptyList()
                                subsonicAlbums = albums
                                subsonicStatus = if (albums.isEmpty()) "Connected ($ver) · no albums returned"
                                    else "Connected ($ver) · tap an album"
                            }.onFailure { err ->
                                subsonicStatus = err.message ?: "Connection failed"
                            }
                            subsonicBusy = false
                        }
                    },
                    enabled = !subsonicBusy && subsonicUrl.isNotBlank() && subsonicUser.isNotBlank(),
                    modifier = Modifier.testTag("subsonic_connect_button"),
                ) {
                    if (subsonicBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Connect & Browse")
                    }
                }
            }
            subsonicStatus?.let { status ->
                Text(status, style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            }
            if (subsonicTracks.isEmpty()) {
                subsonicAlbums.forEach { album ->
                    app.dazzit.player.ui.hig.HigListRow(
                        title = album.title,
                        subtitle = album.artist,
                        showChevron = true,
                        onClick = {
                            val cfg = subsonicSession ?: return@HigListRow
                            scope.launch {
                                val songs = withContext(Dispatchers.IO) { SubsonicClient.getAlbumTracks(cfg, album.id) }
                                    .getOrDefault(emptyList())
                                subsonicTracks = songs.map { SubsonicClient.toLibraryTrack(cfg, it) }
                                subsonicStatus = if (songs.isEmpty()) "Couldn’t load ${album.title}"
                                    else "${album.title} · ${songs.size} tracks"
                            }
                        },
                    )
                }
            } else if (subsonicAlbums.isNotEmpty()) {
                OutlinedButton(onClick = { subsonicTracks = emptyList() }) { Text("Back to albums") }
            }
            subsonicTracks.forEach { track ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text("${track.artist} · ${track.codec.name}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { vm.playNetworkStreamTrack(track) }) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = "Play ${track.title}", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // ---- 2. UPnP / DLNA ----
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.CastConnected, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("UPnP / DLNA Media Servers", style = MaterialTheme.typography.titleSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        upnpBusy = true
                        upnpStatus = "Scanning LAN via SSDP multicast…"
                        scope.launch {
                            val found = withContext(Dispatchers.IO) { UpnpDlnaClient.discoverMediaServers(timeoutMs = 2_500) }
                            upnpServers = found
                            upnpStatus = if (found.isEmpty()) {
                                "No UPnP / DLNA servers found on LAN"
                            } else {
                                "Found ${found.size} server(s)"
                            }
                            upnpBusy = false
                        }
                    },
                    enabled = !upnpBusy,
                    modifier = Modifier.testTag("upnp_discover_button"),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (upnpBusy) "Scanning…" else "Discover LAN Servers")
                }
            }
            upnpStatus?.let { status ->
                Text(status, style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            }
            upnpServers.forEach { server ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(server.friendlyName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(server.manufacturer.ifBlank { server.locationUrl }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) { UpnpDlnaClient.browse(server, "0") }
                            res.onSuccess { items ->
                                val playable = items.mapNotNull { it.toLibraryTrack(server.friendlyName) }
                                upnpTracks = playable
                                upnpStatus = "${server.friendlyName}: ${items.size} items (${playable.size} playable)"
                            }.onFailure { err ->
                                upnpStatus = err.message ?: "Browse failed"
                            }
                        }
                    }) {
                        Text("Browse")
                    }
                }
            }
            upnpTracks.take(4).forEach { track ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(track.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    OutlinedButton(onClick = { vm.playNetworkStreamTrack(track) }) {
                        Text("Play")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // ---- 3. SMB / NFS / WebDAV NAS ----
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.FolderShared, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("SMB / NFS / WebDAV NAS", style = MaterialTheme.typography.titleSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NetworkShareProtocol.entries.forEach { proto ->
                    FilterChip(
                        selected = shareProtocol == proto,
                        onClick = { shareProtocol = proto },
                        label = { Text(proto.name) },
                        modifier = Modifier.testTag("nas_protocol_${proto.name.lowercase()}"),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = shareHost,
                    onValueChange = { shareHost = it },
                    label = { Text("Host / IP") },
                    placeholder = { Text("192.168.1.10") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("nas_host_input"),
                )
                OutlinedTextField(
                    value = sharePath,
                    onValueChange = { sharePath = it },
                    label = { Text("Share Path") },
                    placeholder = { Text("/Music") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("nas_path_input"),
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = shareUser,
                    onValueChange = { shareUser = it },
                    label = { Text("User (optional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = sharePass,
                    onValueChange = { sharePass = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = {
                    val cfg = NetworkShareConfig(
                        id = savedShare?.id ?: "nas_primary",
                        name = "${shareProtocol.name} NAS",
                        protocol = shareProtocol,
                        host = shareHost.trim(),
                        sharePath = sharePath.trim().ifBlank { "/" },
                        username = shareUser.trim(),
                        password = sharePass,
                    )
                    vm.saveNetworkSharesJson(networkServersJson.encodeToString(listOf(cfg)))
                    shareBusy = true
                    shareStatus = "Probing ${cfg.host}…"
                    scope.launch {
                        if (cfg.protocol == NetworkShareProtocol.WEBDAV) {
                            val res = withContext(Dispatchers.IO) { NetworkShareClient.listEntries(cfg) }
                            res.onSuccess { list ->
                                shareItems = list
                                shareStatus = "WebDAV OK · ${list.size} entries"
                            }.onFailure { err ->
                                shareStatus = err.message ?: "WebDAV browse failed"
                            }
                        } else {
                            val res = withContext(Dispatchers.IO) { NetworkShareClient.testConnection(cfg) }
                            shareStatus = res.fold(
                                onSuccess = { it },
                                onFailure = { it.message ?: "Share unreachable" },
                            )
                        }
                        shareBusy = false
                    }
                },
                enabled = !shareBusy && shareHost.isNotBlank(),
                modifier = Modifier.testTag("nas_connect_button"),
            ) {
                Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (shareBusy) "Checking…" else "Save & Probe NAS")
            }
            shareStatus?.let { status ->
                Text(status, style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            }
            shareItems.filter { !it.isDirectory }.take(4).forEach { item ->
                val track = item.toLibraryTrack(shareHost)
                if (track != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(track.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        OutlinedButton(onClick = { vm.playNetworkStreamTrack(track) }) {
                            Text("Play")
                        }
                    }
                }
            }
        }
    }
}
