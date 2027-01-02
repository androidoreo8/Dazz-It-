package app.dazzit.player.ui.wheel

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.AlbumDetailRoute
import app.dazzit.player.ArtistDetailRoute
import app.dazzit.player.DazzWazzItRoute
import app.dazzit.player.EqRoute
import app.dazzit.player.ExploreSearchRoute
import app.dazzit.player.StreamReceiverRoute
import app.dazzit.player.WheelClassicRoute
import app.dazzit.player.dap.WHEEL_HELP
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.screens.visibleLibrarySource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class WheelRow(
    val key: String,
    val title: String,
    val subtitle: String = "",
    val icon: ImageVector? = null,
    val track: LibraryTrack? = null,
    val letter: Char? = null,
    val menu: (() -> Unit)? = null,
    val open: () -> Unit,
)

/** Bulk queue commands stop here so a whole library is never queued one by one. */
private const val BULK_LIMIT = 200

/** The rows of [page], or null while they are still being built. */
@Composable
internal fun wheelRows(page: WheelPage, ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost): List<WheelRow>? {
    val build = RowBuilder(ui, vm, host)
    val state = host.state
    return when (page.kind) {
        WheelKind.ROOT -> {
            val draw = app.dazzit.player.ui.components.openDazzDraw(app.dazzit.player.ui.screens.DrawSource.Row)
            remember(ui.activeTrack, host, draw) { build.root(draw) }
        }
        WheelKind.CATEGORY -> {
            val items = libraryItems(page, page.category, "", ui)
            remember(items, ui.activeTrack?.id) { items?.let { build.category(page.category, it) } }
        }
        WheelKind.GROUP -> {
            if (page.tracks.isNotEmpty()) return remember(page, ui.activeTrack?.id) { build.tracks(page.tracks) }
            val items = libraryItems(page, page.category, "", ui)
            remember(items, ui.activeTrack?.id) {
                items?.let { list ->
                    val group = if (page.albumArtist.isNotBlank()) {
                        list.firstOrNull { album ->
                            album.title.equals(page.arg.trim(), ignoreCase = true) &&
                                (album.subtitle.equals(page.albumArtist.trim(), ignoreCase = true) ||
                                    album.tracks.any { it.artist.equals(page.albumArtist, ignoreCase = true) })
                        }
                    } else list.firstOrNull { it.id == page.arg }
                        ?: list.firstOrNull { it.title.equals(page.arg, ignoreCase = true) }
                    build.tracks(group?.tracks.orEmpty(), group?.customPlaylistId.orEmpty())
                }
            }
        }
        WheelKind.GENRES -> remember(ui.queue) { build.genres() }
        WheelKind.GENRE -> remember(ui.queue, ui.activeTrack?.id) {
            build.tracks(ui.queue.filter { page.arg in it.genres }.sortedBy { it.title.lowercase() })
        }
        WheelKind.QUEUE -> remember(ui.upNextQueue) { build.queue() }
        WheelKind.SEARCH -> {
            val query = state.searchQuery.trim()
            val items = if (query.isEmpty()) emptyList() else libraryItems(page, LibraryCategory.SONGS, query, ui)
            remember(query, items, ui.activeTrack?.id, host) { build.search(query, items.orEmpty()) }
        }
        WheelKind.ACTIONS -> remember(ui.activeTrack, ui.settings.likedTrackIds, host) { build.actions(page) }
        WheelKind.PLAYLIST_PICK -> remember(ui.customPlaylists, host) { build.playlists(page.tracks.firstOrNull()) }
        WheelKind.DETAILS -> remember(page) { build.details(page.tracks.firstOrNull()) }
        WheelKind.HELP -> WHEEL_HELP.map { (key, what) -> WheelRow(key, key, what) { state.pop() } }
    }
}

