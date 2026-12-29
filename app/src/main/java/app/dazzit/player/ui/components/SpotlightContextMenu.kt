package app.dazzit.player.ui.components

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.ui.hig.cardVeil
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.StarRatingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import coil.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.roundToInt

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
)

enum class AnchoredMenuPlacement {
    ABOVE,
    BELOW,
    CLAMPED_SHIFT,
}

data class AnchoredMenuLayout(
    val placement: AnchoredMenuPlacement,
    val itemTopPx: Float,
    val menuTopPx: Float,
    val itemHeightPx: Float,
)

/**
 * Pure placement solver for Apple-style anchored long-press preview + popup menu.
 *
 * Rules:
 * - If item sits in the lower half of the safe viewport and menu fits above -> open ABOVE in place.
 * - If item sits in the upper half and menu fits below -> open BELOW in place.
 * - If preferred side doesn't fit, try the opposite side in place.
 * - If neither side fits in place, smoothly translate the item to the nearest safe-area position
 *   where both the item and menu fit together.
 */
fun computeAnchoredMenuPlacement(
    anchorTopPx: Float,
    anchorHeightPx: Float,
    menuHeightPx: Float,
    viewportHeightPx: Float,
    topInsetPx: Float,
    bottomInsetPx: Float,
    gapPx: Float,
): AnchoredMenuLayout {
    val safeTop = topInsetPx.coerceAtLeast(0f)
    val safeBottom = (viewportHeightPx - bottomInsetPx).coerceAtLeast(safeTop + anchorHeightPx + 1f)
    val safeMidY = (safeTop + safeBottom) * 0.5f
    val anchorCenterY = anchorTopPx + anchorHeightPx * 0.5f

    val spaceAbove = (anchorTopPx - gapPx) - safeTop
    val spaceBelow = safeBottom - (anchorTopPx + anchorHeightPx + gapPx)
    val fitsAbove = spaceAbove >= menuHeightPx
    val fitsBelow = spaceBelow >= menuHeightPx
    val preferAbove = anchorCenterY >= safeMidY

    if (preferAbove && fitsAbove) {
        return AnchoredMenuLayout(
            placement = AnchoredMenuPlacement.ABOVE,
            itemTopPx = anchorTopPx,
            menuTopPx = anchorTopPx - gapPx - menuHeightPx,
            itemHeightPx = anchorHeightPx,
        )
    }
    if (!preferAbove && fitsBelow) {
        return AnchoredMenuLayout(
            placement = AnchoredMenuPlacement.BELOW,
            itemTopPx = anchorTopPx,
            menuTopPx = anchorTopPx + anchorHeightPx + gapPx,
            itemHeightPx = anchorHeightPx,
        )
    }
    if (fitsAbove) {
        return AnchoredMenuLayout(
            placement = AnchoredMenuPlacement.ABOVE,
            itemTopPx = anchorTopPx,
            menuTopPx = anchorTopPx - gapPx - menuHeightPx,
            itemHeightPx = anchorHeightPx,
        )
    }
    if (fitsBelow) {
        return AnchoredMenuLayout(
            placement = AnchoredMenuPlacement.BELOW,
            itemTopPx = anchorTopPx,
            menuTopPx = anchorTopPx + anchorHeightPx + gapPx,
            itemHeightPx = anchorHeightPx,
        )
    }

    // Neither side fits cleanly without moving the popped item -> shift minimally to nearest safe position.
    val totalHeight = anchorHeightPx + gapPx + menuHeightPx
    val maxGroupTop = (safeBottom - totalHeight).coerceAtLeast(safeTop)
    val itemAboveCandidateTop = anchorTopPx.coerceIn(safeTop, maxGroupTop)
    val itemBelowCandidateTop = (anchorTopPx - menuHeightPx - gapPx).coerceIn(safeTop, maxGroupTop)

    val distIfMenuBelow = abs(itemAboveCandidateTop - anchorTopPx)
    val distIfMenuAbove = abs((itemBelowCandidateTop + menuHeightPx + gapPx) - anchorTopPx)

    return if (distIfMenuAbove <= distIfMenuBelow) {
        AnchoredMenuLayout(
            placement = AnchoredMenuPlacement.CLAMPED_SHIFT,
            itemTopPx = (itemBelowCandidateTop + menuHeightPx + gapPx).coerceAtMost(safeBottom - anchorHeightPx),
            menuTopPx = itemBelowCandidateTop,
            itemHeightPx = anchorHeightPx,
        )
    } else {
        AnchoredMenuLayout(
            placement = AnchoredMenuPlacement.CLAMPED_SHIFT,
            itemTopPx = itemAboveCandidateTop,
            menuTopPx = (itemAboveCandidateTop + anchorHeightPx + gapPx).coerceAtMost(safeBottom - menuHeightPx).coerceAtLeast(safeTop),
            itemHeightPx = anchorHeightPx,
        )
    }
}

