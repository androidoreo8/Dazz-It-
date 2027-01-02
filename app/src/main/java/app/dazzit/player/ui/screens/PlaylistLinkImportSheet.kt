package app.dazzit.player.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LinkImportResult
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSelectRow
import app.dazzit.player.ui.hig.HigSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistLinkImportSheet(
    vm: DazzitViewModel,
    playlists: List<CustomPlaylist>,
    onDismiss: () -> Unit,
) {
    val state by vm.linkImport.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var link by rememberSaveable { mutableStateOf("") }
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    val close = {
        vm.linkImport.reset()
        onDismiss()
    }

    HigSheet(onDismissRequest = close) {
        val result = state.result
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .testTag("playlist_link_sheet"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Text("Import from link", style = MaterialTheme.typography.headlineSmall)
            }
            if (result != null) {
                importSummaryItems(context, result, onDone = close)
            } else {
                item(key = "input") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = link,
                            onValueChange = { link = it },
                            enabled = !state.busy,
                            singleLine = true,
                            label = { Text("Playlist link") },
                            trailingIcon = {
                                IconButton(onClick = { pasteText(context)?.let { link = it } }, enabled = !state.busy) {
                                    Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("playlist_link_input"),
                        )
                        Text(
                            "Spotify, Deezer and YouTube Music links work.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "new_playlist") {
                    HigSelectRow(
                        title = "New playlist",
                        selected = playlists.none { it.id == targetId },
                        onClick = { if (!state.busy) targetId = null },
                    )
                }
                items(playlists, key = { it.id }) { playlist ->
                    HigSelectRow(
                        title = playlist.name,
                        selected = playlist.id == targetId,
                        onClick = { if (!state.busy) targetId = playlist.id },
                    )
                }
                item(key = "footer") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        state.error?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            HigButton(
                                text = "Cancel",
                                onClick = close,
                                style = HigButtonStyle.Gray,
                                modifier = Modifier.weight(1f),
                            )
                            HigButton(
                                text = if (state.busy) "Importing…" else "Import",
                                enabled = !state.busy && link.isNotBlank(),
                                onClick = {
                                    vm.linkImport.start(link, targetId?.takeIf { id -> playlists.any { it.id == id } })
                                },
                                style = HigButtonStyle.Filled,
                                modifier = Modifier.weight(1f).testTag("playlist_link_import"),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.importSummaryItems(context: Context, result: LinkImportResult, onDone: () -> Unit) {
    item(key = "summary") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(result.playlistName, style = MaterialTheme.typography.titleMedium)
            Text("${result.matched} of ${result.total} found in your library.")
            Text("${result.added} added, ${result.total - result.added} repeated or already in playlist")
            if (result.truncated) Text("Long playlist: only the first part was read.")
        }
    }
    if (result.misses.isNotEmpty()) {
        item(key = "misses_label") {
            Text(
                "Not in your library:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "misses_list") {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    result.misses.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item(key = "copy_misses") {
            HigButton(
                text = "Copy list",
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Playlist tracks", result.misses.joinToString("\n")))
                },
                style = HigButtonStyle.Gray,
                modifier = Modifier.fillMaxWidth().testTag("playlist_link_copy_misses"),
            )
        }
    }
    item(key = "done") {
        HigButton(text = "Done", onClick = onDone, style = HigButtonStyle.Filled, modifier = Modifier.fillMaxWidth())
    }
}

private fun pasteText(context: Context): String? = context.getSystemService(ClipboardManager::class.java)
    .primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
