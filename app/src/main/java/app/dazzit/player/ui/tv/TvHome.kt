package app.dazzit.player.ui.tv

import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.wheel.*

private const val HOME_COVERS = 4
internal val LocalTvOffline = staticCompositionLocalOf { false }

internal class TvHomeState {
    val albums = WheelPage(WheelKind.CATEGORY, "Library", LibraryCategory.ALBUMS, previewLimit = HOME_COVERS)
    val playlists = WheelPage(WheelKind.CATEGORY, "Playlists", LibraryCategory.PLAYLISTS, previewLimit = HOME_COVERS)
    var recent: WheelPage? = null
    val columns = mutableStateMapOf<String, Int>()
}

private val videoKey = Regex("[a-zA-Z0-9_-]{11}")

@Composable
internal fun TvCover(track: LibraryTrack, modifier: Modifier, pixels: Int) {
    val cover = if (LocalTvOffline.current) "" else track.coverUrl.ifBlank {
        track.videoId?.takeIf { videoKey.matches(it) }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }.orEmpty()
    }
    StitchTrackArtwork(track.uri, null, modifier.clip(ContinuousRoundedShape(HigRadius.control)),
        maxDimPx = pixels, coverUrl = cover)
}

@Composable
internal fun tvStartRows(ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost): List<WheelRow> {
    val state = host.state
    val web = remember { runCatching { WebView.getCurrentWebViewPackage() != null }.getOrDefault(false) }
    return buildList {
        if (!ui.localOnly) add(tvRow("Search online") {
            host.typeText(WheelText(state.searchQuery, set = { query ->
                if (query.isNotBlank()) {
                    state.searchQuery = query
                    vm.submitExploreQuery(query)
                    state.open(TvScreen.ONLINE)
                }
            }))
        })
        add(tvRow("Pair a phone") { state.open(TvScreen.DEVICES) })
        if (!ui.localOnly && web && !vm.musicLogin.isSignedIn) {
            add(tvRow("Sign in") { state.open(TvScreen.MUSIC_LOGIN) })
        }
        add(tvRow("Add music") { state.open(TvScreen.SOURCES) })
    }
}

private class Shelf(val name: String, val choices: List<WheelRow>, val covers: Boolean = false)

@Composable
internal fun TvHome(ui: DazzitUiState, vm: DazzitViewModel, page: WheelPage, host: WheelHost, home: TvHomeState) {
    val links = tvHomeRows(host.state, host.typeText).associateBy { it.title }
    val start = tvStartRows(ui, vm, host)
    val playing = ui.activeTrack
    val recent = recentRows(home, ui, vm, host)
    val playlists = wheelRows(home.playlists, ui, vm, host)
    val albums = wheelRows(home.albums, ui, vm, host)
    TvHomeLayout(page, home, links, start, playing, ui.isPlaying, recent, playlists, albums)
}

@Composable
internal fun TvHomeLayout(
    page: WheelPage, home: TvHomeState, links: Map<String, WheelRow>, start: List<WheelRow>,
    playing: LibraryTrack?, isPlaying: Boolean, recent: List<WheelRow>?,
    playlists: List<WheelRow>?, albums: List<WheelRow>?,
) {
    val shelves = buildList {
        fun covers(name: String, rows: List<WheelRow>?) {
            val cards = rows.orEmpty().asSequence().filter { it.track != null }.take(HOME_COVERS).toList()
            if (cards.isNotEmpty()) add(Shelf(name, cards + tvRow("See all", open = links.getValue(name).open), true))
        }
        add(Shelf("Home", listOf(if (playing == null) start.first() else links.getValue("Now Playing"))))
        if (playing == null && start.size > 1) add(Shelf("Start", start.drop(1)))
        add(Shelf("Browse", listOf("Library", "Search", "Playlists", "Settings").map(links::getValue)))
        covers("Recently played", recent)
        covers("Playlists", playlists)
        covers("Library", albums)
        val more = buildList {
            if (playing == null) add(links.getValue("Now Playing"))
            if (recent.isNullOrEmpty()) add(links.getValue("Recently played"))
            add(links.getValue("Recap"))
        }
        add(Shelf("Listening", more))
    }
    // One remote target per shelf keeps the vertical position stable as artwork arrives.
    fun column(shelf: Shelf) = (home.columns[shelf.name] ?: 0).coerceIn(shelf.choices.indices)
    val rows = shelves.map { shelf ->
        val card = shelf.choices[column(shelf)]
        WheelRow(shelf.name, card.title, menu = card.menu, open = card.open)
    }
    TvList(page, rows, horizontal = { row, right, _ ->
        val shelf = shelves.first { it.name == row.key }
        home.columns[row.key] = (column(shelf) + if (right) 1 else -1).coerceIn(shelf.choices.indices)
    }, itemContent = { at, active ->
        val shelf = shelves[at]
        val inset = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
        if (at == 0) {
            val row = shelf.choices.first()
            TvStartPanel(row, inset.height(152.dp).tvFocus(row, active), playing, isPlaying)
        } else Column(inset, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shelf.covers) TvHeading(shelf.name)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                shelf.choices.forEachIndexed { i, card ->
                    val selected = active && column(shelf) == i
                    Column(
                        Modifier.weight(1f).tvFocus(card, selected)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f),
                                ContinuousRoundedShape(HigRadius.group)).padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (shelf.name == "Start") {
                            Icon(startIcon(card.title), null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        if (shelf.covers) Box(Modifier.sizeIn(maxWidth = 152.dp, maxHeight = 152.dp)
                            .fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                            if (card.track != null) TvCover(card.track, Modifier.fillMaxSize(), 288)
                            else Icon(Icons.Outlined.GridView, null, Modifier.size(56.dp))
                            if (selected && card.menu != null) Text("Hold OK",
                                Modifier.align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 8.dp), style = HigType.headline)
                        }
                        Box(Modifier.heightIn(min = if (shelf.covers) 28.dp else 44.dp), contentAlignment = Alignment.Center) {
                            Text(tvLabel(card.title), style = if (shelf.covers) HigType.title3 else HigType.title2,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }) {}
}

private fun startIcon(title: String) = when (title) {
    "Search online" -> Icons.Outlined.Search
    "Pair a phone" -> Icons.Outlined.Devices
    "Sign in" -> Icons.Outlined.AccountCircle
    else -> Icons.Outlined.LibraryMusic
}

@Composable
internal fun TvStartPanel(
    row: WheelRow, modifier: Modifier, track: LibraryTrack? = null, playing: Boolean = false,
    heading: String = "Home",
) {
    val colors = MaterialTheme.colorScheme
    val wash = Brush.horizontalGradient(listOf(colors.primary.copy(alpha = .22f), colors.surfaceContainerHigh))
    Row(modifier.background(wash, ContinuousRoundedShape(HigRadius.group)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        if (track != null) TvCover(track, Modifier.size(128.dp), 256)
        else Icon(startIcon(row.title), null, Modifier.size(96.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (track == null) heading else if (playing) "Now Playing" else "Paused",
                style = HigType.title3, color = colors.primary)
            Text(tvLabel(track?.title ?: row.title), style = HigType.largeTitle,
                maxLines = if (track == null) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (track != null) Text(tvLabel(track.artist), style = HigType.title2,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
