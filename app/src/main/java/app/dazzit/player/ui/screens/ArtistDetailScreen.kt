package app.dazzit.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.ArtistSplitter
import app.dazzit.player.data.DetailSortOption
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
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
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MetaPillShape

/** Songs shown before "Show all". */
private const val TOP_SONGS = 5

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistDetailScreen(
    artistName: String,
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onEnqueueTrack: (LibraryTrack) -> Unit,
    onPlayNext: (LibraryTrack) -> Unit,
    onStartArtistRadio: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onShareTrack: (LibraryTrack) -> Unit,
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit,
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit,
) {
    val vm = playerModel()
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding
    val extraActions = LocalPlayerExtraActions.current

    val library = rememberDetailLibrary(uiState)
    val results = rememberDetailCatalogue(vm, uiState.localOnly, artistName)
    val remoteTracks = results.catalogue.tracks.orEmpty()
    val isLoading = results.catalogue.loading
    var spotlightTarget by remember(uiState.localOnly) { mutableStateOf<SpotlightMenuTarget?>(null) }
    var showDiscography by rememberSaveable { mutableStateOf(false) }
    var showAll by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val batchSelection = rememberBatchTrackSelectionState()

    BackHandler(enabled = batchSelection.isActive && !batchSelection.isMenuOpen) {
        batchSelection.clear()
    }

    val cloudTracks = remember(artistName, library) {
        library.filter { it.artist.contains(artistName, ignoreCase = true) }
    }

    var sortOption by rememberSaveable { mutableStateOf(uiState.settings.detailSortOption) }
    var sortAscending by rememberSaveable { mutableStateOf(true) }
    val allArtistTracks = remember(cloudTracks, remoteTracks, sortOption, sortAscending, uiState.playCountsById) {
        val merged = (cloudTracks + artistPageTracks(remoteTracks, artistName)).distinctBy { it.videoId ?: "${it.title.lowercase()}|${it.artist.lowercase()}" }
        app.dazzit.player.ui.components.sortLibraryTracks(
            tracks = merged,
            option = sortOption,
            ascending = sortAscending,
            playCountsById = uiState.playCountsById,
            query = artistName,
        )
    }
    val heroTrack = allArtistTracks.firstOrNull()
    val shownSongs = remember(allArtistTracks, showAll) {
        if (showAll) allArtistTracks else allArtistTracks.take(TOP_SONGS)
    }
    val songKeys = remember(shownSongs) { stableItemKeys(shownSongs, "art_t_") { it.id } }
    val releases = remember(allArtistTracks) { artistReleases(allArtistTracks) }
    val collaborators = remember(allArtistTracks, artistName) {
        val seen = hashSetOf(artistName.trim().lowercase(java.util.Locale.ROOT))
        allArtistTracks
            .flatMap { ArtistSplitter.split(it.artist) }
            .map { it.trim() }
            .filter {
                it.isNotEmpty() && it != ArtistSplitter.UNKNOWN_ARTIST &&
                    seen.add(it.lowercase(java.util.Locale.ROOT))
            }
    }
    val meta = detailMeta(
        if (releases.isEmpty()) "" else if (releases.size == 1) "1 release" else "${releases.size} releases",
        if (allArtistTracks.isEmpty()) "" else songCount(allArtistTracks.size),
        if (cloudTracks.isEmpty()) "" else "${cloudTracks.size} in your library",
    )
    val status = detailStatus(isLoading, results.catalogue.failure, allArtistTracks.isNotEmpty())
    val tint = rememberDetailTint(heroTrack)

    fun showActions(track: LibraryTrack, tapPlays: Boolean) {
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
                        onCreatePlaylist(artistName.take(24), listOf(t))
                    }
                },
                onPlayNext = onPlayNext,
                onPlayNow = if (tapPlays) null else onSelectTrack,
                onStartRadio = extraActions.onStartTrackRadio,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                onDownload = vm::downloadStreamTrack,
                onShare = onShareTrack,
            ),
        )
    }

    val openSpotlight: (LibraryTrack) -> Unit = { showActions(it, tapPlays = true) }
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
                .testTag("artist_detail_screen"),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxSize()
                    .align(Alignment.TopCenter)
                    .dragSlideBatchSelection(
                        listState = listState,
                        orderedTracks = shownSongs,
                        selectionState = batchSelection,
                        keyToTrackId = { key ->
                            (key as? String)?.takeIf { it.startsWith("art_t_") }?.substringAfter(':')
                        },
                        onSingleLongPress = openSpotlight,
                    ),
                contentPadding = PaddingValues(bottom = if (batchSelection.isActive) 112.dp else HigSpacing.x3),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                item(key = "artist_header") {
                    DetailHeader(
                        listState = listState,
                        tint = tint,
                        art = { art ->
                            if (heroTrack != null) {
                                DetailArt(heroTrack, artistName, maxDimPx = 480, modifier = art)
                            } else if (isLoading) {
                                DetailArtPlaceholder(art, DetailRoundArt)
                            } else {
                                Box(art)
                            }
                        },
                        artShape = DetailRoundArt,
                        kicker = "ARTIST",
                        title = artistName,
                        titleTag = "artist_header_name",
                        meta = meta,
                        canPlay = allArtistTracks.isNotEmpty(),
                        onPlay = { vm.playTrackList(allArtistTracks, 0, false) },
                        onShuffle = { vm.playTrackList(allArtistTracks, 0, true) },
                        playTag = "artist_play_all_cta",
                        shuffleTag = "artist_shuffle_cta",
                    )
                }

                if (status != DetailStatus.READY) {
                    item(key = "artist_status") {
                        DetailStatusBody(
                            status = status,
                            horizontalPadding = hPad,
                            numbered = false,
                            emptyTitle = "No songs found",
                            emptyBody = "Nothing here matches this artist.",
                            onRetry = results.retry,
                        )
                    }
                } else {
                    if (results.catalogue.failure != null) {
                        item(key = "artist_partial") {
                            DetailMessage("Online songs didn't load", "Showing your library.", hPad, results.retry)
                        }
                    }
                    item(key = "artist_songs_title") {
                        DetailSectionTitle(
                            text = if (remoteTracks.isNotEmpty() && sortOption == DetailSortOption.RELEVANCE) "Top songs" else "Songs",
                            horizontalPadding = hPad,
                            actionLabel = if (allArtistTracks.size <= TOP_SONGS) null
                            else if (showAll) "Show less" else "Show all",
                            onAction = {
                                batchSelection.clear()
                                showAll = !showAll
                            },
                        )
                    }
                    if (showAll && allArtistTracks.size > 1) {
                        item(key = "artist_sort_bar") {
                            app.dazzit.player.ui.components.DetailSortBar(
                                selected = sortOption,
                                ascending = sortAscending,
                                onSelect = { opt ->
                                    sortOption = opt
                                    sortAscending = opt == DetailSortOption.ALPHABET
                                    vm.setDetailSortOption(opt)
                                },
                                onToggleOrder = { sortAscending = !sortAscending },
                                modifier = Modifier.padding(horizontal = hPad),
                            )
                        }
                    }
                    itemsIndexed(
                        shownSongs,
                        key = { index, _ -> songKeys[index] },
                        contentType = { _, _ -> "artist_track" },
                    ) { index, track ->
                        DetailTrackRow(
                            track = track,
                            subtitle = detailMeta(
                                track.album.ifBlank { track.artist },
                                if (track.codec.isLossless()) track.codec.name else "",
                            ),
                            isCurrent = uiState.activeTrack?.id == track.id,
                            isPlaying = uiState.isPlaying,
                            isSelected = batchSelection.isSelected(track.id),
                            batchMode = batchSelection.isActive,
                            horizontalPadding = hPad,
                            onClick = {
                                if (batchSelection.isActive) batchSelection.toggle(track.id)
                                else onSelectTrack(track)
                            },
                            onLongClick = {
                                if (batchSelection.isActive) batchSelection.toggle(track.id)
                                else openSpotlight(track)
                            },
                            onMore = { openSpotlight(track) },
                            modifier = Modifier.testTag("artist_track_row_$index"),
                        )
                    }

                    if (releases.isNotEmpty()) {
                        item(key = "artist_releases_title") { DetailSectionTitle("Albums and singles", hPad) }
                        item(key = "artist_releases") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(releases, key = { "rel_${it.first}" }) { (album, songs) ->
                                    DetailShelfCard(
                                        title = album,
                                        subtitle = songCount(songs.size),
                                        track = songs.first(),
                                        onClick = { onOpenAlbum(album, artistName) },
                                        onLongClick = { showActions(songs.first(), tapPlays = false) },
                                    )
                                }
                            }
                        }
                    }

                    if (collaborators.isNotEmpty()) {
                        item(key = "artist_collaborators_title") { DetailSectionTitle("Collaborators", hPad) }
                        item(key = "artist_collaborators") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(collaborators, key = { "guest_$it" }) { name ->
                                    Surface(
                                        shape = MetaPillShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = HigSpacing.minTouch)
                                            .clip(MetaPillShape)
                                            .clickable { onOpenArtist(name) }
                                            .testTag("guest_collaborator_$name"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = name,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 220.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "artist_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(HigSpacing.x2))
                }
            }

            DetailTopBar(
                title = artistName,
                listState = listState,
                tint = tint,
                onBack = onBack,
                backTag = "artist_back_btn",
                menu = { close ->
                    HigMenuItem(
                        "Artist radio",
                        onClick = { close(); onStartArtistRadio(artistName) },
                        modifier = Modifier.testTag("artist_play_radio_cta"),
                        showDivider = heroTrack != null,
                    )
                    if (heroTrack != null) {
                        HigMenuItem(
                            "Discography",
                            onClick = { close(); showDiscography = true },
                            modifier = Modifier.testTag("artist_discography_pill_btn"),
                            showDivider = false,
                        )
                    }
                },
            )

            if (showDiscography) {
                app.dazzit.player.ui.components.ArtistDiscographySheet(
                    artistName = artistName,
                    allTracks = library,
                    onPlayTrack = { t -> onSelectTrack(t) },
                    onDismiss = { showDiscography = false },
                )
            }

            BatchSelectionFloatingBar(
                selectedCount = batchSelection.count,
                totalCount = shownSongs.size,
                onSelectAll = { batchSelection.selectAll(shownSongs) },
                onClear = { batchSelection.clear() },
                onOpenBatchMenu = { batchSelection.isMenuOpen = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = hPad, vertical = 14.dp),
            )

            BatchActionPopupHost(
                selectionState = batchSelection,
                allTracks = shownSongs,
                customPlaylists = uiState.customPlaylists,
                onAddToPlaylist = vm::batchAddTracksToPlaylist,
                onCreatePlaylist = onCreatePlaylist,
                onAddToLibrarySaved = vm::batchSaveTracksToLibrary,
                onAddToLikes = vm::batchLikeTracks,
                onDownloadTracks = vm::batchDownloadTracks,
            )
        }
    }
}
