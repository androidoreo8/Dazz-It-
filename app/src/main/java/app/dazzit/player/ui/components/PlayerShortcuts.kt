package app.dazzit.player.ui.components

import android.content.Intent
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.hardware.PlaybackShortcutRouter
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.screens.AddToPlaylistSheet
import app.dazzit.player.ui.screens.PlayerControls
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
