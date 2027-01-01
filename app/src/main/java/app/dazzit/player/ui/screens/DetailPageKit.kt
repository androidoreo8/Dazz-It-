package app.dazzit.player.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AnimatedPlayingThumbnailOverlay
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.BatchSelectionCheckBadge
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.artworkLoadingShimmer
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.coverTint
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.ArtistAvatarShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import app.dazzit.player.ui.theme.rememberArtworkPalette

/* Shared pieces of the artist, album and station pages. */

private val DetailBarHeight = 56.dp
private val DetailCollapseRange = 160.dp

@Composable
internal fun detailBackground(): Color =
    if (LocalAppUiShell.current == AppUiShell.OBBY) rememberHigColors().groupedBackground
    else MaterialTheme.colorScheme.surface

/** The artwork's colour, weakened until page text stays readable on it in light and dark. */
@Composable
internal fun rememberDetailTint(track: LibraryTrack?): Color {
    if (track == null || LocalDeepPerformanceMode.current) return Color.Transparent
    val coverUrl = track.coverUrl.takeIf { it.isNotBlank() }
    val palette = rememberArtworkPalette(track.uri.takeIf { coverUrl == null }, coverUrl, track.id)
    val surface = MaterialTheme.colorScheme.surface
    val text = MaterialTheme.colorScheme.onSurface
    val motion = LocalDazzitMotion.current
    val tint by animateColorAsState(
        targetValue = if (palette.isSampled) coverTint(palette.dominant, surface, text).wash else Color.Transparent,
        animationSpec = motion.smoothSpringSpec(),
        label = "detailTint",
    )
    return tint
}

@Composable
internal fun DetailArt(
    track: LibraryTrack?,
    description: String?,
    maxDimPx: Int,
    modifier: Modifier = Modifier,
) {
    val url = track?.coverUrl.orEmpty()
    StitchTrackArtwork(
        uri = if (url.isBlank()) track?.uri else null,
        contentDescription = description,
        modifier = modifier,
        maxDimPx = maxDimPx,
        coverUrl = url,
    )
}

/** Back, the page title once the header has scrolled away, and one menu for everything else. */
@Composable
internal fun BoxScope.DetailTopBar(
    title: String,
    listState: LazyListState,
    tint: Color,
    onBack: () -> Unit,
    backTag: String,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    val animate = LocalDazzitMotion.current.enabled
    val rangePx = with(LocalDensity.current) { DetailCollapseRange.roundToPx() }
    val collapse = remember(listState, rangePx, animate) {
        derivedStateOf {
            headerCollapse(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, rangePx, animate)
        }
    }
    val surface = detailBackground()
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .widthIn(max = LocalDazzitAdaptive.current.contentMaxWidth)
            .fillMaxWidth(),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = collapse.value }
                .background(surface)
                .background(tint),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = DetailBarHeight)
                .padding(horizontal = HigSpacing.x1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(HigSpacing.x6).testTag(backTag)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // The header already reads the title aloud.
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = HigSpacing.x1)
                    .graphicsLayer { alpha = collapse.value }
                    .clearAndSetSemantics {},
            )
            if (menu == null) {
                Spacer(Modifier.size(HigSpacing.x6))
            } else {
                var open by remember { mutableStateOf(false) }
                Box {
                    IconButton(
                        onClick = { open = true },
                        modifier = Modifier.size(HigSpacing.x6).testTag("detail_more_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreHoriz,
                            contentDescription = "More actions",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    HigPopoverMenu(expanded = open, onDismissRequest = { open = false }, alignEnd = true) {
                        menu { open = false }
                    }
                }
            }
        }
    }
}

/**
 * Artwork, name, facts, Play and Shuffle. It keeps the same shape while songs load, so nothing
 * below it moves when they arrive. Wide windows put the artwork beside the text.
 */
