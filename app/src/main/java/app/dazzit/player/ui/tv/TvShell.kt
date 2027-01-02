package app.dazzit.player.ui.tv

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.AlbumDetailRoute
import app.dazzit.player.ArtistDetailRoute
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.allowsPlayback
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.buildAllTracksLookup
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.ProvidePlayerSurroundings
import app.dazzit.player.ui.components.rememberWeakChip
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import app.dazzit.player.ui.wheel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** TV-only destinations use ROOT pages. The wheel owns all library pages and commands. */
internal enum class TvScreen(val title: String) {
    LIBRARY("Library"), PLAYER("Now Playing"), PLAYER_STYLE("Player style"), SETTINGS("Settings"),
    RECAP("Recap"), RECENT("Recently played"),
    THEME("Theme"), SOURCES("Sources"), SOUND("Sound"), OUTPUT("Output"), UPDATES("Updates"),
    MUSIC_LOGIN("Music sign-in"), PLAYLIST_LOGIN("Playlist sign-in"),
    DEVICES("My devices"), WIDDIT("Widdit"),
    ONLINE("Search online"),
}

internal fun WheelShellState.open(screen: TvScreen) =
    push(WheelPage(WheelKind.ROOT, screen.title, arg = screen.name))

internal fun WheelShellState.showPlayer() {
    if (stack.last().kind == WheelKind.QUEUE) pop()
    if (stack.last().kind != WheelKind.ROOT || stack.last().arg != TvScreen.PLAYER.name) open(TvScreen.PLAYER)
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
                        LibraryCategory.ALBUMS, route.albumTitle, albumArtist = route.artistName))
                    is ArtistDetailRoute -> state.push(WheelPage(WheelKind.GROUP, route.artistName,
                        LibraryCategory.ARTISTS, route.artistName))
                }
            },
            openOutput = {}, openApps = null, switchMode = {}, leave = {},
            typeText = { field = it }, wheelControls = false,
        )
    }
    LaunchedEffect(sessionOpen) {
        if (sessionOpen != 0) {
            field = null
            if (sessionOpen < 0) state.toRoot() else state.showPlayer()
            state.stack.last().apply { index = 0; key = null }
        }
    }
    val settings = ui.settings
    val context = LocalContext.current
    val weakChip = rememberWeakChip()
    val lowPower = remember(context, weakChip) {
        weakChip || Build.SUPPORTED_64_BIT_ABIS.isEmpty() ||
            context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    val preferences = remember(context) { context.getSharedPreferences("tv_display", Context.MODE_PRIVATE) }
    var simple by remember { mutableStateOf(preferences.getBoolean("simple", lowPower)) }
    val deep = simple || settings.deepPerformanceMode || LocalDeepPerformanceMode.current
    CompositionLocalProvider(LocalDeepPerformanceMode provides deep, LocalTvOffline provides ui.localOnly) {
        TvContent(ui, vm, state, host, field, { field = it }) { enabled ->
            simple = enabled
            preferences.edit().putBoolean("simple", enabled).apply()
            if (!enabled && settings.deepPerformanceMode) vm.setDeepPerformanceMode(false)
        }
    }
}

