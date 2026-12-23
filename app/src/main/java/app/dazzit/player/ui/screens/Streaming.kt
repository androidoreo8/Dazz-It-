package app.dazzit.player.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import app.dazzit.player.ui.components.BatchSelectionCheckBadge
import app.dazzit.player.ui.components.BatchTrackSelectionState
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.StitchTrackArtwork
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
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun playerModel(): DazzitViewModel = viewModel(viewModelStoreOwner = LocalActivity.current as ComponentActivity)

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
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val feedState = remember { MusicHomeFeedState() }
    val session = vm.musicLogin.session
    val authError = vm.musicLogin.error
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
            withContext(Dispatchers.IO) {
                val rewind = fetchYouTubeRewind(session)
                val browse = if (feedState.query.isBlank()) {
                    fetchYouTubeHomeShelves(session, continuation = null)
                } else {
                    null
                }
                val shelfRewind = browse?.pages?.firstOrNull { it.isYouTubeRewind }
                val effectiveRewind = rewind ?: shelfRewind
                val tracks = when {
                    feedState.query.isNotBlank() -> catalogue(feedState.query, session)
                    browse != null && browse.pages.isNotEmpty() ->
                        browse.pages.flatMap { it.tracks }.distinctBy { it.id }
                    else -> catalogue("", session)
                }
                feedState.youtubeRewind = effectiveRewind
                if (browse != null) {
                    feedState.youtubePages = browse.pages.filterNot {
                        it.isYouTubeRewind || (effectiveRewind != null && it.id == effectiveRewind.id)
                    }
                    feedState.youtubeContinuation = browse.nextContinuation
                }
                feedState.results = tracks
            }
            if (feedState.results.isEmpty() && mode == HomeFeedMode.ONLINE) {
                feedState.message = "No songs found"
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: InnerTubeSessionExpiredException) {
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
    horizontalPadding: Dp,
    onSelectTrack: (LibraryTrack) -> Unit,
    onEnqueueTrack: (LibraryTrack) -> Unit,
    onLongPressTrack: (LibraryTrack) -> Unit = {},
    onRecap: () -> Unit,
    onShareRecap: () -> Unit,
    onOpenCookieLogin: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenRadio: (String, String) -> Unit = { _, _ -> },
    batchSelection: BatchTrackSelectionState = rememberBatchTrackSelectionState(),
    onDisplayedSongsChanged: (List<LibraryTrack>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm = playerModel()
    val activity = LocalActivity.current as? ComponentActivity
    val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
    val isSignedIn = vm.musicLogin.isSignedIn
    val avatarUrl = vm.musicLogin.avatarUrl
    val accountName = vm.musicLogin.accountName
    LaunchedEffect(isSignedIn, avatarUrl) {
        if (isSignedIn && avatarUrl.isNullOrBlank()) {
            vm.musicLogin.refreshAccountProfile()
        }
    }
    val mode = uiState.settings.homeFeedMode
    val topArtistHints = remember(uiState.dazzWazzItSummary.topArtists) {
        uiState.dazzWazzItSummary.topArtists.map { it.artist }
    }

    val localRecPages = remember(
        uiState.queue,
        topArtistHints,
        feedState.localBatchCount,
        uiState.settings.localRecentlyAddedLimit,
    ) {
        buildList {
            for (batch in 0 until feedState.localBatchCount) {
                addAll(
                    RecommendationEngine.buildLocalRecommendationPages(
                        localQueue = uiState.queue,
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
        RecommendationEngine.assembleHomeRecommendationSlides(
            mode = mode,
            youtubeRewind = feedState.youtubeRewind,
            youtubePages = feedState.youtubePages,
            localPages = localRecPages,
            activeLocalTrack = activeOrFirst,
        )
    }

    val pagerState = rememberPagerState(pageCount = { recommendationSlides.size.coerceAtLeast(1) })
    LaunchedEffect(pagerState.currentPage, recommendationSlides.size, mode) {
        if (recommendationSlides.isNotEmpty() && pagerState.currentPage >= recommendationSlides.lastIndex - 1) {
            feedState.requestMorePages()
        }
    }

    val recentlyPlayedTracks = remember(uiState.queue, uiState.settings.localRecentlyAddedLimit) {
        uiState.queue
            .filter { !it.isReferenceTone }
            .sortedByDescending { it.addedAtMs }
            .take(minOf(10, uiState.settings.localRecentlyAddedLimit))
    }

    val displayedSongs = remember(
        mode,
        feedState.query,
        feedState.results,
        uiState.queue,
        topArtistHints,
        uiState.settings.localRecentlyAddedLimit,
        uiState.settings.streamingRecentlyAddedLimit,
    ) {
        val queryTrim = feedState.query.trim()
        if (queryTrim.isNotBlank()) {
            val localMatches = if (mode == HomeFeedMode.ONLINE) {
                emptyList()
            } else {
                uiState.queue.filter { t ->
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
                localQueue = uiState.queue,
                topArtistHints = topArtistHints,
                localLimit = uiState.settings.localRecentlyAddedLimit,
                streamingLimit = uiState.settings.streamingRecentlyAddedLimit,
            )
        }
    }

    var modeMenuExpanded by remember { mutableStateOf(false) }
    var activeVibe by rememberSaveable { mutableStateOf(HomeVibeFilter.ALL) }

    val vibeFilteredSongs = remember(displayedSongs, activeVibe, uiState.queue) {
        when (activeVibe) {
            HomeVibeFilter.ALL -> displayedSongs
            HomeVibeFilter.UNPLAYED_CLOUD -> {
                val localOnly = uiState.queue.filter { !it.isReferenceTone && it.videoId.isNullOrBlank() }
                val unplayed = localOnly.reversed()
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

    val rabbitHoleAnchor = remember(uiState.activeTrack, recentlyPlayedTracks, uiState.queue) {
        uiState.activeTrack?.takeIf { !it.isReferenceTone }
            ?: recentlyPlayedTracks.firstOrNull()
            ?: uiState.queue.firstOrNull { !it.isReferenceTone }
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

    LazyColumn(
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
        contentPadding = PaddingValues(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // TOP 65% VIEWPORT: Swipeable Recommendation Card with Progressive Bottom Alpha Fade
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
                    val slide = recommendationSlides.getOrNull(pageIdx) ?: HomeCardSlide(
                        id = "fallback",
                        title = "Dazz wazz it!",
                        sourceTag = mode.title,
                        isDazzWazzIt = true,
                        localCoverUri = activeOrFirst?.uri,
                    )
                    HomeRecommendationCardPage(
                        slide = slide,
                        horizontalPadding = horizontalPadding,
                        pageIndex = pageIdx,
                        pageCount = recommendationSlides.size,
                        canvasUrl = if (uiState.settings.canvasOnHomeHero) uiState.activeSpotifyCanvasUrl else null,
                        canvasOpacity = uiState.settings.spotifyCanvasOpacity,
                        isPlaying = uiState.isPlaying,
                        onViewRecap = onRecap,
                        onShareRecap = onShareRecap,
                        onPlaySlide = {
                            val tracks = slide.tracks
                            if (tracks.isNotEmpty()) {
                                vm.playTrackList(tracks, 0, false)
                            } else {
                                onRecap()
                            }
                        },
                    )
                }

                // Top Header Bar: App Logo Mode Switcher (Left) + Sign-In / Avatar / Update Pill (Right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = horizontalPadding, vertical = 10.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                            modifier = Modifier
                                .size(48.dp)
                                .applePressScale(0.92f)
                                .clip(RoundedCornerShape(14.dp))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                                    RoundedCornerShape(14.dp),
                                )
                                .clickable { modeMenuExpanded = true }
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

                        DropdownMenu(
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

                    HomeAccountAndUpdateControl(
                        isSignedIn = isSignedIn,
                        avatarUrl = avatarUrl,
                        accountName = accountName,
                        appUpdate = uiState.appUpdate,
                        onSignInClick = onOpenCookieLogin,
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

        // Interactive "Vibe Tuner" Horizontal Filter Pill Strip (morphs shelves in-place)
        if (feedState.query.isBlank()) {
            item(key = "home_vibe_tuner") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("home_vibe_tuner_row"),
                ) {
                    items(HomeVibeFilter.entries, key = { it.name }) { vibe ->
                        val selected = vibe == activeVibe
                        Surface(
                            shape = MetaPillShape,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier
                                .border(
                                    width = if (selected) 0.dp else 0.75.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    shape = MetaPillShape,
                                )
                                .applePressScale(0.95f)
                                .clip(MetaPillShape)
                                .clickable { activeVibe = vibe }
                                .testTag("home_vibe_pill_${vibe.name.lowercase()}"),
                        ) {
                            Text(
                                text = vibe.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }

        // "On-Ramp" Hero Shelf: Editorial Mix Cards with 1-tap play & Hi-Fi source badges
        if (onRampMixes.isNotEmpty() && feedState.query.isBlank()) {
            item(key = "home_on_ramp_shelf") {
                Column(
                    modifier = Modifier.fillMaxWidth().animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.padding(horizontal = horizontalPadding)) {
                        Text(
                            text = "CURATED ROTATION",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (activeVibe == HomeVibeFilter.ALL) "On-Ramp" else activeVibe.label,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = EditorialDisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(onRampMixes, key = { idx, s -> "onramp_${s.id}_$idx" }) { idx, slide ->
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
                                            maxDimPx = 0,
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
                        IconButton(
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
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "rh_anchor_${rabbitHoleAnchor.id}") {
                            RabbitHoleCard(
                                track = rabbitHoleAnchor,
                                badge = "IN CLOUD",
                                isAnchor = true,
                                onClick = { onSelectTrack(rabbitHoleAnchor) },
                                onLongClick = { onLongPressTrack(rabbitHoleAnchor) },
                                tag = "home_rabbit_hole_anchor",
                            )
                        }
                        itemsIndexed(rabbitHoleBridges, key = { idx, pair -> "rh_bridge_${pair.first.id}_$idx" }) { idx, (track, reason) ->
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

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(recentlyPlayedTracks, key = { _, track -> "recent_${track.id}" }) { index, track ->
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
                                        maxDimPx = 0,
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
                if (feedState.message.isNotEmpty() && vibeFilteredSongs.isEmpty()) {
                    Text(
                        text = feedState.message,
                        style = MaterialTheme.typography.bodySmall,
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
                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), AlbumCoverShape),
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
                            maxDimPx = 0,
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
                                        onOpenArtist(song.artist)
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
                        maxDimPx = 0,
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
    onShareRecap: () -> Unit,
    onPlaySlide: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_rec_page_$pageIndex"),
    ) {
        // Artwork progressively fades transparent toward the bottom (no sharp hard edge cutoff)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Black,
                            0.46f to Color.Black.copy(alpha = 0.80f),
                            0.78f to Color.Black.copy(alpha = 0.28f),
                            1.0f to Color.Transparent,
                        ),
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
                    maxDimPx = 0,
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

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(horizontal = horizontalPadding, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!slide.isDazzWazzIt) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                ) {
                    Text(
                        text = slide.sourceTag.uppercase(),
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Title only — subtext ("0 local tracks...") intentionally removed on Dazz wazz it!
            Text(
                text = if (slide.isDazzWazzIt) "Dazz wazz it!" else slide.title,
                style = MaterialTheme.typography.headlineMedium.copy(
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
    onRefreshProfile: () -> Unit,
    onSignOut: () -> Unit,
    onUpdateClick: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    var showAccountMenu by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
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

        DropdownMenu(
            expanded = showAccountMenu,
            onDismissRequest = { showAccountMenu = false },
        ) {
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
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val previewPills = remember(feedState.input, uiState?.queue) {
        val q = feedState.input.trim()
        val artists = uiState?.queue.orEmpty()
            .asSequence()
            .filter { !it.isReferenceTone && it.artist.isNotBlank() }
            .map { it.artist.trim() }
            .distinct()
            .filter { q.isBlank() || it.contains(q, ignoreCase = true) }
            .take(3)
            .toList()
        val moods = listOf("Late Night", "Focus", "Deep Cuts")
            .filter { q.isBlank() || it.contains(q, ignoreCase = true) }
        (artists.map { it to true } + moods.map { it to false }).take(5)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if ((isFocused || feedState.input.isNotBlank()) && previewPills.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_command_preview_pills"),
            ) {
                items(previewPills, key = { "${it.second}_${it.first}" }) { (label, isArtist) ->
                    Surface(
                        shape = MetaPillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(MetaPillShape)
                            .clickable {
                                keyboard?.hide()
                                if (isArtist) {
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

        OutlinedTextField(
            value = feedState.input,
            onValueChange = { feedState.input = it },
            modifier = Modifier
                .fillMaxWidth()
                .navMorphElement(app.dazzit.player.ui.components.NavMorphKeys.BOTTOM_ACTION_PILL)
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .testTag("home_bottom_search_field"),
            singleLine = true,
            shape = MetaPillShape,
            placeholder = { Text("Search or explore") },
            leadingIcon = {
                IconButton(
                    onClick = {
                        keyboard?.hide()
                        onOpenExplore(feedState.input.trim())
                    },
                    modifier = Modifier
                        .navMorphElement(app.dazzit.player.ui.components.NavMorphKeys.SEARCH_ACTION)
                        .testTag("home_open_explore_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Explore,
                        contentDescription = "Explore",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    feedState.triggerSearch()
                },
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            ),
            trailingIcon = {
                IconButton(
                    onClick = {
                        keyboard?.hide()
                        feedState.triggerSearch()
                    },
                    modifier = Modifier.testTag("home_bottom_search_btn"),
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search")
                }
            },
        )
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
    val clampedBufSec = options.clampedBufferSeconds()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SpotifyConnectCard(
            vm = vm,
            onOpenSpotifyLogin = onOpenSpotifyLogin,
        )
        YoutubeMusicPlaylistSyncCard(vm = vm)
        StorageAndDownloadsSettingsCard(
            vm = vm,
            options = options,
        )
        ScrobblingCard(vm = vm)
        DiscordRichPresenceCard(vm = vm)
        AudiophileNetworkServersCard(vm = vm)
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
            Slider(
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

            sources.forEachIndexed { index, entry ->
                val isFirst = index == 0
                val isLast = index == sources.lastIndex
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
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = { vm.moveAddonSource(entry.id, -1) },
                                enabled = !isFirst,
                                modifier = Modifier.testTag("addon_source_up_${entry.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowUpward,
                                    contentDescription = "Move ${entry.name} higher",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { vm.moveAddonSource(entry.id, 1) },
                                enabled = !isLast,
                                modifier = Modifier.testTag("addon_source_down_${entry.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowDownward,
                                    contentDescription = "Move ${entry.name} lower",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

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

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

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
        AlertDialog(
            onDismissRequest = { pendingInstallUrl = null },
            title = { Text("Allow Web Module Install?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Install sandboxed Web Module from:\n$candidateUrl",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Sandbox protections enforced:\n• Cannot read local files or stored tokens/cookies\n• Restricted to declared HTTPS domains only\n• 256 KiB manifest / 8 MiB payload cap & 12 s timeout",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val url = candidateUrl
                        pendingInstallUrl = null
                        executeConfirmedInstall(url)
                    },
                    modifier = Modifier.testTag("web_module_install_confirm_button"),
                ) {
                    Text("Allow & Install")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingInstallUrl = null },
                    modifier = Modifier.testTag("web_module_install_cancel_button"),
                ) {
                    Text("Deny")
                }
            },
        )
    }
}

@Composable
private fun ScrobblingCard(vm: DazzitViewModel) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val config = uiState.settings.scrobbleConfig
    val status = uiState.scrobbleStatus

    var activeLoginService by remember { mutableStateOf<ScrobbleServiceType?>(null) }
    var authUsername by rememberSaveable { mutableStateOf("") }
    var authPassword by rememberSaveable { mutableStateOf("") }
    var authApiKey by rememberSaveable { mutableStateOf("") }
    var authApiSecret by rememberSaveable { mutableStateOf("") }
    var listenBrainzToken by rememberSaveable { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }
    var authBusy by remember { mutableStateOf(false) }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_scrobbling_card"),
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
                    imageVector = Icons.Outlined.Radio,
                    contentDescription = "Scrobbling",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Scrobbling",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Last.fm, Libre.fm & ListenBrainz",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (status.queuedCount > 0) {
                    AssistChip(
                        onClick = vm::flushScrobbleQueue,
                        label = {
                            Text(
                                text = "${status.queuedCount} queued",
                                style = MonoSmStyle,
                            )
                        },
                        modifier = Modifier.testTag("scrobble_flush_queue_button"),
                    )
                }
            }

            ScrobbleServiceType.entries.forEach { service ->
                val account = status.accounts[service]
                val enabled = config.isServiceEnabled(service)
                val connected = account?.connected == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("scrobble_service_row_${service.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = service.displayName,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = if (connected) {
                                "Signed in as ${account?.username ?: "User"}"
                            } else {
                                "Not connected"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        account?.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (connected) {
                        TextButton(
                            onClick = { vm.disconnectScrobbleService(service) },
                            modifier = Modifier.testTag("scrobble_disconnect_${service.name.lowercase()}"),
                        ) {
                            Text("Sign Out")
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                authUsername = ""
                                authPassword = ""
                                authApiKey = ""
                                authApiSecret = ""
                                listenBrainzToken = ""
                                authError = null
                                activeLoginService = service
                            },
                            modifier = Modifier.testTag("scrobble_connect_${service.name.lowercase()}"),
                        ) {
                            Text("Connect")
                        }
                    }
                    app.dazzit.player.ui.hig.HigSwitch(
                        checked = enabled,
                        onCheckedChange = { checked ->
                            val next = when (service) {
                                ScrobbleServiceType.LAST_FM -> config.copy(lastFmEnabled = checked)
                                ScrobbleServiceType.LIBRE_FM -> config.copy(libreFmEnabled = checked)
                                ScrobbleServiceType.LISTENBRAINZ -> config.copy(listenBrainzEnabled = checked)
                            }
                            vm.setScrobbleConfig(next)
                        },
                        modifier = Modifier.testTag("scrobble_toggle_${service.name.lowercase()}"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Send Now Playing",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.sendNowPlaying,
                    onCheckedChange = { vm.setScrobbleConfig(config.copy(sendNowPlaying = it)) },
                    modifier = Modifier.testTag("scrobble_now_playing_toggle"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Scrobble Threshold",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "${config.thresholdPercent}% (max 4m cap)",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("scrobble_threshold_value"),
                    )
                }
                Slider(
                    value = config.thresholdPercent.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(25, 90)
                        vm.setScrobbleConfig(config.copy(thresholdPercent = snapped))
                    },
                    valueRange = 25f..90f,
                    steps = 12,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scrobble_threshold_slider"),
                )
            }

            status.lastScrobbleMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                Text(
                    text = msg,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    activeLoginService?.let { service ->
        AlertDialog(
            onDismissRequest = { if (!authBusy) activeLoginService = null },
            title = { Text("Connect ${service.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (service == ScrobbleServiceType.LISTENBRAINZ) {
                        OutlinedTextField(
                            value = listenBrainzToken,
                            onValueChange = { listenBrainzToken = it; authError = null },
                            label = { Text("ListenBrainz User Token") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("listenbrainz_token_input"),
                        )
                    } else {
                        OutlinedTextField(
                            value = authUsername,
                            onValueChange = { authUsername = it; authError = null },
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = authPassword,
                            onValueChange = { authPassword = it; authError = null },
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = authApiKey,
                            onValueChange = { authApiKey = it; authError = null },
                            label = { Text("API Key") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (service != ScrobbleServiceType.LIBRE_FM) {
                            OutlinedTextField(
                                value = authApiSecret,
                                onValueChange = { authApiSecret = it; authError = null },
                                label = { Text("Shared Secret") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    authError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !authBusy,
                    onClick = {
                        authBusy = true
                        authError = null
                        if (service == ScrobbleServiceType.LISTENBRAINZ) {
                            vm.connectListenBrainz(listenBrainzToken) { res ->
                                authBusy = false
                                res.onSuccess { activeLoginService = null }
                                    .onFailure { authError = it.message ?: "Validation failed" }
                            }
                        } else {
                            vm.connectAudioscrobbler(
                                service = service,
                                username = authUsername,
                                password = authPassword,
                                apiKey = authApiKey,
                                apiSecret = authApiSecret,
                            ) { res ->
                                authBusy = false
                                res.onSuccess { activeLoginService = null }
                                    .onFailure { authError = it.message ?: "Sign-in failed" }
                            }
                        }
                    },
                ) {
                    Text(if (authBusy) "Connecting…" else "Connect")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !authBusy,
                    onClick = { activeLoginService = null },
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun DiscordRichPresenceCard(vm: DazzitViewModel) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val config = uiState.settings.discordPresenceConfig
    val status = uiState.discordStatus
    var showTokenDialog by remember { mutableStateOf(false) }
    var tokenDraft by remember { mutableStateOf("") }

    val previewTrack = uiState.activeTrack ?: remember {
        app.dazzit.player.ui.LibraryTrack(
            id = "preview_sample",
            title = "Midnight Hi-Res",
            artist = "Reference Artist",
            album = "Master Session",
            codec = LocalCodec.FLAC,
            format = AudioFormat(96_000, 24, 2),
            durationMs = 240_000L,
            bitrateKbps = 4608,
        )
    }
    val previewDetails = remember(config.detailsTemplate, previewTrack) {
        DiscordPresenceProtocol.formatTemplate(config.detailsTemplate, previewTrack)
    }
    val previewState = remember(config.stateTemplate, previewTrack) {
        DiscordPresenceProtocol.formatTemplate(config.stateTemplate, previewTrack)
    }
    val previewBadge = remember(config.largeTextTemplate, previewTrack) {
        DiscordPresenceProtocol.formatTemplate(config.largeTextTemplate, previewTrack)
    }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_discord_rp_card"),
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
                    imageVector = Icons.Outlined.Sync,
                    contentDescription = "Discord Rich Presence",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Discord Rich Presence",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = when {
                            status.connectionState == DiscordConnectionState.CONNECTED ->
                                "Connected${status.discordUsername?.let { " · $it" } ?: ""} · ${status.activeStatusLabel}"
                            status.hasToken ->
                                "Linked${status.discordUsername?.let { " · $it" } ?: ""} · ${status.activeStatusLabel}"
                            else -> "${status.connectionState.label} · Not linked"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.connectionState == DiscordConnectionState.CONNECTED || status.hasToken) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.enabled,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(enabled = it)) },
                    modifier = Modifier.testTag("discord_rp_toggle"),
                )
            }

            Text(
                text = "Official OAuth2 mode: redirect URI is ${app.dazzit.player.integrations.DiscordPresenceConfig.OAUTH2_REDIRECT_URI} (App ID: ${app.dazzit.player.integrations.DiscordPresenceConfig.DEFAULT_APPLICATION_ID}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                OutlinedButton(
                    onClick = {
                        val appId = if (config.applicationId.isBlank() || config.applicationId == "1210000000000000000") {
                            app.dazzit.player.integrations.DiscordPresenceConfig.DEFAULT_APPLICATION_ID
                        } else {
                            config.applicationId
                        }
                        val state = java.util.UUID.randomUUID().toString()
                        val url = app.dazzit.player.integrations.DiscordPresenceConfig.buildOAuth2AuthorizeUrl(appId, state)
                        val uri = android.net.Uri.parse(url)
                        val appUri = android.net.Uri.parse(
                            url.replaceFirst("https://discord.com/oauth2/authorize", "discord://action/oauth2/authorize"),
                        )
                        val discordAppIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, appUri).apply {
                            setPackage("com.discord")
                            addCategory(android.content.Intent.CATEGORY_DEFAULT)
                            addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val baseIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).apply {
                            addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val opened = runCatching {
                            ctx.startActivity(discordAppIntent)
                            true
                        }.getOrDefault(false) || runCatching {
                            ctx.startActivity(baseIntent)
                            true
                        }.getOrDefault(false) || runCatching {
                            ctx.startActivity(android.content.Intent(baseIntent).setPackage("com.brave.browser"))
                            true
                        }.getOrDefault(false) || runCatching {
                            ctx.startActivity(android.content.Intent(baseIntent).setPackage("com.android.chrome"))
                            true
                        }.getOrDefault(false)
                        if (!opened) {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Discord Sign-In URL", url))
                            android.widget.Toast.makeText(
                                ctx,
                                "No browser handled the link—sign-in URL copied to clipboard!",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    modifier = Modifier.testTag("discord_rp_oauth_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (status.hasToken || status.connectionState == DiscordConnectionState.CONNECTED) "Linked · Reconnect" else "Sign in with Discord")
                }
                if (status.hasToken || status.connectionState == DiscordConnectionState.CONNECTED) {
                    TextButton(
                        onClick = vm::disconnectDiscord,
                        modifier = Modifier.testTag("discord_rp_disconnect_button"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }

            status.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Live Presence Preview
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(12.dp)
                    .testTag("discord_rp_preview_box"),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "LISTENING TO ${config.appName.ifBlank { "DAZZ IT!" }.uppercase()}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = previewDetails.ifBlank { previewTrack.title },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = previewState.ifBlank { previewTrack.artist },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (config.showCodecBadge && previewBadge.isNotBlank()) {
                    Text(
                        text = previewBadge,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            OutlinedTextField(
                value = config.appName,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(appName = it)) },
                label = { Text("Activity Name (\"Listening to ...\")") },
                placeholder = { Text("Dazz It!") },
                singleLine = true,
                supportingText = { Text("Changes the \"Listening to ${config.appName.ifBlank { "Dazz It!" }}\" header in Discord.") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_app_name_input"),
            )
            OutlinedTextField(
                value = config.detailsTemplate,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(detailsTemplate = it)) },
                label = { Text("Details Line Template") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_details_input"),
            )
            OutlinedTextField(
                value = config.stateTemplate,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(stateTemplate = it)) },
                label = { Text("State Line Template") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_state_input"),
            )
            OutlinedTextField(
                value = config.largeTextTemplate,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(largeTextTemplate = it)) },
                label = { Text("Codec / Album Hover Text") },
                supportingText = { Text("Tokens: {title} {artist} {album} {codec} {sampleRate} {bitDepth}") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_badge_input"),
            )

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Show Track Timestamps", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.showTimestamps,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(showTimestamps = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Show Codec / Hi-Res Badge", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.showCodecBadge,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(showCodecBadge = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Clear Activity When Paused", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.clearActivityOnPause,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(clearActivityOnPause = it)) },
                )
            }

            val statusShortLabels = listOf("On", "Idle", "DND", "Invis", "Keep")
            Text("Auto-Status While Playing", style = MaterialTheme.typography.labelLarge)
            app.dazzit.player.ui.hig.HigSegmentedControl(
                options = statusShortLabels,
                selectedIndex = DiscordOnlineStatus.entries.indexOf(config.playingStatus).coerceAtLeast(0),
                onSelect = { idx ->
                    DiscordOnlineStatus.entries.getOrNull(idx)?.let { st ->
                        vm.setDiscordPresenceConfig(config.copy(playingStatus = st))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_playing_status_segmented"),
            )

            Text("Auto-Status While Paused / Idle", style = MaterialTheme.typography.labelLarge)
            app.dazzit.player.ui.hig.HigSegmentedControl(
                options = statusShortLabels,
                selectedIndex = DiscordOnlineStatus.entries.indexOf(config.pausedStatus).coerceAtLeast(0),
                onSelect = { idx ->
                    DiscordOnlineStatus.entries.getOrNull(idx)?.let { st ->
                        vm.setDiscordPresenceConfig(config.copy(pausedStatus = st))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_paused_status_segmented"),
            )
        }
    }

    if (showTokenDialog) {
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("Discord Gateway Token") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Stored hardware-encrypted on this device and used only for Discord Gateway v10 presence updates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("Gateway Token") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("discord_token_dialog_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.setDiscordGatewayToken(tokenDraft)
                        showTokenDialog = false
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTokenDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun MuzoConnectCard(muzo: MuzoConnect) {
    val activity = LocalActivity.current as? ComponentActivity
    val session = muzo.session
    val error = muzo.error
    val busy = muzo.busy
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Link,
                    contentDescription = "Muzo Connect",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text("Muzo Connect", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (session != null) {
                            "Connected · ${session.user}"
                        } else {
                            "data.kouzu.in · PKCE"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (session?.isNewUser == true) {
                    AssistChip(
                        onClick = {},
                        label = { Text("New account") },
                    )
                }
            }
            if (session != null) {
                Text(
                    text = "Key stored securely",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = "Link via browser",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (busy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("muzo_loading_indicator"),
                        contentDescription = "Connecting to Muzo",
                    )
                    Text(
                        text = "Waiting for Muzo authorization…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session == null) {
                    Button(
                        onClick = { activity?.let { muzo.startConnect(it) } },
                        enabled = !busy,
                        modifier = Modifier.testTag("muzo_connect_button"),
                    ) {
                        Text(if (busy) "Connecting…" else "Connect Muzo")
                    }
                } else {
                    OutlinedButton(
                        onClick = { muzo.disconnect() },
                        modifier = Modifier.testTag("muzo_disconnect_button"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifyConnectCard(
    vm: DazzitViewModel,
    onOpenSpotifyLogin: () -> Unit,
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val spotify = vm.spotify
    val isSignedIn = spotify.isSignedIn
    val isSyncing = spotify.isSyncing
    val error = spotify.error
    val playlistsCount = uiState.spotifyPlaylists.size
    val trackCount = remember(uiState.spotifyPlaylists) {
        uiState.spotifyPlaylists.sumOf { it.tracks.size }
    }
    var showPasteSpDcDialog by remember { mutableStateOf(false) }
    var spDcDraft by remember { mutableStateOf("") }
    var spDcValidationError by remember { mutableStateOf<String?>(null) }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("spotify_streaming_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = "Spotify",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Spotify Integration",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Unofficial, may break",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.testTag("spotify_unofficial_label"),
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyUnofficialEnabled,
                    onCheckedChange = vm::setSpotifyUnofficialEnabled,
                    modifier = Modifier.testTag("spotify_unofficial_master_toggle"),
                )
            }

            if (!settings.spotifyUnofficialEnabled) {
                Text(
                    text = "Off by default. When disabled, no Spotify sessions, playlist sync, or Canvas lookups run.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("spotify_disabled_notice"),
                )
            } else {
                Text(
                    text = if (isSignedIn) {
                        val name = spotify.displayName?.takeIf { it.isNotBlank() } ?: "Spotify Account"
                        val plan = spotify.product?.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }
                        if (plan != null) "Connected · $name ($plan)" else "Connected · $name"
                    } else {
                        "sp_dc + client-token"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

            if (isSignedIn) {
                Text(
                    text = if (playlistsCount > 0) {
                        "$playlistsCount playlists · $trackCount tracks · ${spotify.canvasCacheCount} Canvases"
                    } else {
                        "Tap Sync Playlists to import"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "Playlists, Liked Songs & Canvas backdrops",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("spotify_error_text"),
                )
            }

            if (isSyncing) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("spotify_sync_loading_indicator"),
                        contentDescription = "Syncing Spotify playlists",
                    )
                    Text(
                        text = "Syncing playlists via Pathfinder GraphQL…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = "Official OAuth2 mode: redirect URI is ${app.dazzit.player.integrations.DiscordPresenceConfig.OAUTH2_REDIRECT_URI} (App ID: ${app.dazzit.player.integrations.DiscordPresenceConfig.DEFAULT_APPLICATION_ID}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isSignedIn) {
                    Button(
                        onClick = onOpenSpotifyLogin,
                        modifier = Modifier.testTag("spotify_webview_login_button"),
                    ) {
                        Text("Sign in")
                    }
                    OutlinedButton(
                        onClick = {
                            spDcDraft = ""
                            spDcValidationError = null
                            showPasteSpDcDialog = true
                        },
                        modifier = Modifier.testTag("spotify_paste_cookie_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Paste sp_dc")
                    }
                } else {
                    Button(
                        onClick = { vm.syncSpotifyAccount(silent = false) },
                        enabled = !isSyncing,
                        modifier = Modifier.testTag("spotify_sync_playlists_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSyncing) "Syncing…" else "Import")
                    }
                    OutlinedButton(
                        onClick = { vm.exportPlaylistsToSpotify(silent = false) },
                        enabled = !isSyncing,
                        modifier = Modifier.testTag("spotify_export_playlists_button"),
                    ) {
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = { vm.signOutSpotify() },
                        modifier = Modifier.testTag("spotify_disconnect_button"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }

            uiState.lastSpotifySyncSummary?.let { summary ->
                Text(
                    text = summary,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("spotify_sync_last_summary"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-Sync Playlists (Import & Export)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Automatically import & export Spotify playlists on launch (default off)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyAutoSyncPlaylists,
                    onCheckedChange = vm::setSpotifyAutoSyncPlaylists,
                    modifier = Modifier.testTag("spotify_auto_sync_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Spotify Canvas", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Loop vertical Canvas videos via canvaz-cache in Player UIs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyCanvasEnabled,
                    onCheckedChange = vm::setSpotifyCanvasEnabled,
                    modifier = Modifier.testTag("spotify_canvas_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Match Canvas for All Tracks", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Look up Spotify Canvas for local & YouTube tracks by title and artist",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyCanvasMatchAllTracks,
                    onCheckedChange = vm::setSpotifyCanvasMatchAllTracks,
                    enabled = settings.spotifyCanvasEnabled,
                    modifier = Modifier.testTag("spotify_canvas_match_all_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Canvas on Now Playing Poster", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Show looping Canvas motion artwork directly on the Now Playing poster card (default off)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.canvasOnNowPlayingPoster,
                    onCheckedChange = vm::setCanvasOnNowPlayingPoster,
                    modifier = Modifier.testTag("canvas_now_playing_poster_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Canvas on Homepage Hero", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Play looping Canvas motion artwork behind the Home hero card (default off)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.canvasOnHomeHero,
                    onCheckedChange = vm::setCanvasOnHomeHero,
                    modifier = Modifier.testTag("canvas_home_hero_toggle"),
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Canvas Backdrop Opacity", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${(settings.spotifyCanvasOpacity * 100f).roundToInt()}%",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = settings.spotifyCanvasOpacity.coerceIn(0.10f, 0.90f),
                    onValueChange = vm::setSpotifyCanvasOpacity,
                    valueRange = 0.10f..0.90f,
                    enabled = settings.spotifyCanvasEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spotify_canvas_opacity_slider"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Synced playlists appear under Library → Playlists",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = vm::clearSpotifyCanvasCache,
                    modifier = Modifier.testTag("spotify_clear_canvas_cache_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Clear Canvas Cache")
                }
            }
            }
        }
    }

    if (showPasteSpDcDialog && settings.spotifyUnofficialEnabled) {
        AlertDialog(
            onDismissRequest = { showPasteSpDcDialog = false },
            title = { Text("Connect Spotify with sp_dc") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste your Spotify sp_dc cookie value (or full Cookie header from open.spotify.com). It is stored locally with AES-256 encryption.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = spDcDraft,
                        onValueChange = {
                            spDcDraft = it
                            spDcValidationError = null
                        },
                        label = { Text("sp_dc cookie") },
                        placeholder = { Text("sp_dc=AQ...") },
                        singleLine = true,
                        isError = spDcValidationError != null,
                        supportingText = spDcValidationError?.let { msg ->
                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("spotify_sp_dc_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ok = vm.completeSpotifySignIn(spDcDraft)
                        if (ok) {
                            showPasteSpDcDialog = false
                        } else {
                            spDcValidationError = spotify.error ?: "Invalid sp_dc cookie"
                        }
                    },
                    modifier = Modifier.testTag("spotify_sp_dc_confirm_button"),
                ) {
                    Text("Connect")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPasteSpDcDialog = false },
                    modifier = Modifier.testTag("spotify_sp_dc_cancel_button"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}
