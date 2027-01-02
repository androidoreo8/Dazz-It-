package app.dazzit.player.ui.components

import android.content.Intent
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.hardware.PlaybackShortcutRouter
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.screens.AddToPlaylistSheet
import app.dazzit.player.ui.screens.FileInfoSheet
import app.dazzit.player.ui.screens.LocalPlayerExtraActions
import app.dazzit.player.ui.screens.PlayerControls
import app.dazzit.player.ui.screens.SleepTimerDialog
import app.dazzit.player.ui.screens.SmartDjSheet
import kotlinx.coroutines.flow.MutableStateFlow

/** Shortcuts that arrive from the notification or media controls as an activity intent. */
internal object PlayerShortcuts {
    /** Handled at the app root, so it works whichever player style is chosen. */
    val playlistSheetRequest = MutableStateFlow(false)

    fun handle(intent: Intent?) {
        val id = intent?.getStringExtra(PlaybackShortcutRouter.EXTRA_SHORTCUT) ?: return
        intent.removeExtra(PlaybackShortcutRouter.EXTRA_SHORTCUT)
        // Reopening from Recents redelivers the original intent.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (id == PlaybackShortcutRouter.ADD_TO_PLAYLIST) playlistSheetRequest.value = true
        else if (id != "quick_add" && PlayerDockAction.byId(id) != null) PlayerControls.pending.value = id
    }
}

/** Dazzle has its own queue, lyrics and More menu. External shortcuts also reach the other player sheets. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun dazzleShortcutHandler(
    state: DazzitUiState,
    vm: DazzitViewModel,
    openFile: () -> Unit,
    openEq: () -> Unit,
    openProbe: () -> Unit,
    openSettings: () -> Unit,
    openLibrary: (LibraryCategory, String) -> Unit,
): (String) -> Unit {
    val actions = LocalPlayerExtraActions.current
    val track = state.activeTrack
    var sheet by remember { mutableStateOf<String?>(null) }
    val close = { sheet = null }
    when (sheet) {
        "sleep_timer" -> SleepTimerDialog(state.sleepTimerRemainingMinutes, actions.onSetSleepTimerMinutes, close)
        "ab_compare" -> AbCompareSheetHost(true, state, close)
        "speed_pitch" -> SpeedPitchSheetHost(true, state, close)
        "pipeline" -> XmbAudioPipelineSheet(state, close, openEq, openProbe)
        "info" -> HigSheet(onDismissRequest = close) {
            FileInfoSheet(state, { close(); openProbe() }, { close(); openEq() },
                { category, query -> close(); openLibrary(category, query) }, close)
        }
        "smart_dj" -> HigSheet(onDismissRequest = close) {
            SmartDjSheet(state, vm::pivotSmartDj, { close(); vm.selectTrackAndPlay(it) },
                vm::setSmartDjVoice, vm::setSmartTransitions)
        }
    }
    return { id ->
        when (id) {
            "output" -> actions.onOpenOutputHub()
            "equalizer" -> openEq()
            "share" -> actions.onShareTrack(track)
            "start_radio" -> actions.onStartTrackRadio(track)
            "go_to_artist" -> track?.artist?.let(actions.onOpenArtist)
            "go_to_album" -> track?.let { actions.onOpenAlbum(it.album, it.artist) }
            "play_next_queue" -> track?.let(actions.onPlayNext)
            "open_file" -> openFile()
            "dac_probe" -> openProbe()
            "trip_playlist" -> openLibrary(LibraryCategory.PLAYLISTS, "")
            "predazz" -> actions.onOpenPreDazz()
            "settings" -> openSettings()
            "sleep_timer", "ab_compare", "speed_pitch", "pipeline", "info", "smart_dj" -> sheet = id
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShortcutPlaylistSheetHost(uiState: DazzitUiState, vm: DazzitViewModel) {
    val requested by PlayerShortcuts.playlistSheetRequest.collectAsStateWithLifecycle()
    if (!requested || !uiState.isStartupReady) return
    val close = { PlayerShortcuts.playlistSheetRequest.value = false }
    // The song that was playing when the sheet opened, even if the queue moves on.
    val track = remember { uiState.activeTrack }
    if (track == null) {
        LaunchedEffect(Unit) { close() }
        return
    }
    HigSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        AddToPlaylistSheet(
            track = track,
            playlists = uiState.customPlaylists,
            onAddToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
            onDismiss = close,
        )
    }
}
