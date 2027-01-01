package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.glassIconShadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.GlassRim
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.rememberPlayerControlLayoutPrefs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlin.math.abs

/** The mini player's progress. Kept apart so a tick updates these two bars and nothing else. */
@Composable
private fun BoxScope.MiniplayerSeekFill(played: State<Float>, scrub: State<Float?>, fillModifier: Modifier = Modifier) {
    val progress = scrub.value ?: played.value
    if (progress <= 0.002f) return
    Box(
        modifier = fillModifier
            .fillMaxHeight()
            .fillMaxWidth(progress)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
    )
    Box(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .height(2.dp)
            .fillMaxWidth(progress)
            .background(MaterialTheme.colorScheme.primary),
    )
}

/**
 * Concentric corner radius for artwork nested inside a pill or rounded container:
 * `outerRadius = innerRadius + padding`, clamped to a full circle at half the artwork size.
 */
internal fun concentricArtworkRadius(
    containerHeight: Dp,
    padding: Dp,
    artworkSize: Dp,
): Dp {
    val innerRadius = (containerHeight.value / 2f - padding.value).coerceAtLeast(0f)
    return innerRadius.coerceAtMost(artworkSize.value / 2f).dp
}

/** Translucent tinted fill for mini-player transport buttons across both shells. */
internal fun transportPlayButtonColor(primary: Color, isDark: Boolean): Color =
    primary.copy(alpha = if (isDark) 0.24f else 0.18f)

/** Keep the transport glyph readable against the translucent tinted button. */
internal fun resolveTransportPlayTint(primary: Color, container: Color): Color {
    fun contrast(a: Color, b: Color): Float {
        val high = maxOf(a.luminance(), b.luminance())
        val low = minOf(a.luminance(), b.luminance())
        return (high + 0.05f) / (low + 0.05f)
    }
    return when {
        contrast(primary, container) >= 4.5f -> primary
        contrast(Color.White, container) >= contrast(Color.Black, container) -> Color.White
        else -> Color.Black
    }
}

internal data class CornerDockMargins(val end: Dp, val bottom: Dp)

// Mirror the portrait player's outer padding and the 4 dp inside PlayerTransportBar.
internal fun computePortraitPlaySwipeCornerMargins(
    isTinyScreen: Boolean,
    isShortWindow: Boolean,
    swipeEdgeDp: Float = 0f,
    swipeBottomDp: Float = 0f,
): CornerDockMargins = CornerDockMargins(
    end = (if (isTinyScreen) 10.dp else 20.dp) + 4.dp + swipeEdgeDp.dp,
    bottom = (if (isTinyScreen || isShortWindow) 8.dp else 20.dp) + 4.dp + swipeBottomDp.dp,
)

@Composable
internal fun rememberPortraitPlaySwipeCornerMargins(): CornerDockMargins {
    val adaptive = LocalDazzitAdaptive.current
    val prefs = rememberPlayerControlLayoutPrefs()
    return remember(adaptive.isTinyScreen, adaptive.isShortWindow, prefs.swipeEdgeDp, prefs.swipeBottomDp) {
        computePortraitPlaySwipeCornerMargins(
            isTinyScreen = adaptive.isTinyScreen,
            isShortWindow = adaptive.isShortWindow,
            swipeEdgeDp = prefs.swipeEdgeDp.toFloat(),
            swipeBottomDp = prefs.swipeBottomDp.toFloat(),
        )
    }
}

internal fun Modifier.miniplayerFrame(landscape: Boolean): Modifier =
    if (landscape) {
        fillMaxWidth()
            .wrapContentWidth(Alignment.End)
            .widthIn(min = HigSpacing.minTouch * 2 + HigSpacing.x3, max = 260.dp)
    } else this

