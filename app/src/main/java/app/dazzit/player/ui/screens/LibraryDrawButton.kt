package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibrarySourceFilter
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.applePressScale
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.PersonalSongPreview
import uniffi.dazzit_core.revealPersonalSong

@Composable
internal fun LibraryDrawButton(
    items: List<LibraryBrowserItem>,
    filteredQueue: List<LibraryTrack>,
    mode: HomeFeedMode,
    source: LibrarySourceFilter,
    onEnqueue: (LibraryTrack) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(
        onClick = { open = true },
        modifier = Modifier.size(HigSpacing.minTouch).applePressScale().testTag("library_dazz_draw"),
    ) {
        Icon(Icons.Outlined.AutoAwesome, "Dazz Draw", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!open) return
    val unavailable by UnavailableTracksStore.ids.collectAsStateWithLifecycle()
    // Replace the entire preview if the query, permission facts or selection change.
    val session = remember(items, filteredQueue, mode, source, unavailable) { Any() }
    key(session) {
        LibraryDrawSheet(
            allowed = allowsLocalDraw(mode, source),
            catalog = { localDrawCatalog(filteredQueue, items.asSequence().flatMap { it.tracks }, unavailable) },
            onEnqueue = onEnqueue,
            dismiss = { open = false },
        )
    }
}

private data class DrawResult(val track: LibraryTrack, val handle: UInt, val preview: PersonalSongPreview)

private fun revealLocalSong(tracks: List<LibraryTrack>): DrawResult? {
    if (tracks.isEmpty()) return null
    val handles = tracks.indices.map { (it + 1).toUInt() }
    val preview = revealPersonalSong(handles, Random.nextInt(handles.size).toUInt()) ?: return null
    val handle = preview.handle()
    val track = handle?.let { tracks.getOrNull(it.toInt() - 1) }
    if (track == null) {
        preview.close()
        return null
    }
    return DrawResult(track, handle, preview)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryDrawSheet(
    allowed: Boolean,
    catalog: () -> List<LibraryTrack>,
    onEnqueue: (LibraryTrack) -> Unit,
    dismiss: () -> Unit,
) {
    var revealing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<DrawResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val pick = result
    DisposableEffect(pick) {
        onDispose {
            pick?.preview?.let { it.cancel(); it.close() }
        }
    }
    if (revealing) LaunchedEffect(Unit) {
        val tracks = withContext(Dispatchers.Default) { catalog() }
        if (tracks.isEmpty()) {
            error = "No local songs in this view."
        } else {
            result = withContext(Dispatchers.Default) {
                try {
                    revealLocalSong(tracks)
                } catch (_: LinkageError) {
                    null
                }
            }
            if (result == null) error = "Dazz Draw is unavailable."
        }
        revealing = false
    }

    HigSheet(onDismissRequest = dismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(HigSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Text("Dazz Draw", style = MaterialTheme.typography.titleLarge)
            when {
                !allowed -> Text("Switch to Local or Mixed to draw a song.")
                error != null -> Text(error.orEmpty())
                pick == null -> {
                    Text("Preview a local song from this view before adding it to your queue.")
                    HigButton(
                        text = if (revealing) "Drawing…" else "Reveal song",
                        onClick = { revealing = true },
                        enabled = !revealing,
                        modifier = Modifier.fillMaxWidth().testTag("dazz_draw_reveal"),
                    )
                }
                else -> {
                    Text(pick.track.title, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(pick.track.artist, pick.track.album).filter { it.isNotBlank() }.joinToString(" · "),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    HigButton(
                        text = "Add to queue",
                        onClick = {
                            val live = if (UnavailableTracksStore.isUnavailable(pick.track.id)) 0u else pick.handle
                            if (pick.preview.accept(live) == pick.handle) {
                                onEnqueue(pick.track)
                                dismiss()
                            } else {
                                error = "This song is no longer available."
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("dazz_draw_accept"),
                    )
                }
            }
            HigButton("Cancel", dismiss, Modifier.fillMaxWidth().testTag("dazz_draw_cancel"), HigButtonStyle.Plain)
        }
    }
}
