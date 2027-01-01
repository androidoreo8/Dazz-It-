package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.higHairline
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.BatchActionPopupHost
import app.dazzit.player.ui.components.BatchSelectionCheckBadge
import app.dazzit.player.ui.components.BatchSelectionFloatingBar
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.dragSlideBatchSelection
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.components.rememberBatchTrackSelectionState
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.ArtistAvatarShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged

private data class ExploreBrowseCard(
    val title: String,
    val subtitle: String,
    val kicker: String,
    val query: String,
    val tintStart: Color,
    val tintEnd: Color,
    val isRadio: Boolean = false,
)

private val ExploreMoodCards = listOf(
    ExploreBrowseCard(
        title = "Late Night",
        subtitle = "Nocturnal ambient & downtempo",
        kicker = "MOOD",
        query = "late night chill ambient",
        tintStart = Color(0xFF1A2442),
        tintEnd = Color(0xFF0E1426),
    ),
    ExploreBrowseCard(
        title = "Focus Flow",
        subtitle = "Minimal acoustic & modern classical",
        kicker = "STUDY",
        query = "deep focus instrumental",
        tintStart = Color(0xFF133336),
        tintEnd = Color(0xFF0C1E22),
    ),
    ExploreBrowseCard(
        title = "High Energy",
        subtitle = "Club kinetics & widescreen synth",
        kicker = "PULSE",
        query = "high energy electronic",
        tintStart = Color(0xFF3E1C33),
        tintEnd = Color(0xFF200E1B),
    ),
    ExploreBrowseCard(
        title = "Deep Cuts",
        subtitle = "Crate-dug vinyl & leftfield indie",
        kicker = "CRATE",
        query = "underground indie vinyl",
        tintStart = Color(0xFF3A2817),
        tintEnd = Color(0xFF1E140B),
    ),
)

