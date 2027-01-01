package app.dazzit.player.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.dazzit.player.dap.Action as DapAction
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.dap.dapTarget
import app.dazzit.player.dap.usingDapKeys
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDial
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.SpeedDialRules
import app.dazzit.player.data.SpeedDialState
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.playableTracks
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** Asks the Library screen to open a list or one of its items, used by pinned playlists and the start page. */
internal object LibraryOpenRequest {
    val place = MutableStateFlow<LibraryPlace?>(null)
}

internal data class LibraryPlace(val category: LibraryCategory, val itemId: String? = null)

/** A pin whose item exists right now. */
internal data class SpeedDialTile(
    val pin: SpeedDialPin,
    val title: String,
    val art: LibraryTrack?,
    val item: LibraryBrowserItem? = null,
)

/**
 * Pins that can be shown, in the order pinned. A pin with no item is only left out here; it stays
 * stored, because the library may simply not have loaded yet.
 */
internal fun resolveSpeedDial(
    pins: List<SpeedDialPin>,
    playlists: List<LibraryBrowserItem>,
    albums: List<LibraryBrowserItem>,
    artists: List<LibraryBrowserItem>,
    songs: Map<String, LibraryTrack>,
): List<SpeedDialTile> = pins.asSequence().mapNotNull { pin ->
    fun tile(item: LibraryBrowserItem?) = item?.let { SpeedDialTile(pin, it.title, it.primaryTrack, it) }
    when (pin.kind) {
        PinKind.SONG -> songs[pin.id]?.let { SpeedDialTile(pin, it.title, it) }
        PinKind.PLAYLIST -> {
            // A synced playlist gets a local copy with a "custom_playlist_" id once merged.
            val merged = pin.id
                .replaceFirst("ytm_playlist_", "custom_playlist_ytm_")
                .replaceFirst("spotify_playlist_", "custom_playlist_spotify_")
            tile(playlists.firstOrNull { it.id == pin.id } ?: playlists.firstOrNull { it.id == merged })
        }
        PinKind.ALBUM -> tile(
            albums.firstOrNull { it.id == pin.id }
                ?: albums.firstOrNull { it.title == pin.title && it.subtitle == pin.subtitle },
        )
        PinKind.ARTIST -> tile(artists.firstOrNull { it.id == pin.id })
    }
}.take(SpeedDialRules.SHOWN).toList()

@Composable
internal fun rememberSpeedDialState(): SpeedDialState {
    val context = LocalContext.current
    remember(context) { SpeedDial.load(context) }
    val state by SpeedDial.state.collectAsStateWithLifecycle()
    return state
}

@Composable
internal fun rememberSpeedDialTiles(
    uiState: DazzitUiState,
    pins: List<SpeedDialPin>,
    feed: MusicHomeFeedState,
): List<SpeedDialTile> = androidx.compose.runtime.key(feed) {
    val tiles by produceState(
        feed.dialTiles,
        pins, uiState.queue, uiState.savedTracks, uiState.youtubeLikedTracks, uiState.customPlaylists,
        uiState.spotifyPlaylists, uiState.youtubeMusicPlaylists, uiState.linkedTracks, uiState.localOnly,
        uiState.isStartupReady,
    ) {
        value = if (pins.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
            tilesFor(uiState, pins)
        }
        feed.dialTiles = value
        SpeedDial.shownCount = if (uiState.isStartupReady) value.size else null
    }
    tiles
}

