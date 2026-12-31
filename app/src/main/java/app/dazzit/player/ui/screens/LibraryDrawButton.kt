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
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.DazzitUiState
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
    library: List<LibraryTrack>,
    activeId: String?,
    queued: List<LibraryTrack>,
    currentState: () -> DazzitUiState,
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
    val session = remember(items, filteredQueue, library, mode, source, unavailable) { Any() }
    key(session) {
        LibraryDrawSheet(
            allowed = allowsLocalDraw(mode, source),
            catalog = { seen ->
                localDrawCatalog(library, items.asSequence().flatMap { it.tracks }, unavailable,
                    activeId, queued, filteredQueue, seen)
            },
            stillAllowed = { track ->
                val live = currentState()
                val settings = live.settings
                settings.homeFeedMode == mode &&
                    visibleLibrarySource(mode, settings.librarySourceFilter) == source &&
                    canAcceptDraw(track, live.queue, live.activeTrack?.id, live.upNextQueue, UnavailableTracksStore.ids.value)
            },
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
    catalog: (Set<String>) -> List<LibraryTrack>,
    stillAllowed: (LibraryTrack) -> Boolean,
    onEnqueue: (LibraryTrack) -> Unit,
    dismiss: () -> Unit,
) {
    var seen by remember { mutableStateOf(emptySet<String>()) }
    var hasMore by remember { mutableStateOf(false) }
    var revealing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<DrawResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val pick = result
    DisposableEffect(Unit) {
        onDispose { result?.preview?.let { it.cancel(); it.close() } }
    }
    if (revealing) LaunchedEffect(Unit) {
        val previous = seen
        val tracks = withContext(Dispatchers.Default) { catalog(previous) }
        hasMore = tracks.size > 1
        if (tracks.isEmpty()) {
            error = "No more unqueued local songs in this view."
        } else {
            // The sheet can close while the native preview is returning to the UI thread.
            var pending: DrawResult? = null
            try {
                withContext(Dispatchers.Default) {
                    pending = try {
                        revealLocalSong(tracks)
                    } catch (_: LinkageError) {
                        null
                    }
                }
                result = pending
                pending = null
            } finally {
                pending?.preview?.let { it.cancel(); it.close() }
            }
            val revealed = result
            if (revealed == null) error = "Dazz Draw is unavailable."
            else seen = previous + revealed.track.id
        }
        revealing = false
    }

    HigSheet(onDismissRequest = dismiss) {
        val scroll = rememberScrollState()
        Column(
            modifier = Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll).padding(HigSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Text("Dazz Draw", style = MaterialTheme.typography.titleLarge)
            when {
                !allowed -> Text("Switch to Local or Mixed to draw a song.")
                error != null -> Text(error.orEmpty())
                pick == null -> {
                    Text("Draw from local songs in this view, skipping the current song and queue.")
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
                        onClick = accept@{
                            if (result !== pick) return@accept
                            val live = if (stillAllowed(pick.track)) pick.handle else 0u
                            if (pick.preview.accept(live) == pick.handle) {
                                onEnqueue(pick.track)
                                dismiss()
                            } else {
                                error = "The song or queue changed. Reopen Draw to try again."
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("dazz_draw_accept"),
                    )
                    if (hasMore) HigButton(
                        "Draw another",
                        onClick = {
                            if (result === pick) {
                                pick.preview.cancel()
                                pick.preview.close()
                                result = null
                                revealing = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("dazz_draw_another"),
                        style = HigButtonStyle.Tinted,
                    )
                }
            }
            HigButton("Cancel", dismiss, Modifier.fillMaxWidth().testTag("dazz_draw_cancel"), HigButtonStyle.Plain)
        }
    }
}