private val ExploreEraAndRadioCards = listOf(
    ExploreBrowseCard(
        title = "90s Analog",
        subtitle = "Warm tape masters & album classics",
        kicker = "ERA",
        query = "1990s album cuts",
        tintStart = Color(0xFF2F233A),
        tintEnd = Color(0xFF181120),
    ),
    ExploreBrowseCard(
        title = "City Pop",
        subtitle = "80s Tokyo studio polish & brass",
        kicker = "ARCHIVE",
        query = "city pop 80s japan",
        tintStart = Color(0xFF1A324B),
        tintEnd = Color(0xFF0D1B2A),
    ),
    ExploreBrowseCard(
        title = "Crate Radio",
        subtitle = "Endless jazz, funk & soul rotation",
        kicker = "STATION",
        query = "jazz funk soul radio",
        tintStart = Color(0xFF3D221D),
        tintEnd = Color(0xFF1F100E),
        isRadio = true,
    ),
    ExploreBrowseCard(
        title = "Midnight Dub",
        subtitle = "Sub-bass echoes & atmospheric dub",
        kicker = "STATION",
        query = "dub techno midnight radio",
        tintStart = Color(0xFF152E28),
        tintEnd = Color(0xFF0B1815),
        isRadio = true,
    ),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExploreSearchScreen(
    initialQuery: String,
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onEnqueueTrack: (LibraryTrack) -> Unit,
    onPlayNext: (LibraryTrack) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onOpenRadio: (String, String) -> Unit,
    onShareTrack: (LibraryTrack) -> Unit,
    onRecordRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit,
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit,
) {
    val vm = playerModel()
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding
    val keyboard = LocalSoftwareKeyboardController.current
    val extraActions = LocalPlayerExtraActions.current

    // ViewModel-owned persistent search session survives Artist/Album drill-down & Back navigation
    val searchSession by vm.exploreSearchState.collectAsStateWithLifecycle()
    val draft = searchSession.draft
    val activeQuery = searchSession.activeQuery
    val remoteResults = searchSession.remoteResults
    val isSearching = searchSession.isSearching

    var spotlightTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }
    val batchSelection = rememberBatchTrackSelectionState()

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = searchSession.firstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = searchSession.firstVisibleItemScrollOffset,
    )

    var adopted by rememberSaveable(initialQuery) { mutableStateOf(false) }
    var savedQuery by rememberSaveable { mutableStateOf("") }
    // Declared before the writer below, so a restored query is read before it is overwritten.
    LaunchedEffect(initialQuery) {
        app.dazzit.player.ui.exploreEntryQuery(adopted, initialQuery, savedQuery, vm.exploreSearchState.value)
            ?.let(vm::adoptExploreInitialQuery)
        adopted = true
    }
    LaunchedEffect(activeQuery) { savedQuery = activeQuery }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                vm.updateExploreScroll(index, offset)
            }
    }

    BackHandler(enabled = batchSelection.isActive && !batchSelection.isMenuOpen) {
        batchSelection.clear()
    }

    fun submitQuery(raw: String) {
        val clean = raw.trim()
        keyboard?.hide()
        batchSelection.clear()
        vm.submitExploreQuery(clean)
        if (clean.isNotBlank()) {
            onRecordRecentSearch(clean)
        }
    }

    val localMatches = remember(activeQuery, uiState.queue) {
        if (activeQuery.isBlank()) {
            emptyList()
        } else {
            uiState.queue.filter { t ->
                !t.isReferenceTone && (
                    t.title.contains(activeQuery, ignoreCase = true) ||
                        t.artist.contains(activeQuery, ignoreCase = true) ||
                        t.album.contains(activeQuery, ignoreCase = true)
                    )
            }
        }
    }

    var sortOption by rememberSaveable { mutableStateOf(app.dazzit.player.data.DetailSortOption.RELEVANCE) }
    var sortAscending by rememberSaveable { mutableStateOf(true) }
    val combinedResults = remember(remoteResults, localMatches, sortOption, sortAscending, activeQuery, uiState.playCountsById) {
        val merged = (remoteResults + localMatches).distinctBy { it.videoId ?: it.id }
        app.dazzit.player.ui.components.sortLibraryTracks(
            tracks = merged,
            option = sortOption,
            ascending = sortAscending,
            playCountsById = uiState.playCountsById,
            query = activeQuery,
        )
    }

    val autocompleteSuggestions = remember(draft, activeQuery, uiState.queue) {
        val q = draft.trim()
        if (q.length < 2 || q.equals(activeQuery, ignoreCase = true)) {
            emptyList()
        } else {
            uiState.queue
                .asSequence()
                .filter { !it.isReferenceTone }
                .flatMap { sequenceOf(it.artist, it.album, it.title) }
                .filter { it.isNotBlank() && it.contains(q, ignoreCase = true) }
                .distinct()
                .take(6)
                .toList()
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
                        onCreatePlaylist(t.title.take(24), listOf(t))
                    }
                },
                onPlayNext = onPlayNext,
                onStartRadio = extraActions.onStartTrackRadio,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                onDownload = vm::downloadStreamTrack,
                onShare = onShareTrack,
            ),
        )
    }

    SpotlightContextMenuHost(
        selection = batchSelection,
        target = spotlightTarget,
        onDismiss = { spotlightTarget = null },
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .testTag("explore_search_screen"),
        ) {
            // Subtle XMB atmospheric silk wave along top header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            ) {
                XmbSilkWaveBackdrop(
                    modifier = Modifier.fillMaxSize(),
                    alpha = 0.22f,
                    phaseOffset = 0.6f,
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.TopCenter)
                    .dragSlideBatchSelection(
                        listState = listState,
                        orderedTracks = combinedResults,
                        selectionState = batchSelection,
                        keyToTrackId = { key ->
                            (key as? String)?.takeIf { it.startsWith("res_") }?.removePrefix("res_")
                        },
                        onSingleLongPress = openSpotlight,
                    ),
                contentPadding = PaddingValues(bottom = if (batchSelection.isActive) 112.dp else 36.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "explore_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = hPad, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("explore_back_btn"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "CATALOG & DISCOVERY",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = if (activeQuery.isBlank()) "Explore" else "Search Results",
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFamily = EditorialDisplayFontFamily,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        OutlinedTextField(
                            value = draft,
                            onValueChange = { vm.updateExploreDraft(it) },
                            singleLine = true,
                            shape = MetaPillShape,
                            placeholder = { Text("Artists, albums, moods, pressings") },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingIcon = {
                                if (draft.isNotEmpty() || activeQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            batchSelection.clear()
                                            vm.clearExploreSearch()
                                        },
                                        modifier = Modifier.testTag("explore_clear_btn"),
                                    ) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Clear")
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submitQuery(draft) }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.92f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer.cardVeil(0.86f),
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("explore_search_input"),
                        )
                    }
                }

                // Instant Autocomplete Pills
                if (autocompleteSuggestions.isNotEmpty()) {
                    item(key = "explore_autocomplete") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = hPad),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(autocompleteSuggestions, key = { "ac_$it" }) { suggestion ->
                                Surface(
                                    shape = MetaPillShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .border(higHairline(), MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), MetaPillShape)
                                        .clip(MetaPillShape)
                                        .clickable(role = Role.Button) { submitQuery(suggestion) },
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = suggestion,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (activeQuery.isBlank()) {
                    // Recent Searches
                    val recents = uiState.settings.recentSearches
                    if (recents.isNotEmpty()) {
                        item(key = "explore_recents") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(
                                            text = "RECENT QUERIES",
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "Jump Back In",
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontFamily = EditorialDisplayFontFamily,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    TextButton(
                                        onClick = onClearRecentSearches,
                                        modifier = Modifier.testTag("explore_clear_recents"),
                                    ) {
                                        Text("Clear")
                                    }
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = hPad),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(recents, key = { "rec_$it" }) { q ->
                                        Surface(
                                            shape = MetaPillShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .border(
                                                    0.75.dp,
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                                    MetaPillShape,
                                                )
                                                .clip(MetaPillShape)
                                                .clickable(role = Role.Button) { submitQuery(q) },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.History,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Text(
                                                    text = q,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Moods & Genres Editorial Cards
                    item(key = "explore_moods_grid") {
                        Column(
                            modifier = Modifier.padding(horizontal = hPad),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "CURATED ATMOSPHERES",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Moods & Genres",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = EditorialDisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            ExploreBrowseGrid(
                                cards = ExploreMoodCards,
                                onClickCard = { card -> submitQuery(card.query) },
                            )
                        }
                    }

                    // Eras & Algorithmic Radio Stations
                    item(key = "explore_radios_grid") {
                        Column(
                            modifier = Modifier.padding(horizontal = hPad),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "ANALOG ARCHIVES & RADIO",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Eras & Stations",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = EditorialDisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            ExploreBrowseGrid(
                                cards = ExploreEraAndRadioCards,
                                onClickCard = { card ->
                                    if (card.isRadio) {
                                        onOpenRadio(card.title, card.query)
                                    } else {
                                        submitQuery(card.query)
                                    }
                                },
                            )
                        }
                    }
                } else {
                    if (isSearching && combinedResults.isEmpty()) {
                        item(key = "explore_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                QuestLoadingIndicator(modifier = Modifier.size(32.dp))
                            }
                        }
                    } else if (combinedResults.isEmpty()) {
                        item(key = "explore_empty") {
                            Surface(
                                shape = MixCardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad),
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "No matches for \"$activeQuery\"",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Try an artist name, album pressing, or mood.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else {
                        // Top Result Hero Card (Editorial Spotlight — prefers real Artist entity)
                        val leadTrack = combinedResults.first()
                        val rankedArtist = searchSession.primaryArtist
                        val topArtist = rankedArtist?.name?.takeIf { it.isNotBlank() } ?: leadTrack.artist
                        val topArtistAvatar = rankedArtist?.avatarUrl?.takeIf { it.isNotBlank() } ?: leadTrack.coverUrl
                        val topArtistSubtitle = rankedArtist?.subtitle?.takeIf { it.isNotBlank() && !it.equals("Artist", ignoreCase = true) }
                            ?: "${combinedResults.size} matching tracks · tap to open discography"
                        if (topArtist.isNotBlank()) {
                            item(key = "explore_top_artist") {
                                Surface(
                                    shape = MixCardShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad)
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                            MixCardShape,
                                        )
                                        .clip(MixCardShape)
                                        .clickable { onOpenArtist(topArtist) }
                                        .testTag("explore_top_artist_card"),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                                        MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.85f),
                                                    ),
                                                ),
                                            ),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .clip(ArtistAvatarShape)
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                    .border(
                                                        1.5.dp,
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                                        ArtistAvatarShape,
                                                    ),
                                            ) {
                                                if (topArtistAvatar.isNotBlank()) {
                                                    AsyncImage(
                                                        model = upgradeYouTubeArtworkUrl(topArtistAvatar),
                                                        contentDescription = topArtist,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                } else {
                                                    StitchTrackArtwork(
                                                        uri = leadTrack.uri,
                                                        contentDescription = topArtist,
                                                        maxDimPx = 336,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Text(
                                                    text = "TOP RESULT · ARTIST",
                                                    style = MonoSmStyle,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                                Text(
                                                    text = topArtist,
                                                    style = MaterialTheme.typography.titleLarge.copy(
                                                        fontFamily = EditorialDisplayFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = topArtistSubtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            IconButton(
                                                onClick = { onSelectTrack(leadTrack) },
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary)
                                                    .testTag("explore_top_play_btn"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.PlayArrow,
                                                    contentDescription = "Play top result",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Results section kicker + batch gesture hint
                        item(key = "explore_results_header") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "TRACKS · ${combinedResults.size}",
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "hold & slide to batch select",
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    )
                                }
                                app.dazzit.player.ui.components.DetailSortBar(
                                    selected = sortOption,
                                    ascending = sortAscending,
                                    onSelect = { opt ->
                                        sortOption = opt
                                        sortAscending = opt == app.dazzit.player.data.DetailSortOption.ALPHABET || opt == app.dazzit.player.data.DetailSortOption.RELEVANCE
                                    },
                                    onToggleOrder = { sortAscending = !sortAscending },
                                    modifier = Modifier.padding(horizontal = hPad),
                                )
                            }
                        }

                        items(combinedResults, key = { "res_${it.id}" }) { track ->
                            val isSelected = batchSelection.isSelected(track.id)
                            val isCurrent = uiState.activeTrack?.id == track.id
                            val rowBg = when {
                                isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
                                isCurrent -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                                else -> Color.Transparent
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = (hPad - 6.dp).coerceAtLeast(6.dp))
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(rowBg)
                                    .defaultMinSize(minHeight = 64.dp)
                                    .spotlightAnchorBounds(track.id)
                                    .combinedClickable(
                                        onClick = {
                                            if (batchSelection.isActive) {
                                                batchSelection.toggle(track.id)
                                            } else {
                                                onSelectTrack(track)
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
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                                        .border(
                                            0.5.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                            AlbumCoverShape,
                                        ),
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
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                        ),
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOf(track.artist, track.album)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (track.codec.isLossless()) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    ) {
                                        Text(
                                            text = track.codec.name,
                                            style = MonoSmStyle.copy(fontSize = 9.sp),
                                            color = if (track.codec.isLossless()) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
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
                        }
                    }
                }

                item(key = "explore_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }

            // Floating Batch Selection Command Bar
            BatchSelectionFloatingBar(
                selectedCount = batchSelection.count,
                totalCount = combinedResults.size,
                onSelectAll = { batchSelection.selectAll(combinedResults) },
                onClear = { batchSelection.clear() },
                onOpenBatchMenu = { batchSelection.isMenuOpen = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = hPad, vertical = 14.dp),
            )

            // Dedicated Batch Action Popup Menu (2x2 Grid)
            BatchActionPopupHost(
                selectionState = batchSelection,
                allTracks = combinedResults,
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

@Composable
private fun ExploreBrowseGrid(
    cards: List<ExploreBrowseCard>,
    onClickCard: (ExploreBrowseCard) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cards.chunked(2).forEach { rowCards ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowCards.forEach { card ->
                    Surface(
                        shape = MixCardShape,
                        color = Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 96.dp)
                            .border(
                                0.85.dp,
                                Color.White.copy(alpha = 0.14f),
                                MixCardShape,
                            )
                            .applePressScale(0.96f)
                            .clip(MixCardShape)
                            .clickable { onClickCard(card) }
                            .testTag("explore_card_${card.title.lowercase().replace(" ", "_")}"),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(card.tintStart, card.tintEnd),
                                    ),
                                ),
                        ) {
                            XmbSilkWaveBackdrop(
                                modifier = Modifier.matchParentSize(),
                                alpha = 0.14f,
                                phaseOffset = card.title.length * 0.4f,
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = card.kicker,
                                        style = MonoSmStyle,
                                        color = Color.White.copy(alpha = 0.72f),
                                    )
                                    if (card.isRadio) {
                                        Icon(
                                            imageVector = Icons.Outlined.Radio,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.88f),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = card.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = EditorialDisplayFontFamily,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = card.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
