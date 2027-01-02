package app.dazzit.player.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.AlbumDetailRoute
import app.dazzit.player.ArtistDetailRoute
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.wheel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** TV-only destinations use ROOT pages. The wheel owns all library pages and commands. */
internal enum class TvScreen(val title: String) {
    LIBRARY("Library"), PLAYER("Now Playing"), SETTINGS("Settings"),
    RECAP("Dazz Wazzit!"), RECENT("Recently played"),
}

internal fun WheelShellState.open(screen: TvScreen) =
    push(WheelPage(WheelKind.ROOT, screen.title, arg = screen.name))

internal fun WheelShellState.showPlayer() {
    if (stack.last().kind == WheelKind.QUEUE) pop()
    if (stack.last().arg != TvScreen.PLAYER.name) open(TvScreen.PLAYER)
}

internal fun tvRow(title: String, detail: String = "", open: () -> Unit) =
    WheelRow(title, title, detail, open = open)

internal fun WheelShellState.link(screen: TvScreen) = tvRow(screen.title) { open(screen) }

@Composable
internal fun TvShell(ui: DazzitUiState, vm: DazzitViewModel, sessionOpen: Int) {
    val state = remember { WheelShellState() }
    var field by remember { mutableStateOf<WheelText?>(null) }
    val host = remember(state) {
        WheelHost(
            state = state,
            openPlayer = { state.showPlayer() },
            openSettings = { state.open(TvScreen.SETTINGS) },
            navigate = { route ->
                when (route) {
                    is AlbumDetailRoute -> state.push(WheelPage(WheelKind.GROUP, route.albumTitle,
                        LibraryCategory.ALBUMS, route.albumTitle))
                    is ArtistDetailRoute -> state.push(WheelPage(WheelKind.GROUP, route.artistName,
                        LibraryCategory.ARTISTS, route.artistName))
                }
            },
            openOutput = {}, openApps = null, switchMode = {}, leave = {},
            typeText = { field = it }, wheelControls = false,
        )
    }
    LaunchedEffect(sessionOpen) {
        if (sessionOpen > 0) {
            field = null
            state.showPlayer()
        }
    }
    val settings = ui.settings
    DazzitTheme(
        darkTheme = settings.darkTheme, xmbColorTheme = settings.xmbColorTheme,
        customAccent = settings.customAccent,
        motionConfig = DazzitMotionConfig(settings.animationsEnabled, settings.animationSpeed),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Box(Modifier.padding(horizontal = maxWidth * .05f, vertical = maxHeight * .05f)) {
                val input = field
                if (input != null) TvKeyboard(input) { field = null }
                else TvNavigation(state) { page ->
                    if (page.kind == WheelKind.ROOT && page.arg == TvScreen.PLAYER.name) {
                        TvPlayer(ui, vm, page, state)
                        return@TvNavigation
                    }
                    val rows = if (page.kind != WheelKind.ROOT) wheelRows(page, ui, vm, host)
                    else when (page.arg) {
                        TvScreen.LIBRARY.name -> listOf(
                            LibraryCategory.SONGS, LibraryCategory.ALBUMS, LibraryCategory.ARTISTS,
                            LibraryCategory.PLAYLISTS, LibraryCategory.FOLDERS, LibraryCategory.LIKED,
                            LibraryCategory.SAVED,
                        ).map { category ->
                            val name = if (category == LibraryCategory.SONGS) "Songs" else category.label
                            tvRow(name) { state.push(WheelPage(WheelKind.CATEGORY, name, category)) }
                        }
                        TvScreen.SETTINGS.name -> listOf(tvRow("Equalizer") { vm.toggleEqEnabled(!ui.eqEnabled) })
                        TvScreen.RECAP.name -> recapRows(ui, state)
                        TvScreen.RECENT.name -> recentRows(page, ui, vm, host)
                        else -> listOf(
                            state.link(TvScreen.PLAYER), state.link(TvScreen.LIBRARY),
                            tvRow("Search") {
                                state.push(WheelPage(WheelKind.SEARCH, "Search"))
                                field = WheelText(state.searchQuery, set = { state.searchQuery = it })
                            },
                            state.link(TvScreen.RECAP), state.link(TvScreen.RECENT),
                            tvRow("Playlists") {
                                state.push(WheelPage(WheelKind.CATEGORY, "Playlists", LibraryCategory.PLAYLISTS))
                            },
                            state.link(TvScreen.SETTINGS),
                        )
                    }
                    val options = rows?.takeIf { it.isNotEmpty() }
                        ?: listOf(tvRow("Back", if (rows == null) "Loading" else "Nothing here yet") { state.pop() })
                    TvList(page, options) { row ->
                        val track = row.track ?: ui.activeTrack
                        Column(Modifier.fillMaxWidth(.4f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvHeading(page.title)
                            if (track != null) {
                                StitchTrackArtwork(track.uri, null, Modifier.size(248.dp),
                                    maxDimPx = 512, coverUrl = track.coverUrl)
                                TvHeading(track.title)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun recapRows(ui: DazzitUiState, state: WheelShellState) = with(ui.dazzWazzItSummary) {
    buildList {
        add(tvRow(formattedDuration, "$totalPlays plays, $activeDaysCount days") { state.pop() })
        add(tvRow("$uniqueTracksCount songs", "$uniqueArtistsCount artists") { state.pop() })
        topArtists.take(5).forEach { artist ->
            add(tvRow(artist.artist, "${artist.plays} plays") {
                state.push(WheelPage(WheelKind.GROUP, artist.artist, LibraryCategory.ARTISTS, artist.artist))
            })
        }
        topTracks.take(5).forEach { song ->
            add(tvRow(song.title, song.artist) {
                state.searchQuery = song.title
                state.push(WheelPage(WheelKind.SEARCH, "Search"))
            })
        }
    }
}

@Composable
private fun recentRows(page: WheelPage, ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost): List<WheelRow>? {
    val log = ui.listeningStatsData.playLog
    val group by produceState<WheelPage?>(null, log, ui.queue, ui.savedTracks, ui.linkedTracks) {
        value = withContext(Dispatchers.Default) {
            val tracks = (ui.linkedTracks.asSequence() + ui.savedTracks + ui.queue).associateBy { it.id }
            val recent = log.sortedByDescending { it.startedAtMs }.distinctBy { it.id }
                .mapNotNull { tracks[it.id] }.take(50)
            WheelPage(WheelKind.GROUP, page.title, tracks = recent)
        }
    }
    val ready = group ?: return null
    return if (ready.tracks.isEmpty()) emptyList() else wheelRows(ready, ui, vm, host)
}

@Composable
internal fun TvHeading(title: String) {
    Text(title, style = HigType.title2, color = MaterialTheme.colorScheme.onBackground,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}
