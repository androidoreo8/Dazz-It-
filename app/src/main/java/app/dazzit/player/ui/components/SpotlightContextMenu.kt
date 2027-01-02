package app.dazzit.player.ui.components

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SpotlightMenuAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit,
)

data class SpotlightMenuTarget(
    val track: LibraryTrack,
    val title: String = track.title,
    val subtitle: String = track.artist,
    val badge: String? = null,
    val actions: List<SpotlightMenuAction>,
    val anchorBounds: Rect? = null,
    val isCollection: Boolean = false,
)

enum class AnchoredMenuPlacement { ABOVE, BELOW, CLAMPED_SHIFT }

data class AnchoredMenuLayout(
    val placement: AnchoredMenuPlacement,
    val itemTopPx: Float,
    val menuTopPx: Float,
    val itemHeightPx: Float,
    val menuHeightPx: Float,
)

/** Reserve the preview and gap before measuring the scroll viewport. */
fun computeAnchoredMenuPlacement(
    anchorTopPx: Float,
    anchorHeightPx: Float,
    menuHeightPx: Float,
    viewportHeightPx: Float,
    topInsetPx: Float,
    bottomInsetPx: Float,
    gapPx: Float,
): AnchoredMenuLayout {
    val top = topInsetPx
    val bottom = (viewportHeightPx - bottomInsetPx).coerceAtLeast(top)
    val height = anchorHeightPx.coerceIn(0f, bottom - top)
    val gap = gapPx.coerceIn(0f, (bottom - top - height).coerceAtLeast(0f))
    val menu = menuHeightPx.coerceIn(0f, (bottom - top - height - gap).coerceAtLeast(0f))
    val above = anchorTopPx - top > bottom - anchorTopPx - height
    val low = top + if (above) menu + gap else 0f
    val high = bottom - height - if (above) 0f else menu + gap
    val y = anchorTopPx.coerceIn(low, high.coerceAtLeast(low))
    return AnchoredMenuLayout(
        when {
            y != anchorTopPx -> AnchoredMenuPlacement.CLAMPED_SHIFT
            above -> AnchoredMenuPlacement.ABOVE
            else -> AnchoredMenuPlacement.BELOW
        },
        y, if (above) y - gap - menu else y + height + gap, height, menu,
    )
}

internal data class SpotlightPlacement(
    val item: Rect, val menu: Rect, val above: Boolean, val right: Boolean,
)

internal fun spotlightPlacement(
    safe: Rect, source: Rect, fingerX: Float, width: Float, height: Float, gap: Float, row: Float,
): SpotlightPlacement {
    // Even a full-height cover leaves a usable scroll viewport on a short display.
    val maxItem = (safe.height - gap - minOf(row * 2, safe.height * 0.4f)).coerceAtLeast(1f)
    val scale = minOf(1.035f, safe.width / source.width, maxItem / source.height)
    val w = minOf(safe.width, source.width * scale)
    val h = minOf(safe.height, source.height * scale)
    val x = (source.center.x - w / 2).coerceIn(safe.left, maxOf(safe.left, safe.right - w))
    val layout = computeAnchoredMenuPlacement(
        source.center.y - h / 2, h, height, safe.bottom, safe.top, 0f, gap,
    )
    val item = Rect(x, layout.itemTopPx, x + w, layout.itemTopPx + h)
    val right = fingerX > source.center.x
    val menuWidth = minOf(width, safe.width)
    val left = (if (right) item.right - menuWidth else item.left)
        .coerceIn(safe.left, maxOf(safe.left, safe.right - menuWidth))
    val menu = Rect(left, layout.menuTopPx, left + menuWidth, layout.menuTopPx + layout.menuHeightPx)
    return SpotlightPlacement(item, menu, menu.top < item.top, right)
}

/** Window coordinates already include the live layer transform and scroll clipping. */
internal fun spotlightHit(point: Offset, viewport: Rect, targets: Map<String, Rect>): String? {
    if (!viewport.contains(point)) return null
    return targets.entries.firstOrNull { it.value.contains(point) }?.key
}