/**
 * Lightweight registry mapping track IDs to their latest window-space bounds so long-pressed
 * rows automatically lift straight from their exact on-screen coordinates.
 */
class SpotlightAnchorRegistry {
    private val boundsMap = HashMap<String, Rect>()

    fun put(trackId: String, rect: Rect) {
        if (rect.width > 0f && rect.height > 0f) {
            boundsMap[trackId] = rect
        }
    }

    fun get(trackId: String): Rect? = boundsMap[trackId]

    fun remove(trackId: String) {
        boundsMap.remove(trackId)
    }
}

val LocalSpotlightAnchorRegistry = compositionLocalOf<SpotlightAnchorRegistry?> { null }

/**
 * Reports a track row's exact window bounds to the enclosing [SpotlightContextMenuHost]
 * so the long-press popup lifts and pops from that exact position.
 */
@Composable
fun Modifier.spotlightAnchorBounds(trackId: String): Modifier {
    val registry = LocalSpotlightAnchorRegistry.current ?: return this
    DisposableEffect(registry, trackId) {
        onDispose { registry.remove(trackId) }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            registry.put(trackId, coords.boundsInWindow())
        }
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
    if (onOpenAlbum != null && track.album.isNotBlank()) {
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

/**
 * Apple Music-style anchored long-press spotlight context menu host.
 *
 * When a track is long-pressed:
 * - Underlying screen smoothly blurs while a sharp, slightly scaled copy lifts right from its exact coordinates.
 * - The popup menu attaches directly above (lower on screen), below (higher on screen), or shifts the item
 *   smoothly to the nearest safe-area position where both fit.
 * - One synchronized damped Apple-smooth spring drives blur, pop scale, item translation, and menu reveal.
 */
@Composable
fun SpotlightContextMenuHost(
    target: SpotlightMenuTarget?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val density = LocalDensity.current
    val anchorRegistry = remember { SpotlightAnchorRegistry() }

    // Keep last target alive briefly during reverse dismiss spring so both item and menu settle back smoothly.
    var retainedTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }
    var visibleState by remember { mutableStateOf(false) }

    LaunchedEffect(target) {
        if (target != null) {
            retainedTarget = target
            visibleState = true
        } else {
            visibleState = false
        }
    }

    val springSpec = if (motion.enabled) {
        spring<Float>(dampingRatio = 0.78f, stiffness = 360f)
    } else {
        spring<Float>(dampingRatio = 1f, stiffness = 10_000f)
    }
    val progress by animateFloatAsState(
        targetValue = if (visibleState) 1f else 0f,
        animationSpec = springSpec,
        finishedListener = { finalValue ->
            if (finalValue <= 0.01f && !visibleState) {
                retainedTarget = null
            }
        },
        label = "appleSpotlightProgress",
    )

    val recovery = app.dazzit.player.ui.screens.LocalAudioTools.current
    val menuContext = androidx.compose.ui.platform.LocalContext.current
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
        if (recovery == null || track.isReferenceTone) menu
        else if (recovery.uiState.value.settings.homeFeedMode == app.dazzit.player.data.HomeFeedMode.LOCAL) {
            menu.copy(actions = menu.actions.filterNot { it.id == "start_radio" || it.id == "download_stream" })
        } else menu.copy(actions = buildList {
            if (track.videoId != null || app.dazzit.player.stream.isCatalogOnlyTrackId(track.id)) {
                add(SpotlightMenuAction("match", "Find YouTube Music match", Icons.AutoMirrored.Outlined.QueueMusic) {
                    recovery.matchTarget.value = track
                })
            }
            if (recovery.uiState.value.spotifyPlaylists.any { !it.isLikedSongs }) {
                add(SpotlightMenuAction("spotify_add", "Add to Spotify playlist", Icons.AutoMirrored.Outlined.PlaylistAdd) {
                    recovery.spotifyTarget.value = track
                })
            }
            if (track.videoId != null && track.artist.isNotBlank()) {
                add(SpotlightMenuAction("allow_artist", "Not AI · Allow artist", Icons.AutoMirrored.Outlined.PlaylistAdd) {
                    app.dazzit.player.stream.DiscoveryFilter.allow(track.artist)
                    recovery.setTransientStatus("Allowed ${track.artist}")
                })
            }
            addAll(menu.actions)
        })
    }
    val showOverlay = activeTarget != null && (visibleState || progress > 0.01f)
    val starRatings by StarRatingsStore.ratings.collectAsStateWithLifecycle()
    LaunchedEffect(menuContext, showOverlay) {
        if (showOverlay) {
            withContext(Dispatchers.IO) { StarRatingsStore.ensureLoaded(menuContext) }
        }
    }
    val blurDp = (22f * progress.coerceIn(0f, 1f)).dp
    val keysActive = usingDapKeys()
    val firstActionFocus = remember { FocusRequester() }
    LaunchedEffect(target, showOverlay, keysActive) {
        if (target != null && showOverlay && keysActive) {
            runCatching { firstActionFocus.requestFocus() }
        }
    }

    var hostHeightPx by remember { mutableIntStateOf(0) }
    var hostWidthPx by remember { mutableIntStateOf(0) }
    var measuredItemHeightPx by remember { mutableIntStateOf(0) }
    var measuredMenuHeightPx by remember { mutableIntStateOf(0) }

    BackHandler(enabled = target != null, onBack = onDismiss)

    CompositionLocalProvider(LocalSpotlightAnchorRegistry provides anchorRegistry) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .onSizeChanged {
                    hostWidthPx = it.width
                    hostHeightPx = it.height
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (blurDp > 0.4.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Modifier.blur(blurDp)
                        } else {
                            Modifier
                        },
                    ),
                content = content,
            )

            if (showOverlay && activeTarget != null) {
                val topInsetPx = WindowInsets.statusBars.getTop(density).toFloat() + with(density) { 12.dp.toPx() }
                val bottomInsetPx = WindowInsets.navigationBars.getBottom(density).toFloat() + with(density) { 14.dp.toPx() }
                val gapPx = with(density) { 10.dp.toPx() }
                val sidePadPx = with(density) { 20.dp.toPx() }

                val anchorRect = activeTarget.anchorBounds ?: anchorRegistry.get(activeTarget.track.id)
                val fallbackItemH = with(density) { 86.dp.toPx() }
                val fallbackMenuH = with(density) { (activeTarget.actions.size.coerceAtMost(8) * 50).dp.toPx() }
                val itemH = if (measuredItemHeightPx > 0) measuredItemHeightPx.toFloat() else (anchorRect?.height ?: fallbackItemH)
                val menuH = if (measuredMenuHeightPx > 0) measuredMenuHeightPx.toFloat() else fallbackMenuH
                val vpH = if (hostHeightPx > 0) hostHeightPx.toFloat() else 2000f

                val anchorStartTop = anchorRect?.top ?: ((vpH - itemH) * 0.46f)
                val layout = computeAnchoredMenuPlacement(
                    anchorTopPx = anchorStartTop,
                    anchorHeightPx = itemH,
                    menuHeightPx = menuH,
                    viewportHeightPx = vpH,
                    topInsetPx = topInsetPx,
                    bottomInsetPx = bottomInsetPx,
                    gapPx = gapPx,
                )

                val p = progress.coerceIn(0f, 1.08f)
                val clampedP = p.coerceIn(0f, 1f)
                val currentItemTopPx = anchorStartTop + (layout.itemTopPx - anchorStartTop) * clampedP
                val itemScale = 1f + 0.045f * p
                val menuOpensAbove = layout.menuTopPx < layout.itemTopPx
                val menuOriginY = if (menuOpensAbove) 1f else 0f
                val menuScale = 0.84f + 0.16f * p
                val menuSlideOffsetPx = (if (menuOpensAbove) 18f else -18f) * (1f - clampedP) * with(density) { 1.dp.toPx() }

                val horizontalPaddingDp = with(density) { sidePadPx.toDp() }
                val cardMaxWidthDp = 360.dp
                val overlayWidthPx = (hostWidthPx - sidePadPx * 2f).coerceAtLeast(100f)
                val desiredWidthPx = minOf(overlayWidthPx, with(density) { cardMaxWidthDp.toPx() })
                val itemStartX = if (anchorRect != null && anchorRect.width > 120f) {
                    anchorRect.left.coerceIn(sidePadPx, (hostWidthPx - desiredWidthPx - sidePadPx).coerceAtLeast(sidePadPx))
                } else {
                    ((hostWidthPx - desiredWidthPx) * 0.5f).coerceAtLeast(sidePadPx)
                }

                // Full-screen blurred-background scrim tap target to dismiss
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Color.Black.copy(
                                alpha = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.42f else 0.70f) * clampedP,
                            ),
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
                        .testTag("spotlight_context_menu_overlay"),
                )

                // Sharp, popped preview copy of the exact long-pressed track item
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 10.dp,
                    shadowElevation = (20f * clampedP).dp,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = itemStartX.roundToInt(),
                                y = currentItemTopPx.roundToInt(),
                            )
                        }
                        .widthIn(max = cardMaxWidthDp)
                        .fillMaxWidth()
                        .padding(end = if (anchorRect == null) horizontalPaddingDp * 2 else 0.dp)
                        .onSizeChanged { measuredItemHeightPx = it.height }
                        .graphicsLayer {
                            scaleX = itemScale
                            scaleY = itemScale
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f * clampedP),
                            RoundedCornerShape(18.dp),
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .testTag("spotlight_preview_card"),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                            ) {
                                if (activeTarget.track.coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = upgradeYouTubeArtworkUrl(activeTarget.track.coverUrl),
                                        contentDescription = activeTarget.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    StitchTrackArtwork(
                                        uri = activeTarget.track.uri,
                                        contentDescription = activeTarget.title,
                                        maxDimPx = 336,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = activeTarget.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (activeTarget.subtitle.isNotBlank()) {
                                    Text(
                                        text = activeTarget.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!activeTarget.badge.isNullOrBlank()) {
                                    Text(
                                        text = activeTarget.badge,
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (!activeTarget.track.isReferenceTone) {
                            val ratingKey = StarRatingsStore.trackKey(activeTarget.track)
                            if (ratingKey.isNotEmpty()) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                    thickness = app.dazzit.player.ui.hig.higHairline(),
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    StarRatingRow(
                                        rating = starRatings[ratingKey] ?: 0,
                                        onRatingChange = { stars ->
                                            StarRatingsStore.setRating(menuContext, ratingKey, stars)
                                        },
                                        modifier = Modifier.testTag("spotlight_star_rating_row"),
                                    )
                                }
                            }
                        }
                    }
                }

                // Attached Apple-smooth popup menu emerging from the shared edge
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.96f),
                    tonalElevation = 12.dp,
                    shadowElevation = (22f * clampedP).dp,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = itemStartX.roundToInt(),
                                y = (layout.menuTopPx + menuSlideOffsetPx).roundToInt(),
                            )
                        }
                        .widthIn(max = cardMaxWidthDp)
                        .fillMaxWidth()
                        .padding(end = if (anchorRect == null) horizontalPaddingDp * 2 else 0.dp)
                        .onSizeChanged { measuredMenuHeightPx = it.height }
                        .graphicsLayer {
                            alpha = clampedP
                            scaleX = menuScale
                            scaleY = menuScale
                            transformOrigin = TransformOrigin(0.5f, menuOriginY)
                        }
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            RoundedCornerShape(18.dp),
                        )
                        .dapFocusBoundary()
                        .testTag("spotlight_actions_card"),
                ) {
                    val menuScroll = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .dapScroll(menuScroll)
                            .verticalScroll(menuScroll),
                    ) {
                        activeTarget.actions.forEachIndexed { idx, action ->
                            val tint = if (action.isDestructive) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .then(if (idx == 0) Modifier.focusRequester(firstActionFocus) else Modifier)
                                    .clickable {
                                        onDismiss()
                                        action.onClick()
                                    }
                                    .padding(horizontal = 18.dp, vertical = 12.dp)
                                    .testTag("spotlight_action_${action.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (idx < 2) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = tint,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = action.icon,
                                    contentDescription = action.label,
                                    tint = if (action.isDestructive) tint else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (idx < activeTarget.actions.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
                                    thickness = app.dazzit.player.ui.hig.higHairline(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
