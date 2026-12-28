package app.dazzit.player.ui.screens

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.dazzit.player.stream.spotify.SpotifyEditAction
import app.dazzit.player.stream.spotify.SpotifyPlaylistEdit
import app.dazzit.player.stream.spotify.SpotifySyncedPlaylist
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSimpleAlertDialog
import app.dazzit.player.ui.hig.rememberHigColors

internal data class SpotifyEditTarget(val playlist: SpotifySyncedPlaylist, val track: LibraryTrack)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpotifyEditSheet(target: SpotifyEditTarget, vm: DazzitViewModel, onDismiss: () -> Unit) {
    val (playlist, track) = target
    val index = remember(target) {
        playlist.tracks.indices.singleOrNull { "spotify:${playlist.tracks[it].spotifyId}" == track.id }
    }
    var confirmRemoval by remember(target) { mutableStateOf(false) }
    fun submit(action: SpotifyEditAction) {
        if (index == null) return
        onDismiss()
        vm.editSpotifyPlaylist(SpotifyPlaylistEdit(playlist, index, action))
    }
    if (confirmRemoval) {
        HigSimpleAlertDialog(
            title = "Remove from Spotify?",
            message = "Remove “${track.title}” from “${playlist.name}” on Spotify and in your local copy?",
            confirmLabel = "Remove",
            onConfirm = { submit(SpotifyEditAction.REMOVE) },
            dismissLabel = "Cancel",
            onDismissRequest = { confirmRemoval = false },
            destructive = true,
        )
        return
    }
    HigSheet(onDismissRequest = onDismiss) {
        LazyColumn {
            item { HigListRow("Edit on Spotify", subtitle = "${playlist.name} · ${track.title}") }
            when {
                !vm.spotify.isSignedIn -> item { HigListRow("Connect Spotify first") }
                vm.spotify.isSyncing -> item { HigListRow("Syncing Spotify…") }
                playlist !in vm.spotify.playlists -> item { HigListRow("Playlist changed. Reopen this menu.") }
                index == null -> item { HigListRow("Edit duplicate songs in Spotify") }
                else -> {
                    playlist.tracks.getOrNull(index - 1)?.let { previous ->
                        item {
                            HigListRow("Move up on Spotify", subtitle = "Before ${previous.title}",
                                leadingIcon = Icons.Outlined.ArrowUpward, onClick = { submit(SpotifyEditAction.UP) })
                        }
                    }
                    playlist.tracks.getOrNull(index + 1)?.let { next ->
                        item {
                            HigListRow("Move down on Spotify", subtitle = "After ${next.title}",
                                leadingIcon = Icons.Outlined.ArrowDownward, onClick = { submit(SpotifyEditAction.DOWN) })
                        }
                    }
                    item {
                        HigListRow("Remove from Spotify playlist", leadingIcon = Icons.Outlined.DeleteOutline,
                            leadingTint = rememberHigColors().systemRed, onClick = { confirmRemoval = true })
                    }
                }
            }
        }
    }
}
