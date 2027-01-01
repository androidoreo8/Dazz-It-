package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.stream.server.AlbumSort
import app.dazzit.player.stream.server.MusicServer
import app.dazzit.player.stream.server.ServerPlaylist
import app.dazzit.player.stream.server.ServerShelf
import app.dazzit.player.stream.server.safeServerError
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

private data class Results(
    val shelf: ServerShelf = ServerShelf(),
    val playlists: List<ServerPlaylist> = emptyList(),
    val next: Int? = null,
)

private class BrowserPage(
    val title: String,
    val fetch: (suspend (Int) -> Results)? = null,
) {
    val scroll = LazyListState()
    var result by mutableStateOf(Results())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var job: Job? = null

    fun load(vm: DazzitViewModel) {
        val request = fetch ?: return
        if (loading) return
        val offset = result.next ?: 0
        loading = true
        error = null
        job = vm.launchServerRequest {
            try {
                result = withContext(Dispatchers.IO) {
                    val more = request(offset)
                    if (offset == 0) more else more.copy(shelf = ServerShelf(
                        artists = (result.shelf.artists + more.shelf.artists).distinctBy { it.id },
                        albums = (result.shelf.albums + more.shelf.albums).distinctBy { it.id },
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = safeServerError(e).message
            } finally {
                loading = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicServerBrowser(
    vm: DazzitViewModel,
    server: MusicServer,
    playlists: List<CustomPlaylist>,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val stack = remember(server) { mutableStateListOf(BrowserPage(server.kind.label)) }
    DisposableEffect(stack) { onDispose { stack.forEach { it.job?.cancel() } } }
    val page = stack.last()
    val result = page.result
    val tracks = remember(result, server) { result.shelf.songs.map(server::toTrack) }
    var add by remember { mutableStateOf<LibraryTrack?>(null) }
    var query by remember { mutableStateOf("") }

    fun open(title: String, load: suspend (Int) -> Results) {
        stack.add(BrowserPage(title, load).also { it.load(vm) })
    }

    Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().testTag("music_server_browser")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x1), verticalAlignment = Alignment.CenterVertically) {
            if (stack.size > 1) {
                HigButton("Back", style = HigButtonStyle.Plain, onClick = {
                    stack.removeAt(stack.lastIndex).job?.cancel()
                })
            }
            Text(page.title, style = HigType.headline, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = HigSpacing.x1))
            HigButton("Done", style = HigButtonStyle.Plain, onClick = onDismiss)
        }
        LazyColumn(state = page.scroll, modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            if (page.fetch == null) {
                item {
                    Row(Modifier.fillMaxWidth().padding(HigSpacing.x1), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            label = { Text("Search library") }, modifier = Modifier.weight(1f),
                        )
                        HigButton("Search", style = HigButtonStyle.Plain, enabled = query.isNotBlank(), onClick = {
                            val term = query.trim()
                            open(term) { Results(server.search(term)) }
                        })
                    }
                }
                item {
                    HigListRow("Artists", showChevron = true, onClick = {
                        open("Artists") { offset ->
                            val artists = server.artists(offset, 100)
                            Results(ServerShelf(artists = artists.items), next = artists.nextOffset)
                        }
                    })
                    HigListRow("Albums", showChevron = true, onClick = {
                        open("Albums") { offset ->
                            val albums = server.albums(AlbumSort.A_TO_Z, offset, 100)
                            Results(ServerShelf(albums = albums.items), next = albums.nextOffset)
                        }
                    })
                    HigListRow("Playlists", showChevron = true, onClick = {
                        open("Playlists") { Results(playlists = server.playlists()) }
                    })
                    HigListRow("Favorites", showChevron = true, onClick = {
                        open("Favorites") { Results(server.starred()) }
                    })
                }
                items(AlbumSort.entries.filter { it != AlbumSort.A_TO_Z }) { sort ->
                    val label = "${sort.label} albums"
                    HigListRow(label, showChevron = true, onClick = {
                        open(label) { offset ->
                            val albums = server.albums(sort, offset, 100)
                            Results(ServerShelf(albums = albums.items), next = albums.nextOffset)
                        }
                    })
                }
                item { HigListRow("Server settings", showChevron = true, onClick = onEdit) }
            } else {
                items(result.shelf.artists) { artist ->
                    HigListRow(artist.name, subtitle = if (artist.albumCount > 0) "${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"}" else "Artist",
                        showChevron = true, onClick = {
                            open(artist.name) { Results(ServerShelf(albums = server.artistAlbums(artist))) }
                        })
                }
                items(result.shelf.albums) { album ->
                    HigListRow(album.title, subtitle = listOfNotNull(album.artist, album.year).joinToString(", "),
                        showChevron = true, onClick = {
                            open(album.title) { Results(ServerShelf(songs = server.albumSongs(album.id))) }
                        })
                }
                items(result.playlists) { playlist ->
                    HigListRow(playlist.name, showChevron = true, onClick = {
                        open(playlist.name) { Results(ServerShelf(songs = server.playlistSongs(playlist.id))) }
                    })
                }
                if (tracks.isNotEmpty()) {
                    item {
                        HigListRow("Play all", subtitle = "${tracks.size} tracks", onClick = {
                            vm.playTrackList(tracks)
                        })
                        HigListRow("Save as playlist", onClick = {
                            vm.createPlaylist(page.title, tracks)
                            vm.setTransientStatus("Created ${page.title}")
                        })
                    }
                    itemsIndexed(tracks) { index, track ->
                        HigListRow(track.title, subtitle = "${track.artist}, ${track.codec.name}",
                            onClick = { vm.playTrackList(tracks, index) },
                            trailing = {
                                IconButton(onClick = { add = track }) {
                                    Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, "Add ${track.title} to playlist")
                                }
                            })
                    }
                }
                item {
                    val error = page.error
                    when {
                        page.loading -> Text("Loading…", Modifier.padding(HigSpacing.x2), style = HigType.body)
                        error != null -> HigListRow("Retry", subtitle = error, onClick = { page.load(vm) })
                        result.next != null -> HigListRow("Load more", onClick = { page.load(vm) })
                        result.shelf.isEmpty && result.playlists.isEmpty() ->
                            Text("Nothing here yet", Modifier.padding(HigSpacing.x2), style = HigType.body)
                    }
                }
            }
        }
    }
    add?.let { track ->
        HigSheet(onDismissRequest = { add = null }) {
            AddToPlaylistSheet(track, playlists, vm::addTrackToPlaylist, vm::createPlaylist) { add = null }
        }
    }
}
