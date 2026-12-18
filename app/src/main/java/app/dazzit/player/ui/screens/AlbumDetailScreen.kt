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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

    var remoteTracks by remember(albumTitle, artistName) { mutableStateOf<List<LibraryTrack>>(emptyList()) }
    var isLoading by remember(albumTitle, artistName) { mutableStateOf(true) }
    var spotlightTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }

    val localTracks = remember(albumTitle, artistName, uiState.queue, uiState.savedTracks) {
        (uiState.queue + uiState.savedTracks)
            .filter {
                !it.isReferenceTone &&
                    (it.album.equals(albumTitle, ignoreCase = true) ||
                        (albumTitle.isNotBlank() && it.title.equals(albumTitle, ignoreCase = true)))
            }
            .distinctBy { it.id }
    }

    LaunchedEffect(albumTitle, artistName) {
        isLoading = true
        val query = listOf(albumTitle, artistName).filter { it.isNotBlank() }.joinToString(" ")
        val fetched = runCatching {
            withContext(Dispatchers.IO) { catalogue(query, vm.musicLogin.session) }
        }.getOrDefault(emptyList())
        remoteTracks = fetched
        isLoading = false
    }

    val tracks = remember(localTracks, remoteTracks) {
        (localTracks + remoteTracks).distinctBy { it.videoId ?: it.id }
    }
    val lead = tracks.firstOrNull()
    val effectiveArtist = artistName.ifBlank { lead?.artist.orEmpty() }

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
                .testTag("album_detail_screen"),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "album_top_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = hPad, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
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
                }

                // Apple Music-inspired sharp-cornered (0.dp) Album Cover Header
                item(key = "album_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(228.dp)
                                .clip(AlbumCoverShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), AlbumCoverShape)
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
                                    maxDimPx = 0,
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
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(MetaPillShape)
                                    .clickable { onOpenArtist(effectiveArtist) }
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .testTag("album_header_artist_link"),
                            )
                        }

                        // Primary Play & Shuffle controls (only 2 clean buttons per Hick's Law)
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

                // Interactive "Sonic DNA" Metadata Pills
                item(key = "album_sonic_dna") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(sonicDnaPills, key = { it.first }) { (label, query) ->
                            Surface(
                                shape = MetaPillShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), MetaPillShape)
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
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            QuestLoadingIndicator(modifier = Modifier.size(32.dp))
                        }
                    }
                } else {
                    itemsIndexed(tracks, key = { idx, t -> "alb_t_${t.id}_$idx" }) { idx, track ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .combinedClickable(
                                        onClick = { onPlayTrackList(tracks, idx, false) },
                                        onLongClick = { openSpotlight(track) },
                                    )
                                    .padding(horizontal = hPad, vertical = 10.dp)
                                    .testTag("album_track_row_$idx"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.widthIn(min = 22.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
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
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
                                thickness = 0.5.dp,
                            )
                        }
                    }
                }

                // "After This Album" 2-Card Footer
                item(key = "after_this_album") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad)
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                                onClick = { onOpenExploreQuery("$effectiveArtist era essentials") },
                                modifier = Modifier.weight(1f).testTag("after_album_era_card"),
                            )
                            AfterAlbumCard(
                                kicker = "IF YOU LOVED THIS",
                                title = "Related Mix",
                                onClick = {
                                    if (lead != null) {
                                        extraActions.onStartTrackRadio(lead)
                                    } else {
                                        onOpenExploreQuery("$albumTitle similar")
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("after_album_related_card"),
                            )
                        }
                    }
                }

                item(key = "album_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun AfterAlbumCard(
    kicker: String,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MixCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .defaultMinSize(minHeight = 88.dp)
            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), MixCardShape)
            .applePressScale(0.96f)
            .clip(MixCardShape)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