/** The same grouping and sorting as the library, built away from the main thread. */
@Composable
private fun libraryItems(
    page: WheelPage, category: LibraryCategory, query: String, ui: DazzitUiState,
): List<LibraryBrowserItem>? {
    val settings = ui.settings
    val mediaPaths by app.dazzit.player.hardware.MediaFolders.paths.collectAsStateWithLifecycle()
    val items by produceState(
        page.items, category, query, ui.queue, ui.customPlaylists, ui.spotifyPlaylists,
        ui.youtubeMusicPlaylists, ui.savedTracks, ui.youtubeLikedTracks, ui.linkedTracks,
        settings.likedTrackIds, settings.homeFeedMode, settings.librarySourceFilter, mediaPaths,
    ) {
        value = withContext(Dispatchers.Default) {
            val online = ui.youtubeLikedTracks + ui.spotifyLikedTracks
            val liked = ((ui.queue + ui.savedTracks + online).distinctBy { it.id }
                .filter { it.id in settings.likedTrackIds } + online).distinctBy { it.videoId ?: it.id }
            buildCategoryItems(
                queue = ui.queue,
                category = category,
                sortDescending = false,
                customPlaylists = ui.customPlaylists,
                query = query,
                savedTracks = ui.savedTracks,
                localRecentlyAddedLimit = settings.localRecentlyAddedLimit,
                streamingRecentlyAddedLimit = settings.streamingRecentlyAddedLimit,
                likedTracks = liked,
                spotifyPlaylists = ui.spotifyPlaylists,
                youtubeMusicPlaylists = ui.youtubeMusicPlaylists,
                playlistCoverOverrides = settings.playlistCoverOverrides,
                homeFeedMode = settings.homeFeedMode,
                sourceFilter = visibleLibrarySource(settings.homeFeedMode, settings.librarySourceFilter),
                linkedTracks = ui.linkedTracks,
            ).second.let { items -> page.previewLimit?.let { items.take(it) } ?: items }
        }
        page.items = value
    }
    return items
}

private class RowBuilder(val ui: DazzitUiState, val vm: DazzitViewModel, val host: WheelHost) {
    private val state = host.state

    private fun link(title: String, icon: ImageVector, subtitle: String = "", open: () -> Unit) =
        WheelRow(title, title, subtitle, icon, open = open)

    private fun page(title: String, icon: ImageVector, page: () -> WheelPage) =
        link(title, icon) { state.push(page()) }

    private fun category(title: String, icon: ImageVector, category: LibraryCategory) =
        page(title, icon) { WheelPage(WheelKind.CATEGORY, title, category) }

    fun root(draw: (() -> Unit)?): List<WheelRow> = buildList {
        add(WheelRow("Now Playing", if (ui.activeTrack == null) "Player" else "Now Playing",
            ui.activeTrack?.title.orEmpty(), Icons.Outlined.PlayCircle, menu = draw, open = host.openPlayer))
        add(category("Music", Icons.Outlined.MusicNote, LibraryCategory.SONGS))
        add(category("Albums", Icons.Outlined.Album, LibraryCategory.ALBUMS))
        add(category("Artists", Icons.Outlined.Person, LibraryCategory.ARTISTS))
        add(page("Genres", Icons.Outlined.Category) { WheelPage(WheelKind.GENRES, "Genres") })
        add(category("Playlists", Icons.Outlined.LibraryMusic, LibraryCategory.PLAYLISTS))
        add(category("Liked", Icons.Outlined.FavoriteBorder, LibraryCategory.LIKED))
        add(category("Saved", Icons.Outlined.BookmarkBorder, LibraryCategory.SAVED))
        add(category("Folders", Icons.Outlined.Folder, LibraryCategory.FOLDERS))
        add(page("Search", Icons.Outlined.Search) { WheelPage(WheelKind.SEARCH, "Search") })
        add(page("Queue", Icons.Outlined.FormatListNumbered) { WheelPage(WheelKind.QUEUE, "Queue") })
        add(link("Shuffle all", Icons.Outlined.Shuffle) { vm.shufflePlay(); host.openPlayer() })
        add(link("Home & streaming", Icons.Outlined.Home) { host.navigate(WheelClassicRoute(library = false)) })
        add(link("Full library", Icons.Outlined.GridView) { host.navigate(WheelClassicRoute(library = true)) })
        add(link("EQ & sound", Icons.Outlined.Equalizer) { host.navigate(EqRoute) })
        add(link("Output", Icons.Outlined.Cast, open = host.openOutput))
        add(link("DAC It!", Icons.Outlined.Cable) { host.navigate(StreamReceiverRoute) })
        add(link("Recap", Icons.Outlined.BarChart) { host.navigate(DazzWazzItRoute()) })
        add(link("Settings", Icons.Outlined.Settings, open = host.openSettings))
        host.openApps?.let { add(link("Apps", Icons.Outlined.Apps, open = it)) }
        add(page("Buttons", Icons.Outlined.HelpOutline) { WheelPage(WheelKind.HELP, "Buttons") })
        add(link("Leave wheel layout", Icons.Outlined.Close, "DAP controls turns it back on", host.leave))
    }

