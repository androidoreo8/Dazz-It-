package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.smart.SmartPlaylist
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.SuseFontFamily

@Composable
fun HomeScreen(
    uiState: DazzitUiState,
    onOpenNowPlaying: () -> Unit,
    onOpenDazzWazzIt: () -> Unit,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onAddFiles: () -> Unit,
    onShareDazzWazzIt: () -> Unit,
    onEnableMergeStats: () -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayPlaylist: (SmartPlaylist) -> Unit = {},
    onStartSmartDj: (List<LibraryTrack>) -> Unit = {},
    onDismissMiniplayer: () -> Unit = {},
) {
    val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
    val losslessCount = uiState.queue.count { it.codec.isLossless() }
    val totalDurationMs = uiState.queue.sumOf { it.durationMs }
    val summary = uiState.dazzWazzItSummary
    val mergeStats = uiState.settings.mergeListeningStats
    val playlists = uiState.homePlaylists.take(3)
    val separatedYtCard = !mergeStats
    val playlistStartPage = if (separatedYtCard) 2 else 1
    val pageCount = playlistStartPage + playlists.size
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
    val appleEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
    var showYtInfoDialog by remember { mutableStateOf(false) }

    val statsByTrackId = remember(summary.topTracks) {
        summary.topTracks.associateBy { it.id }
    }
    val mostPlayedTracks = remember(uiState.queue, statsByTrackId) {
        uiState.queue
            .sortedByDescending { track ->
                val stat = statsByTrackId[track.id]
                (stat?.listenMs ?: 0L) * 1000L + (stat?.plays ?: 0)
            }
            .take(5)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Scrollable Upper Showcase: Full-bleed Swipeable Hero + Recently Played + Most Played
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Full-bleed Seamless Swipeable Hero Cards (Dazz Wazz It! + optional YouTube Music Recap + up to 3 Smart Playlists)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 384.dp),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = pagerState,
                            snapPositionalThreshold = 0.25f,
                            snapAnimationSpec = spring(
                                dampingRatio = 0.88f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_hero_pager"),
                    ) { page ->
                        when {
                            page == 0 -> {
                                val heroSubtitle = if (summary.totalPlays > 0) {
                                    val scopeLabel = if (mergeStats) "Merged" else "Local"
                                    "$scopeLabel · ${summary.formattedDuration} · ${summary.totalPlays} plays · ${summary.losslessPercent}% lossless"
                                } else {
                                    "$losslessCount lossless ${if (losslessCount == 1) "track" else "tracks"} · ${formatDurationMs(totalDurationMs)} queued"
                                }
                                SeamlessHeroCard(
                                    artworkUri = activeOrFirst?.uri,
                                    artworkContentDescription = "Dazz Wazz It! artwork",
                                    watermark = "26",
                                    title = "Dazz Wazz It!",
                                    subtitle = heroSubtitle,
                                    primaryLabel = "View",
                                    primaryIcon = Icons.AutoMirrored.Outlined.ArrowForward,
                                    primaryTag = "home_view_button",
                                    onPrimaryClick = onOpenDazzWazzIt,
                                    secondaryLabel = "Share",
                                    secondaryIcon = null,
                                    secondaryTag = "home_share_button",
                                    onSecondaryClick = onShareDazzWazzIt,
                                )
                            }
                            separatedYtCard && page == 1 -> {
                                SeamlessHeroCard(
                                    artworkUri = null,
                                    artworkContentDescription = "YouTube Music Recap card",
                                    watermark = "YT",
                                    title = "YouTube Music Recap",
                                    subtitle = "Untouched stream · Not provided by public YouTube API",
                                    primaryLabel = "Merge Stats",
                                    primaryIcon = Icons.AutoMirrored.Outlined.CompareArrows,
                                    primaryTag = "home_yt_merge_button",
                                    onPrimaryClick = onEnableMergeStats,
                                    secondaryLabel = "Details",
                                    secondaryIcon = Icons.Outlined.Info,
                                    secondaryTag = "home_yt_details_button",
                                    onSecondaryClick = { showYtInfoDialog = true },
                                )
                            }
                            else -> {
                                val playlist = playlists[page - playlistStartPage]
                                SeamlessHeroCard(
                                    artworkUri = playlist.tracks.firstOrNull()?.uri,
                                    artworkContentDescription = "${playlist.title} cover artwork",
                                    watermark = playlist.watermark,
                                    title = playlist.title,
                                    subtitle = playlist.subtitle,
                                    primaryLabel = "Play",
                                    primaryIcon = Icons.Filled.PlayArrow,
                                    primaryTag = "home_playlist_play_${playlist.id}",
                                    onPrimaryClick = { onPlayPlaylist(playlist) },
                                    secondaryLabel = "Smart DJ",
                                    secondaryIcon = Icons.Outlined.AutoAwesome,
                                    secondaryTag = "home_playlist_smart_dj_${playlist.id}",
                                    onSecondaryClick = { onStartSmartDj(playlist.tracks) },
                                )
                            }
                        }
                    }

                    if (pageCount > 1) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(pageCount) { idx ->
                                val isCurrent = pagerState.currentPage == idx
                                val dotWidth by animateDpAsState(
                                    targetValue = if (isCurrent) 16.dp else 5.dp,
                                    animationSpec = tween(260, easing = appleEase),
                                    label = "heroDotWidth",
                                )
                                Box(
                                    modifier = Modifier
                                        .width(dotWidth)
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isCurrent) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                        ),
                                )
                            }
                        }
                    }
                }

                // SECTION 1: Recently Played (Horizontal large borderless covers)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onNavigateTab(PrimaryNavTab.LIBRARY) }
                            .padding(vertical = 4.dp)
                            .testTag("home_recently_played_header"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Recently Played",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = "Open Library",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(uiState.queue, key = { _, track -> track.id }) { idx, track ->
                            val isActive = track.id == uiState.activeTrack?.id || (uiState.activeTrack == null && idx == 0)
                            Column(
                                modifier = Modifier
                                    .width(112.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectTrack(track) }
                                    .testTag("home_recent_${track.id}"),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(112.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer),
                                ) {
                                    StitchTrackArtwork(
                                        uri = track.uri,
                                        contentDescription = "${track.album} cover",
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (isActive) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.PlayArrow,
                                                contentDescription = "Play ${track.title}",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = track.album,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // SECTION 2: Most Played (Seamless Borderless Ranked List)
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onNavigateTab(PrimaryNavTab.LIBRARY) }
                            .padding(vertical = 4.dp)
                            .testTag("home_most_played_header"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Most Played",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = "Open Library",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    mostPlayedTracks.forEachIndexed { idx, track ->
                        val trackedStat = statsByTrackId[track.id]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectTrack(track) }
                                .padding(vertical = 6.dp)
                                .testTag("home_ranked_${track.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MonoMdStyle,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(20.dp),
                            )
                            StitchTrackArtwork(
                                uri = track.uri,
                                contentDescription = "${track.title} artwork",
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val playsSuffix = if (trackedStat != null && trackedStat.plays > 0) {
                                    " · ${trackedStat.plays}×"
                                } else {
                                    ""
                                }
                                Text(
                                    text = "${track.artist} · ${track.codec.name} ${track.format.formatted()}$playsSuffix",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.MoreHoriz,
                                contentDescription = "Open ${track.title}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Helpful non-intrusive open files action when only reference signal is present
                    if (uiState.queue.size <= 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onAddFiles)
                                .padding(vertical = 8.dp)
                                .testTag("home_add_files_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = "Open local audio files",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Open Audio Files",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            // Fixed Footer: Miniplayer + Primary Nav (Home active)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedVisibility(
                    visible = uiState.isMiniplayerVisible,
                    enter = expandVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) +
                        slideOutVertically { -it / 2 } + fadeOut(),
                ) {
                    StitchMiniplayerCard(
                        track = activeOrFirst,
                        isPlaying = uiState.isPlaying,
                        onOpenNowPlaying = onOpenNowPlaying,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious,
                        onShufflePlay = onShufflePlay,
                        onTogglePlayPause = onTogglePlayPause,
                        onDismissMiniplayer = onDismissMiniplayer,
                    )
                }

                StitchPrimaryNavBar(
                    activeTab = PrimaryNavTab.HOME,
                    onSelectTab = onNavigateTab,
                )
            }
        }
    }

    if (showYtInfoDialog) {
        AlertDialog(
            onDismissRequest = { showYtInfoDialog = false },
            title = { Text("YouTube Music Recap") },
            text = {
                Text(
                    "YouTube Music Recap lives inside the official YouTube Music app and is not provided through the public YouTube Data API v3. When YouTube Music integration is connected, Dazz It! keeps that recap untouched on this card while Merge Listening Stats is off."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showYtInfoDialog = false
                        onEnableMergeStats()
                    },
                ) {
                    Text("Merge Stats")
                }
            },
            dismissButton = {
                TextButton(onClick = { showYtInfoDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun SeamlessHeroCard(
    artworkUri: android.net.Uri?,
    artworkContentDescription: String,
    watermark: String,
    title: String,
    subtitle: String,
    primaryLabel: String,
    primaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    primaryTag: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    secondaryTag: String,
    onSecondaryClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 384.dp),
    ) {
        StitchTrackArtwork(
            uri = artworkUri,
            contentDescription = artworkContentDescription,
            modifier = Modifier.matchParentSize(),
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.5f to MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
                        1.0f to MaterialTheme.colorScheme.surface,
                    ),
                ),
        )

        XmbSilkWaveBackdrop(
            modifier = Modifier.matchParentSize(),
            alpha = 0.35f,
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 120.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = watermark,
                fontFamily = SuseFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 112.sp,
                lineHeight = 90.sp,
                letterSpacing = (-3).sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onPrimaryClick)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag(primaryTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Icon(
                        imageVector = primaryIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onSecondaryClick)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag(secondaryTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (secondaryIcon != null) {
                        Icon(
                            imageVector = secondaryIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
