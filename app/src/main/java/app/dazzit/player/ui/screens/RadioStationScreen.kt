package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.stream.catalogue
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import androidx.compose.ui.graphics.Color
import app.dazzit.player.ui.components.BatchActionPopupHost
import app.dazzit.player.ui.components.BatchSelectionCheckBadge
import app.dazzit.player.ui.components.BatchSelectionFloatingBar
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.dragSlideBatchSelection
import app.dazzit.player.ui.components.rememberBatchTrackSelectionState
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    var adventureLevel by remember(seedTitle, seedArtist) { mutableFloatStateOf(0.55f) }
    var discoveryPool by remember(seedTitle, seedArtist) { mutableStateOf<List<LibraryTrack>>(emptyList()) }
    var isLoading by remember(seedTitle, seedArtist) { mutableStateOf(true) }
    var spotlightTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }

    val cloudPool = remember(uiState.queue, uiState.savedTracks, seedArtist, seedTitle) {
        val all = (uiState.queue + uiState.savedTracks).filter { !it.isReferenceTone }.distinctBy { it.id }
        val direct = all.filter {
            (seedArtist.isNotBlank() && it.artist.contains(seedArtist, ignoreCase = true)) ||
                (seedTitle.isNotBlank() && it.title.contains(seedTitle, ignoreCase = true))
        }
        (direct + all.filterNot { it in direct }).take(16)
    }

    LaunchedEffect(seedTitle, seedArtist) {
        isLoading = true
        val query = listOf(seedArtist, seedTitle, "radio mix")
            .filter { it.isNotBlank() }
            .joinToString(" ")
        discoveryPool = runCatching {
            withContext(Dispatchers.IO) { catalogue(query, vm.musicLogin.session) }
        }.getOrDefault(emptyList())
        isLoading = false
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
                .background(MaterialTheme.colorScheme.surface)
                .testTag("radio_station_screen"),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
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
                contentPadding = PaddingValues(bottom = if (batchSelection.isActive) 112.dp else 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "radio_top_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = hPad, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("radio_back_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                // Seed Header + Play Station CTA
                item(key = "radio_seed_header") {
                    Surface(
                        shape = MixCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad)
                            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), MixCardShape),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Radio,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "INFINITE MIX",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                text = seedTitle.ifBlank { seedArtist.ifBlank { "Station" } },
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = EditorialDisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("radio_seed_title"),
                            )

                            // Familiar <-> Adventurous Vibe Slider
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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

                            Surface(
                                shape = MetaPillShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .applePressScale(0.95f)
                                    .clip(MetaPillShape)
                                    .clickable(enabled = stationQueue.isNotEmpty()) {
                                        onPlayTrackList(stationQueue.map { it.first }, 0, false)
                                    }
                                    .testTag("radio_play_station_btn"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = "Start station",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Play Station",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLoading && stationQueue.isEmpty()) {
                    item(key = "radio_loading") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            QuestLoadingIndicator(modifier = Modifier.size(32.dp))
                        }
                    }
                } else {
                    itemsIndexed(stationQueue, key = { idx, pair -> "rad_${pair.first.id}_$idx" }) { idx, (track, isDiscovery) ->
                        val isSelected = batchSelection.isSelected(track.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = (hPad - 6.dp).coerceAtLeast(6.dp))
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
                                    else Color.Transparent,
                                )
                                .defaultMinSize(minHeight = 58.dp)
                                .combinedClickable(
                                    onClick = {
                                        if (batchSelection.isActive) {
                                            batchSelection.toggle(track.id)
                                        } else {
                                            onPlayTrackList(stationTracks, idx, false)
                                        }
                                    },
                                    onLongClick = {
                                        if (batchSelection.isActive) {
                                            batchSelection.toggle(track.id)
                                        } else {
                                            openSpotlight(track)
                                        }
                                    },
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("radio_queue_row_$idx"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BatchSelectionCheckBadge(
                                selected = isSelected,
                                visible = batchSelection.isActive,
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(AlbumCoverShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            ) {
                                if (track.coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = upgradeYouTubeArtworkUrl(track.coverUrl),
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    StitchTrackArtwork(
                                        uri = track.uri,
                                        contentDescription = track.title,
                                        maxDimPx = 0,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = MetaPillShape,
                                color = if (isDiscovery) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = if (isDiscovery) "Discovery" else "Cloud",
                                    style = MonoSmStyle,
                                    color = if (isDiscovery) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                item(key = "radio_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }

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