@Composable
internal fun DetailHeader(
    listState: LazyListState,
    tint: Color,
    art: @Composable (Modifier) -> Unit,
    artShape: Shape,
    kicker: String,
    title: String,
    titleTag: String,
    meta: String,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    playTag: String,
    shuffleTag: String,
    subtitle: (@Composable () -> Unit)? = null,
) {
    val adaptive = LocalDazzitAdaptive.current
    val animate = LocalDazzitMotion.current.enabled
    val rangePx = with(LocalDensity.current) { DetailCollapseRange.roundToPx() }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to tint, 0.7f to tint, 1f to Color.Transparent)),
    ) {
        val wide = maxWidth >= 600.dp || (adaptive.isLandscape && maxWidth >= 480.dp)
        val artSize = if (wide) {
            min(184.dp, adaptive.heightDp * 0.42f).coerceAtLeast(96.dp)
        } else {
            min(min(232.dp, maxWidth * 0.62f), adaptive.heightDp * 0.3f).coerceAtLeast(96.dp)
        }
        val align = if (wide) Alignment.Start else Alignment.CenterHorizontally
        val textAlign = if (wide) TextAlign.Start else TextAlign.Center

        val artwork: @Composable () -> Unit = {
            art(
                Modifier
                    .size(artSize)
                    .graphicsLayer {
                        if (animate && listState.firstVisibleItemIndex == 0) {
                            val f = headerCollapse(0, listState.firstVisibleItemScrollOffset, rangePx, true)
                            alpha = 1f - 0.7f * f
                            scaleX = 1f - 0.12f * f
                            scaleY = scaleX
                        }
                    }
                    .clip(artShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
        }
        val details: @Composable ColumnScope.() -> Unit = {
            Text(text = kicker, style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = EditorialDisplayFontFamily,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = textAlign,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(titleTag).semantics { heading() },
            )
            subtitle?.invoke()
            Text(
                // A blank line holds the height until the facts are known.
                text = meta.ifBlank { " " },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(top = HigSpacing.x1),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                HigButton(
                    text = "Play",
                    onClick = onPlay,
                    enabled = canPlay,
                    size = HigButtonSize.Large,
                    leadingIcon = Icons.Filled.PlayArrow,
                    modifier = Modifier.weight(1f).testTag(playTag),
                )
                HigButton(
                    text = "Shuffle",
                    onClick = onShuffle,
                    enabled = canPlay,
                    style = HigButtonStyle.Tinted,
                    size = HigButtonSize.Large,
                    leadingIcon = Icons.Outlined.Shuffle,
                    modifier = Modifier.weight(1f).testTag(shuffleTag),
                )
            }
        }

        val frame = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = adaptive.horizontalPadding)
            .padding(top = DetailBarHeight, bottom = HigSpacing.x2)
        if (wide) {
            Row(
                modifier = frame,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                artwork()
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = align,
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
                    content = details,
                )
            }
        } else {
            Column(
                modifier = frame,
                horizontalAlignment = align,
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                artwork()
                details()
            }
        }
    }
}

