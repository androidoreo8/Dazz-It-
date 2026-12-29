package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.components.NavMorphKeys
import app.dazzit.player.ui.components.navMorphElement

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.Close
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import app.dazzit.player.ui.hig.higLiquidGlass
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.hig.pageDepth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material.icons.outlined.Sync
import app.dazzit.player.ui.hig.HigAlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import app.dazzit.player.ui.components.HomeCompactFourRowShelf
import app.dazzit.player.ui.components.HomeFindYourMoodShelf
import app.dazzit.player.ui.components.HomeQuickNavRows
import app.dazzit.player.ui.components.HomeSquareCardShelf
import java.util.Locale
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.R
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourceKind
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.formatWrappedDuration
import app.dazzit.player.integrations.DiscordConnectionState
import app.dazzit.player.integrations.DiscordOnlineStatus
import app.dazzit.player.integrations.DiscordPresenceProtocol
import app.dazzit.player.integrations.ScrobbleServiceType
import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.stream.CacheMode
import app.dazzit.player.stream.HomeCardSlide
import app.dazzit.player.stream.HomeRecommendationPage
import app.dazzit.player.stream.InnerTubeSessionExpiredException
import app.dazzit.player.stream.MAX_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MIN_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MuzoConnect
import app.dazzit.player.stream.RecommendationEngine
import app.dazzit.player.stream.Resolver
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.stream.catalogue
import app.dazzit.player.stream.fetchYouTubeHomeShelves
import app.dazzit.player.stream.fetchYouTubeRewind
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.AppUpdateState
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
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.SuseFontFamily
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun playerModel(): DazzitViewModel =
    LocalAudioTools.current ?: viewModel(viewModelStoreOwner = LocalActivity.current as ComponentActivity)

private fun LibraryTrack.withoutOnlineArt(): LibraryTrack =
    if (coverUrl.startsWith("https:", true) || coverUrl.startsWith("http:", true) || coverUrl.startsWith("//"))
        copy(coverUrl = "") else this

@Stable
internal class MusicHomeFeedState(
    initialInput: String = "",
) {
    var input by mutableStateOf(initialInput)
    var query by mutableStateOf("")
    var results by mutableStateOf(emptyList<LibraryTrack>())
    var youtubeRewind by mutableStateOf<HomeRecommendationPage?>(null)
    var youtubePages by mutableStateOf<List<HomeRecommendationPage>>(emptyList())
    var youtubeContinuation by mutableStateOf<String?>(null)
    var localBatchCount by mutableIntStateOf(1)
    var loadMoreNonce by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var youtubeSettled by mutableStateOf(false)
    var message by mutableStateOf("")
    var reload by mutableIntStateOf(0)

    fun shouldShowModeSwitchLoading(mode: HomeFeedMode): Boolean =
        mode != HomeFeedMode.LOCAL && (busy || !youtubeSettled)

    fun triggerSearch() {
        query = input.trim()
        reload++
    }

    fun requestMorePages() {
        localBatchCount = (localBatchCount + 1).coerceAtMost(200)
        loadMoreNonce++
    }

    fun retry() {
        reload++
    }
}

