package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import app.dazzit.player.ui.hig.pageDepth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.dazzit.player.ui.components.HomeCompactFourRowShelf
import app.dazzit.player.ui.components.HomeFindYourMoodShelf
import app.dazzit.player.ui.components.HomeQuickNavRows
import app.dazzit.player.ui.components.HomeSquareCardShelf
import java.util.Locale
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.R
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.stream.HomeCardSlide
import app.dazzit.player.stream.RecommendationEngine
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.localCandidates
import app.dazzit.player.ui.components.BatchSelectionCheckBadge
import app.dazzit.player.ui.components.BatchTrackSelectionState
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.stableItemKeys
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.components.dragSlideBatchSelection
import app.dazzit.player.ui.components.rememberBatchTrackSelectionState
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
import dev.chrisbanes.haze.HazeState

@Composable
internal fun playerModel(): DazzitViewModel =
    LocalAudioTools.current ?: viewModel(viewModelStoreOwner = LocalActivity.current as ComponentActivity)

private fun LibraryTrack.withoutOnlineArt(): LibraryTrack =
    if (coverUrl.startsWith("https:", true) || coverUrl.startsWith("http:", true) || coverUrl.startsWith("//"))
        copy(coverUrl = "") else this



/**
 * Scrollable Home body featuring the 65%-height swipeable Recommendation Card (with progressive
 * bottom transparency fade), top-left Mixed/Online/Local mode switcher on the app logo, and
 * mode-driven song recommendations below.
 */
