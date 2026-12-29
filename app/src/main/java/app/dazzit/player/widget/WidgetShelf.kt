package app.dazzit.player.widget

import android.content.Context
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibraryIndexRepository
import app.dazzit.player.data.LinkedTrackStore
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.SpeedDial
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.TrackStatEntry
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.screens.resolveSpeedDial
import java.io.File
import kotlinx.coroutines.flow.first

/** One thing on a library widget, with the songs it stands for. */
internal class ShelfItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val open: String,
    val cover: LibraryTrack,
    val tracks: List<LibraryTrack>,
)

/** What the library widgets need from the saved library. */
internal class ShelfLibrary(
    val tracks: List<LibraryTrack>,
    val linked: List<LibraryTrack> = emptyList(),
    val playlists: List<CustomPlaylist> = emptyList(),
    val stats: ListeningStatsData = ListeningStatsData(),
    val pins: List<SpeedDialPin> = emptyList(),
)

internal object WidgetShelf {
    /** Reads what the app has saved, so it works while the player is not running. */
    suspend fun library(context: Context, source: WidgetSource): ShelfLibrary {
        val localOnly = runCatching { SettingsRepository(context).settingsFlow.first().homeFeedMode == HomeFeedMode.LOCAL }.getOrDefault(false)
        fun List<LibraryTrack>.allowed() = if (localOnly) filter { it.canPlayOffline() } else this
        val needsLists = source == WidgetSource.PLAYLIST || source == WidgetSource.SPEED_DIAL
        val needsStats = source == WidgetSource.RECENT || source == WidgetSource.MOST_PLAYED
        return ShelfLibrary(
            tracks = LibraryIndexRepository(context).load().tracks.map { it.toLibraryTrack() }.allowed(),
            linked = LinkedTrackStore(File(context.filesDir, "linked_playlist_tracks.json")).load()
                .map { it.toLibraryTrack() }.allowed(),
            playlists = if (needsLists) PlaylistRepository(context).load() else emptyList(),
            stats = if (needsStats) ListeningStatsRepository(context).statsFlow.first() else ListeningStatsData(),
            pins = if (source == WidgetSource.SPEED_DIAL) SpeedDial.load(context).pins else emptyList(),
        )
    }

    fun items(library: ShelfLibrary, source: WidgetSource, playlistId: String, most: Int = MAX_SHELF_TILES): List<ShelfItem> {
        val byId by lazy {
            HashMap<String, LibraryTrack>().apply {
                library.linked.forEach { put(it.id, it) }
                library.tracks.forEach { put(it.id, it) }
            }
        }
        return when (source) {
            WidgetSource.RECENT -> songs(
                library.stats.playLog.asSequence().map { it.id }.distinct().mapNotNull { byId[it] }.take(most).toList(),
            )
            WidgetSource.MOST_PLAYED -> songs(
                library.stats.tracks.values.filter { it.plays > 0 }
                    .sortedWith(compareByDescending<TrackStatEntry> { it.plays }.thenByDescending { it.listenMs })
                    .asSequence().mapNotNull { byId[it.id] }.take(most).toList(),
            )
            WidgetSource.ADDED -> songs(newestAlbumsFirst(library.tracks, most))
            WidgetSource.PLAYLIST -> {
                val playlist = library.playlists.firstOrNull { it.id == playlistId } ?: return emptyList()
                songs(playlist.trackIds.asSequence().mapNotNull { byId[it] }.take(most).toList())
            }
            WidgetSource.ARTISTS -> artists(library.tracks, most)
            WidgetSource.SPEED_DIAL -> speedDial(library, byId, most)
        }
    }

    /** Every song plays on into the ones after it. */
    private fun songs(tracks: List<LibraryTrack>): List<ShelfItem> = tracks.mapIndexed { i, track ->
        ShelfItem(
            key = "song:${track.id}",
            title = track.title,
            subtitle = track.artist,
            open = "find:${track.title}",
            cover = track,
            tracks = tracks.drop(i),
        )
    }

    /** One song from each album, so ten new songs from one record are not ten equal covers. */
    private fun newestAlbumsFirst(tracks: List<LibraryTrack>, most: Int): List<LibraryTrack> =
        tracks.sortedByDescending { it.addedAtMs }
            .distinctBy { if (it.album.isBlank()) it.id else it.album.lowercase() }
            .take(most)

    /** Album artists with the most songs first. */
    private fun artists(tracks: List<LibraryTrack>, most: Int): List<ShelfItem> =
        tracks.groupBy { it.albumArtist.ifBlank { it.artist }.ifBlank { "Unknown Artist" } }
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<LibraryTrack>>> { it.value.size }.thenBy { it.key.lowercase() })
            .take(most)
            .map { (name, songs) ->
                ShelfItem(
                    key = "artist:$name",
                    title = name,
                    subtitle = if (songs.size == 1) "1 song" else "${songs.size} songs",
                    open = "library:ARTISTS:artist_$name",
                    cover = songs.first(),
                    tracks = songs,
                )
            }

    private fun speedDial(library: ShelfLibrary, byId: Map<String, LibraryTrack>, most: Int): List<ShelfItem> {
        fun list(category: LibraryCategory, kind: PinKind) =
            if (library.pins.none { it.kind == kind }) emptyList() else buildCategoryItems(
                queue = library.tracks,
                category = category,
                sortDescending = false,
                customPlaylists = library.playlists,
                linkedTracks = library.linked,
            ).second
        return resolveSpeedDial(
            pins = library.pins,
            playlists = list(LibraryCategory.PLAYLISTS, PinKind.PLAYLIST),
            albums = list(LibraryCategory.ALBUMS, PinKind.ALBUM),
            artists = list(LibraryCategory.ARTISTS, PinKind.ARTIST),
            songs = byId,
        ).take(most).mapNotNull { tile ->
            val cover = tile.art ?: tile.item?.primaryTrack ?: return@mapNotNull null
            val category = when (tile.pin.kind) {
                PinKind.PLAYLIST -> LibraryCategory.PLAYLISTS
                PinKind.ALBUM -> LibraryCategory.ALBUMS
                PinKind.ARTIST -> LibraryCategory.ARTISTS
                PinKind.SONG -> null
            }
            ShelfItem(
                key = "${tile.pin.kind}:${tile.pin.id}",
                title = tile.title,
                subtitle = tile.item?.subtitle ?: cover.artist,
                open = if (category == null) "find:${tile.title}" else "library:${category.name}:${tile.item?.id ?: tile.pin.id}",
                cover = cover,
                tracks = tile.item?.tracks ?: listOf(cover),
            )
        }
    }
}
