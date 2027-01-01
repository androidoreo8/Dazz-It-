package app.dazzit.player.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.dap.BindDapWindow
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
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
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

private data class DrawResult(
    val track: LibraryTrack,
    val handle: UInt,
    val preview: PersonalSongPreview,
    val tier: DrawTier,
)

private fun PersonalSongPreview.discard() {
    try {
        cancel()
    } finally {
        close()
    }
}

private fun revealLocalSong(tracks: List<LibraryTrack>, plays: Map<String, Int>, liked: Set<String>): DrawResult? {
    if (tracks.isEmpty()) return null
    val handles = tracks.indices.map { (it + 1).toUInt() }
    val preview = revealPersonalSong(handles, Random.nextInt(handles.size).toUInt()) ?: return null
    var handedOff = false
    try {
        val handle = preview.handle() ?: return null
        val track = tracks.getOrNull(handle.toInt() - 1) ?: return null
        return DrawResult(track, handle, preview, drawTier(track, tracks, plays, liked)).also { handedOff = true }
    } finally {
        if (!handedOff) preview.discard()
    }
}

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
            // Leave saved actions disabled until Draw is reopened.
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
    val pick = result.takeUnless { revealing }
    DisposableEffect(Unit) {
        onDispose { result?.preview?.discard() }
    }
    if (revealing) LaunchedEffect(Unit) {
        val previous = seen
        val selected = if (savedOnly) saved.orEmpty() else null
        val state = vm.uiState.value
        val liked = state.settings.likedTrackIds
        val filter = liked.takeIf { likedOnly }
        val tracks = withContext(Dispatchers.Default) { drawChoices(catalog(previous), selected, filter) }
        hasMore = tracks.size > 1
        if (tracks.isEmpty()) {
            error = "No more unqueued local songs in this view."
        } else {
            // The dialog can close while the native preview is returning to the UI thread.
            var pending: DrawResult? = null
            try {
                withContext(Dispatchers.Default) {
                    pending = try {
                        revealLocalSong(tracks, state.playCountsById, liked)
                    } catch (_: LinkageError) {
                        null
                    }
                }
                result = pending
                pending = null
            } finally {
                pending?.preview?.discard()
            }
            val revealed = result
            if (revealed == null) error = "Dazz Draw is unavailable."
            else {
                seen = previous + revealed.track.id
                return@LaunchedEffect // The stage finishes the reveal, including a requested skip.
            }
        }
        revealing = false
    }

    DrawDialog(
        result = result, pulling = revealing, failed = error != null, dismiss = dismiss,
        onPull = { if (result == null && error == null) revealing = true },
        onShown = { revealing = false },
    ) { tint ->
        when {
            error != null -> {
                Text(error.orEmpty())
                HigButton("Start over", {
                    result?.preview?.discard()
                    result = null
                    seen = emptySet()
                    error = null
                })
            }
            pick == null -> {
                Text(if (revealing) "Drawing…" else "Pull down", style = HigType.title3)
                HigToggleRow("Saved picks only", savedOnly, { savedOnly = it },
                    enabled = !revealing && saved != null)
                HigToggleRow("Liked only", likedOnly, { likedOnly = it }, enabled = !revealing, showDivider = false)
                Text("Draw from local songs in this view, skipping the current song and queue.",
                    style = HigType.footnote, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                Text(pick.tier.line, style = HigType.footnote, color = tint)
                Text(pick.track.title, style = HigType.title3, textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(pick.track.artist, pick.track.album).filter { it.isNotBlank() }.joinToString(" · "),
                    style = HigType.subheadline, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                fun valid() = result === pick && stillAllowed(pick.track) &&
                    (!likedOnly || pick.track.id in vm.uiState.value.settings.likedTrackIds)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                    HigButton(
                        text = "Add to queue",
                        onClick = accept@{
                            if (result !== pick) return@accept
                            val live = if (valid()) pick.handle else 0u
                            val accepted = pick.preview.accept(live) == pick.handle
                            result = null
                            pick.preview.close()
                            if (accepted) {
                                onEnqueue(pick.track)
                                dismiss()
                            } else {
                                error = "The song or queue changed. Reopen Draw to try again."
                            }
                        },
                        modifier = Modifier.weight(1.1f).testTag("dazz_draw_accept"),
                    )
                    if (hasMore) HigButton(
                        "Pull again",
                        onClick = {
                            if (result === pick) {
                                pick.preview.discard()
                                result = null
                                revealing = true
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("dazz_draw_another"),
                        style = HigButtonStyle.Tinted,
                    )
                }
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
            }
        }
        if (saveError) Text("Saved picks unavailable.")
    }
}

@Composable
private fun DrawDialog(
    result: DrawResult?,
    pulling: Boolean,
    failed: Boolean,
    dismiss: () -> Unit,
    onPull: () -> Unit,
    onShown: () -> Unit,
    panel: @Composable (Color) -> Unit,
) {
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BindDapWindow(dismiss)
        var skip by remember(pulling) { mutableStateOf(false) }
        val colors = rememberHigColors()
        val tint = when (result?.tier?.tint) {
            DrawTint.Gold -> if (colors.isDark) Color(0xFFFFD36A) else Color(0xFF865400)
            DrawTint.Violet -> if (colors.isDark) Color(0xFFC5A3FF) else Color(0xFF7434B8)
            DrawTint.Blue -> if (colors.isDark) Color(0xFF81C4FF) else Color(0xFF005CAF)
            else -> colors.accent
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            val skipTap = if (pulling) Modifier.pointerInput(Unit) {
                detectTapGestures { skip = true }
            } else Modifier
            BoxWithConstraints(Modifier.safeDrawingPadding().then(skipTap)) {
                val wide = maxWidth > maxHeight
                val height = (maxHeight - HigSpacing.minTouch).coerceAtLeast(0.dp)
                val panelWidth = if (wide) (maxWidth * 0.5f).coerceAtLeast(288.dp).coerceAtMost(maxWidth * 0.75f)
                    else maxWidth
                val stageHeight = if (wide) height else (height - 224.dp).coerceIn(height * 0.35f, height * 0.62f)
                if (!failed) {
                    LibraryDrawPull(
                        pulling = pulling, skip = skip, track = result?.track, tint = tint,
                        onClick = { if (pulling) skip = true else onPull() },
                        onShown = onShown,
                        modifier = Modifier.padding(top = HigSpacing.minTouch)
                            .width(if (wide) maxWidth - panelWidth else maxWidth).height(stageHeight),
                    )
                }
                val scroll = key(pulling, failed) { rememberScrollState() }
                Box(
                    modifier = Modifier.align(if (wide && !failed) Alignment.BottomEnd else Alignment.BottomCenter)
                        .width(panelWidth).height(if (wide || failed) height else height - stageHeight),
                    contentAlignment = if (wide || failed) Alignment.Center else Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
                            .dapScroll(scroll).verticalScroll(scroll).padding(horizontal = HigSpacing.x2),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
                    ) { panel(tint) }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = HigSpacing.x2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Dazz Draw", Modifier.weight(1f), style = HigType.headline, maxLines = 1)
                    IconButton(dismiss, Modifier.size(HigSpacing.minTouch).applePressScale().testTag("dazz_draw_cancel")) {
                        Icon(Icons.Outlined.Close, "Close")
                    }
                }
            }
        }
    }
}