    private fun groupMenu(title: String, tracks: List<LibraryTrack>) {
        state.push(WheelPage(WheelKind.ACTIONS, title, tracks = tracks, arg = GROUP))
    }

    private fun trackMenu(track: LibraryTrack, queueIndex: Int = -1, playlistId: String = "") {
        state.push(WheelPage(WheelKind.ACTIONS, track.title, tracks = listOf(track),
            queueIndex = queueIndex, playlistId = playlistId))
    }

    private fun playFrom(tracks: List<LibraryTrack>, index: Int, shuffle: Boolean = false) {
        vm.playTrackList(tracks, index, shuffle)
        host.openPlayer()
    }

    private fun trackRow(track: LibraryTrack, letter: Char?, playlistId: String = "", open: () -> Unit) = WheelRow(
        key = track.id,
        title = track.title,
        subtitle = if (track.id == ui.activeTrack?.id) "Playing, ${track.artist}" else track.artist,
        track = track,
        letter = letter,
        menu = { trackMenu(track, playlistId = playlistId) },
        open = open,
    )

    fun category(category: LibraryCategory, items: List<LibraryBrowserItem>): List<WheelRow> {
        val single = category == LibraryCategory.SONGS || category == LibraryCategory.SAVED ||
            category == LibraryCategory.LIKED
        if (single) {
            val tracks = items.map { it.primaryTrack }
            return items.mapIndexed { at, item ->
                trackRow(item.primaryTrack, item.letter) { playFrom(tracks, at) }
            }
        }
        return items.map { item ->
            WheelRow(
                key = item.id,
                title = item.title,
                subtitle = when {
                    host.wheelControls -> item.subtitle
                    category == LibraryCategory.FOLDERS || category == LibraryCategory.PLAYLISTS ->
                        if (item.tracks.size == 1) "1 song" else "${item.tracks.size} songs"
                    else -> item.subtitle
                },
                track = item.primaryTrack,
                letter = item.letter,
                menu = { groupMenu(item.title, item.tracks) },
                open = { state.push(WheelPage(WheelKind.GROUP, item.title, category, item.id)) },
            )
        }
    }

    fun tracks(tracks: List<LibraryTrack>, playlistId: String = ""): List<WheelRow> = buildList {
        if (tracks.isEmpty()) return@buildList
        add(link("Play all", Icons.Outlined.PlayArrow) { playFrom(tracks, 0) })
        add(link("Shuffle", Icons.Outlined.Shuffle) { playFrom(tracks, 0, shuffle = true) })
        tracks.forEachIndexed { at, track -> add(trackRow(track, null, playlistId) { playFrom(tracks, at) }) }
    }

    fun genres(): List<WheelRow> = ui.queue.flatMap { it.genres }.filter { it.isNotBlank() }
        .groupingBy { it }.eachCount().entries.sortedBy { it.key.lowercase() }
        .map { (genre, count) ->
            WheelRow(genre, genre, "$count tracks", Icons.Outlined.Category,
                letter = genre.first().uppercaseChar(),
                menu = { groupMenu(genre, ui.queue.filter { genre in it.genres }) },
                open = { state.push(WheelPage(WheelKind.GENRE, genre, arg = genre)) })
        }

    fun queue(): List<WheelRow> = ui.upNextQueue.mapIndexed { at, track ->
        WheelRow(track.id, track.title, track.artist, track = track,
            menu = { trackMenu(track, queueIndex = at) },
            open = { vm.playFromUpNext(at); host.openPlayer() })
    }

    fun search(query: String, items: List<LibraryBrowserItem>): List<WheelRow> = buildList {
        add(link(query.ifEmpty { "Type to search" }, Icons.Outlined.Search) {
            host.typeText(WheelText(state.searchQuery, set = { state.searchQuery = it }))
        })
        if (query.isNotEmpty() && host.wheelControls) {
            add(link("Search online", Icons.Outlined.Public, query) { host.navigate(ExploreSearchRoute(query)) })
        }
        val tracks = items.map { it.primaryTrack }
        tracks.forEachIndexed { at, track -> add(trackRow(track, null) { playFrom(tracks, at) }) }
    }

