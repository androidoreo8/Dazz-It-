package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoSmStyle

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RadioStationScreen(
    seedTitle: String,
    seedArtist: String,
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onPlayTrackList: (List<LibraryTrack>, Int, Boolean) -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onEnqueueTrack: (LibraryTrack) -> Unit,
    onPlayNext: (LibraryTrack) -> Unit,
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

    // 0f = Familiar (Cloud-heavy), 1f = Adventurous (Discovery-heavy)
    var adventureLevel by rememberSaveable(seedTitle, seedArtist) { mutableFloatStateOf(0.55f) }
    val all = rememberDetailLibrary(uiState)
    val query = listOf(seedArtist, seedTitle, "radio mix").filter { it.isNotBlank() }.joinToString(" ")
    val results = rememberDetailCatalogue(vm, uiState.localOnly, query)
    val discoveryPool = results.catalogue.tracks.orEmpty()
    val isLoading = results.catalogue.loading
    var spotlightTarget by remember(uiState.localOnly) { mutableStateOf<SpotlightMenuTarget?>(null) }

    val cloudPool = remember(all, seedArtist, seedTitle) {
        val direct = all.filter {
            (seedArtist.isNotBlank() && it.artist.contains(seedArtist, ignoreCase = true)) ||
                (seedTitle.isNotBlank() && it.title.contains(seedTitle, ignoreCase = true))
        }
        (direct + all.filterNot { it in direct }).take(16)
    }

    // Blend cloud vs. discovery transparently according to the Familiar <-> Adventurous slider
    val stationQueue = remember(cloudPool, discoveryPool, adventureLevel) {
        val total = 18
        val discoveryTarget = (total * adventureLevel).toInt().coerceIn(0, discoveryPool.size)
        val cloudTarget = (total - discoveryTarget).coerceIn(0, cloudPool.size)
        val clouds = cloudPool.take(cloudTarget).map { it to false }
        val discoveries = discoveryPool.take(discoveryTarget).map { it to true }
        val blended = mutableListOf<Pair<LibraryTrack, Boolean>>()
        val maxLen = maxOf(clouds.size, discoveries.size)
        for (i in 0 until maxLen) {
            if (adventureLevel >= 0.5f) {
                discoveries.getOrNull(i)?.let(blended::add)
                clouds.getOrNull(i)?.let(blended::add)
            } else {
                clouds.getOrNull(i)?.let(blended::add)
                discoveries.getOrNull(i)?.let(blended::add)
            }
        }
        blended.distinctBy { it.first.videoId ?: it.first.id }
    }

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
                        onCreatePlaylist("${seedTitle.take(18)} Mix", listOf(t))
                    }
                },
                onPlayNext = onPlayNext,
                onPlayNow = onSelectTrack,
                onStartRadio = extraActions.onStartTrackRadio,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                onDownload = vm::downloadStreamTrack,
                onShare = onShareTrack,
            ),
        )
    }

    val listState = rememberLazyListState()
    val batchSelection = rememberBatchTrackSelectionState()
    val stationTracks = remember(stationQueue) { stationQueue.map { it.first } }

    val title = seedTitle.ifBlank { seedArtist.ifBlank { "Station" } }
    val lead = stationTracks.firstOrNull()
    val tint = rememberDetailTint(lead)
    val status = detailStatus(isLoading, results.catalogue.failure, stationTracks.isNotEmpty())

    BackHandler(enabled = batchSelection.isActive && !batchSelection.isMenuOpen) {
        batchSelection.clear()
    }

    SpotlightContextMenuHost(
        target = spotlightTarget,
        onDismiss = { spotlightTarget = null },
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(detailBackground())
                .testTag("radio_station_screen"),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxSize()
                    .align(Alignment.TopCenter)
                    .dragSlideBatchSelection(
                        listState = listState,
                        orderedTracks = stationTracks,
                        selectionState = batchSelection,
                        keyToTrackId = { key ->
                            val s = key as? String ?: return@dragSlideBatchSelection null
                            if (!s.startsWith("rad_")) return@dragSlideBatchSelection null
                            val idx = s.substringAfterLast('_').toIntOrNull() ?: return@dragSlideBatchSelection null
                            stationTracks.getOrNull(idx)?.id
                        },
                        onSingleLongPress = openSpotlight,
                    ),
                contentPadding = PaddingValues(bottom = if (batchSelection.isActive) 112.dp else HigSpacing.x3),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                item(key = "radio_seed_header") {
                    DetailHeader(
                        listState = listState,
                        tint = tint,
                        art = { art ->
                            if (lead != null) {
                                DetailArt(lead, description = null, maxDimPx = 512, modifier = art)
                            } else if (isLoading) {
                                DetailArtPlaceholder(art)
                            } else {
                                Box(art)
                            }
                        },
                        artShape = AlbumCoverShape,
                        kicker = "STATION",
                        title = title,
                        titleTag = "radio_seed_title",
                        meta = if (stationTracks.isEmpty()) "" else detailMeta(
                            songCount(stationTracks.size),
                            detailLength(stationTracks.map { it.durationMs }),
                        ),
                        canPlay = stationTracks.isNotEmpty(),
                        onPlay = { onPlayTrackList(stationTracks, 0, false) },
                        onShuffle = { onPlayTrackList(stationTracks, 0, true) },
                        playTag = "radio_play_station_btn",
                        shuffleTag = "radio_shuffle_btn",
                    )
                }

                item(key = "radio_blend") {
                    // Familiar <-> Adventurous blend of library and online songs
                    Column(modifier = Modifier.padding(horizontal = hPad)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Familiar",
                                style = MonoSmStyle,
                                color = if (adventureLevel < 0.5f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Adventurous",
                                style = MonoSmStyle,
                                color = if (adventureLevel >= 0.5f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HigSlider(
                            value = adventureLevel,
                            onValueChange = { adventureLevel = it },
                            valueRange = 0f..1f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("radio_vibe_slider"),
                        )
                    }
                }

                if (status != DetailStatus.READY) {
                    item(key = "radio_status") {
                        DetailStatusBody(
                            status = status,
                            horizontalPadding = hPad,
                            numbered = false,
                            emptyTitle = "No songs for this station",
                            emptyBody = "Try the slider, or start from another song.",
                            onRetry = results.retry,
                        )
                    }
                } else {
                    if (results.catalogue.failure != null) {
                        item(key = "radio_partial") {
                            DetailMessage("Online songs didn't load", "Showing your library.", hPad, results.retry)
                        }
                    }
                    itemsIndexed(stationQueue, key = { idx, pair -> "rad_${pair.first.id}_$idx" }) { idx, (track, isDiscovery) ->
                        DetailTrackRow(
                            track = track,
                            subtitle = detailMeta(track.artist, if (isDiscovery) "Discovery" else "Library"),
                            isCurrent = uiState.activeTrack?.id == track.id,
                            isPlaying = uiState.isPlaying,
                            isSelected = batchSelection.isSelected(track.id),
                            batchMode = batchSelection.isActive,
                            horizontalPadding = hPad,
                            onClick = {
                                if (batchSelection.isActive) batchSelection.toggle(track.id)
                                else onPlayTrackList(stationTracks, idx, false)
                            },
                            onLongClick = {
                                if (batchSelection.isActive) batchSelection.toggle(track.id)
                                else openSpotlight(track)
                            },
                            onMore = { openSpotlight(track) },
                            modifier = Modifier.testTag("radio_queue_row_$idx"),
                        )
                    }
                }

                item(key = "radio_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(HigSpacing.x2))
                }
            }

            DetailTopBar(
                title = title,
                listState = listState,
                tint = tint,
                onBack = onBack,
                backTag = "radio_back_btn",
                menu = if (seedArtist.isBlank()) null else ({ close ->
                    HigMenuItem("Go to artist", onClick = { close(); onOpenArtist(seedArtist) }, showDivider = false)
                }),
            )

            BatchSelectionFloatingBar(
                selectedCount = batchSelection.count,
                totalCount = stationTracks.size,
                onSelectAll = { batchSelection.selectAll(stationTracks) },
                onClear = { batchSelection.clear() },
                onOpenBatchMenu = { batchSelection.isMenuOpen = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = hPad, vertical = 14.dp),
            )

            BatchActionPopupHost(
                selectionState = batchSelection,
                allTracks = stationTracks,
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