// Keep separate occurrences of a song on different shelves and follow the chosen one through reflow.
internal class SpotlightAnchors {
    val rows = mutableStateMapOf<Any, Pair<String, Rect>>()
    var origin by mutableStateOf(Offset.Zero)
    var down: Offset? = null
    var menuOpen = false
    var hovered by mutableStateOf<String?>(null)
    val buttons = mutableMapOf<String, LayoutCoordinates>()
    var viewport: LayoutCoordinates? = null
    var sliding by mutableStateOf(false)
    var pointer = Offset.Zero
    var select: (String) -> Unit = {}

    fun hit(): String? {
        val clip = viewport?.takeIf { it.isAttached }?.boundsInWindow() ?: return null
        return spotlightHit(pointer, clip, buttons.filterValues { it.isAttached }.mapValues { it.value.boundsInWindow() })
    }

    fun find(id: String) = rows.entries.filter { it.value.first == id }
        .minByOrNull { (_, entry) ->
            val rect = entry.second
            val touch = down ?: return@minByOrNull 0f
            if (rect.contains(touch)) 0f else (rect.center - touch).getDistance()
        }?.key
}

internal val LocalSpotlightAnchorRegistry = compositionLocalOf<SpotlightAnchors?> { null }

@Composable
fun Modifier.spotlightAnchorBounds(trackId: String): Modifier {
    val anchors = LocalSpotlightAnchorRegistry.current ?: return this
    val token = remember(trackId) { Any() }
    DisposableEffect(anchors, token) {
        onDispose { anchors.rows.remove(token) }
    }
    return onGloballyPositioned { coords ->
        val rect = coords.boundsInWindow()
        if (rect.isEmpty) anchors.rows.remove(token) else anchors.rows[token] = trackId to rect
    }
}

/**
 * Standard ordered action list for Library & Discovery track long-press spotlight menus.
 * Guarantees that **Add to Queue** is 1st and **Add to Playlist** is 2nd in Library UIs.
 */
fun buildStandardTrackSpotlightActions(
    track: LibraryTrack,
    onAddToQueue: (LibraryTrack) -> Unit,
    onAddToPlaylist: (LibraryTrack) -> Unit,
    onPlayNow: ((LibraryTrack) -> Unit)? = null,
    onPlayNext: ((LibraryTrack) -> Unit)? = null,
    onStartRadio: ((LibraryTrack) -> Unit)? = null,
    onOpenArtist: ((String) -> Unit)? = null,
    onOpenAlbum: ((String, String) -> Unit)? = null,
    onShare: ((LibraryTrack) -> Unit)? = null,
    onDownload: ((LibraryTrack) -> Unit)? = null,
    onRepairMetadata: ((LibraryTrack) -> Unit)? = null,
    onRemove: ((LibraryTrack) -> Unit)? = null,
): List<SpotlightMenuAction> = buildList {
    add(
        SpotlightMenuAction(
            id = "add_to_queue",
            label = "Add to Queue",
            icon = Icons.AutoMirrored.Outlined.QueueMusic,
            onClick = { onAddToQueue(track) },
        ),
    )
    add(
        SpotlightMenuAction(
            id = "add_to_playlist",
            label = "Add to Playlist",
            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
            onClick = { onAddToPlaylist(track) },
        ),
    )
    if (onPlayNext != null) {
        add(
            SpotlightMenuAction(
                id = "play_next",
                label = "Play Next",
                icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                onClick = { onPlayNext(track) },
            ),
        )
    }
    if (onPlayNow != null) {
        add(
            SpotlightMenuAction(
                id = "play_now",
                label = "Play Now",
                icon = Icons.Outlined.PlayArrow,
                onClick = { onPlayNow(track) },
            ),
        )
    }
    if (onStartRadio != null) {
        add(
            SpotlightMenuAction(
                id = "start_radio",
                label = "Start Radio",
                icon = Icons.Outlined.Radio,
                onClick = { onStartRadio(track) },
            ),
        )
    }
    if (onOpenArtist != null && track.artist.isNotBlank()) {
        add(
            SpotlightMenuAction(
                id = "go_to_artist",
                label = "Artist",
                icon = Icons.Outlined.Person,
                onClick = { onOpenArtist(track.artist) },
            ),
        )
    }
    if (onOpenAlbum != null && track.album.isNotBlank() &&
        track.album.trim().lowercase() !in setOf("unknown", "unknown album", "<unknown>", "local storage")
    ) {
        add(
            SpotlightMenuAction(
                id = "go_to_album",
                label = "Album",
                icon = Icons.Outlined.Album,
                onClick = { onOpenAlbum(track.album, track.artist) },
            ),
        )
    }
    val isStreamTrack = !track.isReferenceTone && (
        !track.videoId.isNullOrBlank() ||
            track.id.startsWith("yt:") ||
            track.id.startsWith("spotify:") ||
            track.uri == null ||
            track.uri.scheme.equals("http", ignoreCase = true) ||
            track.uri.scheme.equals("https", ignoreCase = true)
        )
    if (onDownload != null && isStreamTrack) {
        add(
            SpotlightMenuAction(
                id = "download_stream",
                label = "Download (Highest Quality)",
                icon = Icons.Outlined.Download,
                onClick = { onDownload(track) },
            ),
        )
    }
    if (onShare != null) {
        add(
            SpotlightMenuAction(
                id = "share",
                label = "Share",
                icon = Icons.Outlined.Share,
                onClick = { onShare(track) },
            ),
        )
    }
    if (onRepairMetadata != null && !track.isReferenceTone) {
        add(
            SpotlightMenuAction(
                id = "repair_metadata",
                label = "Edit Tags",
                icon = Icons.Outlined.Edit,
                onClick = { onRepairMetadata(track) },
            ),
        )
    }
    if (onRemove != null && !track.isReferenceTone) {
        add(
            SpotlightMenuAction(
                id = "remove",
                label = "Remove",
                icon = Icons.Outlined.DeleteOutline,
                isDestructive = true,
                onClick = { onRemove(track) },
            ),
        )
    }
}

