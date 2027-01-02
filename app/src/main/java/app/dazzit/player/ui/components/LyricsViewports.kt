package app.dazzit.player.ui.components

import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import app.dazzit.player.ui.hig.cardVeil
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Shadow
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.hardware.CjkLanguageContext
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs

/** Lets lines dissolve at the top and bottom instead of being cut by an invisible edge. */
internal fun Modifier.softLyricEdges(): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithCache {
        val edge = (24.dp.toPx() / size.height.coerceAtLeast(1f)).coerceIn(0f, 0.2f)
        val mask = Brush.verticalGradient(
            0f to Color.Transparent, edge to Color.Black, 1f - edge to Color.Black, 1f to Color.Transparent,
        )
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
    }


@Composable
internal fun LyricsStyleBackdrop(
    style: LyricsWindowStyle,
    track: LibraryTrack?,
    canvasBackdropEnabled: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val allowBackdropBlur = canvasBackdropEnabled && !LocalDeepPerformanceMode.current
    val systemOff = systemMotionOff()
    val animateArtwork = allowBackdropBlur && isPlaying && !systemOff && LocalDazzitMotion.current.enabled &&
        (style == LyricsWindowStyle.APPLE_MUSIC || style == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE ||
            style == LyricsWindowStyle.MINIMAL_SINGLE_LINE || style == LyricsWindowStyle.KARAOKE_STAGE ||
            style == LyricsWindowStyle.CINEMA)
    // Pausing leaves the picture where it is, and playing carries on from there.
    val breathScale = remember { Animatable(1.10f) }
    val breathShift = remember { Animatable(0f) }
    LaunchedEffect(animateArtwork, style) {
        if (!animateArtwork) return@LaunchedEffect
        launch {
            while (true) {
                breathScale.animateTo(1.18f, tween(durationMillis = 8500, easing = FastOutSlowInEasing))
                breathScale.animateTo(1.08f, tween(durationMillis = 8500, easing = FastOutSlowInEasing))
            }
        }
        if (style == LyricsWindowStyle.CINEMA) {
            breathShift.animateTo(0f, tween(durationMillis = 1200, easing = FastOutSlowInEasing))
        } else {
            while (true) {
                breathShift.animateTo(14f, tween(durationMillis = 10500, easing = FastOutSlowInEasing))
                breathShift.animateTo(-14f, tween(durationMillis = 10500, easing = FastOutSlowInEasing))
            }
        }
    }
    val artworkMotion = Modifier.graphicsLayer {
        scaleX = breathScale.value
        scaleY = breathScale.value
        translationY = breathShift.value
    }
    val flat = lyricsStageColor(style)
    val showArtwork = allowBackdropBlur && (flat == null || style == LyricsWindowStyle.KARAOKE_STAGE || style == LyricsWindowStyle.CINEMA)
    // Nothing to add: the player's own background already fills the screen.
    if (flat == null && !showArtwork) return
    Box(modifier.fillMaxSize().clipToBounds()) {
        if (showArtwork) {
            StitchTrackArtwork(
                uri = track?.uri,
                coverUrl = track?.coverUrl.orEmpty(),
                contentDescription = null,
                maxDimPx = 420,
                modifier = Modifier.fillMaxSize().then(artworkMotion)
                    .blur(if (style == LyricsWindowStyle.CINEMA) 12.dp else 34.dp),
            )
        }
        // One even tone, so there is no light or dark band behind the words.
        val veil = when {
            flat == null -> MaterialTheme.colorScheme.surface.copy(alpha = 0.66f)
            showArtwork -> flat.copy(alpha = if (style == LyricsWindowStyle.CINEMA) 0.68f else 0.84f)
            else -> flat
        }
        Box(Modifier.fillMaxSize().background(veil))
    }
}


