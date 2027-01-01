package app.dazzit.player.share

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.screens.localDrawCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun LibraryTrack.matchTags() = PlaylistOffer.Tags(title, artist, album, durationMs)

@Composable
internal fun PlaylistSharePanel(vm: DazzitViewModel, incoming: PlaylistOffer?, close: () -> Unit) {
    val initial = remember(incoming) { vm.uiState.value }
    val playlists = initial.customPlaylists
    val library = initial.queue
    val unavailable = remember(incoming) { UnavailableTracksStore.ids.value }
    var selected by remember(incoming) { mutableStateOf<CustomPlaylist?>(null) }
    var find by remember(incoming) { mutableStateOf(false) }
    var stale by remember(incoming) { mutableStateOf(false) }

    fun changed(): Boolean {
        val current = vm.uiState.value
        stale = current.queue !== library || UnavailableTracksStore.ids.value !== unavailable ||
            (incoming == null && current.customPlaylists !== playlists)
        return stale
    }

    Text("Playlist references")
    if (stale) {
        Text("Library changed. Open the playlist again.")
        return
    }
    val source = selected
    if (incoming == null && source == null) {
        Text("Preview up to ${PlaylistOffer.LIMIT} local tracks from a saved playlist.")
        if (playlists.isEmpty()) Text("No saved playlists.")
        var page by remember { mutableIntStateOf(0) }
        playlists.drop(page * 6).take(6).forEach { item ->
            HigButton(item.name, { selected = item }, style = HigButtonStyle.Tinted)
        }
        if (page > 0) HigButton("Previous", { page-- })
        if ((page + 1) * 6 < playlists.size) HigButton("Next", { page++ })
        return
    }
    if (incoming != null && !find) {
        Text("Unverified playlist · ${incoming.count} entries. Matching stays on this device.")
        HigButton("Find local matches", { find = true })
        return
    }

    key(source, incoming) {
        val preview by produceState<List<LibraryTrack>?>(null) {
            value = withContext(Dispatchers.Default) {
                val catalog = localDrawCatalog(library, library.asSequence(), unavailable)
                if (incoming != null) incoming.resolve(catalog) { it.matchTags() }
                else {
                    val byId = catalog.associateBy { it.id }
                    source!!.trackIds.asSequence().mapNotNull { byId[it] }
                        .filter { it.title.isNotBlank() && it.artist.isNotBlank() && it.durationMs > 0 }
                        .take(PlaylistOffer.LIMIT).toList()
                }
            }
        }
        val tracks = preview
        if (tracks == null) {
            Text("Checking local tracks…")
        } else {
            Text("${tracks.size} of ${incoming?.count ?: source!!.trackIds.size} entries · Local only")
            tracks.forEachIndexed { index, track -> Text("${index + 1}. ${track.title} · ${track.artist}") }
            if (incoming != null) {
                if (tracks.isEmpty()) Text("No unique matches.")
                else {
                    var consumed by remember { mutableStateOf(false) }
                    HigButton("Save matches as a new playlist", {
                        if (!consumed && !changed()) {
                            consumed = true
                            vm.createPlaylist("Shared playlist", tracks)
                            close()
                        }
                    }, enabled = !consumed)
                }
            } else {
                var show by remember { mutableStateOf(false) }
                if (tracks.isNotEmpty()) {
                    Text("Anyone with matching track details can identify these songs. No files are shared.")
                    if (show) {
                        val offer = remember(tracks) { PlaylistOffer.create(tracks.map { it.matchTags() }) }
                        if (offer == null) Text("These track details aren’t supported.") else OfferQr(offer.link)
                    } else HigButton("Show playlist QR", { if (!changed()) show = true })
                }
                HigButton("Choose another playlist", { selected = null }, style = HigButtonStyle.Tinted)
            }
        }
    }
}
