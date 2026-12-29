package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.AlbumGrouping
import app.dazzit.player.stream.catalogue
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hasEditableTags
import app.dazzit.player.ui.localCandidates
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.components.AudioCodecLogoBadge
import app.dazzit.player.ui.components.BatchActionPopupHost
import app.dazzit.player.ui.components.BatchSelectionCheckBadge
import app.dazzit.player.ui.components.BatchSelectionFloatingBar
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.stableItemKeys
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.dragSlideBatchSelection
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.components.rememberBatchTrackSelectionState
import app.dazzit.player.ui.components.resolveAudioCodecBadge
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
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
    search: () -> List<LibraryTrack>,
): List<LibraryTrack> {
    val results = try {
        app.dazzit.player.net.withCancellableHttp {
            runInterruptible(Dispatchers.IO) { if (localOnly()) emptyList() else search() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
    return if (localOnly()) emptyList() else results
}

/** Null means loading. Leaving this branch disposes the search and its results together. */
@Composable
internal fun rememberDetailCatalogue(
    vm: DazzitViewModel,
    localOnly: Boolean,
    query: String,
): List<LibraryTrack>? {
    if (localOnly || query.isBlank()) return emptyList()
    var results by remember(vm, query) { mutableStateOf<List<LibraryTrack>?>(null) }
    LaunchedEffect(vm, query) {
        results = loadDetailCatalogue({ vm.uiState.value.localOnly }) {
            catalogue(query, vm.musicLogin.session)
        }
    }
    return results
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
    val deepPerf = LocalDeepPerformanceMode.current
    val hPad = adaptive.horizontalPadding
    val extraActions = LocalPlayerExtraActions.current

    val library = rememberDetailLibrary(uiState)
    val query = listOf(albumTitle, artistName).filter { it.isNotBlank() }.joinToString(" ")
    val results = rememberDetailCatalogue(vm, uiState.localOnly, query)
    val remoteTracks = results.orEmpty()
    val isLoading = results == null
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

    var sortOption by remember { mutableStateOf(uiState.settings.detailSortOption) }
    var sortAscending by remember { mutableStateOf(true) }
    val tracks = remember(localTracks, remoteTracks, sortOption, sortAscending, uiState.playCountsById) {
        val merged = (localTracks + remoteTracks).distinctBy { it.videoId ?: it.id }
        app.dazzit.player.ui.components.sortLibraryTracks(
            tracks = merged,
            option = sortOption,
            ascending = sortAscending,
            playCountsById = uiState.playCountsById,
            query = albumTitle,
        )
    }
    val trackKeys = remember(tracks) { stableItemKeys(tracks, "alb_t_") { it.id } }
    // Renaming the album moves its songs to a page of their own, so this one has nothing left to show.
    var hadTracks by remember(albumTitle, artistName, uiState.localOnly) { mutableStateOf(false) }
    LaunchedEffect(albumTitle, artistName, uiState.localOnly, tracks.isEmpty()) {
        if (tracks.isNotEmpty()) hadTracks = true else if (hadTracks) onBack()
    }
    val lead = tracks.firstOrNull()
    val effectiveArtist = artistName.ifBlank { lead?.artist.orEmpty() }
    val totalDurationMs = remember(tracks) { tracks.sumOf { it.durationMs.coerceAtLeast(0L) } }
    val leadCodecSpec = remember(lead) { resolveAudioCodecBadge(lead) }

    // Interactive "Sonic DNA" metadata pills
    val sonicDnaPills = remember(lead, effectiveArtist, albumTitle) {
        buildList {
            val codecTag = lead?.codec?.name
            if (!codecTag.isNullOrBlank()) add(codecTag to "$effectiveArtist $codecTag")
            val rate = lead?.format?.sampleRate ?: 0
            if (rate >= 48_000) add("${rate / 1000}kHz" to "$effectiveArtist Hi-Res")
            add("Late Night" to "$effectiveArtist Late Night")
            add("Deep Cuts" to "$effectiveArtist Deep Cuts")
            if (effectiveArtist.isNotBlank()) add("Producer" to "$effectiveArtist producer")
        }.distinctBy { it.first }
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
                        onCreatePlaylist(albumTitle.take(24), listOf(t))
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

    SpotlightContextMenuHost(
        target = spotlightTarget,
        onDismiss = { spotlightTarget = null },
        modifier = Modifier.fillMaxSize(),
    ) {
        val isObbyShell = app.dazzit.player.ui.components.LocalAppUiShell.current == app.dazzit.player.ui.components.AppUiShell.OBBY
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isObbyShell) app.dazzit.player.ui.hig.rememberHigColors().groupedBackground else MaterialTheme.colorScheme.surface)
                .testTag("album_detail_screen"),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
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
                contentPadding = PaddingValues(bottom = if (batchSelection.isActive) 112.dp else 36.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Full-bleed Ambient Cover Glow Masthead + Sharp Sleeve + Pressing Spec Strip
                item(key = "album_header") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Ambient blurred cover backdrop melting into surface
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)),
                        ) {
                            val coverUrl = lead?.coverUrl.orEmpty()
                            if (coverUrl.isNotBlank() && !deepPerf && app.dazzit.player.ui.hig.useFrostedBackdrop()) {
                                AsyncImage(
                                    model = upgradeYouTubeArtworkUrl(coverUrl),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .blur(34.dp)
                                        .alpha(0.34f),
                                )
                            }
                            XmbSilkWaveBackdrop(
                                modifier = Modifier.fillMaxSize(),
                                alpha = 0.20f,
                                phaseOffset = 2.2f,
                                paused = listState.isScrollInProgress,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.0f to MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                            0.55f to MaterialTheme.colorScheme.surface.copy(alpha = 0.60f),
                                            1.0f to MaterialTheme.colorScheme.surface,
                                        ),
                                    ),
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = hPad)
                                .padding(top = 8.dp, bottom = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f),
                                    modifier = Modifier.border(
                                        higHairline(),
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        CircleShape,
                                    ),
                                ) {
                                    IconButton(
                                        onClick = onBack,
                                        modifier = Modifier.testTag("album_back_btn"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                            contentDescription = "Back",
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                                Text(
                                    text = "ALBUM RELEASE",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                val editTags = LocalPlayerExtraActions.current.onEditTags
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f),
                                    modifier = Modifier.border(
                                        higHairline(),
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        CircleShape,
                                    ),
                                ) {
                                    IconButton(
                                        onClick = { editTags(editableTracks) },
                                        enabled = editableTracks.isNotEmpty(),
                                        modifier = Modifier.testTag("album_edit_tags_btn"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = "Edit Tags",
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }

                            // Sharp-cornered (0.dp) vinyl/album sleeve with elevated gallery shadow
                            Box(
                                modifier = Modifier
                                    .size(232.dp)
                                    .shadow(22.dp, AlbumCoverShape, clip = false)
                                    .clip(AlbumCoverShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(0.85.dp, Color.White.copy(alpha = 0.16f), AlbumCoverShape)
                                    .combinedClickable(
                                        onClick = { if (tracks.isNotEmpty()) onPlayTrackList(tracks, 0, false) },
                                        onLongClick = { lead?.let(openSpotlight) },
                                    )
                                    .testTag("album_sharp_cover"),
                            ) {
                                val coverUrl = lead?.coverUrl.orEmpty()
                                if (coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = upgradeYouTubeArtworkUrl(coverUrl),
                                        contentDescription = albumTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    StitchTrackArtwork(
                                        uri = lead?.uri,
                                        contentDescription = albumTitle,
                                        maxDimPx = 512,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }

                            Text(
                                text = albumTitle,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = EditorialDisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("album_header_title"),
                            )

                            if (effectiveArtist.isNotBlank()) {
                                Text(
                                    text = effectiveArtist,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(MetaPillShape)
                                        .clickable { onOpenArtist(effectiveArtist) }
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                        .testTag("album_header_artist_link"),
                                )
                            }

                            // Hi-Fi Audiophile Pressing Spec Strip
                            if (tracks.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(
                                            higHairline(),
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                            RoundedCornerShape(14.dp),
                                        )
                                        .testTag("album_pressing_spec_strip"),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            leadCodecSpec?.let { spec ->
                                                AudioCodecLogoBadge(spec = spec)
                                            }
                                            Text(
                                                text = buildString {
                                                    append("${tracks.size} ${if (tracks.size == 1) "track" else "tracks"}")
                                                    if (totalDurationMs > 0L) {
                                                        append(" · ${formatDurationMs(totalDurationMs)}")
                                                    }
                                                },
                                                style = MonoSmStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        val rate = lead?.format?.sampleRate ?: 0
                                        val bits = lead?.format?.bitDepth ?: 0
                                        if (rate > 0 && bits > 0) {
                                            Text(
                                                text = "$bits-bit / ${rate / 1000}kHz",
                                                style = MonoSmStyle,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }

                            // Primary Play & Shuffle controls
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    shape = MetaPillShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .applePressScale(0.95f)
                                        .clip(MetaPillShape)
                                        .clickable(enabled = tracks.isNotEmpty()) {
                                            onPlayTrackList(tracks, 0, false)
                                        }
                                        .testTag("album_play_btn"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PlayArrow,
                                            contentDescription = "Play album",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(
                                            text = "Play",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    }
                                }
                                Surface(
                                    shape = MetaPillShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .border(
                                            higHairline(),
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                            MetaPillShape,
                                        )
                                        .applePressScale(0.95f)
                                        .clip(MetaPillShape)
                                        .clickable(enabled = tracks.isNotEmpty()) {
                                            onPlayTrackList(tracks, 0, true)
                                        }
                                        .testTag("album_shuffle_btn"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Shuffle,
                                            contentDescription = "Shuffle album",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(
                                            text = "Shuffle",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Interactive "Sonic DNA" Metadata Pills
                item(key = "album_sonic_dna") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(sonicDnaPills, key = { it.first }, contentType = { "sonic_dna" }) { (label, query) ->
                            Surface(
                                shape = MetaPillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .border(higHairline(), MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), MetaPillShape)
                                    .clip(MetaPillShape)
                                    .clickable { onOpenExploreQuery(query) }
                                    .testTag("album_sonic_dna_${label.lowercase().replace(" ", "_")}"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLoading && tracks.isEmpty()) {
                    item(key = "album_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            QuestLoadingIndicator(modifier = Modifier.size(32.dp))
                        }
                    }
                } else {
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
                    itemsIndexed(
                        tracks,
                        key = { index, _ -> trackKeys[index] },
                        contentType = { _, _ -> "album_track" },
                    ) { idx, track ->
                        val isCurrent = uiState.activeTrack?.id == track.id
                        val isSelected = batchSelection.isSelected(track.id)
                        val rowBg = when {
                            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
                            isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            else -> Color.Transparent
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = (hPad - 6.dp).coerceAtLeast(6.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(rowBg)
                                    .defaultMinSize(minHeight = 58.dp)
                                    .spotlightAnchorBounds(track.id)
                                    .combinedClickable(
                                        onClick = {
                                            if (batchSelection.isActive) {
                                                batchSelection.toggle(track.id)
                                            } else {
                                                onPlayTrackList(tracks, idx, false)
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
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                                    .testTag("album_track_row_$idx"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                BatchSelectionCheckBadge(
                                    selected = isSelected,
                                    visible = batchSelection.isActive,
                                )
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(6.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        app.dazzit.player.ui.components.AnimatedPlayingThumbnailOverlay(
                                            isPlaying = uiState.isPlaying,
                                            barColor = MaterialTheme.colorScheme.primary,
                                            scrimAlpha = 0.14f,
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "${idx + 1}".padStart(2, '0'),
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.widthIn(min = 24.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!track.artist.equals(effectiveArtist, ignoreCase = true)) {
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (track.codec.isLossless()) {
                                    Text(
                                        text = track.codec.name,
                                        style = MonoSmStyle.copy(fontSize = 9.sp),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (track.durationMs > 0L) {
                                    Text(
                                        text = formatDurationMs(track.durationMs),
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = hPad),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f),
                                thickness = higHairline(),
                            )
                        }
                    }
                }

                // "After This Album" 2-Card Editorial Footer
                item(key = "after_this_album") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad)
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "KEEP THE SESSION GOING",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "After This Album",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = EditorialDisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AfterAlbumCard(
                                kicker = "NEXT IN THIS ERA",
                                title = "$effectiveArtist Essentials",
                                coverUrl = lead?.coverUrl.orEmpty(),
                                tintStart = Color(0xFF202A44),
                                tintEnd = Color(0xFF101522),
                                onClick = { onOpenExploreQuery("$effectiveArtist era essentials") },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("after_album_era_card"),
                            )
                            AfterAlbumCard(
                                kicker = "IF YOU LOVED THIS",
                                title = "Related Mix",
                                coverUrl = tracks.lastOrNull()?.coverUrl.orEmpty(),
                                tintStart = Color(0xFF332036),
                                tintEnd = Color(0xFF190F1B),
                                onClick = {
                                    if (lead != null) {
                                        extraActions.onStartTrackRadio(lead)
                                    } else {
                                        onOpenExploreQuery("$albumTitle similar")
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("after_album_related_card"),
                            )
                        }
                    }
                }

                item(key = "album_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }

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

@Composable
private fun AfterAlbumCard(
    kicker: String,
    title: String,
    coverUrl: String,
    tintStart: Color,
    tintEnd: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MixCardShape,
        color = Color.Transparent,
        modifier = modifier
            .defaultMinSize(minHeight = 96.dp)
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), MixCardShape)
            .applePressScale(0.96f)
            .clip(MixCardShape)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(tintStart, tintEnd))),
        ) {
            if (coverUrl.isNotBlank()) {
                AsyncImage(
                    model = upgradeYouTubeArtworkUrl(coverUrl),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0.24f),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = kicker,
                    style = MonoSmStyle,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = EditorialDisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