@Composable
fun SpotlightContextMenuHost(
    target: SpotlightMenuTarget?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dockHeightPx: Int = 0,
    selection: BatchTrackSelectionState? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val anchors = remember { SpotlightAnchors() }
    var retained by remember { mutableStateOf<SpotlightMenuTarget?>(null) }
    val retainedTarget = target ?: retained
    SideEffect {
        anchors.menuOpen = target != null
        if (target != null) retained = target
    }

    val recovery = app.dazzit.player.ui.screens.LocalAudioTools.current
    val menuContext = LocalContext.current
    val pinnedTarget = retainedTarget?.let { menu ->
        // Menus for playlists, albums and artists bring their own pin actions.
        val track = menu.track
        if (track.isReferenceTone || menu.actions.any { it.id.startsWith("speed_dial") }) menu else {
            val pinActions = speedDialActions(
                menuContext,
                SpeedDialPin(PinKind.SONG, track.id, track.title, track.artist),
                onPinned = { recovery?.rememberOnlineTracks(listOf(track)) },
            )
            val after = menu.actions.indexOfFirst { it.id == "add_to_playlist" }
            val at = if (after >= 0) after + 1 else menu.actions.size
            menu.copy(actions = menu.actions.take(at) + pinActions + menu.actions.drop(at))
        }
    }
    val activeTarget = pinnedTarget?.let { menu ->
        val track = menu.track
        if (recovery == null || track.isReferenceTone || menu.isCollection) menu
        else if (recovery.uiState.value.settings.homeFeedMode == app.dazzit.player.data.HomeFeedMode.LOCAL) {
            menu.copy(actions = menu.actions.filterNot { it.id == "start_radio" || it.id == "download_stream" })
        } else menu.copy(actions = buildList {
            if (track.videoId.isNullOrBlank() && app.dazzit.player.stream.isCatalogOnlyTrackId(track.id)) {
                add(SpotlightMenuAction("match", "Find YouTube Music match", Icons.AutoMirrored.Outlined.QueueMusic) {
                    recovery.matchTarget.value = track
                })
            }
            if (recovery.uiState.value.spotifyPlaylists.any { !it.isLikedSongs }) {
                add(SpotlightMenuAction("spotify_add", "Add to Spotify playlist", Icons.AutoMirrored.Outlined.PlaylistAdd) {
                    recovery.spotifyTarget.value = track
                })
            }
            if (track.artist.isNotBlank() && !app.dazzit.player.stream.DiscoveryFilter.visible(track)) {
                add(SpotlightMenuAction("allow_artist", "Not AI, allow artist", Icons.AutoMirrored.Outlined.PlaylistAdd) {
                    app.dazzit.player.stream.DiscoveryFilter.allow(track.artist)
                    recovery.setTransientStatus("Allowed ${track.artist}")
                })
            }
            addAll(menu.actions)
        })
    }
    // Replay the exact clipped row or cover above the dimmer, without a bitmap or second composition.
    val layer = rememberGraphicsLayer()
    val haptic = LocalHapticFeedback.current
    val open by rememberUpdatedState(target != null)
    val dismiss by rememberUpdatedState(onDismiss)
    fun updateHover() {
        val hit = anchors.hit()
        if (hit != anchors.hovered) {
            anchors.hovered = hit
            if (hit != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    // The menu can glide under a stationary fingertip between pointer events.
    LaunchedEffect(anchors.sliding, open) {
        while (anchors.sliding && open) withFrameNanos { updateHover() }
    }
    BackHandler(enabled = target != null, onBack = onDismiss)
    CompositionLocalProvider(LocalSpotlightAnchorRegistry provides anchors) {
        Box(modifier.fillMaxSize().onGloballyPositioned { anchors.origin = it.positionInWindow() }
            .pointerInput(anchors) {
                // The original row owns this pointer until up. Observe it above both siblings.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (open) return@awaitEachGesture
                    anchors.down = down.position + anchors.origin
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                .firstOrNull { it.id == down.id } ?: break
                            if (open) {
                                change.consume()
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    anchors.sliding = true
                                }
                                if (anchors.sliding) {
                                    anchors.pointer = change.position + anchors.origin
                                    updateHover()
                                    if (!change.pressed) {
                                        val hit = anchors.hovered
                                        if (hit == null) dismiss() else anchors.select(hit)
                                    }
                                }
                            }
                            if (!change.pressed) break
                        }
                    } finally {
                        anchors.hovered = null
                        anchors.sliding = false
                    }
                }
            }) {
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    if (activeTarget == null) drawContent() else {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    }
                }.then(if (activeTarget != null) Modifier.clearAndSetSemantics {} else Modifier),
                content = content,
            )
            if (activeTarget != null) {
                SpotlightOverlay(activeTarget, target != null, anchors, layer, dockHeightPx, selection,
                    onDismiss = onDismiss, onClosed = { retained = null })
            }
        }
    }
}

