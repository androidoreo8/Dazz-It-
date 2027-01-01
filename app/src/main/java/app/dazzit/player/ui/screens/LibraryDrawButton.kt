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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibrarySourceFilter
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.theme.applePressScale
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.PersonalSongPreview
import uniffi.dazzit_core.revealPersonalSong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryDrawButton(
    items: List<LibraryBrowserItem>,
    filteredQueue: List<LibraryTrack>,
    library: List<LibraryTrack>,
    activeId: String?,
    queued: List<LibraryTrack>,
    vm: DazzitViewModel,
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
    if (!allowsLocalDraw(source)) {
        HigSheet(onDismissRequest = { open = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(HigSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Text("Dazz Draw", style = MaterialTheme.typography.titleLarge)
                Text("Dazz Draw uses songs on this device.")
                HigButton("Show Local songs", { vm.setLibrarySourceFilter(LibrarySourceFilter.LOCAL) },
                    Modifier.fillMaxWidth().testTag("dazz_draw_show_local"))
                HigButton("Close", { open = false }, Modifier.fillMaxWidth(), HigButtonStyle.Plain)
            }
        }
        return
    }
    val unavailable by UnavailableTracksStore.ids.collectAsStateWithLifecycle()
    // Replace the entire preview if the query, permission facts or selection change.
    val session = remember(items, filteredQueue, library, mode, source, unavailable) { Any() }
    key(session) {
        LibraryDrawSheet(
            vm = vm,
            catalog = { seen ->
                localDrawCatalog(library, items.asSequence().flatMap { it.tracks }, unavailable,
                    activeId, queued, filteredQueue, seen)
            },
            stillAllowed = { track ->
                val live = vm.uiState.value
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
    vm: DazzitViewModel,
    catalog: (Set<String>) -> List<LibraryTrack>,
    stillAllowed: (LibraryTrack) -> Boolean,
    onEnqueue: (LibraryTrack) -> Unit,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val bookmarks = remember { LibraryDrawSaved.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var saveError by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val selections = remember(bookmarks) {
        bookmarks.selections.catch {
            if (it !is IOException) throw it
            saveError = true
            // Leave saved actions disabled until the sheet is reopened.
        }
    }
    val saved: Set<String>? by selections.collectAsStateWithLifecycle(initialValue = null)
    var savedOnly by remember { mutableStateOf(false) }
    var likedOnly by remember { mutableStateOf(false) }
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
        val selected = if (savedOnly) saved.orEmpty() else null
        val liked = if (likedOnly) vm.uiState.value.settings.likedTrackIds else null
        val tracks = withContext(Dispatchers.Default) { drawChoices(catalog(previous), selected, liked) }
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
                error != null -> {
                    Text(error.orEmpty())
                    HigButton("Start over", {
                        result?.preview?.let { it.cancel(); it.close() }
                        result = null
                        seen = emptySet()
                        error = null
                    })
                }
                pick == null -> {
                    Text("Draw from local songs in this view, skipping the current song and queue.")
                    HigToggleRow("Saved Draw picks only", savedOnly, { savedOnly = it },
                        enabled = !revealing && saved != null)
                    HigToggleRow("Liked only", likedOnly, { likedOnly = it }, enabled = !revealing)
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
                    fun valid() = result === pick && stillAllowed(pick.track) &&
                        (!likedOnly || pick.track.id in vm.uiState.value.settings.likedTrackIds)
                    LibraryDrawPreview(vm, pick.track, ::valid)
                    val bookmark = remember(pick.track) { pick.track.drawKey() }
                    val stored = bookmark in saved.orEmpty()
                    HigButton(
                        if (stored) "Remove from saved picks" else "Save pick on device",
                        onClick = {
                            if (!saving && valid()) {
                                saving = true
                                scope.launch {
                                    try {
                                        bookmarks.setSaved(bookmark, !stored)
                                        saveError = false
                                    } catch (_: IOException) {
                                        saveError = true
                                    } finally {
                                        saving = false
                                    }
                                }
                            } else if (!saving) error = "This song changed."
                        },
                        enabled = saved != null && !saving,
                        modifier = Modifier.fillMaxWidth().testTag("dazz_draw_save"),
                        style = HigButtonStyle.Tinted,
                    )
                    HigButton(
                        text = "Add to queue",
                        onClick = accept@{
                            if (result !== pick) return@accept
                            val live = if (valid()) pick.handle else 0u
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
            if (saveError) Text("Saved picks unavailable.")
            HigButton("Cancel", dismiss, Modifier.fillMaxWidth().testTag("dazz_draw_cancel"), HigButtonStyle.Plain)
        }
    }
}
