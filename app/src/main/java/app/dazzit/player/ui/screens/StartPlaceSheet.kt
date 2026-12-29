package app.dazzit.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.dazzit.player.data.StartPlace
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigSelectRow
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.localOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lists that hold songs directly. The others hold playlists, folders, albums or artists to choose from. */
private val plainLists = setOf(LibraryCategory.SONGS, LibraryCategory.SAVED, LibraryCategory.LIKED)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StartPlaceSheet(uiState: DazzitUiState, onPick: (StartPlace) -> Unit, onDismiss: () -> Unit) {
    val colors = rememberHigColors()
    var category by remember { mutableStateOf<LibraryCategory?>(null) }
    var query by remember { mutableStateOf("") }
    val chosen = uiState.settings.startPlace
    val items by produceState(emptyList<LibraryBrowserItem>(), category, query) {
        val open = category
        value = if (open == null) emptyList() else withContext(Dispatchers.Default) { places(uiState, open, query) }
    }
    fun pick(place: StartPlace) {
        onPick(place)
        onDismiss()
    }

    HigSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        BackHandler(enabled = category != null) { category = null }
        val open = category
        LazyColumn(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().testTag("start_place_sheet"),
            contentPadding = PaddingValues(vertical = HigSpacing.x2),
        ) {
            item(key = "title") {
                Column(Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (open == null) "Open the app to" else open.label,
                            style = HigType.title2, color = colors.label, modifier = Modifier.weight(1f),
                        )
                        if (open != null) HigButton("Back", { category = null }, style = HigButtonStyle.Plain)
                    }
                    if (open != null) OutlinedTextField(
                        value = query, onValueChange = { query = it }, label = { Text("Search") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("start_place_search"),
                    )
                }
            }
            if (open == null) {
                items(LibraryCategory.entries, key = { it.name }) { option ->
                    HigListRow(
                        option.label,
                        showChevron = option !in plainLists,
                        onClick = {
                            query = ""
                            if (option in plainLists) pick(StartPlace(option.name, title = option.label)) else category = option
                        },
                        modifier = Modifier.testTag("start_place_${option.name.lowercase()}"),
                    )
                }
            } else {
                if (query.isBlank()) item(key = "all") {
                    HigSelectRow(
                        "All ${open.label.lowercase()}", selected = chosen?.category == open.name && chosen.itemId == null,
                        onClick = { pick(StartPlace(open.name, title = open.label)) },
                        modifier = Modifier.testTag("start_place_all"),
                    )
                }
                items(items, key = { it.id }) { item ->
                    HigSelectRow(
                        item.title, selected = chosen?.itemId == item.id, subtitle = item.subtitle,
                        onClick = { pick(StartPlace(open.name, item.id, item.title)) },
                    )
                }
            }
        }
    }
}

/** The same names and ids the Library screen uses, so the choice can be found again. */
private fun places(uiState: DazzitUiState, category: LibraryCategory, query: String): List<LibraryBrowserItem> =
    buildCategoryItems(
        queue = uiState.queue,
        category = category,
        sortDescending = false,
        customPlaylists = uiState.customPlaylists,
        query = query,
        savedTracks = uiState.savedTracks,
        spotifyPlaylists = if (uiState.localOnly) emptyList() else uiState.spotifyPlaylists,
        youtubeMusicPlaylists = if (uiState.localOnly) emptyList() else uiState.youtubeMusicPlaylists,
        linkedTracks = uiState.linkedTracks,
    ).second.filter { it.tracks.isNotEmpty() || it.customPlaylistId != null }.distinctBy { it.id }