/**
 * Shared Stitch miniplayer card rendered identically on Home, Library, and Settings.
 * Tap body -> open Now Playing; swipe horizontal -> next / previous; shuffle + play/pause on right.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun StitchMiniplayerCard(
    track: LibraryTrack?,
    isPlaying: Boolean,
    onOpenNowPlaying: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    onSeekTo: (Long) -> Unit = {},
    ownerTab: PrimaryNavTab? = null,
    shareTransitionEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** The height of the buttons it sits beside, so both end level. */
    minHeight: Dp = 0.dp,
) {
    val adaptive = LocalDazzitAdaptive.current
    if (LocalAppUiShell.current == AppUiShell.OBBY) {
        ObbyFloatingMiniplayer(
            track = track,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            onOpenNowPlaying = onOpenNowPlaying,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onTogglePlayPause = onTogglePlayPause,
            onDismissMiniplayer = onDismissMiniplayer,
            coverUrl = track?.coverUrl.orEmpty(),
            isUnavailable = track != null && app.dazzit.player.core.UnavailableTracksStore.isUnavailable(track.id, track.videoId),
            modifier = modifier,
            minHeight = minHeight,
        )
        return
    }
    val motion = LocalDazzitMotion.current
    val haptic = LocalHapticFeedback.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val isShort = adaptive.isShortWindow
    val isMini = isShort || adaptive.isLandscape || adaptive.miniplayerMinHeight < 58.dp
    val contentPadding = if (isShort) 4.dp else if (isMini) 6.dp else 8.dp
    val actionWidth = if (isShort) HigSpacing.minTouch else if (isMini) 48.dp else 56.dp
    val artSize = if (isShort) 36.dp else if (isMini) 38.dp else 48.dp
    val playDiameter = if (isShort) 36.dp else if (isMini) 38.dp else 44.dp
    val isPixelShell = LocalAppUiShell.current == AppUiShell.PIXEL && !liquidSurfaceActive()
    val pillHeight = maxOf(adaptive.miniplayerMinHeight, artSize + contentPadding * 2f, minHeight)
    val artworkCorner = if (isPixelShell) 6.dp else concentricArtworkRadius(pillHeight, contentPadding, artSize)
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f
    val playCircleBg = transportPlayButtonColor(primaryColor, isDarkSurface)
    val playIconTint = remember(primaryColor, playCircleBg, surfaceColor) {
        resolveTransportPlayTint(primaryColor, playCircleBg.compositeOver(surfaceColor))
    }
    // Beside Library's tools a phone leaves little width. The cover and title matter more than Shuffle there.
    var cardWidth by remember { mutableIntStateOf(0) }
    val narrow = cardWidth > 0 && cardWidth < with(LocalDensity.current) { 220.dp.roundToPx() }
    val latestOpen by rememberUpdatedState(onOpenNowPlaying)
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestShuffle by rememberUpdatedState(onShufflePlay)
    val latestToggle by rememberUpdatedState(onTogglePlayPause)
    val latestDismiss by rememberUpdatedState(onDismissMiniplayer)
    val latestDurationMs by rememberUpdatedState(durationMs.takeIf { it > 0L } ?: (track?.durationMs ?: 0L))
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val canShareMorph = shareTransitionEnabled && sharedCtx != null && (ownerTab == null || sharedCtx.activeSourceTab == ownerTab)

    val played = rememberPlayedFraction(positionMs, if (durationMs > 0L) durationMs else (track?.durationMs ?: 0L))
    val scrubProgressState = remember { mutableStateOf<Float?>(null) }

    @Composable
    fun MiniplayerCardBody(animatedVisibilityScope: AnimatedVisibilityScope?) {
        val cardShape = if (isPixelShell) RoundedCornerShape(2.dp) else CircleShape
        val containerBoundsSpec = remember(motion.enabled, motion.clampedSpeed) {
            if (!motion.enabled) {
                tween<Rect>(1)
            } else {
                val speed = motion.clampedSpeed
                spring(
                    dampingRatio = 0.88f,
                    stiffness = (420f * speed * speed).coerceIn(220f, 1800f),
                    visibilityThreshold = Rect.VisibilityThreshold,
                )
            }
        }
        val containerSharedMod = if (canShareMorph && animatedVisibilityScope != null && sharedCtx.transitionStyle != MiniplayerTransitionStyle.PAINT_DROPLET) {
            with(sharedCtx.sharedTransitionScope) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "player_container"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    enter = fadeIn(motion.microSpringSpec()),
                    exit = fadeOut(motion.microSpringSpec()),
                    boundsTransform = { _, _ -> containerBoundsSpec },
                    clipInOverlayDuringTransition = OverlayClip(cardShape),
                )
            }
        } else {
            Modifier
        }
        val artworkSharedMod = rememberPlayerArtworkSharedModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = animatedVisibilityScope,
            enabled = canShareMorph,
            startRadiusDp = artworkCorner.value,
        )

        NavigationGlass(
            modifier = modifier.miniplayerFrame(adaptive.isLandscape)
                .then(containerSharedMod)
                .fillMaxWidth()
                .onSizeChanged { cardWidth = it.width }
                .testTag("miniplayer_card"),
            shape = cardShape,
            style = LiquidGlassStyle.MiniPlayer,
            coverTinted = true,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = pillHeight).height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Full miniplayer body left of Shuffle acts as a live scrubbable seekbar while keeping exact size.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics {
                            onClick(label = "Open player") {
                                latestOpen()
                                true
                            }
                            customActions = listOf(
                                CustomAccessibilityAction("Open player") { latestOpen(); true },
                                CustomAccessibilityAction("Next track") { latestNext(); true },
                                CustomAccessibilityAction("Previous track") { latestPrev(); true },
                                CustomAccessibilityAction("Dismiss mini player") { latestDismiss(); true },
                            )
                        }
                        .dapButton { latestOpen() }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { latestOpen() })
                        }
                        .pointerInput(Unit) {
                            val tracker = VelocityTracker()
                            var dragX = 0f
                            var dragY = 0f
                            var scrubbing = false
                            val slopPx = 10.dp.toPx()
                            detectDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    dragX = 0f
                                    dragY = 0f
                                    scrubbing = false
                                },
                                onDragCancel = {
                                    dragX = 0f
                                    dragY = 0f
                                    scrubbing = false
                                    scrubProgressState.value = null
                                },
                                onDrag = { change, drag ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    dragX += drag.x
                                    dragY += drag.y
                                    val dur = latestDurationMs
                                    if (dur > 0L && size.width > 0 && (scrubbing || (abs(dragX) > slopPx && abs(dragX) >= abs(dragY)))) {
                                        scrubbing = true
                                        val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        scrubProgressState.value = ratio
                                        latestOnSeekTo((ratio * dur).toLong())
                                    }
                                },
                                onDragEnd = {
                                    val vy = tracker.calculateVelocity().y
                                    if (!scrubbing && abs(dragY) > abs(dragX) && (dragY < -36f || vy < -700f)) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestDismiss()
                                    }
                                    scrubbing = false
                                    scrubProgressState.value = null
                                    dragX = 0f
                                    dragY = 0f
                                },
                            )
                        }
                        .testTag("miniplayer_body"),
                ) {
                    // Subtle full-body seekbar progress fill behind track metadata
                    MiniplayerSeekFill(played, scrubProgressState, Modifier.testTag("miniplayer_seek_fill"))

                    AnimatedContent(
                        targetState = track,
                        transitionSpec = {
                            if (!motion.enabled) {
                                fadeIn(motion.microSpringSpec()) togetherWith fadeOut(motion.microSpringSpec())
                            } else {
                                (fadeIn(motion.microSpringSpec()) + scaleIn(motion.microSpringSpec(), initialScale = 0.98f)) togetherWith
                                    fadeOut(motion.microSpringSpec())
                            }
                        },
                        label = "miniplayerTrack",
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                    ) { currentTrack ->
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isMini || narrow) 8.dp else 12.dp),
                        ) {
                            StitchTrackArtwork(
                                uri = currentTrack?.uri,
                                contentDescription = currentTrack?.let { "${it.title} artwork" } ?: "Track artwork",
                                maxDimPx = if (isMini) 128 else 192,
                                coverUrl = currentTrack?.coverUrl.orEmpty(),
                                isUnavailable = currentTrack != null && app.dazzit.player.core.UnavailableTracksStore.isUnavailable(currentTrack.id, currentTrack.videoId),
                                modifier = Modifier
                                    .sizeIn(maxWidth = artSize, maxHeight = artSize)
                                    .aspectRatio(1f)
                                    .onGloballyPositioned { coords ->
                                        if (canShareMorph && coords.size.width > 0 && coords.size.height > 0) {
                                            sharedCtx?.onMiniplayerArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                                        }
                                    }
                                    .then(artworkSharedMod)
                                    .clip(RoundedCornerShape(artworkCorner))
                                    .clickable(onClick = { latestOpen() })
                                    .testTag("miniplayer_artwork"),
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(if (isShort) 0.dp else if (isMini) 2.dp else 4.dp),
                            ) {
                                Text(
                                    text = currentTrack?.title ?: "No Track",
                                    style = MaterialTheme.typography.labelLarge.copy(shadow = GlassTextShadow),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = currentTrack?.artist ?: "Select Track",
                                    style = MonoSmStyle.copy(shadow = GlassTextShadow),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Shuffle button (tap = shuffle, swipe left = prev, swipe right = next)
                if (!adaptive.isLandscape && !narrow) Box(
                    modifier = Modifier
                        .width(actionWidth)
                        .fillMaxHeight()
                        .applePressScale(0.92f)
                        .dapButton { latestShuffle() }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { latestShuffle() })
                        }
                        .pointerInput(Unit) {
                            val tracker = VelocityTracker()
                            var dragX = 0f
                            detectDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    dragX = 0f
                                },
                                onDragCancel = { dragX = 0f },
                                onDrag = { change, drag ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    dragX += drag.x
                                },
                                onDragEnd = {
                                    val vx = tracker.calculateVelocity().x
                                    when {
                                        dragX < -24f || vx < -500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestPrev()
                                        }
                                        dragX > 24f || vx > 500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestNext()
                                        }
                                    }
                                    dragX = 0f
                                },
                            )
                        }
                        .testTag("miniplayer_shuffle_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shuffle,
                        contentDescription = "Shuffle all tracks (swipe left or right to skip)",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(22.dp)
                            .glassIconShadow(),
                    )
                }

                // Circular translucent play / pause transport (tap = play/pause, swipe left = prev, swipe right = next)
                Box(
                    modifier = Modifier
                        .width(actionWidth)
                        .fillMaxHeight()
                        .applePressScale(0.92f)
                        .rateSongOnHold()
                        .semantics { onClick { latestToggle(); true } }
                        .dapButton { latestToggle() }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { latestToggle() })
                        }
                        .pointerInput(Unit) {
                            val tracker = VelocityTracker()
                            var dragX = 0f
                            detectDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    dragX = 0f
                                },
                                onDragCancel = { dragX = 0f },
                                onDrag = { change, drag ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    dragX += drag.x
                                },
                                onDragEnd = {
                                    val vx = tracker.calculateVelocity().x
                                    when {
                                        dragX < -24f || vx < -500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestPrev()
                                        }
                                        dragX > 24f || vx > 500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestNext()
                                        }
                                    }
                                    dragX = 0f
                                },
                            )
                        }
                        .testTag("miniplayer_play_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(playDiameter)
                            .clip(CircleShape)
                            .background(playCircleBg)
                            .border(1.dp, GlassRim, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = isPlaying,
                            transitionSpec = {
                                if (!motion.enabled) {
                                    fadeIn(motion.microSpringSpec()) togetherWith fadeOut(motion.microSpringSpec())
                                } else {
                                    (scaleIn(motion.microSpringSpec(), initialScale = 0.72f) + fadeIn(motion.microSpringSpec())) togetherWith
                                        (scaleOut(motion.microSpringSpec(), targetScale = 0.72f) + fadeOut(motion.microSpringSpec()))
                                }
                            },
                            label = "miniplayerPlayIcon",
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playing) "Pause playback (swipe left or right to skip)" else "Resume playback (swipe left or right to skip)",
                                tint = playIconTint,
                                modifier = Modifier
                                    .size(if (isMini) 20.dp else 22.dp)
                                    .glassIconShadow(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (canShareMorph) {
        AnimatedVisibility(
            visible = !sharedCtx.isExpanded,
            enter = fadeIn(motion.microSpringSpec()),
            exit = fadeOut(motion.microSpringSpec()),
        ) {
            MiniplayerCardBody(animatedVisibilityScope = this)
        }
    } else {
        MiniplayerCardBody(animatedVisibilityScope = null)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun StitchCompactNavMiniplayer(
    track: LibraryTrack?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onOpenNowPlaying: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onTogglePlayPause: () -> Unit,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val latestOpenNowPlaying by rememberUpdatedState(onOpenNowPlaying)
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestShuffle by rememberUpdatedState(onShufflePlay)
    val latestToggle by rememberUpdatedState(onTogglePlayPause)
    val latestDurationMs by rememberUpdatedState(durationMs.takeIf { it > 0L } ?: (track?.durationMs ?: 0L))
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    val played = rememberPlayedFraction(positionMs, if (durationMs > 0L) durationMs else (track?.durationMs ?: 0L))
    val scrubProgressState = remember { mutableStateOf<Float?>(null) }
    val cardShape = CircleShape
    val compactPillHeight = 42.dp
    val compactPadding = 4.dp
    val compactArtSize = 34.dp
    val artworkCorner = concentricArtworkRadius(compactPillHeight, compactPadding, compactArtSize)
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f
    val playCircleBg = transportPlayButtonColor(primaryColor, isDarkSurface)
    val playIconTint = remember(primaryColor, playCircleBg, surfaceColor) {
        resolveTransportPlayTint(primaryColor, playCircleBg.compositeOver(surfaceColor))
    }
    val navContainerBoundsSpec = remember(motion.enabled, motion.clampedSpeed) {
        if (!motion.enabled) {
            tween<Rect>(1)
        } else {
            val speed = motion.clampedSpeed
            spring(
                dampingRatio = 0.88f,
                stiffness = (420f * speed * speed).coerceIn(220f, 1800f),
                visibilityThreshold = Rect.VisibilityThreshold,
            )
        }
    }
    val containerSharedMod = if (sharedCtx != null && animatedVisibilityScope != null && sharedCtx.transitionStyle != MiniplayerTransitionStyle.PAINT_DROPLET) {
        with(sharedCtx.sharedTransitionScope) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "player_container"),
                animatedVisibilityScope = animatedVisibilityScope,
                enter = fadeIn(motion.microSpringSpec()),
                exit = fadeOut(motion.microSpringSpec()),
                boundsTransform = { _, _ -> navContainerBoundsSpec },
                clipInOverlayDuringTransition = OverlayClip(cardShape),
            )
        }
    } else {
        Modifier
    }
    val artworkSharedMod = rememberPlayerArtworkSharedModifier(
        sharedCtx = sharedCtx,
        animatedVisibilityScope = animatedVisibilityScope,
        enabled = true,
        startRadiusDp = artworkCorner.value,
    )

    Row(
        modifier = modifier
            .then(containerSharedMod)
            .clip(cardShape)
            .testTag("nav_morphed_miniplayer"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics {
                    onClick(label = "Open player") {
                        latestOpenNowPlaying()
                        true
                    }
                }
                .dapButton { latestOpenNowPlaying() }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestOpenNowPlaying() })
                }
                .pointerInput(Unit) {
                    var dragX = 0f
                    var dragY = 0f
                    var scrubbing = false
                    detectDragGestures(
                        onDragStart = {
                            dragX = 0f
                            dragY = 0f
                            scrubbing = false
                        },
                        onDragCancel = {
                            scrubbing = false
                            scrubProgressState.value = null
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            dragX += drag.x
                            dragY += drag.y
                            val dur = latestDurationMs
                            if (dur > 0L && size.width > 0 && (scrubbing || (abs(dragX) > 10f && abs(dragX) >= abs(dragY)))) {
                                scrubbing = true
                                val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                scrubProgressState.value = ratio
                                latestOnSeekTo((ratio * dur).toLong())
                            }
                        },
                        onDragEnd = {
                            scrubbing = false
                            scrubProgressState.value = null
                        },
                    )
                }
                .testTag("nav_morphed_miniplayer_body"),
            contentAlignment = Alignment.CenterStart,
        ) {
            MiniplayerSeekFill(played, scrubProgressState)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 42.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StitchTrackArtwork(
                    uri = track?.uri,
                    contentDescription = track?.let { "${it.title} artwork" } ?: "Track artwork",
                    maxDimPx = 128,
                    coverUrl = track?.coverUrl.orEmpty(),
                    isUnavailable = track != null && app.dazzit.player.core.UnavailableTracksStore.isUnavailable(track.id, track.videoId),
                    modifier = Modifier
                        .size(compactArtSize)
                        .onGloballyPositioned { coords ->
                            if (coords.size.width > 0 && coords.size.height > 0) {
                                sharedCtx?.onMiniplayerArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                            }
                        }
                        .then(artworkSharedMod)
                        .clip(RoundedCornerShape(artworkCorner))
                        .clickable { latestOpenNowPlaying() }
                        .testTag("nav_morphed_miniplayer_artwork"),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track?.title ?: "No Track",
                        style = MaterialTheme.typography.labelMedium.copy(shadow = GlassTextShadow),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist ?: "Select Track",
                        style = MonoSmStyle.copy(shadow = GlassTextShadow),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .width(44.dp)
                .fillMaxHeight()
                .applePressScale(0.92f)
                .dapButton { latestShuffle() }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestShuffle() })
                }
                .pointerInput(Unit) {
                    var dragX = 0f
                    detectDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragCancel = { dragX = 0f },
                        onDrag = { change, drag ->
                            change.consume()
                            dragX += drag.x
                        },
                        onDragEnd = {
                            if (dragX < -24f) latestPrev()
                            else if (dragX > 24f) latestNext()
                            dragX = 0f
                        },
                    )
                }
                .testTag("nav_morphed_shuffle_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Shuffle,
                contentDescription = "Shuffle tracks (swipe left or right to skip)",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(18.dp)
                    .glassIconShadow(),
            )
        }

        Box(
            modifier = Modifier
                .width(48.dp)
                .fillMaxHeight()
                .applePressScale(0.92f)
                .rateSongOnHold()
                .semantics { onClick { latestToggle(); true } }
                .dapButton { latestToggle() }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestToggle() })
                }
                .pointerInput(Unit) {
                    var dragX = 0f
                    detectDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragCancel = { dragX = 0f },
                        onDrag = { change, drag ->
                            change.consume()
                            dragX += drag.x
                        },
                        onDragEnd = {
                            if (dragX < -24f) latestPrev()
                            else if (dragX > 24f) latestNext()
                            dragX = 0f
                        },
                    )
                }
                .testTag("nav_morphed_play_button"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(compactArtSize)
                    .clip(CircleShape)
                    .background(playCircleBg)
                    .border(1.dp, GlassRim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        if (!motion.enabled) {
                            fadeIn(motion.microSpringSpec()) togetherWith fadeOut(motion.microSpringSpec())
                        } else {
                            (scaleIn(motion.microSpringSpec(), initialScale = 0.72f) + fadeIn(motion.microSpringSpec())) togetherWith
                                (scaleOut(motion.microSpringSpec(), targetScale = 0.72f) + fadeOut(motion.microSpringSpec()))
                        }
                    },
                    label = "navMorphedPlayIcon",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause playback" else "Resume playback",
                        tint = playIconTint,
                        modifier = Modifier
                            .size(20.dp)
                            .glassIconShadow(),
                    )
                }
            }
        }
    }
}
