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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.ArtistSplitter
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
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
import app.dazzit.player.ui.theme.ArtistAvatarShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage

private enum class ArtistDiscogSegment(val label: String) {
    ALBUMS("Albums"),
    SINGLES("Singles & EPs"),
    APPEARS("Appears On"),
    SIMILAR("Similar"),
}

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
    val deepPerf = LocalDeepPerformanceMode.current
    val hPad = adaptive.horizontalPadding
    val extraActions = LocalPlayerExtraActions.current

    val library = rememberDetailLibrary(uiState)
    val results = rememberDetailCatalogue(vm, uiState.localOnly, artistName)
    val remoteTracks = results.orEmpty()
    val isLoading = results == null
    var selectedSegment by remember(artistName) { mutableIntStateOf(0) }
    var spotlightTarget by remember(uiState.localOnly) { mutableStateOf<SpotlightMenuTarget?>(null) }

    val listState = rememberLazyListState()
    val batchSelection = rememberBatchTrackSelectionState()

    BackHandler(enabled = batchSelection.isActive && !batchSelection.isMenuOpen) {
        batchSelection.clear()
    }

    val cloudTracks = remember(artistName, library) {
        library.filter { it.artist.contains(artistName, ignoreCase = true) }
    }

    var sortOption by remember { mutableStateOf(uiState.settings.detailSortOption) }
    var sortAscending by remember { mutableStateOf(true) }
    val allArtistTracks = remember(cloudTracks, remoteTracks, sortOption, sortAscending, uiState.playCountsById) {
        val merged = (cloudTracks + remoteTracks).distinctBy { it.videoId ?: "${it.title.lowercase()}|${it.artist.lowercase()}" }
        app.dazzit.player.ui.components.sortLibraryTracks(
            tracks = merged,
            option = sortOption,
            ascending = sortAscending,
            playCountsById = uiState.playCountsById,
            query = artistName,
        )
    }
    val heroTrack = allArtistTracks.firstOrNull()
    val bestSourceTrack = remember(allArtistTracks) {
        allArtistTracks.maxByOrNull {
            val base = if (it.codec.isDsd()) 4_000_000 else if (it.codec.isLossless()) 2_000_000 else 500_000
            base + it.format.sampleRate
        }
    }
    val bestCodecBadge = remember(bestSourceTrack) { resolveAudioCodecBadge(bestSourceTrack) }

    val albums = remember(allArtistTracks) {
        allArtistTracks
            .groupBy { it.album.ifBlank { it.title } }
            .entries
            .map { (album, tracks) -> album to tracks }
    }
    val singles = remember(albums) { albums.filter { it.second.size <= 2 } }
    val fullAlbums = remember(albums) {
        val multi = albums.filter { it.second.size > 2 }
        multi.ifEmpty { albums }
    }
    val similarArtists = remember(remoteTracks, library, artistName) {
        (remoteTracks + library)
            .map { it.artist.trim() }
            .filter { it.isNotBlank() && !it.equals(artistName, ignoreCase = true) }
            .distinct()
            .take(10)
    }

    val segment = ArtistDiscogSegment.entries[selectedSegment]
    val visibleBatchTracks = remember(segment, singles, allArtistTracks) {
        when (segment) {
            ArtistDiscogSegment.SINGLES -> {
                val list = singles.ifEmpty { allArtistTracks.map { it.title to listOf(it) } }
                list.map { it.second.first() }
            }
            ArtistDiscogSegment.APPEARS -> allArtistTracks
            else -> allArtistTracks
        }
    }

    val trackKeys = remember(visibleBatchTracks, segment) {
        when (segment) {
            ArtistDiscogSegment.SINGLES -> stableItemKeys(visibleBatchTracks, "sgl_id_") { it.id }
            ArtistDiscogSegment.APPEARS -> stableItemKeys(visibleBatchTracks, "app_") { it.id }
            else -> emptyList()
        }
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
                        onCreatePlaylist(artistName.take(24), listOf(t))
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
                .testTag("artist_detail_screen"),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.TopCenter)
                    .dragSlideBatchSelection(
                        listState = listState,
                        orderedTracks = visibleBatchTracks,
                        selectionState = batchSelection,
                        keyToTrackId = { key ->
                            val s = key as? String ?: return@dragSlideBatchSelection null
                            when {
                                s.startsWith("app_") || s.startsWith("sgl_id_") -> s.substringAfter(':')
                                else -> null
                            }
                        },
                        onSingleLongPress = openSpotlight,
                    ),
                contentPadding = PaddingValues(bottom = if (batchSelection.isActive) 112.dp else 36.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Full-bleed Editorial Magazine + Hi-Fi Audiophile Artist Masthead
                item(key = "artist_editorial_header") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Ambient blurred artwork wash + smooth gradient fade into surface
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)),
                        ) {
                            val coverUrl = heroTrack?.coverUrl.orEmpty()
                            if (coverUrl.isNotBlank() && !deepPerf && app.dazzit.player.ui.hig.useFrostedBackdrop()) {
                                AsyncImage(
                                    model = upgradeYouTubeArtworkUrl(coverUrl),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .blur(32.dp)
                                        .alpha(0.32f),
                                )
                            }
                            XmbSilkWaveBackdrop(
                                modifier = Modifier.fillMaxSize(),
                                alpha = 0.24f,
                                phaseOffset = 1.1f,
                                paused = listState.isScrollInProgress,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.0f to MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                            0.6f to MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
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
                                .padding(top = 8.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            // Top navigation row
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
                                        modifier = Modifier.testTag("artist_back_btn"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                            contentDescription = "Back",
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                                bestCodecBadge?.let { spec ->
                                    AudioCodecLogoBadge(spec = spec)
                                }
                            }

                            // Portrait + Editorial Display Serif Title + Catalog Spec
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(116.dp)
                                        .clip(ArtistAvatarShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .border(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                            ArtistAvatarShape,
                                        ),
                                ) {
                                    val coverUrl = heroTrack?.coverUrl.orEmpty()
                                    if (coverUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = upgradeYouTubeArtworkUrl(coverUrl),
                                            contentDescription = artistName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        StitchTrackArtwork(
                                            uri = heroTrack?.uri,
                                            contentDescription = artistName,
                                            maxDimPx = 480,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "FEATURED ARTIST",
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = artistName,
                                        style = MaterialTheme.typography.headlineLarge.copy(
                                            fontFamily = EditorialDisplayFontFamily,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("artist_header_name"),
                                    )
                                    Text(
                                        text = buildString {
                                            append("${fullAlbums.size} releases")
                                            if (allArtistTracks.isNotEmpty()) {
                                                append(" · ${allArtistTracks.size} tracks")
                                            }
                                        },
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            // Action Bar: Play Top + Artist Radio + In Your Cloud Badge
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = MetaPillShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .applePressScale(0.94f)
                                        .clip(MetaPillShape)
                                        .clickable { onStartArtistRadio(artistName) }
                                        .testTag("artist_play_radio_cta"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Radio,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Artist Radio",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    }
                                }

                                if (heroTrack != null) {
                                    var showDiscographySheet by remember { mutableStateOf(false) }
                                    Surface(
                                        shape = MetaPillShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.88f),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .applePressScale(0.94f)
                                            .clip(MetaPillShape)
                                            .clickable { showDiscographySheet = true }
                                            .testTag("artist_discography_pill_btn"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "Discography",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                    if (showDiscographySheet) {
                                        app.dazzit.player.ui.components.ArtistDiscographySheet(
                                            artistName = artistName,
                                            allTracks = library,
                                            onPlayTrack = { t -> onSelectTrack(t) },
                                            onDismiss = { showDiscographySheet = false },
                                        )
                                    }
                                    Surface(
                                        shape = MetaPillShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.88f),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .border(
                                                higHairline(),
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                MetaPillShape,
                                            )
                                            .applePressScale(0.94f)
                                            .clip(MetaPillShape)
                                            .clickable { vm.playTrackList(allArtistTracks, 0, false) }
                                            .testTag("artist_play_all_cta"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.PlayArrow,
                                                contentDescription = "Play artist catalog",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = "Play Top",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }

                                if (cloudTracks.isNotEmpty()) {
                                    Surface(
                                        shape = MetaPillShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.88f),
                                        modifier = Modifier.testTag("artist_in_cloud_badge"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CloudDone,
                                                contentDescription = "In your library",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = "${cloudTracks.size} saved",
                                                style = MonoSmStyle,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // "Start Here" 3-Card Magazine Spotlight (Essential Album, Signature Track, Deep Cut)
                if (allArtistTracks.isNotEmpty()) {
                    val essentialAlbum = fullAlbums.firstOrNull()
                    val signatureTrack = allArtistTracks.firstOrNull()
                    val deepCutTrack = allArtistTracks.lastOrNull()?.takeIf { it.id != signatureTrack?.id } ?: signatureTrack

                    item(key = "artist_start_here") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(modifier = Modifier.padding(horizontal = hPad)) {
                                Text(
                                    text = "EDITORIAL LISTENING GUIDE",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Start Here",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontFamily = EditorialDisplayFontFamily,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (essentialAlbum != null) {
                                    item(key = "start_essential") {
                                        StartHereSpotlightCard(
                                            kicker = "ESSENTIAL",
                                            title = essentialAlbum.first,
                                            subtitle = "${essentialAlbum.second.size} tracks",
                                            track = essentialAlbum.second.first(),
                                            shape = AlbumCoverShape,
                                            onClick = { onOpenAlbum(essentialAlbum.first, artistName) },
                                            onLongClick = { openSpotlight(essentialAlbum.second.first()) },
                                            tag = "artist_start_essential",
                                        )
                                    }
                                }
                                if (signatureTrack != null) {
                                    item(key = "start_signature") {
                                        StartHereSpotlightCard(
                                            kicker = "SIGNATURE",
                                            title = signatureTrack.title,
                                            subtitle = signatureTrack.album.ifBlank { artistName },
                                            track = signatureTrack,
                                            shape = MixCardShape,
                                            onClick = { onSelectTrack(signatureTrack) },
                                            onLongClick = { openSpotlight(signatureTrack) },
                                            tag = "artist_start_signature",
                                        )
                                    }
                                }
                                if (deepCutTrack != null) {
                                    item(key = "start_deep_cut") {
                                        StartHereSpotlightCard(
                                            kicker = "DEEP CUT",
                                            title = deepCutTrack.title,
                                            subtitle = deepCutTrack.album.ifBlank { "Archive pick" },
                                            track = deepCutTrack,
                                            shape = MixCardShape,
                                            onClick = { onSelectTrack(deepCutTrack) },
                                            onLongClick = { openSpotlight(deepCutTrack) },
                                            tag = "artist_start_deep_cut",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Segmented Discography Bar
                item(key = "artist_segments") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(
                            ArtistDiscogSegment.entries,
                            key = { _, item -> "artist_segment_${item.name}" },
                            contentType = { _, _ -> "artist_segment" },
                        ) { idx, seg ->
                            val active = idx == selectedSegment
                            Surface(
                                shape = MetaPillShape,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .border(
                                        width = if (active) 0.dp else higHairline(),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        shape = MetaPillShape,
                                    )
                                    .clip(MetaPillShape)
                                    .clickable {
                                        batchSelection.clear()
                                        selectedSegment = idx
                                    }
                                    .testTag("artist_segment_${seg.name.lowercase()}"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = seg.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLoading && allArtistTracks.isEmpty()) {
                    item(key = "artist_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            QuestLoadingIndicator(modifier = Modifier.size(32.dp))
                        }
                    }
                } else {
                    when (segment) {
                        ArtistDiscogSegment.ALBUMS -> {
                            items(fullAlbums, key = { "alb_${it.first}" }, contentType = { "artist_album" }) { (albumTitle, tracks) ->
                                val lead = tracks.first()
                                DiscographyAlbumRow(
                                    title = albumTitle,
                                    count = tracks.size,
                                    leadTrack = lead,
                                    horizontalPadding = hPad,
                                    onClick = { onOpenAlbum(albumTitle, artistName) },
                                    onLongClick = { openSpotlight(lead) },
                                )
                            }
                        }

                        ArtistDiscogSegment.SINGLES -> {
                            item(key = "artist_sort_bar_singles") {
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
                                visibleBatchTracks,
                                key = { index, _ -> trackKeys[index] },
                                contentType = { _, _ -> "artist_track" },
                            ) { _, lead ->
                                val isSelected = batchSelection.isSelected(lead.id)
                                DiscographyTrackRow(
                                    track = lead,
                                    isCurrent = uiState.activeTrack?.id == lead.id,
                                    isPlaying = uiState.isPlaying,
                                    isSelected = isSelected,
                                    batchMode = batchSelection.isActive,
                                    horizontalPadding = hPad,
                                    onClick = {
                                        if (batchSelection.isActive) batchSelection.toggle(lead.id)
                                        else onSelectTrack(lead)
                                    },
                                    onLongClick = {
                                        if (batchSelection.isActive) batchSelection.toggle(lead.id)
                                        else openSpotlight(lead)
                                    },
                                )
                            }
                        }

                        ArtistDiscogSegment.APPEARS -> {
                            val guestCollaborators = buildList {
                                val seen = HashSet<String>()
                                val primaryKey = artistName.trim().lowercase(java.util.Locale.ROOT)
                                allArtistTracks.forEach { track ->
                                    ArtistSplitter.split(track.artist).forEach { name ->
                                        val clean = name.trim()
                                        val key = clean.lowercase(java.util.Locale.ROOT)
                                        if (
                                            clean.isNotEmpty() &&
                                            clean != ArtistSplitter.UNKNOWN_ARTIST &&
                                            key != primaryKey &&
                                            seen.add(key)
                                        ) {
                                            add(clean)
                                        }
                                    }
                                }
                            }
                            if (guestCollaborators.isNotEmpty()) {
                                item(key = "guest_collaborators_row") {
                                    Column(
                                        modifier = Modifier.padding(bottom = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Guest Artists & Collaborators",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = hPad),
                                        )
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = hPad),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(guestCollaborators, key = { "guest_$it" }) { collab ->
                                                Surface(
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 44.dp)
                                                        .clip(MetaPillShape)
                                                        .clickable { onOpenArtist(collab) }
                                                        .testTag("guest_collaborator_$collab"),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ) {
                                                    Box(
                                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(
                                                            text = collab,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item(key = "artist_sort_bar_appears") {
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
                                visibleBatchTracks,
                                key = { index, _ -> trackKeys[index] },
                                contentType = { _, _ -> "artist_track" },
                            ) { _, track ->
                                val isSelected = batchSelection.isSelected(track.id)
                                DiscographyTrackRow(
                                    track = track,
                                    isCurrent = uiState.activeTrack?.id == track.id,
                                    isPlaying = uiState.isPlaying,
                                    isSelected = isSelected,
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
                                )
                            }
                        }

                        ArtistDiscogSegment.SIMILAR -> {
                            item(key = "similar_artists_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = hPad),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    items(similarArtists, key = { "sim_$it" }) { other ->
                                        val sample = (remoteTracks + library).firstOrNull {
                                            it.artist.equals(other, ignoreCase = true)
                                        }
                                        Column(
                                            modifier = Modifier
                                                .width(102.dp)
                                                .applePressScale(0.95f)
                                                .clickable { onOpenArtist(other) }
                                                .testTag("similar_artist_$other"),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(88.dp)
                                                    .clip(ArtistAvatarShape)
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                    .border(
                                                        1.dp,
                                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                        ArtistAvatarShape,
                                                    ),
                                            ) {
                                                val url = sample?.coverUrl.orEmpty()
                                                if (url.isNotBlank()) {
                                                    AsyncImage(
                                                        model = upgradeYouTubeArtworkUrl(url),
                                                        contentDescription = other,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                } else {
                                                    StitchTrackArtwork(
                                                        uri = sample?.uri,
                                                        contentDescription = other,
                                                        maxDimPx = 256,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                            }
                                            Text(
                                                text = other,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "artist_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }

            BatchSelectionFloatingBar(
                selectedCount = batchSelection.count,
                totalCount = visibleBatchTracks.size,
                onSelectAll = { batchSelection.selectAll(visibleBatchTracks) },
                onClear = { batchSelection.clear() },
                onOpenBatchMenu = { batchSelection.isMenuOpen = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = hPad, vertical = 14.dp),
            )

            BatchActionPopupHost(
                selectionState = batchSelection,
                allTracks = visibleBatchTracks,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StartHereSpotlightCard(
    kicker: String,
    title: String,
    subtitle: String,
    track: LibraryTrack,
    shape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    tag: String,
) {
    Surface(
        shape = MixCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .width(168.dp)
            .border(higHairline(), MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), MixCardShape)
            .applePressScale(0.96f)
            .clip(MixCardShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag(tag),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                if (track.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = upgradeYouTubeArtworkUrl(track.coverUrl),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    StitchTrackArtwork(
                        uri = track.uri,
                        contentDescription = title,
                        maxDimPx = 480,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.65f to Color.Black.copy(alpha = 0.18f),
                                1.0f to Color.Black.copy(alpha = 0.56f),
                            ),
                        ),
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                ) {
                    Text(
                        text = kicker,
                        style = MonoSmStyle.copy(fontSize = 9.sp),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(34.dp)
                        .clip(ArtistAvatarShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Play $title",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscographyAlbumRow(
    title: String,
    count: Int,
    leadTrack: LibraryTrack,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .border(higHairline(), MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 72.dp)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(AlbumCoverShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                if (leadTrack.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = upgradeYouTubeArtworkUrl(leadTrack.coverUrl),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    StitchTrackArtwork(
                        uri = leadTrack.uri,
                        contentDescription = title,
                        maxDimPx = 192,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$count ${if (count == 1) "track" else "tracks"} · ${leadTrack.codec.name}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscographyTrackRow(
    track: LibraryTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isSelected: Boolean,
    batchMode: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val bg = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
        isCurrent -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = (horizontalPadding - 6.dp).coerceAtLeast(6.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .defaultMinSize(minHeight = 60.dp)
            .spotlightAnchorBounds(track.id)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BatchSelectionCheckBadge(selected = isSelected, visible = batchMode)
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
                    maxDimPx = 192,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (isCurrent) {
                app.dazzit.player.ui.components.AnimatedPlayingThumbnailOverlay(isPlaying = isPlaying)
            }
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
            Text(
                text = track.album.ifBlank { track.artist },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track.codec.name,
                style = MonoSmStyle.copy(fontSize = 9.sp),
                color = if (track.codec.isLossless()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (track.durationMs > 0L) {
                Text(
                    text = formatDurationMs(track.durationMs),
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