@Composable
private fun SpotlightOverlay(
    menu: SpotlightMenuTarget,
    open: Boolean,
    anchors: SpotlightAnchors,
    layer: GraphicsLayer,
    dockHeightPx: Int,
    selection: BatchTrackSelectionState?,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val view = LocalView.current
    val corner = if (Build.VERSION.SDK_INT >= 31) {
        // A quarter circle needs r * (1 - 1/sqrt(2)) clearance along both axes.
        (0..3).maxOf { view.rootWindowInsets?.getRoundedCorner(it)?.radius ?: 0 } * 0.3f
    } else 0f
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val spec = higSmoothSpring<Float>()
    val id = menu.track.id
    val token = remember(id) { anchors.find(id) }
    val finger = remember(id) { anchors.down }
    DisposableEffect(id) { onDispose { anchors.down = null } }
    val origin = anchors.origin
    val bounds = menu.anchorBounds
        ?: token?.let { anchors.rows[it]?.second }
        ?: anchors.find(id)?.let { anchors.rows[it]?.second }
    val shape = remember { ContinuousRoundedShape(HigRadius.menu) }
    var more by remember(id) { mutableStateOf(false) }
    BackHandler(enabled = open && more) { more = false }
    var contentHeight by remember(id) { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(open, contentHeight) {
        if (open && contentHeight > 0) started = true
        if (!open && !started) onClosed()
    }
    val visible = open && started
    val progress by animateFloatAsState(
        if (visible) 1f else 0f, if (animate) spec else tween(110),
        finishedListener = { if (!open && it == 0f) onClosed() }, label = "spotlightLift",
    )
    val p = progress.coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.64f * p))
        .clickable(remember { MutableInteractionSource() }, indication = null,
            onClickLabel = "Dismiss menu", onClick = onDismiss)
        .testTag("spotlight_context_menu_overlay"))
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val pad = with(density) { 12.dp.toPx() }
        val gap = with(density) { 6.dp.toPx() }
        val row = with(density) { 44.dp.toPx() }
        val left = maxOf(0f, maxOf(corner, insets.getLeft(density, direction).toFloat()) - origin.x) + pad
        val top = maxOf(0f, maxOf(corner, insets.getTop(density).toFloat()) - origin.y) + pad
        val rightInset = maxOf(corner, insets.getRight(density, direction).toFloat())
        val right = minOf(w, window.width - origin.x - rightInset) - pad
        val bottomInset = maxOf(corner, insets.getBottom(density).toFloat())
        val bottom = minOf(h - dockHeightPx, window.height - origin.y - bottomInset) - pad
        val safe = Rect(left, top, maxOf(left + 1, right), maxOf(top + 1, bottom))
        val source = bounds?.translate(-origin) ?: Rect(safe.left, safe.center.y, safe.right, safe.center.y + row)
        val fingerX = finger?.x?.minus(origin.x) ?: source.center.x
        val goal = spotlightPlacement(safe, source, fingerX, with(density) { 252.dp.toPx() },
            contentHeight.toFloat(), gap, row)
        val destination = if (visible || !animate) goal.item else source
        // Retarget live coordinates, including when More, rotation or the keyboard changes the fit.
        val x by animateFloatAsState(destination.left, spec, label = "spotlightX")
        val y by animateFloatAsState(destination.top, spec, label = "spotlightY")
        val width by animateFloatAsState(destination.width, spec, label = "spotlightWidth")
        val height by animateFloatAsState(destination.height, spec, label = "spotlightHeight")
        val item = if (animate) Rect(x, y, x + width, y + height) else destination
        if (bounds != null) {
            // Rows are see-through, so without a card the dimmed original shows as a double.
            val card = MaterialTheme.colorScheme.surfaceContainerHigh
            Box(Modifier.size(with(density) { source.width.toDp() }, with(density) { source.height.toDp() })
                .graphicsLayer {
                    translationX = item.left
                    translationY = item.top
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = item.width / size.width.coerceAtLeast(1f)
                    scaleY = item.height / size.height.coerceAtLeast(1f)
                    alpha = if (animate) 1f else p
                    shadowElevation = 14.dp.toPx() * p
                    this.shape = shape
                    clip = true
                }.drawBehind {
                    drawRect(card, alpha = p)
                    translate(-source.left, -source.top) { drawLayer(layer) }
                }.testTag("spotlight_preview_card"))
        }
        val menuHeight by animateFloatAsState(goal.menu.height, spec, label = "spotlightMenuHeight")
        val available = if (goal.above) item.top - gap - safe.top else safe.bottom - item.bottom - gap
        val limit = minOf(if (animate) menuHeight else goal.menu.height, available).coerceAtLeast(1f)
        val reveal = if (animate) ((p - 0.12f) / 0.88f).coerceIn(0f, 1f) else 1f
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.96f),
            tonalElevation = 12.dp,
            shadowElevation = (22f * p).dp,
            modifier = Modifier.width(with(density) { goal.menu.width.toDp() })
                .heightIn(max = with(density) { limit.toDp() })
                .graphicsLayer {
                    val aligned = if (goal.right) item.right - size.width else item.left
                    translationX = aligned.coerceIn(safe.left, maxOf(safe.left, safe.right - size.width))
                    translationY = if (goal.above) item.top - gap - size.height else item.bottom + gap
                    transformOrigin = TransformOrigin(if (goal.right) 1f else 0f, if (goal.above) 1f else 0f)
                    scaleX = 0.35f + 0.65f * reveal
                    scaleY = scaleX
                    alpha = if (available < 1f) 0f else p * reveal
                }
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), shape)
                .onGloballyPositioned { anchors.viewport = it }
                .dapFocusBoundary().semantics { paneTitle = menu.title }
                .testTag("spotlight_actions_card"),
        ) {
            SpotlightActions(menu, anchors, selection, more, open, { more = it }, onDismiss) {
                contentHeight = it
            }
        }
    }
}

