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
import app.dazzit.player.ui.hig.*
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackRecoverySheets(vm: DazzitViewModel) {
    val target by vm.matchTarget.collectAsStateWithLifecycle()
    val spotify by vm.spotifyTarget.collectAsStateWithLifecycle()
    target?.let { track ->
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
                item { HigListRow(track.title, subtitle = "Choose a YouTube Music match to save and play.") }
                item {
                    if (results == null) HigListRow("Searching…")
                    else HigListRow("Retry search", subtitle = if (results.isNullOrEmpty()) "No matches found" else null,
                        onClick = { retry++ })
                }
                item { HigListRow("Remove saved match", onClick = { vm.saveMatch(track, null) }) }
                items(results.orEmpty()) { result ->
                    HigListRow(result.title, subtitle = "${result.artist} · ${result.album}",
                        onClick = { vm.saveMatch(track, result) })
                }
            }
        }
    }
    spotify?.let { track ->
        val state by vm.uiState.collectAsStateWithLifecycle()
        HigSheet(onDismissRequest = { vm.spotifyTarget.value = null }) {
            LazyColumn {
                item { HigListRow("Add to Spotify", subtitle = track.title) }
                items(state.spotifyPlaylists.filterNot { it.isLikedSongs }) { playlist ->
                    HigListRow(playlist.name, subtitle = playlist.ownerName, onClick = { vm.sendToSpotify(track, playlist) })
                }
            }
        }
    }
}

@Composable
internal fun ContentAndBackgroundSettings() {
    val context = LocalContext.current
    val vm = LocalAudioTools.current
    var enabled by remember { mutableStateOf(DiscoveryFilter.enabled) }
    var restricted by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        restricted = !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) ||
            (Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted)
        onPauseOrDispose { }
    }
    HigListSection {
        HigToggleRow("Filter AI music", enabled, {
            enabled = it
            DiscoveryFilter.enabled = it
        }, subtitle = "Hide tracks labeled as AI in discovery.")
        HigListRow("Reset AI filter allowlist", onClick = {
            DiscoveryFilter.reset()
            vm?.setTransientStatus("Artist allowlist cleared")
        })
        if (vm != null && vm.uiState.value.settings.homeFeedMode != app.dazzit.player.data.HomeFeedMode.LOCAL)
            HigListRow("Repair unavailable tracks", subtitle = "Find matches and keep saved choices.",
                onClick = { vm.repairMissing() })
        HigListRow("Keep playing in the background",
            subtitle = if (restricted) "Playback may stop. Tap for Battery → Unrestricted."
                else "No background battery limits detected.",
            onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }.onFailure { vm?.setTransientStatus("Open Battery in Android settings") }
            })
    }
}