private enum class HomeVibeFilter(val label: String) {
    ALL("All"),
    FOCUS("Focus"),
    LATE_NIGHT("Late Night"),
    HIGH_ENERGY("High Energy"),
    DEEP_CUTS("Deep Cuts"),
    UNPLAYED_CLOUD("Unplayed Cloud"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicHomeFeedList(
    uiState: DazzitUiState,
    feedState: MusicHomeFeedState,
    halfScreenHeroHeight: Dp,
    homeListState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    dockInset: Dp = 0.dp,
    horizontalPadding: Dp,
    topBlurState: HazeState? = null,
    topBlurIncludeStatusBars: Boolean = true,
    onSelectTrack: (LibraryTrack) -> Unit,
    onEnqueueTrack: (LibraryTrack) -> Unit,
    onLongPressTrack: (LibraryTrack) -> Unit = {},
    onRecap: () -> Unit,
    onOpenRanking: () -> Unit = onRecap,
    onOpenEarmagination: () -> Unit = {},
    onShareRecap: () -> Unit,
    onOpenCookieLogin: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenRadio: (String, String) -> Unit = { _, _ -> },
    batchSelection: BatchTrackSelectionState = rememberBatchTrackSelectionState(),
    onDisplayedSongsChanged: (List<LibraryTrack>) -> Unit = {},
    modifier: Modifier = Modifier,
    topContent: (@Composable () -> Unit)? = null,
) {
    val vm = playerModel()
    val activity = LocalActivity.current as? ComponentActivity
    val mode = uiState.settings.homeFeedMode
    val localOnly = uiState.localOnly
    val homeQueue = remember(localOnly, uiState.queue, uiState.savedTracks) {
        if (localOnly) uiState.localCandidates().map { it.withoutOnlineArt() }.toList() else uiState.queue
    }
    val active = uiState.activeTrack?.let {
        if (localOnly) it.takeIf { track -> track.canPlayOffline() }?.withoutOnlineArt() else it
    }
    val activeOrFirst = active ?: homeQueue.firstOrNull()
    val isSignedIn = !localOnly && vm.musicLogin.isSignedIn
    val avatarUrl = if (localOnly) null else vm.musicLogin.avatarUrl
    val accountName = if (localOnly) null else vm.musicLogin.accountName
    LaunchedEffect(isSignedIn, avatarUrl) {
        if (isSignedIn && avatarUrl.isNullOrBlank()) vm.musicLogin.refreshAccountProfile()
    }
    val topArtistHints = remember(uiState.dazzWazzItSummary.topArtists) {
        uiState.dazzWazzItSummary.topArtists.map { it.artist }
    }

    val localRecPages = remember(
        homeQueue,
        topArtistHints,
        feedState.localBatchCount,
        uiState.settings.localRecentlyAddedLimit,
    ) {
        buildList {
            for (batch in 0 until feedState.localBatchCount) {
                addAll(
                    RecommendationEngine.buildLocalRecommendationPages(
                        localQueue = homeQueue,
                        topArtistHints = topArtistHints,
                        batchIndex = batch,
                        batchSize = 4,
                        recentlyAddedLimit = uiState.settings.localRecentlyAddedLimit,
                    ),
                )
            }
        }
    }

    val recommendationSlides = remember(
        mode,
        feedState.youtubeRewind,
        feedState.youtubePages,
        localRecPages,
        activeOrFirst?.id,
    ) {
        val base = RecommendationEngine.assembleHomeRecommendationSlides(
            mode = mode,
            youtubeRewind = feedState.youtubeRewind,
            youtubePages = feedState.youtubePages,
            localPages = localRecPages,
            activeLocalTrack = activeOrFirst,
        )
        base + HomeCardSlide(
            id = "earmagination_hero",
            title = "Earmagination",
            sourceTag = "Auto-PEQ",
        )
    }

    val pagerState = rememberPagerState(pageCount = { recommendationSlides.size.coerceAtLeast(1) })
    LaunchedEffect(feedState, pagerState.currentPage, recommendationSlides.size) {
        if (feedState.requests.pageChanged(pagerState.currentPage, recommendationSlides.size)) {
            feedState.requestMorePages()
        }
    }

    val recentlyPlayedTracks = remember(homeQueue, uiState.settings.localRecentlyAddedLimit) {
        homeQueue
            .filter { !it.isReferenceTone }
            .sortedByDescending { it.addedAtMs }
            .take(minOf(10, uiState.settings.localRecentlyAddedLimit))
    }

    val displayedSongs = remember(
        mode,
        feedState.query,
        feedState.results,
        homeQueue,
        topArtistHints,
        uiState.settings.localRecentlyAddedLimit,
        uiState.settings.streamingRecentlyAddedLimit,
    ) {
        val queryTrim = feedState.query.trim()
        if (queryTrim.isNotBlank()) {
            val localMatches = if (mode == HomeFeedMode.ONLINE) {
                emptyList()
            } else {
                homeQueue.filter { t ->
                    !t.isReferenceTone && (
                        t.title.contains(queryTrim, ignoreCase = true) ||
                            t.artist.contains(queryTrim, ignoreCase = true) ||
                            t.album.contains(queryTrim, ignoreCase = true)
                        )
                }
            }
            val onlineMatches = if (mode == HomeFeedMode.LOCAL) emptyList() else feedState.results
            (onlineMatches + localMatches).distinctBy { it.id }
        } else {
            RecommendationEngine.buildHomeSongFeed(
                mode = mode,
                streamingTracks = feedState.results,
                localQueue = homeQueue.filter {
                    app.dazzit.player.stream.DiscoveryFilter.visible(it)
                },
                topArtistHints = topArtistHints,
                localLimit = uiState.settings.localRecentlyAddedLimit,
                streamingLimit = uiState.settings.streamingRecentlyAddedLimit,
            )
        }
    }

    var modeMenuExpanded by remember { mutableStateOf(false) }
    val izOwner = LocalActivity.current as? ComponentActivity
    val izVm: IzDazzItViewModel = if (izOwner != null) viewModel(viewModelStoreOwner = izOwner) else viewModel()
    var activeVibe by rememberSaveable { mutableStateOf(HomeVibeFilter.ALL) }

    val vibeFilteredSongs = remember(displayedSongs, activeVibe, homeQueue) {
        when (activeVibe) {
            HomeVibeFilter.ALL -> displayedSongs
            HomeVibeFilter.UNPLAYED_CLOUD -> {
                val unplayed = homeQueue.filter { !it.isReferenceTone && it.canPlayOffline() }.reversed()
                if (unplayed.isNotEmpty()) unplayed else displayedSongs
            }
            HomeVibeFilter.DEEP_CUTS -> {
                if (displayedSongs.size > 3) displayedSongs.reversed() else displayedSongs
            }
            HomeVibeFilter.FOCUS -> {
                displayedSongs.filterIndexed { i, t ->
                    t.title.contains("ambient", true) ||
                        t.title.contains("piano", true) ||
                        t.title.contains("instrumental", true) ||
                        i % 2 == 0
                }.ifEmpty { displayedSongs }
            }
            HomeVibeFilter.LATE_NIGHT -> {
                displayedSongs.filterIndexed { i, t ->
                    t.title.contains("night", true) ||
                        t.title.contains("chill", true) ||
                        t.title.contains("lofi", true) ||
                        i % 2 == 1
                }.ifEmpty { displayedSongs }
            }
            HomeVibeFilter.HIGH_ENERGY -> {
                displayedSongs.sortedByDescending { it.bitrateKbps }.ifEmpty { displayedSongs }
            }
        }
    }

    val onRampMixes = remember(recommendationSlides, vibeFilteredSongs, activeVibe) {
        val slides = recommendationSlides.filter { !it.isDazzWazzIt && it.tracks.isNotEmpty() }.take(3)
        if (slides.isNotEmpty()) {
            slides
        } else if (vibeFilteredSongs.isNotEmpty()) {
            listOf(
                HomeCardSlide(
                    id = "onramp_${activeVibe.name}",
                    title = if (activeVibe == HomeVibeFilter.ALL) "Quick Jump" else "${activeVibe.label} Mix",
                    sourceTag = activeVibe.label,
                    coverUrl = vibeFilteredSongs.first().coverUrl,
                    localCoverUri = vibeFilteredSongs.first().uri,
                    tracks = vibeFilteredSongs.take(8),
                ),
            )
        } else {
            emptyList()
        }
    }

    val rabbitHoleAnchor = remember(active, recentlyPlayedTracks, homeQueue) {
        active?.takeIf { !it.isReferenceTone }
            ?: recentlyPlayedTracks.firstOrNull()
            ?: homeQueue.firstOrNull { !it.isReferenceTone }
    }
    val rabbitHoleBridges = remember(rabbitHoleAnchor, vibeFilteredSongs) {
        val anchorId = rabbitHoleAnchor?.id
        val picks = vibeFilteredSongs.filter { it.id != anchorId }.take(2)
        val badges = listOf("Same Producer", "Sampled In", "Similar BPM")
        picks.mapIndexed { idx, track -> track to badges[idx % badges.size] }
    }

    LaunchedEffect(vibeFilteredSongs) {
        onDisplayedSongsChanged(vibeFilteredSongs)
    }

    // A row added above the hero would otherwise sit just off screen.
    LaunchedEffect(feedState, topContent != null) {
        if (feedState.requests.insertedSpeedDial(topContent != null) && homeListState.firstVisibleItemIndex <= 1 &&
            homeListState.firstVisibleItemScrollOffset == 0
        ) {
            homeListState.scrollToItem(0)
        }
    }

    // A search drops the tall rows above its header, so results start on screen.
    val searching = feedState.query.isNotBlank()
    val searchQuery = feedState.query
    val searchReload = feedState.reload
    // Runs before the next measure, so the old position is still readable. Always a jump.
    SideEffect {
        feedState.requests.searchScroll(
            searchQuery,
            searchReload,
            homeListState.firstVisibleItemIndex,
            homeListState.firstVisibleItemScrollOffset,
        )?.let { (index, offset) -> homeListState.requestScrollToItem(index, offset) }
    }

    app.dazzit.player.ui.components.TrackLowRamScroll(homeListState)
    BrowseList(
        state = homeListState,
        modifier = modifier
            .fillMaxSize()
            .dragSlideBatchSelection(
                listState = homeListState,
                orderedTracks = vibeFilteredSongs,
                selectionState = batchSelection,
                keyToTrackId = { key ->
                    (key as? String)?.takeIf { it.startsWith("home_song_") }?.removePrefix("home_song_")
                },
                onSingleLongPress = onLongPressTrack,
            ),
        contentPadding = PaddingValues(bottom = 12.dp + dockInset),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        topBlurState = topBlurState,
        topBlurIncludeStatusBars = topBlurIncludeStatusBars,
        topBlurOverlay = {
            val heroVisible by remember(homeListState) {
                derivedStateOf {
                    val info = homeListState.layoutInfo.visibleItemsInfo
                    info.isEmpty() || info.any { it.key == "home_soundscape_hero" }
                }
            }
            if (!searching && heroVisible) {
                val isShort = LocalDazzitAdaptive.current.isShortWindow
                // Keep top logo + avatar razor sharp above TopProgressiveBlurScrim while tracking the hero card.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            val heroOffset = homeListState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.key == "home_soundscape_hero" }?.offset?.toFloat() ?: 0f
                            translationY = heroOffset
                        }
                        .statusBarsPadding()
                        .padding(horizontal = horizontalPadding, vertical = if (isShort) 4.dp else 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f),
                            modifier = Modifier
                                .size(if (isShort) HigSpacing.minTouch else 48.dp)
                                .applePressScale(0.92f)
                                .clip(RoundedCornerShape(14.dp))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                                    RoundedCornerShape(14.dp),
                                )
                                .onGloballyPositioned { coords ->
                                    val pos = coords.positionInWindow()
                                    izVm.logoOrigin = androidx.compose.ui.geometry.Offset(
                                        x = pos.x + coords.size.width * 0.5f,
                                        y = pos.y + coords.size.height * 0.5f,
                                    )
                                }
                                .combinedClickable(
                                    onClick = { modeMenuExpanded = true },
                                    onLongClickLabel = "Play Iz Dazz It?",
                                    onLongClick = { izVm.openSplash() },
                                )
                                .testTag("home_mode_dropdown_trigger"),
                        ) {
                            val showModeSwitchLoading = feedState.shouldShowModeSwitchLoading(mode)
                            Box(
                                modifier = Modifier.fillMaxSize().padding(4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Crossfade(
                                    targetState = showModeSwitchLoading,
                                    label = "homeModeSwitchIcon",
                                    modifier = Modifier.fillMaxSize(),
                                ) { loading ->
                                    if (loading) {
                                        QuestLoadingIndicator(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("home_mode_loading_icon"),
                                            contentDescription = "Loading YouTube Music feed",
                                        )
                                    } else {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_home_mode_logo),
                                            contentDescription = "Dazz It! Feed Mode",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(10.dp))
                                                .testTag("home_top_app_icon"),
                                        )
                                    }
                                }
                            }
                        }

