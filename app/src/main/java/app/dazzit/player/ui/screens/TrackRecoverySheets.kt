package app.dazzit.player.ui.screens

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.stream.DiscoveryFilter
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.hig.*
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackRecoverySheets(vm: DazzitViewModel) {
    val target by vm.matchTarget.collectAsStateWithLifecycle()
    val spotify by vm.spotifyTarget.collectAsStateWithLifecycle()
    if (target == null && spotify == null) return
    val state by vm.uiState.collectAsStateWithLifecycle()
    if (state.localOnly) {
        LaunchedEffect(Unit) {
            vm.matchTarget.value = null
            vm.spotifyTarget.value = null
        }
        return
    }
    target?.let { track ->
        var download by remember(track) { mutableStateOf(vm.failedDownloads.value.any { it.id == track.id }) }
        val savedId = vm.savedMatchId(track)
        var retry by remember(track) { mutableIntStateOf(0) }
        var results by remember(track) { mutableStateOf<List<LibraryTrack>?>(null) }
        LaunchedEffect(track, retry) {
            results = null
            results = try { vm.findMatches(track) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        }
        HigSheet(onDismissRequest = { vm.matchTarget.value = null }) {
            LazyColumn {
                item { HigListRow(track.title, subtitle = "Choose a YouTube Music match to save.") }
                item {
                    HigToggleRow("Download match", download, { download = it },
                        subtitle = if (download) "Download the song you choose." else "Play the song you choose.")
                }
                if (savedId != null) {
                    item {
                        HigListRow(if (download) "Download saved match" else "Play saved match", onClick = {
                            vm.matchTarget.value = null
                            if (download) vm.downloadStreamTrack(track) else vm.selectTrackAndPlay(track)
                        })
                    }
                    item { HigListRow("Remove saved match", onClick = { vm.saveMatch(track, null) }) }
                }
                item {
                    if (results == null) HigListRow("Searching…")
                    else HigListRow("Retry search", subtitle = if (results.isNullOrEmpty()) "No matches found" else null,
                        onClick = { retry++ })
                }
                items(results.orEmpty()) { result ->
                    HigListRow(result.title, subtitle = "${result.artist}, ${result.album}",
                        onClick = {
                            vm.saveMatch(track, result, play = !download)
                            if (download) vm.downloadStreamTrack(track)
                        })
                }
            }
        }
    }
    spotify?.let { track ->
        HigSheet(onDismissRequest = { vm.spotifyTarget.value = null }) {
            LazyColumn {
                item { HigListRow("Add to Spotify", subtitle = track.title) }
                val playlists = state.spotifyPlaylists.filterNot { it.isLikedSongs }
                when {
                    !vm.spotify.isSignedIn -> item { HigListRow("Connect Spotify first") }
                    vm.spotify.isSyncing -> item { HigListRow("Syncing Spotify…") }
                    playlists.isEmpty() -> item { HigListRow("Sync Spotify to see playlists") }
                    else -> items(playlists) { playlist ->
                        HigListRow(playlist.name, subtitle = playlist.ownerName, onClick = { vm.sendToSpotify(track, playlist) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiMusicFilterSettings() {
    val vm = LocalAudioTools.current
    var enabled by remember { mutableStateOf(DiscoveryFilter.enabled) }
    HigListSection {
        HigToggleRow("Filter AI music", enabled, {
            enabled = it
            DiscoveryFilter.enabled = it
        }, modifier = androidx.compose.ui.Modifier.searchTarget("content_and_background"), subtitle = "Hide tracks labeled as AI in discovery.")
        HigListRow("Reset AI filter allowlist", onClick = {
            DiscoveryFilter.reset()
            vm?.setTransientStatus("Artist allowlist cleared")
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContentAndBackgroundSettings() {
    val context = LocalContext.current
    val vm = LocalAudioTools.current
    var restricted by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        restricted = !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) ||
            (Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted)
        onPauseOrDispose { }
    }
    HigListSection {
        if (vm != null) {
            val state by vm.uiState.collectAsStateWithLifecycle()
            if (!state.localOnly) {
                val failed by vm.failedDownloads.collectAsStateWithLifecycle()
                var showFailures by remember { mutableStateOf(false) }
                HigListRow("Repair unavailable tracks", modifier = androidx.compose.ui.Modifier.searchTarget("repair_tracks"), subtitle = "Find matches and keep saved choices.",
                    onClick = { vm.repairMissing() })
                if (failed.isNotEmpty()) {
                    HigListRow("Failed downloads (${failed.size})", subtitle = "Retry or choose another match.",
                        onClick = { showFailures = true })
                    if (showFailures) HigSheet(onDismissRequest = { showFailures = false }) {
                        LazyColumn {
                            item {
                                HigListRow("Retry all downloads", onClick = {
                                    showFailures = false
                                    vm.batchDownloadTracks(failed)
                                })
                            }
                            items(failed, key = { it.id }) { track ->
                                HigListRow(track.title, subtitle = "${track.artist}", onClick = {
                                    showFailures = false
                                    vm.matchTarget.value = track
                                })
                            }
                        }
                    }
                }
            }
        }
        HigListRow("Keep playing in the background", modifier = androidx.compose.ui.Modifier.searchTarget("background_playback"),
            subtitle = if (restricted) "Playback may stop. Tap for Battery → Unrestricted."
                else "No background battery limits detected.",
            onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }.onFailure { vm?.setTransientStatus("Open Battery in Android settings") }
            })
    }
}