@Composable
internal fun rememberMusicHomeFeedState(
    vm: DazzitViewModel = playerModel(),
): MusicHomeFeedState {
    val uiState by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val feedState = remember { MusicHomeFeedState() }
    val session = if (uiState.localOnly) null else vm.musicLogin.session
    val authError = if (uiState.localOnly) null else vm.musicLogin.error
    val mode = uiState.settings.homeFeedMode

    LaunchedEffect(authError) {
        if (!authError.isNullOrBlank()) {
            feedState.message = authError
        }
    }

    LaunchedEffect(mode, feedState.query, session?.sapisid, session?.pageId, feedState.reload) {
        feedState.busy = true
        feedState.youtubeSettled = false
        feedState.message = ""
        feedState.localBatchCount = 1
        if (mode == HomeFeedMode.LOCAL) {
            feedState.youtubeRewind = null
            feedState.youtubePages = emptyList()
            feedState.youtubeContinuation = null
            feedState.results = emptyList()
            feedState.youtubeSettled = true
            feedState.busy = false
            return@LaunchedEffect
        }
        try {
            val query = feedState.query
            val (effectiveRewind, browse, tracks) = withContext(Dispatchers.IO) {
                val rewind = fetchYouTubeRewind(session)
                ensureActive()
                val browse = if (query.isBlank()) {
                    fetchYouTubeHomeShelves(session, continuation = null)
                } else {
                    null
                }
                ensureActive()
                val shelfRewind = browse?.pages?.firstOrNull { it.isYouTubeRewind }
                val effectiveRewind = rewind ?: shelfRewind
                val tracks = when {
                    query.isNotBlank() -> catalogue(query, session)
                    browse != null && browse.pages.isNotEmpty() ->
                        browse.pages.flatMap { it.tracks }.distinctBy { it.id }
                    else -> catalogue("", session)
                }
                Triple(effectiveRewind, browse, tracks)
            }
            if (vm.uiState.value.localOnly) return@LaunchedEffect
            feedState.youtubeRewind = effectiveRewind
            if (browse != null) {
                feedState.youtubePages = browse.pages.filterNot {
                    it.isYouTubeRewind || (effectiveRewind != null && it.id == effectiveRewind.id)
                }
                feedState.youtubeContinuation = browse.nextContinuation
            }
            feedState.results = tracks
            if (feedState.results.isEmpty() && mode == HomeFeedMode.ONLINE) {
                feedState.message = "No songs found"
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: InnerTubeSessionExpiredException) {
            ensureActive()
            if (vm.uiState.value.localOnly) return@LaunchedEffect
            vm.musicLogin.handleSessionExpired()
            vm.clearYoutubeLikedTracks()
            feedState.message = "Session expired — sign in again"
        } catch (_: Exception) {
            if (mode == HomeFeedMode.ONLINE) {
                feedState.message = "Music unavailable"
            }
        } finally {
            feedState.busy = false
            feedState.youtubeSettled = true
        }
    }

    LaunchedEffect(feedState.loadMoreNonce, mode, session?.sapisid) {
        val token = feedState.youtubeContinuation
        if (feedState.loadMoreNonce > 0 && mode != HomeFeedMode.LOCAL && !token.isNullOrBlank()) {
            runCatching {
                withContext(Dispatchers.IO) {
                    fetchYouTubeHomeShelves(session, continuation = token)
                }
            }.onSuccess { more ->
                if (vm.uiState.value.localOnly) return@onSuccess
                val existingIds = feedState.youtubePages.map { it.id }.toSet()
                val fresh = more.pages.filterNot { it.id in existingIds }
                if (fresh.isNotEmpty()) {
                    feedState.youtubePages = feedState.youtubePages + fresh
                }
                feedState.youtubeContinuation = more.nextContinuation
            }
        }
    }

    return feedState
}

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
    dockInset: Dp = 0.dp,
    horizontalPadding: Dp,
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
    LaunchedEffect(pagerState.currentPage, recommendationSlides.size, mode) {
        if (recommendationSlides.isNotEmpty() && pagerState.currentPage >= recommendationSlides.lastIndex - 1) {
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

    val homeListState = rememberLazyListState()
    // A row added above the hero would otherwise sit just off screen.
    LaunchedEffect(topContent != null) {
        if (topContent != null && homeListState.firstVisibleItemIndex <= 1 &&
            homeListState.firstVisibleItemScrollOffset == 0
        ) {
            homeListState.scrollToItem(0)
        }
    }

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
    ) {
        // TOP 65% VIEWPORT: Swipeable Recommendation Card with Progressive Bottom Alpha Fade
        if (topContent != null) item(key = "home_speed_dial") { topContent() }
        item(key = "home_soundscape_hero") {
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

                val isShort = LocalDazzitAdaptive.current.isShortWindow
                // Top Header Bar: App Logo Mode Switcher (Left) + Sign-In / Avatar / Update Pill (Right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = horizontalPadding, vertical = if (isShort) 4.dp else 10.dp)
                        .align(Alignment.TopCenter),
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
                        onOpenLeaderboards = onRecap,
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
                    onSelectMood = { title, query ->
                        feedState.query = query
                        onOpenRadio(title, query)
                    },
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
                                            model = upgradeYouTubeArtworkUrl(slide.coverUrl),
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
                                            .background(
                                                Brush.verticalGradient(
                                                    0.0f to Color.Black.copy(alpha = 0.22f),
                                                    0.50f to Color.Black.copy(alpha = 0.45f),
                                                    1.0f to Color.Black.copy(alpha = 0.88f),
                                                ),
                                            ),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color.Black.copy(alpha = 0.62f),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(10.dp),
                                    ) {
                                        Text(
                                            text = "${slide.sourceTag.uppercase()} · ${slide.tracks.size}",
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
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
                            text = "Hold & slide",
                            style = MonoSmStyle,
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

        items(vibeFilteredSongs, key = { "home_song_${it.id}" }) { song ->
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
                            model = upgradeYouTubeArtworkUrl(song.coverUrl),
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
                        onRevealGame = { izVm.revealGameFromSplash() },
                        onFinished = { izVm.finishSplash() },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RabbitHoleCard(
    track: LibraryTrack,
    badge: String,
    isAnchor: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    tag: String,
) {
    Surface(
        shape = MixCardShape,
        color = if (isAnchor) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .width(146.dp)
            .border(
                width = if (isAnchor) 1.dp else 0.75.dp,
                color = if (isAnchor) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = MixCardShape,
            )
            .applePressScale(0.96f)
            .clip(MixCardShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag(tag),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(AlbumCoverShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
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
                        maxDimPx = 336,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Surface(
                shape = MetaPillShape,
                color = if (isAnchor) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = badge,
                    style = MonoSmStyle,
                    color = if (isAnchor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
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

@Composable
private fun HomeRecommendationCardPage(
    slide: HomeCardSlide,
    horizontalPadding: Dp,
    pageIndex: Int,
    pageCount: Int,
    canvasUrl: String? = null,
    canvasOpacity: Float = 0.65f,
    isPlaying: Boolean = false,
    onViewRecap: () -> Unit,
    onOpenRanking: () -> Unit = onViewRecap,
    onShareRecap: () -> Unit,
    onPlaySlide: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_rec_page_$pageIndex"),
    ) {
        val artworkFade = remember {
            Brush.verticalGradient(
                0.0f to Color.Black,
                0.46f to Color.Black.copy(alpha = 0.80f),
                0.78f to Color.Black.copy(alpha = 0.28f),
                1.0f to Color.Transparent,
            )
        }
        // Artwork progressively fades transparent toward the bottom (no sharp hard edge cutoff)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = artworkFade,
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            if (slide.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = upgradeYouTubeArtworkUrl(slide.coverUrl),
                    contentDescription = slide.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                StitchTrackArtwork(
                    uri = slide.localCoverUri,
                    contentDescription = slide.title,
                    maxDimPx = 512,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!canvasUrl.isNullOrBlank()) {
                app.dazzit.player.ui.components.SpotifyCanvasBackdrop(
                    canvasUrl = canvasUrl,
                    isPlaying = isPlaying,
                    opacity = canvasOpacity.coerceIn(0.45f, 0.95f),
                    enabled = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("home_hero_canvas_overlay"),
                )
            }
        }

        val isShort = LocalDazzitAdaptive.current.isShortWindow
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(horizontal = horizontalPadding, vertical = if (isShort) 10.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (isShort) 6.dp else 10.dp),
        ) {
            if (!slide.isDazzWazzIt) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f),
                ) {
                    Text(
                        text = slide.sourceTag.uppercase(),
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Title only — subtext ("0 local tracks...") intentionally removed on Dazz Wazzit!
            Text(
                text = if (slide.isDazzWazzIt) "Dazz Wazzit!" else slide.title,
                style = (if (isShort) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium).copy(
                    fontFamily = SuseFontFamily,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(if (slide.isDazzWazzIt) "home_dazz_wazz_it_title" else "home_rec_page_title_$pageIndex"),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (slide.isDazzWazzIt) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onViewRecap)
                            .testTag("home_hero_view_recap_btn"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "View",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onShareRecap)
                            .testTag("home_hero_share_recap_btn"),
                    ) {
                        Text(
                            text = "Share",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenRanking)
                            .testTag("home_hero_ranking_btn"),
                    ) {
                        Text(
                            text = "Ranking",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onPlaySlide)
                            .testTag("home_rec_play_btn_$pageIndex"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (slide.isYouTubeRewind) "Play Rewind" else "Play Mix",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                if (pageCount > 1) {
                    Text(
                        text = "${pageIndex + 1} / $pageCount",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Top-right Sign-In / Signed-In Account Display Picture button.
 * Morphs smoothly into a rounded Pill with a Download icon next to it when an update is available.
 */
@Composable
private fun HomeAccountAndUpdateControl(
    isSignedIn: Boolean,
    avatarUrl: String?,
    accountName: String?,
    appUpdate: AppUpdateState,
    onSignInClick: () -> Unit,
    onOpenLeaderboards: () -> Unit = {},
    onRefreshProfile: () -> Unit,
    onSignOut: () -> Unit,
    onUpdateClick: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    var showAccountMenu by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.88f),
            modifier = Modifier
                .animateContentSize(motion.microSpringSpec())
                .border(
                    width = 1.dp,
                    color = if (appUpdate.updateAvailable) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    },
                    shape = RoundedCornerShape(999.dp),
                )
                .testTag("home_account_update_btn"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(
                    horizontal = if (appUpdate.updateAvailable || !isSignedIn) 8.dp else 4.dp,
                    vertical = 4.dp,
                ),
            ) {
                if (appUpdate.updateAvailable) {
                    Row(
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(onClick = onUpdateClick)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("home_app_update_download_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "Download app update",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Update",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }

                if (isSignedIn) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .applePressScale(0.92f)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable { showAccountMenu = true }
                            .testTag("home_account_avatar_btn"),
                        contentAlignment = Alignment.Center,
                    ) {
                        val initial = accountName?.trim()?.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (!avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = avatarUrl,
                                contentDescription = accountName ?: "Signed-in account",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onSignInClick)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("home_signin_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountCircle,
                            contentDescription = "Sign in",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Sign in",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        app.dazzit.player.ui.hig.HigPopoverMenu(
            expanded = showAccountMenu,
            onDismissRequest = { showAccountMenu = false },
        ) {
            DropdownMenuItem(
                text = { Text("Friend Leaderboards") },
                leadingIcon = { Icon(Icons.Outlined.Explore, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onOpenLeaderboards()
                },
            )
            DropdownMenuItem(
                text = { Text(accountName ?: "YouTube Account") },
                onClick = { showAccountMenu = false },
                enabled = false,
            )
            DropdownMenuItem(
                text = { Text("Refresh profile") },
                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onRefreshProfile()
                },
            )
            DropdownMenuItem(
                text = { Text("Switch account") },
                leadingIcon = { Icon(Icons.Outlined.SwitchAccount, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onSignInClick()
                },
            )
            DropdownMenuItem(
                text = { Text("Sign out") },
                leadingIcon = { Icon(Icons.Outlined.Logout, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onSignOut()
                },
            )
        }
    }
}

/**
 * Persistent Command Search Bar placed in the OneUI thumb zone with dynamic instant-play preview pills
 * and direct Explore Hub entry.
 */
@Composable
internal fun MusicHomeBottomThumbDock(
    feedState: MusicHomeFeedState,
    uiState: DazzitUiState? = null,
    isFocused: Boolean = false,
    onFocusChanged: (Boolean) -> Unit = {},
    onOpenExplore: (String) -> Unit = {},
    onQuickPickArtist: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    initialExpanded: Boolean = false,
    onCollapse: () -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val requester = remember { FocusRequester() }
    var expanded by rememberSaveable(initialExpanded) { mutableStateOf(initialExpanded) }
    fun collapse() {
        keyboard?.hide()
        onFocusChanged(false)
        expanded = false
        onCollapse()
    }
    androidx.activity.compose.BackHandler(enabled = expanded) { collapse() }
    val localOnly = uiState?.localOnly == true
    val previewPills = remember(feedState.input, uiState?.queue, localOnly) {
        val q = feedState.input.trim()
        val artists = uiState?.queue.orEmpty()
            .asSequence()
            .filter { !it.isReferenceTone && it.artist.isNotBlank() && (!localOnly || it.canPlayOffline()) }
            .map { it.artist.trim() }
            .distinct()
            .filter { q.isBlank() || it.contains(q, ignoreCase = true) }
            .take(3)
            .toList()
        val moods = if (localOnly) emptyList() else listOf("Late Night", "Focus", "Deep Cuts")
            .filter { q.isBlank() || it.contains(q, ignoreCase = true) }
        (artists.map { it to true } + moods.map { it to false }).take(5)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (expanded && (isFocused || feedState.input.isNotBlank()) && previewPills.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_command_preview_pills"),
            ) {
                items(previewPills, key = { "${it.second}_${it.first}" }) { (label, isArtist) ->
                    Box(
                        modifier = Modifier
                            .higLiquidGlass(
                                style = app.dazzit.player.ui.hig.LiquidGlassStyle.NavPill,
                                shape = MetaPillShape,
                            )
                            .clickable {
                                keyboard?.hide()
                                if (isArtist && !localOnly) {
                                    onQuickPickArtist(label)
                                } else {
                                    feedState.input = label
                                    feedState.triggerSearch()
                                }
                            },
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isArtist) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }

        val liquidSearch = liquidSurfaceActive()
        val searchText = androidx.compose.material3.LocalTextStyle.current.let {
            if (liquidSearch) it.copy(shadow = GlassTextShadow) else it
        }
        val adaptive = LocalDazzitAdaptive.current
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (adaptive.isLandscape) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
        val diameter = when {
            adaptive.isLandscape && adaptive.isShortWindow -> HigSpacing.x6
            adaptive.isShortWindow -> HigSpacing.minTouch
            else -> HigSpacing.x6 + HigSpacing.x1
        }
        val width by animateDpAsState(
            if (expanded) maxWidth else diameter,
            animationSpec = if (animate) motion.smoothSpringSpec() else androidx.compose.animation.core.snap(),
            label = "homeSearchWidth",
        )
        NavigationGlass(
            modifier = Modifier
                .navMorphElement(NavMorphKeys.BOTTOM_ACTION_PILL)
                .width(width).height(diameter),
            shape = CircleShape,
            contentAlignment = Alignment.CenterStart,
        ) {
            if (!expanded) {
                IconButton(
                    onClick = { expanded = true },
                    modifier = Modifier
                        .size(diameter)
                        .navMorphElement(NavMorphKeys.SEARCH_ACTION)
                        .testTag("home_search_toggle"),
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.glassIconShadow())
                }
            } else {
            LaunchedEffect(Unit) { requester.requestFocus() }
            OutlinedTextField(
                value = feedState.input,
                onValueChange = { feedState.input = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(requester)
                    .onFocusChanged { onFocusChanged(it.isFocused) }
                    .testTag("home_bottom_search_field"),
                singleLine = true,
                textStyle = searchText,
                shape = CircleShape,
                placeholder = { Text(style = searchText, text = if (localOnly) "Search local music" else "Search or explore") },
                leadingIcon = {
                    if (localOnly) Icon(Icons.Default.Search, contentDescription = null)
                    else IconButton(
                        onClick = {
                            keyboard?.hide()
                            onOpenExplore(feedState.input.trim())
                        },
                        modifier = Modifier.testTag("home_open_explore_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Explore,
                            modifier = Modifier.glassIconShadow(),
                            contentDescription = "Explore",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        collapse()
                        feedState.triggerSearch()
                    },
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = if (liquidSearch) Color.Transparent else MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                ),
                trailingIcon = {
                    Row {
                        if (feedState.input.isNotBlank()) {
                            IconButton(
                                onClick = { collapse(); feedState.triggerSearch() },
                                modifier = Modifier.testTag("home_bottom_search_btn"),
                            ) {
                                Icon(Icons.Default.Search, contentDescription = "Submit search", modifier = Modifier.glassIconShadow())
                            }
                        }
                        IconButton(onClick = { collapse() }, modifier = Modifier.testTag("home_search_close")) {
                            Icon(Icons.Default.Close, contentDescription = "Close search", modifier = Modifier.glassIconShadow())
                        }
                    }
                },
            )
            }
        }
        }
    }
}

@Composable
internal fun StreamingSettings(
    options: StreamSettings,
    report: String,
    onOpenSpotifyLogin: () -> Unit = {},
    onOpenModuleDetails: (String) -> Unit = {},
) {
    val vm = playerModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    if (uiState.localOnly) {
        StorageAndDownloadsSettingsCard(vm = vm, options = options)
        return
    }
    val clampedBufSec = options.clampedBufferSeconds()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SpotifyConnectCard(
            vm = vm,
            onOpenSpotifyLogin = onOpenSpotifyLogin,
        )
        YoutubeMusicPlaylistSyncCard(vm = vm)
        SpotifyPlaylistSyncCard(vm = vm)
        StorageAndDownloadsSettingsCard(
            vm = vm,
            options = options,
        )
        ScrobblingCard(vm = vm)
        DiscordRichPresenceCard(vm = vm)
        AudiophileNetworkServersCard(vm = vm)
        SourceStatusRow(vm)
        AddonSourcesCard(
            vm = vm,
            muzo = vm.muzoConnect,
            onOpenModuleDetails = onOpenModuleDetails,
        )
        Text("Playback Buffer", style = MaterialTheme.typography.titleMedium)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Buffer Window", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "${clampedBufSec}s",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("streaming_buffer_seconds_value"),
                )
            }
            HigSlider(
                value = clampedBufSec.toFloat(),
                onValueChange = { v ->
                    val sec = v.roundToInt().coerceIn(MIN_STREAM_BUFFER_SECONDS, MAX_STREAM_BUFFER_SECONDS)
                    vm.streamOptions(options.copy(bufferSeconds = sec))
                },
                valueRange = MIN_STREAM_BUFFER_SECONDS.toFloat()..MAX_STREAM_BUFFER_SECONDS.toFloat(),
                steps = (MAX_STREAM_BUFFER_SECONDS - MIN_STREAM_BUFFER_SECONDS) / 5 - 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("streaming_buffer_seconds_slider"),
            )
        }
        CacheMode.entries.forEach { mode ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vm.streamOptions(options.copy(mode = mode)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.dazzit.player.ui.hig.HigCheckmark(visible = options.mode == mode, size = 18.dp)
                Column(Modifier.padding(12.dp)) {
                    Text(mode.label)
                    Text(
                        mode.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text("Stream Resolver", style = MaterialTheme.typography.titleMedium)
        Resolver.entries.forEach { resolver ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vm.streamOptions(options.copy(preferred = resolver)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.dazzit.player.ui.hig.HigCheckmark(visible = options.preferred == resolver, size = 18.dp)
                Text(resolver.name, Modifier.padding(12.dp))
            }
        }
        @Composable
        fun setting(label: String, enabled: Boolean, change: (Boolean) -> StreamSettings) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(enabled, { vm.streamOptions(change(it)) })
            }
        }
        setting("Auto Fallback", options.fallback) { options.copy(fallback = it) }
        setting("Mixed Queue", options.mixed) { options.copy(mixed = it) }
        setting("Prefer Local", options.preferLocal) { options.copy(preferLocal = it) }
        Text("Opus · $report")
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AddonSourcesCard(
    vm: DazzitViewModel,
    muzo: MuzoConnect,
    onOpenModuleDetails: (String) -> Unit = {},
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val addonConfig = remember(uiState.settings.addonSources) {
        uiState.settings.addonSources.normalized()
    }
    val sources = addonConfig.sources
    val enabledCount = sources.count { it.enabled }
    val webModulesEnabled = uiState.settings.webModulesEnabled
    var urlDraft by rememberSaveable { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var isInstalling by remember { mutableStateOf(false) }
    var pendingInstallUrl by remember { mutableStateOf<String?>(null) }
    val probeStatusMap = remember { mutableStateMapOf<String, String>() }

    fun requestInstallPermission() {
        if (isInstalling) return
        if (!webModulesEnabled) {
            urlError = "Enable Web Modules above before installing"
            return
        }
        val candidate = urlDraft.trim()
        if (candidate.isBlank()) {
            urlError = "Enter a valid HTTPS manifest.json or catalog URL"
            return
        }
        urlError = null
        pendingInstallUrl = candidate
    }

    fun executeConfirmedInstall(candidate: String) {
        if (isInstalling) return
        isInstalling = true
        urlError = null
        vm.installWebModuleByUrl(candidate, permissionConfirmed = true) { res ->
            isInstalling = false
            res.onSuccess {
                urlDraft = ""
                urlError = null
            }.onFailure { err ->
                urlError = err.message ?: "Blocked by sandbox or unreachable"
            }
        }
    }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_addon_sources_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Extension,
                    contentDescription = "Web Modules",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Web Modules",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Off by default · Sandboxed (no local files/tokens · 8 MiB / 12 s limit)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = webModulesEnabled,
                    onCheckedChange = vm::setWebModulesEnabled,
                    modifier = Modifier.testTag("web_modules_master_toggle"),
                )
            }

            if (!webModulesEnabled) {
                Text(
                    text = "Web Modules are disabled. Turn on above to review or install sandboxed catalog modules.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("web_modules_disabled_notice"),
                )
            } else {

            // Source Packs: portable share code export & bulk import
            var showSourcePackDialog by remember { mutableStateOf(false) }
            var packInput by remember { mutableStateOf("") }
            val packClipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            val packCtx = androidx.compose.ui.platform.LocalContext.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val code = AddonSourceManager.encodeSourcePack(sources.map { it.url })
                        packClipboard.setText(androidx.compose.ui.text.AnnotatedString(code))
                        android.widget.Toast.makeText(packCtx, "Source Pack code copied (${sources.size} sources)", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    enabled = sources.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Copy Source Pack")
                }
                OutlinedButton(
                    onClick = {
                        packInput = ""
                        showSourcePackDialog = true
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Import Pack")
                }
            }
            if (showSourcePackDialog) {
                HigAlertDialog(
                    onDismissRequest = { showSourcePackDialog = false },
                    title = { Text("Import Source Pack") },
                    text = {
                        OutlinedTextField(
                            value = packInput,
                            onValueChange = { packInput = it },
                            placeholder = { Text("Paste dazzit-pack:// code or URLs (one per line)") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 6,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val urls = AddonSourceManager.decodeSourcePack(packInput)
                            urls.forEach { u ->
                                vm.installWebModuleByUrl(u, permissionConfirmed = true) {}
                            }
                            android.widget.Toast.makeText(packCtx, "Queued ${urls.size} source(s) from Source Pack", android.widget.Toast.LENGTH_SHORT).show()
                            showSourcePackDialog = false
                        }) { Text("Import") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSourcePackDialog = false }) { Text("Cancel") }
                    },
                )
            }

            app.dazzit.player.ui.hig.HigReorderColumn(
                items = sources,
                keyOf = { it.id },
                labelOf = { it.name },
                onMove = { from, to -> vm.moveAddonSource(sources[from].id, to - from) },
            ) { index, entry, handle ->
                val securityState = uiState.moduleSecurity.modules[entry.id]
                val hasDeclared = securityState?.hasDeclaredDomains ?: (entry.declaredDomains != null)
                val securityBadge = when {
                    hasDeclared -> "Declared Allowlist"
                    securityState?.userApprovedHosts?.isNotEmpty() == true ->
                        "${securityState.userApprovedHosts.size} Fallback Hosts"
                    else -> "Origin-Only"
                }
                val cardBg = if (entry.enabled) {
                    MaterialTheme.colorScheme.surfaceContainerLow
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardBg)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(
                                alpha = if (entry.enabled) 0.55f else 0.25f,
                            ),
                            shape = RoundedCornerShape(14.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("addon_source_row_${entry.id}"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "#${index + 1}",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${entry.kind.label} · $securityBadge",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entry.url,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (entry.description.isNotBlank()) {
                                Text(
                                    text = entry.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        app.dazzit.player.ui.hig.HigSwitch(
                            checked = entry.enabled,
                            onCheckedChange = { vm.toggleAddonSource(entry.id, it) },
                            modifier = Modifier.testTag("addon_source_toggle_${entry.id}"),
                        )
                        app.dazzit.player.ui.hig.HigDragHandle(handle.testTag("addon_source_drag_${entry.id}"))
                    }

                    val probeMsg = probeStatusMap[entry.id]
                    if (!probeMsg.isNullOrBlank()) {
                        Text(
                            text = probeMsg,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { onOpenModuleDetails(entry.id) },
                            modifier = Modifier.testTag("web_module_details_${entry.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Module Details")
                        }
                        OutlinedButton(
                            onClick = {
                                probeStatusMap[entry.id] = "Checking endpoint…"
                                vm.probeAddonSource(entry) { status ->
                                    probeStatusMap[entry.id] = status
                                }
                            },
                            modifier = Modifier.testTag("addon_source_probe_${entry.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Public,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Check")
                        }
                        if (!entry.builtIn) {
                            IconButton(
                                onClick = { vm.removeAddonSource(entry.id) },
                                modifier = Modifier.testTag("addon_source_remove_${entry.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Remove ${entry.name}",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    if (entry.id == AddonSourcesConfig.ID_MUZO_DATA && entry.enabled) {
                        MuzoConnectCard(muzo)
                    }
                }
            }

            HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = "Local HTTP policy",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Allow HTTP for local servers",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Permit RFC1918/loopback HTTP only; public hosts always require HTTPS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = uiState.settings.allowLocalHttpForModules,
                    onCheckedChange = vm::setAllowLocalHttpForModules,
                    modifier = Modifier.testTag("streaming_allow_local_http_toggle"),
                )
            }

            Text(
                text = "Add Web Module by URL",
                style = MaterialTheme.typography.titleSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = {
                        urlDraft = it
                        urlError = null
                    },
                    placeholder = {
                        Text(
                            text = "https://example.com/manifest.json or catalog URL",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    isError = urlError != null,
                    supportingText = urlError?.let { msg ->
                        { Text(msg, color = MaterialTheme.colorScheme.error) }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { requestInstallPermission() }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("addon_source_url_input"),
                )
                Button(
                    onClick = ::requestInstallPermission,
                    enabled = !isInstalling,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .testTag("addon_source_add_button"),
                ) {
                    if (isInstalling) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
            }
        }
    }

    pendingInstallUrl?.let { candidateUrl ->
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { pendingInstallUrl = null },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Allow Web Module Install?", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Install sandboxed Web Module from:\n$candidateUrl",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Sandbox protections enforced:\n• Cannot read local files or stored tokens/cookies\n• Restricted to declared HTTPS domains only\n• 256 KiB manifest / 8 MiB payload cap & 12 s timeout",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Deny",
                        onClick = { pendingInstallUrl = null },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f).testTag("web_module_install_cancel_button"),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Allow & Install",
                        onClick = {
                            val url = candidateUrl
                            pendingInstallUrl = null
                            executeConfirmedInstall(url)
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f).testTag("web_module_install_confirm_button"),
                    )
                }
            }
        }
    }
}
