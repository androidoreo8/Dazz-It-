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

/** TV-only destinations use ROOT pages. The wheel owns all library pages and commands. */
internal enum class TvScreen(val title: String) {
    LIBRARY("Library"), PLAYER("Now Playing"), SETTINGS("Settings"),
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
            typeText = {}, wheelControls = false,
        )
    }
    LaunchedEffect(sessionOpen) { if (sessionOpen > 0) state.showPlayer() }
    val settings = ui.settings
    DazzitTheme(
        darkTheme = settings.darkTheme, xmbColorTheme = settings.xmbColorTheme,
        customAccent = settings.customAccent,
        motionConfig = DazzitMotionConfig(settings.animationsEnabled, settings.animationSpeed),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Box(Modifier.padding(horizontal = maxWidth * .05f, vertical = maxHeight * .05f)) {
                TvNavigation(state) { page ->
                    val rows = if (page.kind != WheelKind.ROOT) wheelRows(page, ui, vm, host)
                    else when (page.arg) {
                        TvScreen.LIBRARY.name -> listOf(
                            LibraryCategory.SONGS, LibraryCategory.ALBUMS, LibraryCategory.ARTISTS,
                            LibraryCategory.PLAYLISTS, LibraryCategory.FOLDERS, LibraryCategory.LIKED,
                            LibraryCategory.SAVED,
                        ).map { category ->
                            tvRow(category.label) { state.push(WheelPage(WheelKind.CATEGORY, category.label, category)) }
                        }
                        TvScreen.PLAYER.name -> listOf(
                            tvRow(if (ui.isPlaying) "Pause" else "Play") { vm.togglePlayPause(true) },
                            tvRow("Queue") { state.push(WheelPage(WheelKind.QUEUE, "Queue")) },
                        )
                        TvScreen.SETTINGS.name -> listOf(tvRow("Equalizer") { vm.toggleEqEnabled(!ui.eqEnabled) })
                        else -> listOf(state.link(TvScreen.PLAYER), state.link(TvScreen.LIBRARY), state.link(TvScreen.SETTINGS))
                    }
                    val options = rows?.takeIf { it.isNotEmpty() }
                        ?: listOf(tvRow(if (rows == null) "Loading" else "Back") { state.pop() })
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

@Composable
internal fun TvHeading(title: String) {
    Text(title, style = HigType.title2, color = MaterialTheme.colorScheme.onBackground,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}
