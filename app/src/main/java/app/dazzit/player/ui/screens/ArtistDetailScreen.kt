package app.dazzit.player.ui.screens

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.ArtistAvatarShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    val hPad = adaptive.horizontalPadding
    val extraActions = LocalPlayerExtraActions.current

    var remoteTracks by remember(artistName) { mutableStateOf<List<LibraryTrack>>(emptyList()) }
    var isLoading by remember(artistName) { mutableStateOf(true) }
    var selectedSegment by remember(artistName) { mutableIntStateOf(0) }
    var spotlightTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }

    val cloudTracks = remember(artistName, uiState.queue, uiState.savedTracks) {
        (uiState.queue + uiState.savedTracks)
            .filter { !it.isReferenceTone && it.artist.contains(artistName, ignoreCase = true) }
            .distinctBy { it.id }
    }

    LaunchedEffect(artistName) {
        isLoading = true
        val fetched = runCatching {
            withContext(Dispatchers.IO) { catalogue(artistName, vm.musicLogin.session) }
        }.getOrDefault(emptyList())
        remoteTracks = fetched
        isLoading = false
    }

    val allArtistTracks = remember(cloudTracks, remoteTracks) {
        (cloudTracks + remoteTracks).distinctBy { it.videoId ?: "${it.title.lowercase()}|${it.artist.lowercase()}" }
    }
    val heroTrack = allArtistTracks.firstOrNull()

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
    val similarArtists = remember(remoteTracks, uiState.queue, artistName) {
        (remoteTracks + uiState.queue)
            .map { it.artist.trim() }
            .filter { it.isNotBlank() && !it.equals(artistName, ignoreCase = true) }
            .distinct()
            .take(10)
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
                onShare = onShareTrack,
            ),
        )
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
                .testTag("artist_detail_screen"),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Top Back Bar
                item(key = "artist_top_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = hPad, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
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
                }

                // Split Editorial Header: Circle Artist Imagery + Display Serif + Primary Radio CTA + In Your Cloud Badge
                item(key = "artist_editorial_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .clip(ArtistAvatarShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), ArtistAvatarShape),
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
                                    maxDimPx = 0,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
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

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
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

                                if (cloudTracks.isNotEmpty()) {
                                    Surface(
                                        shape = MetaPillShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.testTag("artist_in_cloud_badge"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                                                text = "${cloudTracks.size} in Cloud",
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

                // "Start Here" 3-Card Spotlight (Essential Album, Signature Track, Deep Cut)
                if (allArtistTracks.isNotEmpty()) {
                    val essentialAlbum = fullAlbums.firstOrNull()
                    val signatureTrack = allArtistTracks.firstOrNull()
                    val deepCutTrack = allArtistTracks.lastOrNull()?.takeIf { it.id != signatureTrack?.id } ?: signatureTrack

                    item(key = "artist_start_here") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Start Here",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = EditorialDisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = hPad),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (essentialAlbum != null) {
                                    item(key = "start_essential") {
                                        StartHereSpotlightCard(
                                            kicker = "ESSENTIAL",
                                            title = essentialAlbum.first,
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
                        itemsIndexed(ArtistDiscogSegment.entries) { idx, seg ->
                            val active = idx == selectedSegment
                            Surface(
                                shape = MetaPillShape,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(MetaPillShape)
                                    .clickable { selectedSegment = idx }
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
                    when (ArtistDiscogSegment.entries[selectedSegment]) {
                        ArtistDiscogSegment.ALBUMS -> {
                            items(fullAlbums, key = { "alb_${it.first}" }) { (albumTitle, tracks) ->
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
                            val list = singles.ifEmpty { allArtistTracks.map { it.title to listOf(it) } }
                            items(list, key = { "sgl_${it.first}_${it.second.first().id}" }) { (title, tracks) ->
                                val lead = tracks.first()
                                DiscographyTrackRow(
                                    track = lead,
                                    horizontalPadding = hPad,
                                    onClick = { onSelectTrack(lead) },
                                    onLongClick = { openSpotlight(lead) },
                                )
                            }
                        }

                        ArtistDiscogSegment.APPEARS -> {
                            items(allArtistTracks, key = { "app_${it.id}" }) { track ->
                                DiscographyTrackRow(
                                    track = track,
                                    horizontalPadding = hPad,
                                    onClick = { onSelectTrack(track) },
                                    onLongClick = { openSpotlight(track) },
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
                                        val sample = (remoteTracks + uiState.queue).firstOrNull {
                                            it.artist.equals(other, ignoreCase = true)
                                        }
                                        Column(
                                            modifier = Modifier
                                                .width(96.dp)
                                                .clickable { onOpenArtist(other) }
                                                .testTag("similar_artist_$other"),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(84.dp)
                                                    .clip(ArtistAvatarShape)
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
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
                                                        maxDimPx = 0,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                            }
                                            Text(
                                                text = other,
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

                item(key = "artist_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StartHereSpotlightCard(
    kicker: String,
    title: String,
    track: LibraryTrack,
    shape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    tag: String,
) {
    Column(
        modifier = Modifier
            .width(156.dp)
            .applePressScale(0.96f)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(156.dp)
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
                    maxDimPx = 0,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(34.dp)
                    .clip(ArtistAvatarShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play $title",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            text = kicker,
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = horizontalPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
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
                    maxDimPx = 0,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$count ${if (count == 1) "track" else "tracks"}",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscographyTrackRow(
    track: LibraryTrack,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = horizontalPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
                text = track.album.ifBlank { track.artist },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
}
