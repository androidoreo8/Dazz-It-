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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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

private data class ExploreBrowseCard(
    val title: String,
    val query: String,
    val isRadio: Boolean = false,
)

private val ExploreMoodCards = listOf(
    ExploreBrowseCard("Late Night", "late night chill ambient"),
    ExploreBrowseCard("Focus Flow", "deep focus instrumental"),
    ExploreBrowseCard("High Energy", "high energy electronic"),
    ExploreBrowseCard("Deep Cuts", "underground indie vinyl"),
)

private val ExploreEraAndRadioCards = listOf(
    ExploreBrowseCard("90s Analog", "1990s album cuts"),
    ExploreBrowseCard("City Pop", "city pop 80s japan"),
    ExploreBrowseCard("Crate Radio", "jazz funk soul radio", isRadio = true),
    ExploreBrowseCard("Midnight Dub", "dub techno midnight radio", isRadio = true),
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

    var draft by remember(initialQuery) { mutableStateOf(initialQuery) }
    var activeQuery by remember(initialQuery) { mutableStateOf(initialQuery.trim()) }
    var remoteResults by remember { mutableStateOf<List<LibraryTrack>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var spotlightTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }

    fun submitQuery(raw: String) {
        val clean = raw.trim()
        draft = clean
        activeQuery = clean
        keyboard?.hide()
        if (clean.isNotBlank()) {
            onRecordRecentSearch(clean)
        }
    }

    LaunchedEffect(activeQuery) {
        if (activeQuery.isBlank()) {
            remoteResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        remoteResults = runCatching {
            withContext(Dispatchers.IO) { catalogue(activeQuery, vm.musicLogin.session) }
        }.getOrDefault(emptyList())
        isSearching = false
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

    val combinedResults = remember(remoteResults, localMatches) {
        (remoteResults + localMatches).distinctBy { it.videoId ?: it.id }
    }

    val autocompleteSuggestions = remember(draft, uiState.queue) {
        val q = draft.trim()
        if (q.length < 2) {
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
                .testTag("explore_search_screen"),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "explore_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = hPad, vertical = 10.dp),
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
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            singleLine = true,
                            shape = MetaPillShape,
                            placeholder = { Text("Artists, albums, moods") },
                            leadingIcon = {
                                Icon(Icons.Outlined.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                if (draft.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            draft = ""
                                            activeQuery = ""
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
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                            modifier = Modifier
                                .weight(1f)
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
                                        .clip(MetaPillShape)
                                        .clickable { submitQuery(suggestion) },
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
                                    Text(
                                        text = "Recent",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = EditorialDisplayFontFamily,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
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
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .clip(MetaPillShape)
                                                .clickable { submitQuery(q) },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.History,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

                    // Moods & Genres Browse Cards
                    item(key = "explore_moods_grid") {
                        Column(
                            modifier = Modifier.padding(horizontal = hPad),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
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
                                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                QuestLoadingIndicator(modifier = Modifier.size(32.dp))
                            }
                        }
                    } else if (combinedResults.isEmpty()) {
                        item(key = "explore_empty") {
                            Text(
                                text = "No matches",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = hPad),
                            )
                        }
                    } else {
                        // Top matching artist pill
                        val topArtist = combinedResults.first().artist
                        if (topArtist.isNotBlank()) {
                            item(key = "explore_top_artist") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad)
                                        .clip(MixCardShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                        .clickable { onOpenArtist(topArtist) }
                                        .padding(12.dp)
                                        .testTag("explore_top_artist_card"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(ArtistAvatarShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    ) {
                                        val artUrl = combinedResults.first().coverUrl
                                        if (artUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = upgradeYouTubeArtworkUrl(artUrl),
                                                contentDescription = topArtist,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            StitchTrackArtwork(
                                                uri = combinedResults.first().uri,
                                                contentDescription = topArtist,
                                                maxDimPx = 0,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = topArtist,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "Artist",
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }

                        items(combinedResults, key = { "res_${it.id}" }) { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 60.dp)
                                    .combinedClickable(
                                        onClick = { onSelectTrack(track) },
                                        onLongClick = { openSpotlight(track) },
                                    )
                                    .padding(horizontal = hPad, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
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
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "explore_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }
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
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 76.dp)
                            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), MixCardShape)
                            .applePressScale(0.96f)
                            .clip(MixCardShape)
                            .clickable { onClickCard(card) }
                            .testTag("explore_card_${card.title.lowercase().replace(" ", "_")}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = card.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                modifier = Modifier.weight(1f),
                            )
                            if (card.isRadio) {
                                Icon(
                                    imageVector = Icons.Outlined.Radio,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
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
