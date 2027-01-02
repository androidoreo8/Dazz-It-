package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.NavMorphKeys
import app.dazzit.player.ui.components.navMorphElement
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import app.dazzit.player.ui.hig.higLiquidGlass
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.glassIconShadow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.stream.HomeRecommendationPage
import app.dazzit.player.stream.InnerTubeSessionExpiredException
import app.dazzit.player.stream.catalogue
import app.dazzit.player.stream.fetchYouTubeHomeShelves
import app.dazzit.player.stream.fetchYouTubeRewind
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MetaPillShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// The Home NavBackStackEntry owns this holder, independently of the activity player.
internal class HomeEntryModel(private val saved: SavedStateHandle) : ViewModel() {
    // Only the search text outlives the process. Feed rows are loaded again.
    val feeds = HomeReturn { MusicHomeFeedState(saved.get<String>(KEY_QUERY).orEmpty()) }

    fun rememberQuery(query: String) { saved[KEY_QUERY] = query }

    private companion object { const val KEY_QUERY = "home_query" }
}

@Stable
internal class MusicHomeFeedState(
    initialInput: String = "",
) {
    val requests = HomeRequests()
    var dialTiles = emptyList<SpeedDialTile>()
    var input by mutableStateOf(initialInput)
    var query by mutableStateOf(initialInput.trim())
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

    private var homeRows: HomeRows? = null

    private class HomeRows(
        val results: List<LibraryTrack>,
        val rewind: HomeRecommendationPage?,
        val continuation: String?,
        val message: String,
    )

    fun triggerSearch() {
        val next = input.trim()
        if (next.isBlank() && query.isNotBlank()) {
            clearSearch()
            return
        }
        search(next)
        reload++
    }

    fun search(text: String) {
        // Keep the loaded Home rows so leaving the search needs no new fetch.
        if (query.isBlank() && text.isNotBlank()) {
            homeRows = if (requests.needsLoad(query to reload)) null
            else HomeRows(results, youtubeRewind, youtubeContinuation, message)
        }
        query = text
    }

    fun clearSearch() {
        input = ""
        query = ""
        val rows = homeRows ?: return
        homeRows = null
        results = rows.results
        youtubeRewind = rows.rewind
        youtubeContinuation = rows.continuation
        message = rows.message
        requests.complete(query to reload)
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
    vm: DazzitViewModel,
    uiState: DazzitUiState,
): MusicHomeFeedState {
    val entry = viewModel<HomeEntryModel>()
    val session = if (uiState.localOnly) null else vm.musicLogin.session
    // Changes on sign-in, sign-out and account switch. A profile refresh only copies the session.
    val account = if (uiState.localOnly) null else vm.musicLogin.playbackGeneration
    val authError = if (uiState.localOnly) null else vm.musicLogin.error
    val mode = uiState.settings.homeFeedMode

    val feedState = remember(entry, mode, account) { entry.feeds.current(mode, account) }
    LaunchedEffect(entry, feedState.query) { entry.rememberQuery(feedState.query) }
    LaunchedEffect(feedState, authError) {
        if (!authError.isNullOrBlank()) {
            feedState.message = authError
        }
    }

    val revision = feedState.query to feedState.reload
    LaunchedEffect(feedState, revision) {
        if (!feedState.requests.needsLoad(revision)) return@LaunchedEffect
        // An explicit refresh supersedes continuation requests from the old feed.
        feedState.requests.completeMore(feedState.loadMoreNonce)
        feedState.youtubeContinuation = null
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
            feedState.requests.complete(revision)
            return@LaunchedEffect
        }
        try {
            val query = revision.first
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
            feedState.requests.complete(revision)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: InnerTubeSessionExpiredException) {
            ensureActive()
            if (vm.uiState.value.localOnly) return@LaunchedEffect
            if (session == null || vm.musicLogin.playbackGeneration !== account) return@LaunchedEffect
            vm.musicLogin.handleSessionExpired()
            vm.clearYoutubeLikedTracks()
            feedState.message = "Session expired. Sign in again."
        } catch (_: Exception) {
            ensureActive()
            feedState.requests.complete(revision)
            if (mode == HomeFeedMode.ONLINE) {
                feedState.message = "Music unavailable"
            }
        } finally {
            feedState.busy = false
            feedState.youtubeSettled = true
        }
    }

    val nonce = feedState.loadMoreNonce
    LaunchedEffect(feedState, revision, nonce) {
        if (!feedState.requests.needsMore(nonce) || feedState.requests.needsLoad(revision)) return@LaunchedEffect
        val token = feedState.youtubeContinuation
        if (mode != HomeFeedMode.LOCAL && !token.isNullOrBlank()) {
            val more = try {
                withContext(Dispatchers.IO) {
                    fetchYouTubeHomeShelves(session, continuation = token)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@LaunchedEffect
            }
            ensureActive()
            if (vm.uiState.value.localOnly || vm.musicLogin.playbackGeneration !== account ||
                feedState.youtubeContinuation != token) return@LaunchedEffect
            val existingIds = feedState.youtubePages.map { it.id }.toSet()
            val fresh = more.pages.filterNot { it.id in existingIds }
            if (fresh.isNotEmpty()) feedState.youtubePages = feedState.youtubePages + fresh
            feedState.youtubeContinuation = more.nextContinuation
        }
        feedState.requests.completeMore(nonce)
    }

    return feedState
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
            coverTinted = true,
        ) {
            if (!expanded) {
                IconButton(
                    onClick = { expanded = true },
                    modifier = Modifier
                        .size(diameter)
                        .testTag("home_search_toggle"),
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.glassIconShadow())
                }
            } else {
            LaunchedEffect(Unit) { requester.requestFocus() }
            // The last search opens selected, so typing replaces it instead of adding to it.
            var field by remember {
                mutableStateOf(TextFieldValue(feedState.input, TextRange(0, feedState.input.length)))
            }
            OutlinedTextField(
                value = if (field.text == feedState.input) field
                    else TextFieldValue(feedState.input, TextRange(feedState.input.length)),
                onValueChange = {
                    field = it
                    feedState.input = it.text
                },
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