@Composable
private fun TvContent(
    ui: DazzitUiState, vm: DazzitViewModel, state: WheelShellState, host: WheelHost,
    field: WheelText?, edit: (WheelText?) -> Unit, performance: (Boolean) -> Unit,
) {
    val settings = ui.settings
    DazzitTheme(
        darkTheme = settings.darkTheme, xmbColorTheme = settings.xmbColorTheme,
        customAccent = settings.customAccent,
        motionConfig = DazzitMotionConfig(settings.animationsEnabled, settings.animationSpeed),
        onUiSoundTick = vm::playUiNavigationTick,
        onPlayerUiSfx = vm::playPlayerUiSfx,
    ) {
        val deep = LocalDeepPerformanceMode.current
        val offline = LocalTvOffline.current
        // Never accept native DSD implicitly on an unattended TV.
        LaunchedEffect(ui.nativePrompt) { if (ui.nativePrompt) vm.confirmNative(false) }
        val home = remember(ui.localOnly) { TvHomeState() }
        ProvidePlayerSurroundings(ui, vm) {
            CompositionLocalProvider(LocalDeepPerformanceMode provides deep, LocalTvOffline provides offline) {
                TvSafeArea {
                    ProvideDazzitAdaptive {
                        if (field != null) {
                            val title = if (state.stack.last().arg == TvScreen.WIDDIT.name) "Room code" else "Search"
                            TvKeyboard(field, title) { edit(null) }
                        } else TvNavigation(state) { page ->
                            if (page.kind == WheelKind.ROOT) {
                                when (page.arg) {
                                    "" -> return@TvNavigation TvHome(ui, vm, page, host, home)
                                    TvScreen.PLAYER.name -> return@TvNavigation TvPlayer(ui, vm, page, host)
                                    TvScreen.PLAYER_STYLE.name -> return@TvNavigation TvPlayerPicker(ui, vm, page, state)
                                    TvScreen.DEVICES.name -> return@TvNavigation TvDevices(vm, page, state)
                                    TvScreen.WIDDIT.name -> return@TvNavigation TvWiddit(vm, page, state, edit)
                                    TvScreen.MUSIC_LOGIN.name, TvScreen.PLAYLIST_LOGIN.name ->
                                        return@TvNavigation TvSignIn(page, state, vm)
                                }
                            }
                            val rows = if (page.kind != WheelKind.ROOT) browserRows(page, ui, vm, host)
                            else when (page.arg) {
                                TvScreen.LIBRARY.name -> listOf(
                                    LibraryCategory.SONGS, LibraryCategory.ALBUMS, LibraryCategory.ARTISTS,
                                    LibraryCategory.PLAYLISTS, LibraryCategory.FOLDERS, LibraryCategory.LIKED,
                                    LibraryCategory.SAVED,
                                ).map { category ->
                                    val name = if (category == LibraryCategory.SONGS) "Songs" else category.label
                                    tvRow(name) { state.push(WheelPage(WheelKind.CATEGORY, name, category)) }
                                }
                                TvScreen.RECAP.name -> recapRows(ui, state)
                                TvScreen.RECENT.name -> recentRows(home, ui, vm, host)
                                TvScreen.ONLINE.name -> onlineRows(ui, vm, host)
                                else -> tvSettingsRows(page, state, ui, vm, performance)
                            }
                            if (rows == null) {
                                // A temporary loading row must not replace the saved selection on Back.
                                val loading = remember { WheelPage(WheelKind.ROOT, page.title) }
                                TvList(loading, listOf(tvRow("Back", "Loading") { state.pop() })) { TvHeading(page.title) }
                                return@TvNavigation
                            }
                            val options = rows.ifEmpty {
                                buildList {
                                    if (page.kind == WheelKind.CATEGORY && ui.queue.isEmpty()) add(state.link(TvScreen.SOURCES))
                                    add(tvRow("Back", "Nothing here yet") { state.pop() })
                                }
                            }
                            TvList(page, options, horizontal = { row, right, _ ->
                                if (page.arg == TvScreen.SOUND.name) {
                                    val step = if (right) 1f else -1f
                                    val current = vm.uiState.value.settings
                                    when (row.key) {
                                        "Bass" -> vm.setBassDb(current.bassDb + step)
                                        "Treble" -> vm.setTrebleDb(current.trebleDb + step)
                                    }
                                }
                            }) { row ->
                                val track = row.track ?: ui.activeTrack
                                Column(Modifier.fillMaxWidth(.4f).fillMaxHeight(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.CenterVertically)) {
                                    TvHeading(page.title)
                                    if (track != null) {
                                        TvCover(track, Modifier.size(248.dp), 512)
                                        TvHeading(track.title)
                                    } else if (row.icon != null) {
                                        androidx.compose.material3.Icon(row.icon, null, Modifier.size(96.dp),
                                            tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun browserRows(
    page: WheelPage, ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost,
): List<WheelRow>? {
    val rows = wheelRows(page, ui, vm, host) ?: return null
    if (page.kind != WheelKind.SEARCH || ui.localOnly) return rows
    val query = host.state.searchQuery.trim()
    if (query.isEmpty()) return rows
    return remember(rows, query) {
        rows.toMutableList().apply {
            add(1, tvRow(TvScreen.ONLINE.title) {
                vm.submitExploreQuery(query)
                host.state.open(TvScreen.ONLINE)
            })
        }
    }
}

@Composable
private fun onlineRows(ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost): List<WheelRow>? {
    val search by vm.exploreSearchState.collectAsStateWithLifecycle()
    if (search.isSearching) return null
    if (ui.localOnly || search.remoteResults.isEmpty()) return emptyList()
    val group = remember(search.remoteResults) {
        WheelPage(WheelKind.GROUP, TvScreen.ONLINE.title, tracks = search.remoteResults)
    }
    return wheelRows(group, ui, vm, host)
}

@Composable
internal fun TvSafeArea(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.padding(horizontal = maxWidth * .05f, vertical = maxHeight * .05f)) { content() }
    }
}

internal fun tvHomeRows(state: WheelShellState, edit: (WheelText) -> Unit) = listOf(
    state.link(TvScreen.PLAYER), state.link(TvScreen.LIBRARY),
    tvRow("Search") {
        edit(WheelText(state.searchQuery, set = { query ->
            if (query.isNotBlank()) {
                state.searchQuery = query
                state.push(WheelPage(WheelKind.SEARCH, "Search"))
            }
        }))
    },
    state.link(TvScreen.RECAP), state.link(TvScreen.RECENT),
    tvRow("Playlists") {
        state.push(WheelPage(WheelKind.CATEGORY, "Playlists", LibraryCategory.PLAYLISTS))
    },
    state.link(TvScreen.SETTINGS),
)

internal fun tvCount(count: Int, singular: String) =
    "$count ${if (count == 1) singular else "${singular}s"}"

private fun recapRows(ui: DazzitUiState, state: WheelShellState) = with(ui.dazzWazzItSummary) {
    buildList {
        add(tvRow(formattedDuration, "${tvCount(totalPlays, "play")}, ${tvCount(activeDaysCount, "day")}") { state.pop() })
        add(tvRow(tvCount(uniqueTracksCount, "song"), tvCount(uniqueArtistsCount, "artist")) { state.pop() })
        topArtists.take(5).forEach { artist ->
            add(tvRow(artist.artist, tvCount(artist.plays, "play")) {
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

internal fun tvRecentTracks(ui: DazzitUiState): List<LibraryTrack> {
    val log = ui.listeningStatsData.playLog
    if (log.isEmpty()) return emptyList()
    val tracks = buildAllTracksLookup(ui)
    val session = buildMap<String, LibraryTrack> {
        ui.activeTrack?.takeIf { ui.allowsPlayback(it) }?.let { putIfAbsent(it.id, it) }
        for (track in ui.upNextQueue) if (ui.allowsPlayback(track)) putIfAbsent(track.id, track)
        if (!ui.localOnly) for (track in ui.playOrder) if (ui.allowsPlayback(track)) putIfAbsent(track.id, track)
    }
    return log.sortedByDescending { it.startedAtMs }.asSequence().distinctBy { it.id }
        .mapNotNull { tracks[it.id] ?: session[it.id] }.take(50).toList()
}

@Composable
internal fun recentRows(home: TvHomeState, ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost): List<WheelRow>? {
    val log = ui.listeningStatsData.playLog
    if (log.isEmpty()) return emptyList()
    // Keep a bounded snapshot so Back can restore this shelf before the next lookup finishes.
    val group by produceState(
        home.recent, log, ui.queue, ui.savedTracks, ui.linkedTracks, ui.youtubeLikedTracks,
        ui.spotifyPlaylists, ui.activeTrack, ui.upNextQueue, ui.playOrder, ui.localOnly,
    ) {
        value = withContext(Dispatchers.Default) {
            WheelPage(WheelKind.GROUP, TvScreen.RECENT.title, tracks = tvRecentTracks(ui))
        }
        home.recent = value
    }
    val ready = group ?: return null
    return if (ready.tracks.isEmpty()) emptyList() else wheelRows(ready, ui, vm, host)
}

@Composable
internal fun TvHeading(title: String) {
    Text(tvLabel(title), style = HigType.title2, color = MaterialTheme.colorScheme.onBackground,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}