@Composable
internal fun MultiLineLyricsListViewport(
    lyrics: TrackLyrics,
    listState: androidx.compose.foundation.lazy.LazyListState,
    scrollLine: Int,
    activeLineIdx: Int,
    wordPosition: State<Long>,
    controlsVisible: Boolean,
    windowStyle: LyricsWindowStyle,
    behavior: LyricsBehaviorConfig,
    wordStyle: LyricsAnimationStyle?,
    fontScale: Float,
    centerAligned: Boolean,
    autoRomanize: Boolean,
    swapRomanizationAsMain: Boolean = false,
    romanizedLinesMap: Map<String, String>,
    songLanguageContext: CjkLanguageContext,
    onSeekTo: (Long) -> Unit,
    onLongPressLine: ((Int) -> Unit)? = null,
    reading: Boolean = false,
) {
    // Apple Music & Spotify default strongly left-aligned unless user overrides explicitly via centered mode
    val partner = remember(lyrics, windowStyle) {
        if (windowStyle == LyricsWindowStyle.DUET) duetPartner(lyrics.lines) else null
    }
    val centeredScroll = windowStyle.classic || windowStyle == LyricsWindowStyle.APPLE_MUSIC || partner != null
    val stylePrefersStart = windowStyle == LyricsWindowStyle.APPLE_MUSIC ||
        windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE ||
        windowStyle == LyricsWindowStyle.SPOTIFY ||
        windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC
    val effectiveCenter = if (windowStyle.classic) windowStyle == LyricsWindowStyle.CLASSIC_CENTERED
        else windowStyle == LyricsWindowStyle.NOCTURNE || (!stylePrefersStart && centerAligned)
    val effectiveAlign = if (effectiveCenter) TextAlign.Center else TextAlign.Start

    val verticalSpacing = when (windowStyle) {
        LyricsWindowStyle.CLASSIC_LEFT, LyricsWindowStyle.CLASSIC_CENTERED -> (18f * fontScale).dp
        LyricsWindowStyle.APPLE_MUSIC -> 22.dp
        LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> 26.dp
        LyricsWindowStyle.SPOTIFY -> 16.dp
        LyricsWindowStyle.YOUTUBE_MUSIC -> 3.dp
        else -> 14.dp
    }

    val hasActiveLock = lyrics.isSynced && activeLineIdx >= 0
    val motion = LocalDazzitMotion.current
    val animateScroll = motion.enabled && !LocalDeepPerformanceMode.current
    val hidePast = !windowStyle.classic && (behavior.lineDisappearPast || behavior.mode == LyricsBehaviorMode.LINE_DISAPPEAR)
    val translations = LocalLyricTranslation.current
    val focusedTranslation = lyrics.lines.getOrNull(scrollLine)?.let { translations.lines[it.text] }

    val focusedReading = if (autoRomanize) lyrics.lines.getOrNull(scrollLine)?.let { romanizedLinesMap[it.text] } else null

    // Only a mounted list can follow lyrics. A scroll changes layoutInfo every frame, but only
    // viewport changes require a new anchor. Wait for resizing controls to settle before retargeting.
    LaunchedEffect(listState, lyrics, scrollLine, windowStyle, hidePast, focusedTranslation, focusedReading, swapRomanizationAsMain, fontScale, animateScroll) {
        if (scrollLine !in lyrics.lines.indices) return@LaunchedEffect
        var initial = true
        snapshotFlow { listState.layoutInfo.viewportSize }.collectLatest { viewport ->
            if (viewport.height <= 0 || viewport.width <= 0) return@collectLatest
            if (!initial && animateScroll) {
                repeat(2) { withFrameNanos { } }
            }
            initial = false
            if (listState.layoutInfo.viewportSize != viewport) return@collectLatest
            val before = listState.layoutInfo
            val measured = before.visibleItemsInfo.firstOrNull { it.index == scrollLine }?.size
            val anchor = if (measured == null && centeredScroll) 0 else lyricAnchor(
                before.viewportStartOffset, before.viewportEndOffset, measured ?: 0, centeredScroll, hidePast,
            )
            if (animateScroll) listState.animateScrollToItem(scrollLine, -anchor)
            else listState.scrollToItem(scrollLine, -anchor)

            // An offscreen line only has a measured height after the first scroll.
            val info = listState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == scrollLine } ?: return@collectLatest
            val target = lyricAnchor(info.viewportStartOffset, info.viewportEndOffset, row.size, centeredScroll, hidePast)
            if (row.offset != target) listState.scrollBy((row.offset - target).toFloat())
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val margin = (maxHeight / 2 - 24.dp).coerceAtLeast(0.dp)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("lyrics_list"),
            contentPadding = PaddingValues(
                start = when (windowStyle) {
                    LyricsWindowStyle.APPLE_MUSIC,
                    LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> 24.dp
                    LyricsWindowStyle.SPOTIFY -> 22.dp
                    LyricsWindowStyle.YOUTUBE_MUSIC -> 16.dp
                    else -> 18.dp
                },
                end = when (windowStyle) {
                    LyricsWindowStyle.APPLE_MUSIC,
                    LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> 28.dp
                    LyricsWindowStyle.SPOTIFY -> 26.dp
                    LyricsWindowStyle.YOUTUBE_MUSIC -> 20.dp
                    else -> 18.dp
                },
                top = when {
                    centeredScroll && !hidePast -> margin
                    windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE && !controlsVisible -> 18.dp
                    controlsVisible -> 28.dp
                    else -> 52.dp
                },
                bottom = when {
                    centeredScroll && !hidePast -> margin
                    windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE && !controlsVisible -> 24.dp
                    controlsVisible -> 28.dp
                    else -> 52.dp
                },
            ),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            horizontalAlignment = if (effectiveCenter) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            itemsIndexed(lyrics.lines) { idx, line ->
                val isActive = hasActiveLock && idx == activeLineIdx
                val isPast = hasActiveLock && idx < activeLineIdx
                val distance = if (hasActiveLock) abs(idx - activeLineIdx) else 0
                val nextTime = lyrics.lines.getOrNull(idx + 1)?.timeMs

                AnimatedVisibility(
                    visible = !(hidePast && isPast),
                    enter = fadeIn(motion.microSpringSpec()) + expandVertically(motion.smoothSpringSpec()),
                    exit = fadeOut(motion.microSpringSpec()) + shrinkVertically(motion.smoothSpringSpec()),
                ) {
                    StyledLyricRow(
                        line = line,
                        isActive = isActive,
                        isPast = isPast,
                        distanceFromActive = distance,
                        wordPosition = wordPosition,
                        nextLineTimeMs = nextTime,
                        showInterlude = showInterludeDots(lyrics.lines, idx),
                        windowStyle = windowStyle,
                        behavior = behavior,
                        wordStyle = wordStyle,
                        fontScale = if (partner != null && line.backingVocal) fontScale * .82f else fontScale,
                        textAlign = when {
                            partner == null -> effectiveAlign
                            line.backingVocal -> TextAlign.Center
                            line.singerId == partner -> TextAlign.End
                            else -> TextAlign.Start
                        },
                        romanizedText = if (autoRomanize) {
                            romanizedLinesMap[line.text]
                                ?: LyricsRomanizer.getCached(line.text, songLanguageContext)
                                    ?.takeIf { it != line.text }
                        } else {
                            null
                        },
                        swapRomanizationAsMain = swapRomanizationAsMain,
                        isSynced = lyrics.isSynced,
                        hasActiveLock = hasActiveLock,
                        reading = reading,
                        onClick = {
                            line.timeMs?.let(onSeekTo)
                        },
                        // A synced line without a time is the intro prompt: nothing to share or seek.
                        onLongPress = onLongPressLine?.takeUnless { lyrics.isSynced && line.timeMs == null }
                            ?.let { open -> { open(idx) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun StyledLyricRow(
    line: LyricLine,
    isActive: Boolean,
    isPast: Boolean,
    distanceFromActive: Int,
    wordPosition: State<Long>,
    nextLineTimeMs: Long?,
    showInterlude: Boolean = false,
    windowStyle: LyricsWindowStyle,
    behavior: LyricsBehaviorConfig,
    wordStyle: LyricsAnimationStyle?,
    fontScale: Float,
    textAlign: TextAlign,
    romanizedText: String?,
    swapRomanizationAsMain: Boolean = false,
    isSynced: Boolean = true,
    hasActiveLock: Boolean = true,
    /** The list is being read by hand, so every line has to be legible. */
    reading: Boolean = false,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    val motion = LocalDazzitMotion.current
    val canSeek = line.timeMs != null
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val press = if (onLongPress != null) {
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        Modifier.combinedClickable(
            onClick = { if (canSeek) onClick() },
            onLongClickLabel = "Share lyrics",
            onLongClick = {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onLongPress()
            },
        )
    } else if (canSeek) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    if (windowStyle.classic) {
        val (lead, support) = lyricLines(line.text, romanizedText, swapRomanizationAsMain)
        val ink = lyricInk(isMythicPrompt(line.text, line.timeMs, isSynced), MaterialTheme.colorScheme.onSurface)
        val contrast by animateFloatAsState(
            targetValue = if (isActive || !hasActiveLock) 1f else 0.62f,
            animationSpec = if (motion.enabled && !LocalDeepPerformanceMode.current) motion.smoothSpringSpec()
                else androidx.compose.animation.core.snap(),
            label = "classicLineContrast",
        )
        Column(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).then(press)
                .padding(vertical = 6.dp).graphicsLayer { alpha = contrast },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                lead, modifier = Modifier.fillMaxWidth(), color = ink, textAlign = textAlign,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = (23f * fontScale).sp, lineHeight = (32f * fontScale).sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            if (!support.isNullOrBlank()) Text(
                support, modifier = Modifier.fillMaxWidth(), textAlign = textAlign,
                color = ink.copy(alpha = 0.85f), fontSize = (16f * fontScale).sp,
                lineHeight = (22f * fontScale).sp,
            )
            LyricMeaning(line.text, fontScale, textAlign, ink, attribution = isActive || !hasActiveLock)
        }
        return
    }
    val animate = motion.enabled && !LocalDeepPerformanceMode.current && windowStyle != LyricsWindowStyle.YOUTUBE_MUSIC
    val progressiveAlpha = if (!hasActiveLock) {
        0.92f
    } else if (reading) {
        0.8f
    } else if (behavior.progressiveLineFade || behavior.mode == LyricsBehaviorMode.PROGRESSIVE_FADE) {
        when (distanceFromActive) {
            0 -> 1.0f
            1 -> 0.56f
            2 -> 0.36f
            3 -> 0.24f
            else -> 0.16f
        }
    } else {
        if (isActive) 1.0f else if (isPast) 0.52f else 0.72f
    }

    val targetAlpha by animateFloatAsState(
        targetValue = (if (isActive) 1.0f else progressiveAlpha) * if (windowStyle == LyricsWindowStyle.DUET && line.backingVocal) .76f else 1f,
        animationSpec = motion.smoothSpringSpec(),
        label = "lyricRowAlpha",
    )

    val activeScale by animateFloatAsState(
        targetValue = when {
            !hasActiveLock || !animate || wordStyle != null -> 1.0f
            !isActive -> 0.96f
            windowStyle == LyricsWindowStyle.APPLE_MUSIC -> 1.035f
            windowStyle == LyricsWindowStyle.SPOTIFY -> 1.035f
            windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC -> 1.015f
            else -> 1.045f
        },
        animationSpec = motion.springSpec(0.90f, 375f),
        label = "lyricRowScale",
    )

    val driftOffsetY by animateFloatAsState(
        targetValue = when {
            !hasActiveLock || !animate || wordStyle != null -> 0f
            windowStyle == LyricsWindowStyle.APPLE_MUSIC && isActive -> -5f
            behavior.mode == LyricsBehaviorMode.PROGRESSIVE_FADE && isActive -> -2f
            else -> 0f
        },
        animationSpec = motion.springSpec(0.90f, 375f),
        label = "lyricDriftY",
    )

    val ownColor = LocalLyricsOwnColor.current
    val serif = windowStyle == LyricsWindowStyle.PAPER
    val paper = serif && ownColor
    val night = windowStyle == LyricsWindowStyle.NOCTURNE && ownColor
    // Sharing the player's background means using the same ink as the title under the lyrics.
    val inkStyle = if (ownColor || lyricsStageColor(windowStyle) == null) windowStyle else LyricsWindowStyle.APPLE_MUSIC
    val activeTextColor = when (inkStyle) {
        LyricsWindowStyle.PAPER -> Color(0xFF392317)
        LyricsWindowStyle.NOCTURNE -> Color(0xFFF0E8FF)
        LyricsWindowStyle.SPOTIFY -> Color.White
        LyricsWindowStyle.YOUTUBE_MUSIC -> Color(0xFFF6F7FB)
        LyricsWindowStyle.APPLE_MUSIC -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.primary
    }

    val inactiveTextColor = when {
        paper -> Color(0xFF615043)
        night -> Color(0xFFCEC6F5)
        !hasActiveLock -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
        inkStyle == LyricsWindowStyle.SPOTIFY -> if (isPast) {
            Color.White.copy(alpha = 0.78f)
        } else {
            Color.White.copy(alpha = 0.82f)
        }
        inkStyle == LyricsWindowStyle.YOUTUBE_MUSIC -> if (isPast) {
            Color(0xFFC7CDDA)
        } else {
            Color(0xFFD5D9E2)
        }
        inkStyle == LyricsWindowStyle.APPLE_MUSIC ||
            inkStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> MaterialTheme.colorScheme.onSurface.copy(
            alpha = if (isPast) 0.76f else 0.92f,
        )
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    }

    val baseColor by animateColorAsState(
        targetValue = if (isActive) activeTextColor else inactiveTextColor,
        animationSpec = motion.smoothSpringSpec(),
        label = "lyricColor",
    )

    val rowBg by animateColorAsState(
        targetValue = when {
            !isActive || paper -> Color.Transparent
            night -> Color(0xFFB6A3FF).copy(alpha = 0.12f)
            inkStyle == LyricsWindowStyle.YOUTUBE_MUSIC -> Color(0xFF20232C).copy(alpha = 0.88f)
            inkStyle == LyricsWindowStyle.APPLE_MUSIC ||
                inkStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> Color.Transparent
            inkStyle == LyricsWindowStyle.SPOTIFY -> Color.Transparent
            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        },
        animationSpec = motion.smoothSpringSpec(),
        label = "lyricBg",
    )

    // Keep line breaks and row heights stable while focus travels between verses.
    val sizeSp = when (windowStyle) {
        LyricsWindowStyle.APPLE_MUSIC -> 28f
        LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> 29f
        LyricsWindowStyle.SPOTIFY -> 25f
        LyricsWindowStyle.YOUTUBE_MUSIC -> 17f
        LyricsWindowStyle.PAPER -> 26f
        LyricsWindowStyle.NOCTURNE -> 25f
        else -> 23f
    } * fontScale
    val baseFontSize = sizeSp.sp
    val baseLineHeight = (sizeSp * if (serif) 1.42f else 1.27f).sp
    val family = if (serif) androidx.compose.ui.text.font.FontFamily.Serif else MaterialTheme.typography.titleLarge.fontFamily

    val highlightAccent = when (inkStyle) {
        LyricsWindowStyle.PAPER -> Color(0xFF883A20)
        LyricsWindowStyle.NOCTURNE -> Color(0xFFE5D1FF)
        LyricsWindowStyle.SPOTIFY -> Color.White
        LyricsWindowStyle.APPLE_MUSIC,
        LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> MaterialTheme.colorScheme.onSurface
        LyricsWindowStyle.YOUTUBE_MUSIC -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary
    }
    val unsungTone = when (inkStyle) {
        LyricsWindowStyle.PAPER -> Color(0xFF907660)
        LyricsWindowStyle.NOCTURNE -> Color(0xFF9389BB)
        LyricsWindowStyle.SPOTIFY -> Color.White.copy(alpha = 0.45f)
        LyricsWindowStyle.YOUTUBE_MUSIC -> Color(0xFFD5D9E2).copy(alpha = 0.44f)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.36f)
    }

    val (primaryLineText, secondaryLineText) = lyricLines(line.text, romanizedText, swapRomanizationAsMain)
    val activeShadow = if (wordStyle == null && night && isActive && animate) {
        Shadow(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f), blurRadius = 18f)
    } else null

    // Only apply inactive blur when lyrics are genuinely synced AND an active line is locked.
    // Never coerce distance 0 -> 1 (which previously permablurred every unsynced / pre-intro line).
    val applyBlurDp = if (
        isSynced &&
        hasActiveLock &&
        !reading &&
        !isActive &&
        distanceFromActive > 0 &&
        !LocalDeepPerformanceMode.current && motion.enabled &&
        behavior.blurInactiveLines &&
        (windowStyle == LyricsWindowStyle.APPLE_MUSIC || windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE) &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        (distanceFromActive.coerceIn(1, 3) * 0.9f).dp
    } else {
        0.dp
    }

    val rowTransformOrigin = if (textAlign == TextAlign.End) {
        TransformOrigin(1f, .5f)
    } else if (textAlign == TextAlign.Center) {
        TransformOrigin.Center
    } else {
        // Anchor horizontal scaling at the left edge so active magnified lines never clip on the left.
        TransformOrigin(0f, 0.5f)
    }

    val rowModifier = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 48.dp)
        .clip(RoundedCornerShape(if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC) 14.dp else 12.dp))
        .background(rowBg)
        .then(press)
        .graphicsLayer {
            alpha = targetAlpha
            scaleX = activeScale
            scaleY = activeScale
            transformOrigin = rowTransformOrigin
            translationY = driftOffsetY
        }
        .then(if (applyBlurDp > 0.dp) Modifier.blur(applyBlurDp) else Modifier)
        .padding(
            start = if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC) 14.dp else 8.dp,
            end = if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC) 16.dp else 14.dp,
            top = if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC) 4.dp else 6.dp,
            bottom = if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC) 4.dp else 6.dp,
        )

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC || serif) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isActive) highlightAccent else Color.Transparent),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = when (textAlign) {
                TextAlign.Center -> Alignment.CenterHorizontally
                TextAlign.End -> Alignment.End
                else -> Alignment.Start
            },
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val isApple = windowStyle == LyricsWindowStyle.APPLE_MUSIC ||
                windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE
            if (showInterlude && isActive && nextLineTimeMs != null) {
                InterludeProgressDots(
                    startMs = line.timeMs,
                    endMs = nextLineTimeMs,
                    position = wordPosition,
                    ink = highlightAccent,
                    dotSize = (10f * fontScale).dp,
                    spacing = (8f * fontScale).dp,
                )
            } else {
                LyricWordText(
                    line = line,
                    text = primaryLineText,
                    nextTimeMs = nextLineTimeMs,
                    position = wordPosition,
                    effect = if (isActive) wordStyle else null,
                    ink = lyricInk(isMythicPrompt(line.text, line.timeMs, isSynced),
                        if (isActive && wordStyle != null) highlightAccent else baseColor, inactiveTextColor),
                    pending = unsungTone,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = baseFontSize,
                        fontFamily = family,
                        lineHeight = baseLineHeight,
                        fontWeight = when {
                            wordStyle != null -> FontWeight.Bold
                            isActive && (isApple || windowStyle == LyricsWindowStyle.SPOTIFY) -> FontWeight.ExtraBold
                            isActive -> FontWeight.Bold
                            else -> FontWeight.SemiBold
                        },
                        letterSpacing = if (isApple) (-0.3).sp else 0.sp,
                        textAlign = textAlign,
                        shadow = activeShadow,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!secondaryLineText.isNullOrBlank()) {
                Text(
                    text = secondaryLineText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = (15f * fontScale).sp, lineHeight = (20f * fontScale).sp),
                    color = when {
                        paper -> Color(0xFF883A20)
                        night -> Color(0xFFD7C6FF)
                        inkStyle == LyricsWindowStyle.SPOTIFY -> Color.White.copy(alpha = if (isActive) 0.90f else 0.55f)
                        inkStyle == LyricsWindowStyle.YOUTUBE_MUSIC -> if (isActive) MaterialTheme.colorScheme.primary else Color(0xFFB4B9C6).copy(alpha = 0.65f)
                        isActive -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    },
                    textAlign = textAlign,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LyricMeaning(line.text, fontScale, textAlign, if (paper) Color(0xFF392317) else activeTextColor, attribution = isActive || !hasActiveLock)
        }
    }
}


