package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.spotlightAnchorBounds
import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.data.AlbumGrouping
import app.dazzit.player.stream.catalogue
import app.dazzit.player.stream.isOffline
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hasEditableTags
import app.dazzit.player.ui.localCandidates
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.components.BatchActionPopupHost
import app.dazzit.player.ui.components.BatchSelectionFloatingBar
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.dragSlideBatchSelection
import app.dazzit.player.ui.components.rememberBatchTrackSelectionState
import app.dazzit.player.ui.components.stableItemKeys
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

internal fun DazzitUiState.detailLibraryTracks(): List<LibraryTrack> {
    val candidates = if (localOnly) localCandidates().map { track ->
        val url = track.coverUrl
        if (url.startsWith("https:", true) || url.startsWith("http:", true) || url.startsWith("//")) {
            track.copy(coverUrl = "")
        } else track
    } else (queue.asSequence() + savedTracks.asSequence()).distinctBy { it.id }
    return candidates.filterNot { it.isReferenceTone }.toList()
}

@Composable
internal fun rememberDetailLibrary(uiState: DazzitUiState) =
    remember(uiState.localOnly, uiState.queue, uiState.savedTracks, uiState.youtubeLikedTracks) {
        uiState.detailLibraryTracks()
    }

internal suspend fun loadDetailCatalogue(
    localOnly: () -> Boolean,
    onFailure: () -> Unit = {},
    search: () -> List<LibraryTrack>,
): List<LibraryTrack> {
    val results = try {
        app.dazzit.player.net.withCancellableHttp {
            runInterruptible(Dispatchers.IO) { if (localOnly()) emptyList() else search() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        onFailure()
        emptyList()
    }
    return if (localOnly()) emptyList() else results
}

internal class DetailResults(val catalogue: DetailCatalogue, val retry: () -> Unit)

/**
 * Online results for a page, kept by its back stack entry so returning or rotating does not search
 * again. Local mode drops them. Another account searches afresh.
 */
@Composable
internal fun rememberDetailCatalogue(
    vm: DazzitViewModel,
    localOnly: Boolean,
    query: String,
): DetailResults {
    val model = viewModel<DetailPageModel>()
    // Reading the session redraws on sign-in and sign-out. The generation names the account.
    vm.musicLogin.session
    val account = vm.musicLogin.playbackGeneration
    val idle = localOnly || query.isBlank()
    LaunchedEffect(model, idle, query, account) {
        if (idle) {
            model.clear()
        } else {
            model.load(query to account) {
                var failed = false
                val tracks = loadDetailCatalogue({ vm.uiState.value.localOnly }, { failed = true }) {
                    catalogue(query, vm.musicLogin.session)
                }
                val failure = when {
                    !failed -> null
                    isOffline(vm.getApplication<Application>()) -> DetailFailure.OFFLINE
                    else -> DetailFailure.FAILED
                }
                DetailCatalogue(tracks, failure)
            }
        }
    }
    return DetailResults(if (idle) DetailCatalogue(emptyList()) else model.catalogue, model::retry)
}

internal fun selectedAlbumTracks(
    library: List<LibraryTrack>,
    albumTitle: String,
    artistName: String,
): List<LibraryTrack> {
    val title = albumTitle.trim()
    val artist = artistName.trim()
    if (title.isEmpty() || artist.isEmpty()) return emptyList()
    fun artistKey(name: String) = if (AlbumGrouping.isExplicitVariousArtists(name)) {
        AlbumGrouping.VARIOUS_ARTISTS
    } else name.trim().lowercase()

    // A track menu passes the performer, which may be a guest on a compilation.
    // Resolve that credit to one album artist before including the other performers.
    val releases = library.filter { it.album.trim().equals(title, ignoreCase = true) }
        .groupBy { artistKey(it.albumArtist.ifBlank { it.artist }) }
    val key = artistKey(artist)
    return releases[key] ?: releases.values.singleOrNull { tracks ->
        tracks.any { it.artist.trim().equals(artist, ignoreCase = true) }
    }.orEmpty()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumDetailScreen(
    albumTitle: String,
    artistName: String,
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onPlayTrackList: (List<LibraryTrack>, Int, Boolean) -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onEnqueueTrack: (LibraryTrack) -> Unit,
    onPlayNext: (LibraryTrack) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onOpenExploreQuery: (String) -> Unit,
    onShareTrack: (LibraryTrack) -> Unit,
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit,
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit,
) {
    val vm = playerModel()
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding
    val extraActions = LocalPlayerExtraActions.current

    val library = rememberDetailLibrary(uiState)
    val query = listOf(albumTitle, artistName).filter { it.isNotBlank() }.joinToString(" ")
    val results = rememberDetailCatalogue(vm, uiState.localOnly, query)
    val remoteTracks = results.catalogue.tracks.orEmpty()
    val isLoading = results.catalogue.loading
    var spotlightTarget by remember(uiState.localOnly) { mutableStateOf<SpotlightMenuTarget?>(null) }

    val listState = rememberLazyListState()
    val batchSelection = rememberBatchTrackSelectionState()

    BackHandler(enabled = batchSelection.isActive && !batchSelection.isMenuOpen) {
        batchSelection.clear()
    }

    val localTracks = remember(albumTitle, artistName, library) {
        selectedAlbumTracks(library, albumTitle, artistName)
    }
    val editableTracks = remember(localTracks) {
        localTracks.filter { it.hasEditableTags() }
    }
    val page = remember(localTracks, remoteTracks, albumTitle, artistName) {
        albumPageTracks(localTracks, remoteTracks, albumTitle, artistName)
    }

    var sortOption by rememberSaveable { mutableStateOf(uiState.settings.detailSortOption) }
    var sortAscending by rememberSaveable { mutableStateOf(true) }
    val tracks = remember(page, sortOption, sortAscending, uiState.playCountsById) {
        app.dazzit.player.ui.components.sortLibraryTracks(
            tracks = page.tracks,
            option = sortOption,
            ascending = sortAscending,
            playCountsById = uiState.playCountsById,
            query = albumTitle,
        )
    }
    val trackKeys = remember(tracks) { stableItemKeys(tracks, "alb_t_") { it.id } }
    // Renaming the album moves its songs to a page of their own, so this one has nothing left to show.
    var hadTracks by remember(albumTitle, artistName, uiState.localOnly) { mutableStateOf(false) }
    LaunchedEffect(albumTitle, artistName, uiState.localOnly, tracks.isEmpty(), isLoading) {
        if (tracks.isNotEmpty()) hadTracks = true else if (hadTracks && !isLoading) onBack()
    }
    val lead = tracks.firstOrNull()
    val effectiveArtist = artistName.ifBlank { lead?.artist.orEmpty() }
    val meta = remember(page, isLoading) {
        if (!page.isAlbum) "" else detailMeta(
            releaseYear(page.tracks.map { it.releaseDate }),
            songCount(page.tracks.size),
            detailLength(page.tracks.map { it.durationMs }),
        )
    }
    val status = detailStatus(isLoading, results.catalogue.failure, tracks.isNotEmpty())
    val tint = rememberDetailTint(lead)

    val openSpotlight: (LibraryTrack) -> Unit = { track ->
        spotlightTarget = SpotlightMenuTarget(
            track = track,
            badge = track.codec.name,
            actions = buildStandardTrackSpotlightActions(
                track = track,
                onAddToQueue = onEnqueueTrack,
                onAddToPlaylist = { t ->
                    val firstPl = uiState.customPlaylists.firstOrNull()
                    if (firstPl != null) {
                        onAddTrackToPlaylist(firstPl.id, t)
                    } else {
                        onCreatePlaylist(albumTitle.take(24), listOf(t))
                    }
                },
                onPlayNext = onPlayNext,
                onStartRadio = extraActions.onStartTrackRadio,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                onDownload = vm::downloadStreamTrack,
                onShare = onShareTrack,
            ),
        )
    }

    SpotlightContextMenuHost(
        selection = batchSelection,
        target = spotlightTarget,
        onDismiss = { spotlightTarget = null },
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(detailBackground())
                .testTag("album_detail_screen"),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxSize()
                    .align(Alignment.TopCenter)
                    .dragSlideBatchSelection(
                        listState = listState,
                        orderedTracks = tracks,
                        selectionState = batchSelection,
                        keyToTrackId = { key ->
                            (key as? String)?.takeIf { it.startsWith("alb_t_") }?.substringAfter(':')
                        },
                        onSingleLongPress = openSpotlight,
                    ),
                contentPadding = PaddingValues(bottom = if (batchSelection.isActive) 112.dp else HigSpacing.x3),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                item(key = "album_header") {
                    val artistLink: (@Composable () -> Unit)? = if (effectiveArtist.isBlank()) null else {
                        {
                            TextButton(
                                onClick = { onOpenArtist(effectiveArtist) },
                                modifier = Modifier.heightIn(min = HigSpacing.minTouch).testTag("album_header_artist_link"),
                            ) {
                                Text(
                                    text = effectiveArtist,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    DetailHeader(
                        listState = listState,
                        tint = tint,
                        art = { art ->
                            if (lead != null) {
                                DetailArt(
                                    track = lead,
                                    description = albumTitle,
                                    maxDimPx = 512,
                                    modifier = art
                                        .spotlightAnchorBounds(lead.id)
                                        .combinedClickable(
                                            onClickLabel = "Play album",
                                            onLongClickLabel = "More actions",
                                            onClick = { onPlayTrackList(tracks, 0, false) },
                                            onLongClick = { openSpotlight(lead) },
                                        )
                                        .testTag("album_sharp_cover"),
                                )
                            } else if (isLoading) {
                                DetailArtPlaceholder(art)
                            } else {
                                Box(art)
                            }
                        },
                        artShape = AlbumCoverShape,
                        kicker = "ALBUM",
                        title = albumTitle,
                        titleTag = "album_header_title",
                        meta = meta,
                        canPlay = tracks.isNotEmpty(),
                        onPlay = { onPlayTrackList(tracks, 0, false) },
                        onShuffle = { onPlayTrackList(tracks, 0, true) },
                        playTag = "album_play_btn",
                        shuffleTag = "album_shuffle_btn",
                        subtitle = artistLink,
                    )
                }

                if (status != DetailStatus.READY) {
                    item(key = "album_status") {
                        DetailStatusBody(
                            status = status,
                            horizontalPadding = hPad,
                            numbered = true,
                            emptyTitle = "No songs found",
                            emptyBody = "Nothing here matches this album.",
                            onRetry = results.retry,
                        )
                    }
                } else {
                    if (results.catalogue.failure != null) {
                        item(key = "album_partial") {
                            DetailMessage("Online songs didn't load", "Showing your library.", hPad, results.retry)
                        }
                    }
                    if (!page.isAlbum) {
                        item(key = "album_search_title") { DetailSectionTitle("Search results", hPad) }
                    }
                    if (tracks.size > 1) {
                        item(key = "album_sort_bar") {
                            app.dazzit.player.ui.components.DetailSortBar(
                                selected = sortOption,
                                ascending = sortAscending,
                                onSelect = { opt ->
                                    sortOption = opt
                                    sortAscending = opt == app.dazzit.player.data.DetailSortOption.ALPHABET
                                    vm.setDetailSortOption(opt)
                                },
                                onToggleOrder = { sortAscending = !sortAscending },
                                modifier = Modifier.padding(horizontal = hPad),
                            )
                        }
                    }
                    itemsIndexed(
                        tracks,
                        key = { index, _ -> trackKeys[index] },
                        contentType = { _, _ -> "album_track" },
                    ) { idx, track ->
                        DetailTrackRow(
                            track = track,
                            subtitle = detailMeta(track.artist, if (track.codec.isLossless()) track.codec.name else ""),
                            number = idx + 1,
                            isCurrent = uiState.activeTrack?.id == track.id,
                            isPlaying = uiState.isPlaying,
                            isSelected = batchSelection.isSelected(track.id),
                            batchMode = batchSelection.isActive,
                            horizontalPadding = hPad,
                            onClick = {
                                if (batchSelection.isActive) batchSelection.toggle(track.id)
                                else onPlayTrackList(tracks, idx, false)
                            },
                            onLongClick = {
                                if (batchSelection.isActive) batchSelection.toggle(track.id)
                                else openSpotlight(track)
                            },
                            onMore = { openSpotlight(track) },
                            modifier = Modifier.testTag("album_track_row_$idx"),
                        )
                    }
                }

                item(key = "album_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(HigSpacing.x2))
                }
            }

            DetailTopBar(
                title = albumTitle,
                listState = listState,
                tint = tint,
                onBack = onBack,
                backTag = "album_back_btn",
                menu = { close ->
                    if (lead != null && !uiState.localOnly) {
                        HigMenuItem("Album radio", onClick = { close(); extraActions.onStartTrackRadio(lead) })
                    }
                    if (effectiveArtist.isNotBlank()) {
                        HigMenuItem("Go to artist", onClick = { close(); onOpenArtist(effectiveArtist) })
                        HigMenuItem("Search this artist", onClick = { close(); onOpenExploreQuery(effectiveArtist) })
                    }
                    if (page.isAlbum && !uiState.localOnly && tracks.any { it.uri == null && it.videoId != null }) {
                        HigMenuItem(
                            "Download album",
                            onClick = {
                                close()
                                val name = listOf(artistName, albumTitle).filter { it.isNotBlank() }.joinToString(" - ")
                                vm.downloadCollection(name, "album:$artistName\n$albumTitle", tracks, tracks)
                            },
                        )
                    }
                    if (editableTracks.isNotEmpty()) {
                        HigMenuItem(
                            "Edit tags",
                            onClick = { close(); extraActions.onEditTags(editableTracks) },
                            modifier = Modifier.testTag("album_edit_tags_btn"),
                        )
                    }
                },
            )

            BatchSelectionFloatingBar(
                selectedCount = batchSelection.count,
                totalCount = tracks.size,
                onSelectAll = { batchSelection.selectAll(tracks) },
                onClear = { batchSelection.clear() },
                onOpenBatchMenu = { batchSelection.isMenuOpen = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = hPad, vertical = 14.dp),
            )

            BatchActionPopupHost(
                selectionState = batchSelection,
                allTracks = tracks,
                customPlaylists = uiState.customPlaylists,
                onAddToPlaylist = vm::batchAddTracksToPlaylist,
                onCreatePlaylist = onCreatePlaylist,
                onAddToLibrarySaved = vm::batchSaveTracksToLibrary,
                onAddToLikes = vm::batchLikeTracks,
                onDownloadTracks = { picked ->
                    val name = listOf(artistName, albumTitle).filter { it.isNotBlank() }.joinToString(" - ")
                    vm.downloadCollection(name, "album:$artistName\n$albumTitle", picked, tracks)
                },
            )
        }
    }
}