private fun tilesFor(uiState: DazzitUiState, pins: List<SpeedDialPin>): List<SpeedDialTile> {
    val spotify = if (uiState.localOnly) emptyList() else uiState.spotifyPlaylists
    val youtube = if (uiState.localOnly) emptyList() else uiState.youtubeMusicPlaylists
    val pool = uiState.playableTracks(
        uiState.queue + uiState.savedTracks + uiState.youtubeLikedTracks + youtube.flatMap { it.tracks },
    ).distinctBy { it.id }

    fun items(category: LibraryCategory, kind: PinKind): List<LibraryBrowserItem> =
        if (pins.none { it.kind == kind }) emptyList() else buildCategoryItems(
            queue = if (category == LibraryCategory.PLAYLISTS) uiState.playableTracks(uiState.queue) else pool,
            category = category,
            sortDescending = false,
            customPlaylists = uiState.customPlaylists,
            spotifyPlaylists = spotify,
            youtubeMusicPlaylists = youtube,
            playlistCoverOverrides = uiState.settings.playlistCoverOverrides,
            linkedTracks = uiState.playableTracks(uiState.linkedTracks),
        ).second

    val songIds = pins.filter { it.kind == PinKind.SONG }.mapTo(HashSet()) { it.id }
    val songs = if (songIds.isEmpty()) emptyMap() else uiState.playableTracks(
        uiState.linkedTracks + spotify.flatMap { list -> list.tracks.map { it.toLibraryTrack() } } + pool,
    ).filter { it.id in songIds }.associateBy { it.id }

    return resolveSpeedDial(
        pins,
        playlists = items(LibraryCategory.PLAYLISTS, PinKind.PLAYLIST),
        albums = items(LibraryCategory.ALBUMS, PinKind.ALBUM),
        artists = items(LibraryCategory.ARTISTS, PinKind.ARTIST),
        songs = songs,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpeedDialRow(
    tiles: List<SpeedDialTile>,
    quickAddId: String?,
    showOnlineArt: Boolean,
    horizontalPadding: Dp,
    onOpen: (SpeedDialTile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keysActive = usingDapKeys()
    val listState = rememberLazyListState()
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth().dapScroll(listState, horizontal = true).testTag("home_speed_dial"),
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(tiles, key = { "${it.pin.kind}:${it.pin.id}" }) { tile ->
            var menuOpen by remember { mutableStateOf(false) }
            val playlistId = tile.item?.customPlaylistId
            val isQuickAdd = playlistId != null && playlistId == quickAddId
            val shape = if (tile.pin.kind == PinKind.ARTIST) CircleShape else ContinuousRoundedShape(12.dp)
            Box {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(
                        modifier = Modifier
                            .width(68.dp)
                            .applePressScale(0.97f)
                            .dapTarget { action ->
                                if (action == DapAction.RADIAL_MENU) {
                                    menuOpen = true
                                    true
                                } else false
                            }
                            .combinedClickable(
                                onClickLabel = "Open ${tile.title}",
                                onLongClickLabel = "Pin options",
                                onLongClick = { menuOpen = true },
                                onClick = { onOpen(tile) },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box {
                            StitchTrackArtwork(
                                uri = tile.art?.uri,
                                contentDescription = null,
                                modifier = Modifier.size(60.dp).clip(shape),
                                maxDimPx = 192,
                                coverUrl = if (showOnlineArt) tile.art?.coverUrl.orEmpty() else "",
                            )
                            if (isQuickAdd) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.PlaylistAdd,
                                    contentDescription = "Quick add",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(20.dp)
                                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                                        .padding(3.dp),
                                )
                            }
                        }
                        Text(
                            tile.title,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (keysActive) {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(44.dp).testTag("speed_dial_more_${tile.pin.id}"),
                        ) {
                            Icon(
                                Icons.Outlined.MoreHoriz,
                                contentDescription = "Options for ${tile.title}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                HigPopoverMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (playlistId != null) {
                        HigMenuItem(
                            title = if (isQuickAdd) "Stop quick add" else "Use for quick add",
                            onClick = {
                                menuOpen = false
                                if (isQuickAdd) SpeedDial.clearQuickAdd(context) else {
                                    // Re-point the pin first if it was made before the local copy existed.
                                    SpeedDial.unpin(context, tile.pin.kind, tile.pin.id)
                                    SpeedDial.setQuickAdd(context, playlistId, tile.title)
                                }
                            },
                        )
                    }
                    HigMenuItem(
                        title = "Unpin",
                        onClick = {
                            menuOpen = false
                            SpeedDial.unpin(context, tile.pin.kind, tile.pin.id)
                        },
                        showDivider = false,
                    )
                }
            }
        }
    }
}