/** One song: its number or artwork, title, second line, length and menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailTrackRow(
    track: LibraryTrack,
    subtitle: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isSelected: Boolean,
    batchMode: Boolean,
    horizontalPadding: Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
) {
    val background = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
        isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = (horizontalPadding - HigSpacing.x1).coerceAtLeast(HigSpacing.half))
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .heightIn(min = 56.dp)
            .spotlightAnchorBounds(track.id)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onClickLabel = if (batchMode) "Select" else "Play",
                onLongClickLabel = "More actions",
            )
            .semantics { if (isCurrent) stateDescription = if (isPlaying) "Now playing" else "Paused" }
            .padding(start = HigSpacing.x1, top = HigSpacing.half, bottom = HigSpacing.half),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        BatchSelectionCheckBadge(selected = isSelected, visible = batchMode)
        Box(
            modifier = if (number == null) {
                Modifier.size(HigSpacing.minTouch).clip(AlbumCoverShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            } else {
                Modifier.defaultMinSize(minWidth = 32.dp, minHeight = 32.dp).clip(RoundedCornerShape(6.dp))
            },
            contentAlignment = Alignment.Center,
        ) {
            if (number == null) {
                DetailArt(track, description = null, maxDimPx = 192, modifier = Modifier.fillMaxSize())
            } else if (!isCurrent) {
                Text(
                    text = "$number",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (isCurrent) {
                AnimatedPlayingThumbnailOverlay(
                    isPlaying = isPlaying,
                    modifier = Modifier.matchParentSize(),
                    barColor = if (number == null) Color.White else MaterialTheme.colorScheme.primary,
                    scrimAlpha = if (number == null) 0.46f else 0.14f,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (track.durationMs > 0L) {
            Text(
                text = formatDurationMs(track.durationMs),
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        IconButton(onClick = onMore, enabled = !batchMode, modifier = Modifier.size(HigSpacing.x6)) {
            Icon(
                imageVector = Icons.Outlined.MoreHoriz,
                contentDescription = "More actions for ${track.title}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun DetailSectionTitle(
    text: String,
    horizontalPadding: Dp,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(top = HigSpacing.x2)
            .heightIn(min = HigSpacing.minTouch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = EditorialDisplayFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel) }
    }
}

/** A release on a horizontal shelf. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailShelfCard(
    title: String,
    subtitle: String,
    track: LibraryTrack,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(132.dp)
            .applePressScale(0.96f)
            .clip(RoundedCornerShape(10.dp))
            .spotlightAnchorBounds(track.id)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
    ) {
        DetailArt(
            track = track,
            description = null,
            maxDimPx = 384,
            modifier = Modifier
                .size(132.dp)
                .clip(AlbumCoverShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A stand-in for header art while the songs that would name it are still loading. */
@Composable
internal fun DetailArtPlaceholder(modifier: Modifier, shape: Shape = AlbumCoverShape) {
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .artworkLoadingShimmer(loading = true, artMissing = false, showMissingNote = false),
    )
}

internal val DetailRoundArt: Shape = ArtistAvatarShape

/** Rows shaped like the songs that are coming. */
@Composable
internal fun DetailSkeleton(horizontalPadding: Dp, numbered: Boolean, rows: Int = 6) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .semantics(mergeDescendants = true) { contentDescription = "Loading songs" },
        verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
    ) {
        repeat(rows) {
            Row(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                DetailArtPlaceholder(Modifier.size(if (numbered) 32.dp else HigSpacing.minTouch))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    DetailArtPlaceholder(Modifier.fillMaxWidth(0.68f).height(14.dp), RoundedCornerShape(4.dp))
                    DetailArtPlaceholder(Modifier.fillMaxWidth(0.42f).height(10.dp), RoundedCornerShape(4.dp))
                }
            }
        }
    }
}

@Composable
internal fun DetailMessage(
    title: String,
    body: String,
    horizontalPadding: Dp,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = HigSpacing.x3)
            .testTag("detail_message"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            HigButton(
                text = "Retry",
                onClick = onRetry,
                style = HigButtonStyle.Tinted,
                size = HigButtonSize.Large,
                modifier = Modifier.testTag("detail_retry_btn"),
            )
        }
    }
}

/** What to show in place of the song list. Nothing when [status] is ready. */
@Composable
internal fun DetailStatusBody(
    status: DetailStatus,
    horizontalPadding: Dp,
    numbered: Boolean,
    emptyTitle: String,
    emptyBody: String,
    onRetry: () -> Unit,
) {
    when (status) {
        DetailStatus.READY -> Unit
        DetailStatus.LOADING -> DetailSkeleton(horizontalPadding, numbered)
        DetailStatus.OFFLINE -> DetailMessage("You're offline", "Connect to load these songs.", horizontalPadding, onRetry)
        DetailStatus.FAILED -> DetailMessage("Couldn't load songs", "Try again in a moment.", horizontalPadding, onRetry)
        DetailStatus.EMPTY -> DetailMessage(emptyTitle, emptyBody, horizontalPadding)
    }
}