private val shortcuts = listOf("play_next", "add_to_queue", "add_to_playlist")
private val links = listOf("go_to_artist", "go_to_album", "start_radio")
private val sharing = listOf("download_stream", "share")

@Composable
private fun SpotlightActions(
    menu: SpotlightMenuTarget,
    anchors: SpotlightAnchors,
    selection: BatchTrackSelectionState?,
    more: Boolean,
    open: Boolean,
    changePage: (Boolean) -> Unit,
    dismiss: () -> Unit,
    measured: (Int) -> Unit,
) {
    val track = menu.track
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val ratings by StarRatingsStore.ratings.collectAsStateWithLifecycle()
    val ratingKey = if (menu.isCollection || track.isReferenceTone) "" else StarRatingsStore.trackKey(track)
    LaunchedEffect(context, more) {
        if (more && ratingKey.isNotEmpty()) withContext(Dispatchers.IO) { StarRatingsStore.ensureLoaded(context) }
    }
    val actions = menu.actions.associateBy { it.id }
    val extra = buildList<SpotlightMenuAction> {
        addAll(menu.actions.filterNot { it.id in shortcuts || it.id in links || it.id in sharing })
        if (selection != null) add(SpotlightMenuAction("select", "Select", Icons.Outlined.CheckCircle) {
            selection.toggle(track.id)
        })
    }.sortedBy { it.isDestructive }
    val groups = if (more) {
        listOf(listOf(SpotlightMenuAction("back", "Back", Icons.AutoMirrored.Outlined.ArrowBack) {
            changePage(false)
        }), extra)
    } else {
        val last = sharing.mapNotNull(actions::get).toMutableList()
        if (extra.isNotEmpty() || ratingKey.isNotEmpty()) {
            last.add(SpotlightMenuAction("more", "More", Icons.Outlined.MoreHoriz) { changePage(true) })
        }
        listOf(shortcuts.mapNotNull(actions::get), links.mapNotNull(actions::get), last)
    }
    val page = groups.flatten()
    val first = remember { FocusRequester() }
    val keys = usingDapKeys()
    LaunchedEffect(keys, more, open) {
        if (keys && open && page.isNotEmpty()) first.requestFocus()
    }
    SideEffect {
        anchors.select = { id ->
            val action = page.firstOrNull { it.id == id }
            if (open && action != null) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (id != "more" && id != "back") dismiss()
                action.onClick()
            }
        }
    }
    DisposableEffect(anchors) { onDispose { anchors.select = {} } }
    val accent = MaterialTheme.colorScheme.primary
    val divider = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    @Composable
    fun button(action: SpotlightMenuAction): Modifier {
        val id = action.id
        DisposableEffect(id) { onDispose { anchors.buttons.remove(id) } }
        return Modifier.defaultMinSize(minHeight = 44.dp)
            .then(if (action === page.first()) Modifier.focusRequester(first) else Modifier)
            .onGloballyPositioned { anchors.buttons[id] = it }
            .background(if (anchors.hovered == id) accent.copy(alpha = 0.18f) else Color.Transparent)
            .higPressable(onClick = { anchors.select(id) }, enabled = open, role = Role.Button)
            .testTag("spotlight_action_$id")
    }
    key(more) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll)
            .onSizeChanged { measured(it.height) }) {
            groups.forEachIndexed { index, group ->
                if (group.isEmpty()) return@forEachIndexed
                if (groups.take(index).any { it.isNotEmpty() }) {
                    HorizontalDivider(color = divider, thickness = higHairline())
                }
                if (!more && index == 0) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        group.forEach { action ->
                            Column(Modifier.weight(1f).then(button(action)).padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(action.icon, null, Modifier.size(22.dp), tint = accent)
                                Text(when (action.id) {
                                    "add_to_queue" -> "Queue"
                                    "add_to_playlist" -> "Playlist"
                                    else -> "Play Next"
                                }, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                            }
                        }
                    }
                } else {
                    group.forEach { action ->
                        val tint = if (action.isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        Row(Modifier.fillMaxWidth().then(button(action)).padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (action.id == "download_stream") "Download" else action.label,
                                Modifier.weight(1f), color = tint, style = MaterialTheme.typography.titleSmall)
                            Icon(action.icon, null, Modifier.size(20.dp), tint = if (action.isDestructive) tint else accent)
                        }
                    }
                }
            }
            if (more && ratingKey.isNotEmpty()) {
                HorizontalDivider(color = divider, thickness = higHairline())
                StarRatingRow(ratings[ratingKey] ?: 0f, { StarRatingsStore.setRating(context, ratingKey, it) },
                    Modifier.align(Alignment.CenterHorizontally).testTag("spotlight_star_rating_row"))
            }
        }
    }
}