@Composable
internal fun CinemaLyricsViewport(
    wordStyle: LyricsAnimationStyle?,
    wordPosition: State<Long>,
    lyrics: TrackLyrics,
    activeLineIdx: Int,
    fontScale: Float,
    swapRomanizationAsMain: Boolean,
    autoRomanize: Boolean,
    romanizedLinesMap: Map<String, String>,
    songLanguageContext: CjkLanguageContext,
    behavior: LyricsBehaviorConfig,
    onSeekTo: (Long) -> Unit,
) {
    val safeIdx = activeLineIdx.coerceIn(0, (lyrics.lines.size - 1).coerceAtLeast(0))
    val currentLine = lyrics.lines.getOrNull(safeIdx) ?: return
    val nextLine = lyrics.lines.getOrNull(safeIdx + 1)
    val motion = LocalDazzitMotion.current
    val ownColor = LocalLyricsOwnColor.current
    val ink = Color.White

    val crossfade = motion.enabled && !LocalDeepPerformanceMode.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .testTag("lyrics_cinema_viewport"),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = currentLine,
            transitionSpec = {
                if (!crossfade) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    fadeIn(motion.smoothSpringSpec()) togetherWith fadeOut(motion.microSpringSpec())
                }
            },
            label = "cinemaSubtitleLine",
        ) { line ->
            val romanized = if (autoRomanize) {
                romanizedLinesMap[line.text]
                    ?: LyricsRomanizer.getCached(line.text, songLanguageContext)?.takeIf { it != line.text }
            } else {
                null
            }
            val (lead, support) = lyricLines(line.text, romanized, swapRomanizationAsMain)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        Modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = if (ownColor) .32f else .60f)),
                    )
                    .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val style = MaterialTheme.typography.titleLarge.copy(
                        textAlign = TextAlign.Center, fontSize = (24f * fontScale).sp,
                        lineHeight = (30f * fontScale).sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.2.sp,
                    )
                    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                    val width = constraints.maxWidth
                    val cues = remember(line, lead, nextLine) { lyricCues(line, lead, nextLine?.timeMs) }
                    val starts = remember(lead, style, width, measurer, cues) {
                        if (cues.isEmpty()) listOf(0) else {
                            val layout = measurer.measure(lead, style,
                                constraints = androidx.compose.ui.unit.Constraints(maxWidth = width))
                            (0 until layout.lineCount step 2).map { layout.getLineStart(it) }
                        }
                    }
                    val page by remember(starts, cues, wordPosition) {
                        androidx.compose.runtime.derivedStateOf { subtitlePage(starts, cues, wordPosition.value) }
                    }
                    val start = starts[page]
                    val end = starts.getOrNull(page + 1) ?: lead.length
                    val lineIdx = if (line == currentLine) safeIdx else lyrics.lines.indexOf(line)
                    if (showInterludeDots(lyrics.lines, lineIdx)) {
                        InterludeProgressDots(
                            startMs = line.timeMs,
                            endMs = lyrics.lines.getOrNull(lineIdx + 1)?.timeMs,
                            position = wordPosition,
                            ink = ink,
                            dotSize = (11f * fontScale).dp,
                            spacing = (9f * fontScale).dp,
                        )
                    } else if (lead.trim() == "♪") {
                        Text("♪", color = ink.copy(alpha = 0.45f), style = style)
                    } else {
                        LyricWordText(
                            line = line, text = lead.substring(start, end).trimEnd(), nextTimeMs = nextLine?.timeMs,
                            position = wordPosition, effect = if (line == currentLine) wordStyle else null,
                            ink = lyricInk(isMythicPrompt(line.text, line.timeMs, lyrics.isSynced), ink),
                            style = style, modifier = Modifier.fillMaxWidth(),
                            pageCues = remember(cues, start, end, lead) {
                                pageCues(cues, start, start + lead.substring(start, end).trimEnd().length)
                            },
                        )
                    }
                }
                if (!support.isNullOrBlank()) {
                    Text(
                        text = support,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = (15f * fontScale).sp, lineHeight = (20f * fontScale).sp),
                        color = Color(0xFFFFE082),
                        textAlign = TextAlign.Center,
                    )
                }
                LyricMeaning(line.text, fontScale)
            }
        }
        if (!behavior.singleLineOnly && currentLine.text.length < 30 && nextLine != null && nextLine.text.isNotBlank() &&
            (!autoRomanize || romanizedLinesMap[currentLine.text].isNullOrBlank())) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = lyricLines(nextLine.text, if (autoRomanize) romanizedLinesMap[nextLine.text] else null, swapRomanizationAsMain).first,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = (14f * fontScale).sp),
                color = ink.copy(alpha = 0.45f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clickable(enabled = nextLine.timeMs != null) { nextLine.timeMs?.let(onSeekTo) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}


@Composable
internal fun MinimalSingleLineViewport(
    wordStyle: LyricsAnimationStyle?,
    wordPosition: State<Long>,
    lyrics: TrackLyrics,
    activeLineIdx: Int,
    effectivePosMs: Long,
    fontScale: Float,
    style: LyricsWindowStyle,
    behavior: LyricsBehaviorConfig,
    swapRomanizationAsMain: Boolean,
    autoRomanize: Boolean,
    romanizedLinesMap: Map<String, String>,
    songLanguageContext: CjkLanguageContext,
) {
    val safeIdx = activeLineIdx.coerceIn(0, (lyrics.lines.size - 1).coerceAtLeast(0))
    val currentLine = lyrics.lines.getOrNull(safeIdx) ?: return
    val nextTime = lyrics.lines.getOrNull(safeIdx + 1)?.timeMs
    val progress = LyricsResolver.lineProgressFraction(currentLine, nextTime, effectivePosMs)
    val motion = LocalDazzitMotion.current
    val textColor = stageInk(style)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .testTag("lyrics_minimal_single_line"),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = currentLine,
            transitionSpec = {
                if (!motion.enabled) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(motion.microSpringSpec()) + slideInVertically(motion.smoothSpringSpec()) { it / 4 }) togetherWith
                        (fadeOut(motion.microSpringSpec()) + slideOutVertically(motion.smoothSpringSpec()) { -it / 4 })
                }
            },
            label = "minimalSingleLine",
        ) { line ->
            val romanized = if (autoRomanize) {
                romanizedLinesMap[line.text]
                    ?: LyricsRomanizer.getCached(line.text, songLanguageContext)?.takeIf { it != line.text }
            } else {
                null
            }
            val (lead, support) = lyricLines(line.text, romanized, swapRomanizationAsMain)
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val lineIdx = if (line == currentLine) safeIdx else lyrics.lines.indexOf(line)
                if (showInterludeDots(lyrics.lines, lineIdx)) {
                    InterludeProgressDots(
                        startMs = line.timeMs,
                        endMs = lyrics.lines.getOrNull(lineIdx + 1)?.timeMs,
                        position = wordPosition,
                        ink = textColor,
                        dotSize = (12f * fontScale).dp,
                        spacing = (10f * fontScale).dp,
                    )
                } else if (lead.trim() == "♪") {
                    Text("♪", color = textColor.copy(alpha = 0.45f), fontSize = (28f * fontScale).sp)
                } else {
                    LyricWordText(
                        line = line, text = lead, nextTimeMs = nextTime, position = wordPosition,
                        effect = if (line == currentLine) wordStyle else null,
                        ink = lyricInk(isMythicPrompt(line.text, line.timeMs, lyrics.isSynced), textColor),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            textAlign = TextAlign.Center,
                            fontSize = (28f * fontScale).sp,
                            lineHeight = (36f * fontScale).sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
                if (!support.isNullOrBlank()) {
                    Text(
                        text = support,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = (15f * fontScale).sp, lineHeight = (20f * fontScale).sp),
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                }
                LyricMeaning(line.text, fontScale, ink = textColor)
                if (behavior.wordSweepEnabled && line.timeMs != null) {
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(textColor.copy(alpha = 0.16f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
    }
}


@Composable
internal fun LyricsEmptyState(
    track: LibraryTrack?,
    onRefreshLyrics: () -> Unit,
    onLoadLrcFile: () -> Unit,
    onOpenEditTags: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(HigSpacing.x3),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Icon(Icons.Outlined.Lyrics, null, tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(HigSpacing.x5))
        Text("No lyrics found", style = HigType.title2, color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center)
        if (track != null && !track.isReferenceTone) {
            Text(listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(", "),
                style = HigType.subheadline, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(HigSpacing.x1))
            HigButton("Search again", onRefreshLyrics, Modifier.fillMaxWidth().testTag("lyrics_empty_retry"))
            HigButton("Open LRC file", onLoadLrcFile, Modifier.fillMaxWidth().testTag("lyrics_empty_load_lrc"),
                style = HigButtonStyle.Tinted)
            if (onOpenEditTags != null) {
                HigButton("Edit search details", onOpenEditTags, Modifier.fillMaxWidth().testTag("lyrics_empty_edit_tags"),
                    style = HigButtonStyle.Plain)
            }
        }
    }
}


@Composable
internal fun PhraseStage(
    lyrics: TrackLyrics, active: Int, position: State<Long>, scale: Float,
    mode: LyricsAnimationStyle, window: LyricsWindowStyle, romanize: Boolean, swap: Boolean,
    readings: Map<String, String>, animate: Boolean, single: Boolean, seek: (Long) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val moving = animate && motion.enabled && !LocalDeepPerformanceMode.current
    val ink = stageInk(window)
    val typed = mode == LyricsAnimationStyle.TELETYPE
    val index = active.coerceIn(0, lyrics.lines.lastIndex)
    val line = lyrics.lines[index]
    val next = lyrics.lines.getOrNull(index + 1)
    val prev = remember(lyrics, index) {
        (index - 1 downTo 0).firstOrNull { lyrics.lines[it].text.isNotBlank() }?.let { lyrics.lines[it] }
    }
    val transitionMs = (320f / motion.clampedSpeed).toLong().coerceAtLeast(1L)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val size = ((maxWidth.value * 0.086f).coerceIn(24f, 46f) * scale)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (prev != null && moving && line.timeMs != null &&
                    clockTransitionProgress(position.value, line.timeMs, transitionMs) < 1f
                ) {
                    val (prevLead, prevSupport) = lyricLines(prev.text, if (romanize) readings[prev.text] else null, swap)
                    Column(
                        Modifier.fillMaxWidth().graphicsLayer {
                            val t = clockTransitionProgress(position.value, line.timeMs, transitionMs)
                            val inv = 1f - t
                            val eased = 1f - inv * inv * inv
                            alpha = (1f - eased).coerceIn(0f, 1f)
                            translationY = -size * 0.5f * density * eased
                        }.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (prev.text.trim() == "♪" && line.timeMs != null && showInterludeDots(lyrics.lines, index - 1)) {
                            InterludeProgressDots(prev.timeMs, line.timeMs, position, ink, dotSize = (12f * scale).dp, spacing = (10f * scale).dp)
                        } else {
                            Text(prevLead, color = ink, style = androidx.compose.material3.LocalTextStyle.current.copy(
                                fontSize = size.sp, fontWeight = FontWeight.Bold, lineHeight = (size * 1.45f).sp,
                            ), fontFamily = if (typed) androidx.compose.ui.text.font.FontFamily.Monospace else null)
                            if (prevSupport != null) Text(prevSupport, color = ink.copy(alpha = 0.8f), fontSize = (15f * scale).sp)
                        }
                    }
                }
                val (lead, support) = lyricLines(line.text, if (romanize) readings[line.text] else null, swap)
                val progress = LyricsResolver.lineProgressFraction(line, next?.timeMs, position.value).coerceIn(0f, 1f)
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).graphicsLayer {
                        if (!moving || prev == null || line.timeMs == null) {
                            alpha = 1f
                            translationY = 0f
                            return@graphicsLayer
                        }
                        val t = clockTransitionProgress(position.value, line.timeMs, transitionMs)
                        val inv = 1f - t
                        val eased = 1f - inv * inv * inv
                        alpha = eased.coerceIn(0f, 1f)
                        translationY = size * 0.45f * density * (1f - eased)
                    }.padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val seekLine = Modifier.clickable(enabled = line.timeMs != null) { line.timeMs?.let(seek) }
                    if (showInterludeDots(lyrics.lines, index)) {
                        InterludeProgressDots(line.timeMs, next?.timeMs, position, ink, modifier = seekLine,
                            dotSize = (12f * scale).dp, spacing = (10f * scale).dp)
                    } else if (line.text.trim() == "♪") {
                        Text("♪", seekLine, color = ink.copy(alpha = 0.45f), fontSize = size.sp)
                    } else {
                        val type = androidx.compose.material3.LocalTextStyle.current.copy(
                            fontSize = size.sp, fontWeight = FontWeight.Bold, lineHeight = (size * 1.45f).sp,
                        )
                        val cutoff = (progress * lead.length).toInt().let {
                            if (lead.getOrNull(it)?.isLowSurrogate() == true) it + 1 else it
                        }
                        val typing = typed && animate && line.timeMs != null
                        val phrase = remember(lead, typing, if (typing) cutoff else lead.length) {
                            buildAnnotatedString {
                                append(lead)
                                if (typing) addStyle(SpanStyle(color = Color.Transparent), cutoff, lead.length)
                            }
                        }
                        Text(phrase, seekLine, color = lyricInk(isMythicPrompt(line.text, line.timeMs, lyrics.isSynced), ink),
                            style = type,
                            fontFamily = if (typed) androidx.compose.ui.text.font.FontFamily.Monospace else null)
                        if (support != null) Text(support, color = ink.copy(alpha = 0.8f), fontSize = (15f * scale).sp)
                        LyricMeaning(line.text, scale, TextAlign.Start, ink)
                    }
                    if (mode == LyricsAnimationStyle.CUE_CARDS && !single && next != null) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(ink.copy(alpha = 0.09f)).clickable(enabled = next.timeMs != null) { next.timeMs?.let(seek) }.padding(16.dp)) {
                            Text("UP NEXT", color = ink.copy(alpha = 0.72f), style = HigType.caption1)
                            if (showInterludeDots(lyrics.lines, index + 1)) {
                                InterludeProgressDots(next.timeMs, lyrics.lines.getOrNull(index + 2)?.timeMs, position, ink, dotSize = 8.dp, spacing = 6.dp)
                            } else if (next.text.trim() == "♪") {
                                Text("♪", color = ink.copy(alpha = 0.45f), fontSize = (size * 0.68f).sp)
                            } else {
                                Text(lyricLines(next.text, if (romanize) readings[next.text] else null, swap).first,
                                    color = ink, fontSize = (size * 0.68f).sp, lineHeight = size.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