    fun actions(page: WheelPage): List<WheelRow> = buildList {
        val tracks = page.tracks
        val track = tracks.firstOrNull()
        /** Runs the command and leaves the menu. */
        fun command(title: String, icon: ImageVector, run: () -> Unit) {
            add(link(title, icon) { state.pop(); run() })
        }
        if (page.arg == GROUP) {
            command("Play", Icons.Outlined.PlayArrow) { playFrom(tracks, 0) }
            command("Shuffle", Icons.Outlined.Shuffle) { playFrom(tracks, 0, shuffle = true) }
            command("Play next", Icons.Outlined.SkipNext) { tracks.take(BULK_LIMIT).asReversed().forEach(vm::playNext) }
            command("Add to queue", Icons.Outlined.Add) { tracks.take(BULK_LIMIT).forEach(vm::enqueueTrack) }
        } else if (track != null) {
            command("Play", Icons.Outlined.PlayArrow) { vm.selectTrackAndPlay(track); host.openPlayer() }
            command("Play next", Icons.Outlined.SkipNext) { vm.playNext(track) }
            command("Add to queue", Icons.Outlined.Add) { vm.enqueueTrack(track) }
            if (page.queueIndex >= 0) {
                command("Move to top", Icons.Outlined.VerticalAlignTop) { vm.moveUpNext(page.queueIndex, 0) }
                command("Remove from queue", Icons.Outlined.Delete) { vm.removeFromUpNext(page.queueIndex) }
            }
            if (page.playlistId.isNotEmpty()) {
                command("Remove from playlist", Icons.Outlined.Delete) {
                    vm.removeTrackFromPlaylist(page.playlistId, track.id)
                }
            }
            command("Add to playlist", Icons.Outlined.PlaylistAdd) {
                state.push(WheelPage(WheelKind.PLAYLIST_PICK, "Add to playlist", tracks = listOf(track)))
            }
            val liked = track.id in ui.settings.likedTrackIds
            command(if (liked) "Unlike" else "Like", Icons.Outlined.FavoriteBorder) { vm.toggleLikeTrack(track) }
            if (track.album.isNotBlank()) command("Go to album", Icons.Outlined.Album) {
                host.navigate(AlbumDetailRoute(track.album, track.artist))
            }
            if (track.artist.isNotBlank()) command("Go to artist", Icons.Outlined.Person) {
                host.navigate(ArtistDetailRoute(track.artist))
            }
            command("Details", Icons.Outlined.Info) {
                state.push(WheelPage(WheelKind.DETAILS, "Details", tracks = listOf(track)))
            }
        }
        if (ui.activeTrack != null) command("Now Playing", Icons.Outlined.PlayCircle, host.openPlayer)
        if (host.wheelControls) command("Switch key mode", Icons.Outlined.SwapHoriz, host.switchMode)
    }

    fun playlists(track: LibraryTrack?): List<WheelRow> = buildList {
        if (track == null) return@buildList
        add(link("New playlist", Icons.Outlined.Add) {
            var name = ""
            host.typeText(WheelText("", set = { name = it }, done = {
                if (name.isNotBlank()) {
                    vm.createPlaylist(name.trim(), listOf(track))
                    state.pop()
                }
            }))
        })
        ui.customPlaylists.forEach { playlist ->
            add(WheelRow(playlist.id, playlist.name, icon = Icons.Outlined.LibraryMusic, open = {
                vm.addTrackToPlaylist(playlist.id, track)
                state.pop()
            }))
        }
    }

    fun details(track: LibraryTrack?): List<WheelRow> = buildList {
        if (track == null) return@buildList
        fun fact(name: String, value: String) {
            if (value.isNotBlank()) add(WheelRow(name, value, name) { state.pop() })
        }
        fact("Title", track.title)
        fact("Artist", track.artist)
        fact("Album", track.album)
        fact("Length", formatDurationMs(track.durationMs))
        fact("Format", "${track.codec.name}, ${track.format.bitDepth} bit, ${track.format.sampleRate} Hz")
        fact("Bit rate", if (track.bitrateKbps > 0) "${track.bitrateKbps} kbps" else "")
        fact("Genre", track.genres.joinToString())
        if (host.wheelControls) add(link("Edit tags", Icons.Outlined.Edit) { vm.tagEditor.open(listOf(track)) })
    }

    private companion object {
        const val GROUP = "group"
    }
}