                        app.dazzit.player.ui.hig.HigPopoverMenu(
                            expanded = modeMenuExpanded,
                            onDismissRequest = { modeMenuExpanded = false },
                        ) {
                            // Local and signed-out listeners have no account avatar.
                            if (!isSignedIn) DazzMeMenuItem { modeMenuExpanded = false }
                            HomeFeedMode.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = option.title,
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Text(
                                                text = option.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    trailingIcon = if (mode == option) {
                                        {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = "Selected",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        modeMenuExpanded = false
                                        vm.setHomeFeedMode(option)
                                    },
                                    modifier = Modifier.testTag("home_mode_option_${option.name.lowercase()}"),
                                )
                            }
                        }
                    }

                    if (!localOnly) HomeAccountAndUpdateControl(
                        isSignedIn = isSignedIn,
                        avatarUrl = avatarUrl,
                        accountName = accountName,
                        appUpdate = uiState.appUpdate,
                        onSignInClick = onOpenCookieLogin,
                        onOpenLeaderboards = onOpenRanking,
                        onRefreshProfile = { vm.musicLogin.refreshAccountProfile() },
                        onSignOut = {
                            vm.musicLogin.signOut(clearWebViewCookies = true)
                            vm.clearYoutubeLikedTracks()
                        },
                        onUpdateClick = {
                            val url = uiState.appUpdate.downloadUrl
                            if (!url.isNullOrBlank()) {
                                runCatching {
                                    activity?.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            } else {
                                vm.setTransientStatus("App update backend lands in Phase 8")
                            }
                        },
                    )
                }
            }
        },
    ) {
        // TOP 65% VIEWPORT: Swipeable Recommendation Card with Progressive Bottom Alpha Fade
        if (topContent != null && !searching) item(key = "home_speed_dial") { topContent() }
        if (!searching) item(key = "home_soundscape_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(halfScreenHeroHeight)
                    .testTag("home_recommendation_card"),
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("home_recommendation_pager"),
                ) { pageIdx ->
                    androidx.compose.foundation.layout.Box(Modifier.pageDepth(pagerState, pageIdx)) {
                        val slide = recommendationSlides.getOrNull(pageIdx) ?: HomeCardSlide(
                            id = "fallback",
                            title = "Dazz Wazzit!",
                            sourceTag = mode.title,
                            isDazzWazzIt = true,
                            localCoverUri = activeOrFirst?.uri,
                        )
                        HomeRecommendationCardPage(
                            slide = slide,
                            horizontalPadding = horizontalPadding,
                            pageIndex = pageIdx,
                            pageCount = recommendationSlides.size,
                            canvasUrl = if (!localOnly && uiState.settings.canvasOnHomeHero) uiState.activeSpotifyCanvasUrl else null,
                            canvasOpacity = uiState.settings.spotifyCanvasOpacity,
                            isPlaying = uiState.isPlaying,
                            onViewRecap = onRecap,
                            onOpenRanking = onOpenRanking,
                            onShareRecap = onShareRecap,
                            onPlaySlide = {
                                if (slide.id == "earmagination_hero") {
                                    onOpenEarmagination()
                                } else {
                                    val tracks = slide.tracks
                                    if (tracks.isNotEmpty()) {
                                        vm.playTrackList(tracks, 0, false)
                                    } else {
                                        onRecap()
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        // Reference-inspired dark OLED Home shelves (Recents, Explore/Radio, Find Your Mood, Listen again, Forgotten favorites)
        if (feedState.query.isBlank()) {
            if (recentlyPlayedTracks.isNotEmpty()) {
                item(key = "home_ref_recents") {
                    HomeCompactFourRowShelf(
                        title = "Recents",
                        tracks = recentlyPlayedTracks,
                        horizontalPadding = horizontalPadding,
                        onSelectTrack = onSelectTrack,
                        onMoreTrack = onLongPressTrack,
                    )
                }
            }
            if (mode != HomeFeedMode.LOCAL) item(key = "home_ref_quick_nav") {
                HomeQuickNavRows(
                    horizontalPadding = horizontalPadding,
                    onExploreClick = { onNavigateLibrary() },
                    onRadioClick = {
                        val anchor = activeOrFirst
                        onOpenRadio(anchor?.title ?: "Radio", anchor?.artist ?: "")
                    },
                )
            }
            if (mode != HomeFeedMode.LOCAL) item(key = "home_ref_moods") {
                HomeFindYourMoodShelf(
                    horizontalPadding = horizontalPadding,
                    // The station has its own page. Searching here too would replace Home behind it.
                    onSelectMood = { title, query -> onOpenRadio(title, query) },
                )
            }
            if (vibeFilteredSongs.size > 4) {
                item(key = "home_ref_listen_again") {
                    HomeCompactFourRowShelf(
                        title = "Listen again",
                        subtitle = accountName?.takeIf { it.isNotBlank() }?.uppercase(Locale.US),
                        tracks = vibeFilteredSongs.take(12),
                        horizontalPadding = horizontalPadding,
                        onSelectTrack = onSelectTrack,
                        onMoreTrack = onLongPressTrack,
                    )
                }
            }
            if (vibeFilteredSongs.size > 8) {
                item(key = "home_ref_forgotten") {
                    HomeSquareCardShelf(
                        title = "Forgotten favorites",
                        tracks = vibeFilteredSongs.drop(6).take(12),
                        horizontalPadding = horizontalPadding,
                        onSelectTrack = onSelectTrack,
                    )
                }
            }
        }

        // Editorial Mix Cards shelf (no mood filter pills, no generated taglines)
        if (onRampMixes.isNotEmpty() && feedState.query.isBlank()) {
            item(key = "home_on_ramp_shelf") {
                Column(
                    modifier = Modifier.fillMaxWidth().animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = onRampMixes.firstOrNull()?.title?.ifBlank { "Quick picks" } ?: "Quick picks",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = EditorialDisplayFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = horizontalPadding),
                    )
                    val keys = remember(onRampMixes) { stableItemKeys(onRampMixes, "onramp") { it.id } }
                    val onRampScrim = remember {
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.22f),
                            0.50f to Color.Black.copy(alpha = 0.45f),
                            1.0f to Color.Black.copy(alpha = 0.88f),
                        )
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            onRampMixes,
                            key = { index, _ -> keys[index] },
                            contentType = { _, _ -> "onramp" },
                        ) { idx, slide ->
                            val lead = slide.tracks.firstOrNull()
                            Surface(
                                shape = MixCardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .width(232.dp)
                                    .height(134.dp)
                                    .border(0.85.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), MixCardShape)
                                    .applePressScale(0.96f)
                                    .clip(MixCardShape)
                                    .spotlightAnchorBounds(lead?.id.orEmpty())
                                    .combinedClickable(
                                        onClick = {
                                            if (slide.tracks.isNotEmpty()) {
                                                vm.playTrackList(slide.tracks, 0, false)
                                            }
                                        },
                                        onLongClick = { lead?.let(onLongPressTrack) },
                                    )
                                    .testTag("home_onramp_card_$idx"),
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    if (slide.coverUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = app.dazzit.player.ui.components.rememberSizedArtworkModel(slide.coverUrl, 512),
                                            contentDescription = slide.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        StitchTrackArtwork(
                                            uri = slide.localCoverUri ?: lead?.uri,
                                            contentDescription = slide.title,
                                            maxDimPx = 512,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(onRampScrim),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color.Black.copy(alpha = 0.62f),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(10.dp),
                                    ) {
                                        Text(
                                            text = "${slide.sourceTag.uppercase()} ${slide.tracks.size}",
                                            style = MonoSmStyle.copy(fontSize = 9.sp),
                                            color = Color.White.copy(alpha = 0.92f),
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.Bottom,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = slide.title,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontFamily = EditorialDisplayFontFamily,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = Color.White,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = "Play ${slide.title}",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // "Rabbit Hole" Bridge Row: Familiar track paired directly beside 2 discovery tracks with connection badges
        if (rabbitHoleAnchor != null && rabbitHoleBridges.isNotEmpty() && feedState.query.isBlank()) {
            item(key = "home_rabbit_hole") {
                Column(
                    modifier = Modifier.fillMaxWidth().animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "SONIC CONNECTIONS",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Rabbit Hole",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = EditorialDisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (!localOnly) IconButton(
                            onClick = { onOpenRadio(rabbitHoleAnchor.title, rabbitHoleAnchor.artist) },
                            modifier = Modifier.testTag("home_rabbit_hole_radio_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Radio,
                                contentDescription = "Open station",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    val keys = remember(rabbitHoleBridges) { stableItemKeys(rabbitHoleBridges, "rh_bridge") { it.first.id } }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "rh_anchor_${rabbitHoleAnchor.id}", contentType = "rh_bridge") {
                            RabbitHoleCard(
                                track = rabbitHoleAnchor,
                                badge = "IN CLOUD",
                                isAnchor = true,
                                onClick = { onSelectTrack(rabbitHoleAnchor) },
                                onLongClick = { onLongPressTrack(rabbitHoleAnchor) },
                                tag = "home_rabbit_hole_anchor",
                            )
                        }
                        itemsIndexed(
                            rabbitHoleBridges,
                            key = { index, _ -> keys[index] },
                            contentType = { _, _ -> "rh_bridge" },
                        ) { idx, (track, reason) ->
                            RabbitHoleCard(
                                track = track,
                                badge = reason,
                                isAnchor = false,
                                onClick = { onSelectTrack(track) },
                                onLongClick = { onLongPressTrack(track) },
                                tag = "home_rabbit_hole_bridge_$idx",
                            )
                        }
                    }
                }
            }
        }

        // Recently Played Local Shelf (visible in Local & Mixed modes when not searching)
        if (recentlyPlayedTracks.isNotEmpty() && mode != HomeFeedMode.ONLINE && feedState.query.isBlank()) {
            item(key = "home_recently_played") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding)
                            .clickable(onClick = onNavigateLibrary),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Recently Played",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = EditorialDisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = "Open Library",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    val keys = remember(recentlyPlayedTracks) { stableItemKeys(recentlyPlayedTracks, "recent") { it.id } }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            recentlyPlayedTracks,
                            key = { index, _ -> keys[index] },
                            contentType = { _, _ -> "recent" },
                        ) { index, track ->
                            Column(
                                modifier = Modifier
                                    .width(110.dp)
                                    .applePressScale(0.95f)
                                    .spotlightAnchorBounds(track.id)
                                    .combinedClickable(
                                        onClick = { onSelectTrack(track) },
                                        onLongClick = { onLongPressTrack(track) },
                                    )
                                    .testTag("home_recent_tile_$index"),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(110.dp)
                                        .clip(AlbumCoverShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainer),
                                ) {
                                    StitchTrackArtwork(
                                        uri = track.uri,
                                        coverUrl = track.coverUrl,
                                        contentDescription = track.title,
                                        maxDimPx = 336,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (index == 0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = track.title,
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
            }
        }

        // Section Header for Mode-Driven Song List
        item(key = "home_feed_header") {
            val clearStatusBar = searching &&
                app.dazzit.player.ui.components.LocalAppUiShell.current != app.dazzit.player.ui.components.AppUiShell.OBBY
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (clearStatusBar) Modifier.statusBarsPadding() else Modifier)
                    .padding(horizontal = horizontalPadding),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (feedState.query.isNotBlank()) "SEARCH RESULTS" else "HI-FI CRATE PICKS",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = when {
                                feedState.query.isNotBlank() -> feedState.query
                                mode == HomeFeedMode.LOCAL -> "Local Picks"
                                mode == HomeFeedMode.ONLINE -> "YouTube Music"
                                else -> "For You"
                            },
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = EditorialDisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (feedState.message.isNotEmpty() && mode != HomeFeedMode.LOCAL) {
                        TextButton(onClick = { feedState.retry() }) {
                            Text("Retry")
                        }
                    } else if (vibeFilteredSongs.isNotEmpty()) {
                        Text(
                            text = "hold & slide",
                            style = MonoSmStyle,
                            modifier = Modifier.padding(start = 12.dp),
                            maxLines = 1,
                            softWrap = false,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (feedState.busy) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuestLoadingIndicator(
                            modifier = Modifier
                                .size(24.dp)
                                .testTag("home_feed_loading_icon"),
                            contentDescription = "Loading feed",
                        )
                    }
                }
                if (!feedState.busy && vibeFilteredSongs.isEmpty()) {
                    Text(
                        text = feedState.message.ifBlank {
                            when {
                                feedState.query.isNotBlank() -> "No matching tracks"
                                mode == HomeFeedMode.LOCAL && homeQueue.isEmpty() -> "Add music in Library to get started."
                                else -> "No tracks available"
                            }
                        },
                        style = app.dazzit.player.ui.hig.HigType.subheadline,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        items(
            vibeFilteredSongs,
            key = { "home_song_${it.id}" },
            contentType = { "home_song" },
        ) { song ->
            val isSelected = batchSelection.isSelected(song.id)
            val isCurrent = uiState.activeTrack?.id == song.id
            val rowBg = when {
                isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
                isCurrent -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                else -> Color.Transparent
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = (horizontalPadding - 6.dp).coerceAtLeast(6.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(rowBg)
                    .defaultMinSize(minHeight = 62.dp)
                    .spotlightAnchorBounds(song.id)
                    .combinedClickable(
                        onClick = {
                            if (batchSelection.isActive) {
                                batchSelection.toggle(song.id)
                            } else {
                                onSelectTrack(song)
                            }
                        },
                        onLongClick = {
                            if (batchSelection.isActive) {
                                batchSelection.toggle(song.id)
                            } else {
                                onLongPressTrack(song)
                            }
                        },
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BatchSelectionCheckBadge(
                    selected = isSelected,
                    visible = batchSelection.isActive,
                )
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(AlbumCoverShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(higHairline(), MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), AlbumCoverShape),
                ) {
                    if (song.coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = app.dazzit.player.ui.components.rememberSizedArtworkModel(song.coverUrl, 192),
                            contentDescription = song.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        StitchTrackArtwork(
                            uri = song.uri,
                            contentDescription = song.title,
                            maxDimPx = 192,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (isCurrent) {
                        app.dazzit.player.ui.components.AnimatedPlayingThumbnailOverlay(isPlaying = uiState.isPlaying)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable {
                                    if (!batchSelection.isActive && song.artist.isNotBlank()) {
                                        if (localOnly) {
                                            feedState.input = song.artist
                                            feedState.triggerSearch()
                                        } else onOpenArtist(song.artist)
                                    }
                                },
                        )
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = if (song.codec.isLossless()) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ) {
                            Text(
                                text = song.codec.name,
                                style = MonoSmStyle.copy(fontSize = 8.5.sp),
                                color = if (song.codec.isLossless()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = { onEnqueueTrack(song) }) {
                    Icon(Icons.Default.Add, contentDescription = "Add to queue")
                }
            }
        }
    }

    if (izVm.showGame || izVm.showSplash) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = {
                izVm.handleExitOrBackTrigger(vm::stopQuizPlayback)
            },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            app.dazzit.player.dap.BindDapWindow({ izVm.handleExitOrBackTrigger(vm::stopQuizPlayback) })
            Box(modifier = Modifier.fillMaxSize()) {
                if (izVm.showGame) {
                    IzDazzItGameScreen(
                        vm = izVm,
                        localTracks = homeQueue,
                        customPlaylists = uiState.customPlaylists,
                        localOnly = localOnly,
                        onlineFallbackTracks = if (localOnly) emptyList() else displayedSongs,
                        onPlayLibraryTrack = onSelectTrack,
                        onSeekLibraryTrack = { vm.seekTo(it) },
                        onStopLibraryPlayback = vm::stopQuizPlayback,
                        isLibraryTrackPlaying = { id ->
                            val playback = vm.uiState.value
                            playback.isPlaying && playback.activeTrack?.id == id
                        },
                        onClose = { izVm.closeGame(vm::stopQuizPlayback) },
                        innerTubeSession = if (localOnly) null else vm.musicLogin.session,
                    )
                }
                if (izVm.showSplash) {
                    app.dazzit.player.ui.components.IzDazzItSplashOverlay(
                        originPx = izVm.logoOrigin,
                        soundEnabled = uiState.settings.interfaceSoundsEnabled,
                        onRevealGame = { izVm.revealGameFromSplash() },
                        onFinished = { izVm.finishSplash() },
                    )
                }
            }
        }
    }
}
