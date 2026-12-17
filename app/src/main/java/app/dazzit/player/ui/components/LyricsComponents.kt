package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale

/**
 * Default-on compact live caption strip rendered cleanly at the bottom of Player artwork/stage.
 * Tapping opens the full-screen Canvas lyrics experience.
 */
@Composable
fun BottomLyricsCaptionStrip(
    lyrics: TrackLyrics?,
    positionMs: Long,
    isLoading: Boolean,
    visible: Boolean,
    onOpenFullLyrics: () -> Unit,
    autoRomanize: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val motion = LocalDazzitMotion.current
    val activeIdx = remember(lyrics, positionMs) {
        LyricsResolver.activeLineIndex(lyrics, positionMs)
    }
    val displayText = remember(lyrics, activeIdx, isLoading) {
        when {
            isLoading -> "Searching lyrics..."
            lyrics == null || lyrics.lines.isEmpty() -> null
            activeIdx >= 0 && activeIdx < lyrics.lines.size -> lyrics.lines[activeIdx].text
            !lyrics.isSynced -> lyrics.lines.firstOrNull { it.text.isNotBlank() }?.text
            else -> lyrics.lines.firstOrNull { it.text.isNotBlank() }?.text
        }
    } ?: return
    val romanized by produceState<String?>(
        initialValue = if (!isLoading && autoRomanize) {
            LyricsRomanizer.getCached(displayText)?.takeIf { it != displayText }
        } else {
            null
        },
        displayText,
        autoRomanize,
        isLoading,
    ) {
        if (isLoading || !autoRomanize || !LyricsRomanizer.needsRomanization(displayText)) {
            value = null
            return@produceState
        }
        val converted = LyricsRomanizer.romanizeLine(displayText)
        value = converted.takeIf { it.isNotBlank() && it != displayText }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.62f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onOpenFullLyrics)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("player_bottom_lyric_caption"),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = displayText,
            transitionSpec = {
                if (!motion.enabled) {
                    fadeIn(motion.tweenSpec(0)) togetherWith fadeOut(motion.tweenSpec(0))
                } else {
                    (slideInVertically(motion.tweenSpec(240)) { it / 2 } + fadeIn(motion.tweenSpec(220))) togetherWith
                        (slideOutVertically(motion.tweenSpec(180)) { -it / 2 } + fadeOut(motion.tweenSpec(160)))
                }
            },
            label = "bottomCaptionText",
        ) { text ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lyrics,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp),
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    val romanizedText = romanized
                    if (!romanizedText.isNullOrBlank()) {
                        Text(
                            text = romanizedText,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full artwork-backed / Spotify Canvas-style lyrics stage.
 * Automatically expands edge-to-edge when controls fade away during active playback.
 */
@Composable
fun CanvasLyricsStage(
    track: LibraryTrack?,
    lyrics: TrackLyrics?,
    positionMs: Long,
    isLoading: Boolean,
    isPlaying: Boolean,
    controlsVisible: Boolean,
    canvasBackdropEnabled: Boolean,
    animationStyle: LyricsAnimationStyle,
    fontScale: Float,
    centerAligned: Boolean,
    onSeekTo: (Long) -> Unit,
    onLoadLrcFile: () -> Unit,
    onRefreshLyrics: () -> Unit = {},
    lyricsLookupFailedToken: Int = 0,
    onSearchLyricsWithMetadata: ((title: String, artist: String, album: String) -> Unit)? = null,
    onCloseLyrics: (() -> Unit)? = null,
    autoRomanize: Boolean = true,
    onToggleAutoRomanize: (() -> Unit)? = null,
    headerLeading: @Composable (() -> Unit)? = null,
    headerTrailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    var showMetadataRetryDialog by remember { mutableStateOf(false) }
    var lastHandledFailureToken by remember { mutableIntStateOf(lyricsLookupFailedToken) }
    var editTitle by remember(track?.id) { mutableStateOf(track?.title.orEmpty()) }
    var editArtist by remember(track?.id) { mutableStateOf(track?.artist.orEmpty()) }
    var editAlbum by remember(track?.id) { mutableStateOf(track?.album.orEmpty()) }

    LaunchedEffect(lyricsLookupFailedToken) {
        if (lyricsLookupFailedToken > lastHandledFailureToken && track != null && !track.isReferenceTone) {
            lastHandledFailureToken = lyricsLookupFailedToken
            editTitle = track.title
            editArtist = track.artist
            editAlbum = track.album
            showMetadataRetryDialog = true
        }
    }

    val activeLineIdx = remember(lyrics, positionMs) {
        lyrics?.let { LyricsResolver.activeLineIndex(it, positionMs) } ?: -1
    }
    var romanizedLinesMap by remember(lyrics) {
        mutableStateOf(
            lyrics?.lines?.mapNotNull { line ->
                val cached = LyricsRomanizer.getCached(line.text)
                if (!cached.isNullOrBlank() && cached != line.text) line.text to cached else null
            }?.toMap().orEmpty(),
        )
    }
    LaunchedEffect(lyrics, autoRomanize) {
        if (!autoRomanize || lyrics == null || lyrics.lines.isEmpty()) {
            romanizedLinesMap = emptyMap()
        } else {
            romanizedLinesMap = LyricsRomanizer.romanizeLines(lyrics.lines.map { it.text })
        }
    }
    val lyricsListState = rememberLazyListState()

    LaunchedEffect(activeLineIdx, lyrics) {
        if (activeLineIdx >= 0 && lyrics != null && activeLineIdx < lyrics.lines.size) {
            val target = (activeLineIdx - 2).coerceAtLeast(0)
            if (motion.enabled) {
                lyricsListState.animateScrollToItem(target)
            } else {
                lyricsListState.scrollToItem(target)
            }
        }
    }

    // Subtle Spotify Canvas-like breathing motion on blurred album art backdrop (only active when playing & enabled)
    val breathScale: Float
    val breathShiftY: Float
    if (canvasBackdropEnabled && motion.enabled && isPlaying) {
        val infinite = rememberInfiniteTransition(label = "canvasBackdropBreath")
        val animatedScale by infinite.animateFloat(
            initialValue = 1.08f,
            targetValue = 1.18f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 8500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "canvasScale",
        )
        val animatedShiftY by infinite.animateFloat(
            initialValue = -14f,
            targetValue = 14f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 10500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "canvasShift",
        )
        breathScale = animatedScale
        breathShiftY = animatedShiftY
    } else {
        breathScale = 1.10f
        breathShiftY = 0f
    }

    val immersiveScale by animateFloatAsState(
        targetValue = if (!controlsVisible && isPlaying) 1.04f else 1.0f,
        animationSpec = motion.springSpec(0.84f, 340f),
        label = "immersiveLyricsScale",
    )
    val chromeAlpha by animateFloatAsState(
        targetValue = if (controlsVisible) 1f else 0f,
        animationSpec = motion.tweenSpec(360),
        label = "lyricsChromeAlpha",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("canvas_lyrics_stage"),
    ) {
        if (canvasBackdropEnabled) {
            StitchTrackArtwork(
                uri = track?.uri,
                contentDescription = null,
                maxDimPx = 420,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = if (motion.enabled && isPlaying) breathScale else 1.10f
                        scaleX = s
                        scaleY = s
                        translationY = if (motion.enabled && isPlaying) breathShiftY else 0f
                    }
                    .blur(26.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
                            0.45f to MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            1.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                        ),
                    ),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f)),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (controlsVisible) 16.dp else 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (chromeAlpha > 0.02f) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = chromeAlpha },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(contentAlignment = Alignment.CenterStart) {
                        headerLeading?.invoke()
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (lyrics != null) {
                            val badge = buildString {
                                append(lyrics.sourceLabel)
                                if (lyrics.isWordSynced) append(" · WORD")
                                else if (lyrics.isSynced) append(" · SYNC")
                            }
                            Text(
                                text = badge,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        headerTrailing?.invoke()
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = immersiveScale
                        scaleY = immersiveScale
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isLoading -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuestLoadingIndicator(
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("lyrics_loading_indicator"),
                                contentDescription = "Loading lyrics",
                            )
                            Text(
                                text = "Resolving synced lyrics...",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    lyrics == null || lyrics.lines.isEmpty() -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = track?.title ?: "No Track",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "No lyrics found",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            if (track != null && !track.isReferenceTone) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f))
                                            .clickable(onClick = onRefreshLyrics)
                                            .padding(horizontal = 16.dp, vertical = 10.dp)
                                            .testTag("lyrics_empty_retry"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Retry",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    if (onSearchLyricsWithMetadata != null) {
                                        Row(
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f))
                                                .clickable {
                                                    editTitle = track.title
                                                    editArtist = track.artist
                                                    editAlbum = track.album
                                                    showMetadataRetryDialog = true
                                                }
                                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                                .testTag("lyrics_empty_edit_tags"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = "Edit Tags",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                                            .clickable(onClick = onLoadLrcFile)
                                            .padding(horizontal = 16.dp, vertical = 10.dp)
                                            .testTag("lyrics_empty_load_lrc"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.UploadFile,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Load .lrc",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        val effectiveAlign = if (centerAligned) TextAlign.Center else TextAlign.Start
                        LazyColumn(
                            state = lyricsListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("lyrics_list"),
                            contentPadding = PaddingValues(
                                horizontal = if (centerAligned) 18.dp else 22.dp,
                                vertical = if (controlsVisible) 32.dp else 56.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = if (centerAligned) Alignment.CenterHorizontally else Alignment.Start,
                        ) {
                            itemsIndexed(lyrics.lines) { idx, line ->
                                val isActive = idx == activeLineIdx
                                val isPast = activeLineIdx >= 0 && idx < activeLineIdx
                                val nextTime = lyrics.lines.getOrNull(idx + 1)?.timeMs
                                AnimatedLyricRow(
                                    line = line,
                                    isActive = isActive,
                                    isPast = isPast,
                                    positionMs = positionMs,
                                    nextLineTimeMs = nextTime,
                                    animationStyle = animationStyle,
                                    fontScale = fontScale,
                                    textAlign = effectiveAlign,
                                    romanizedText = if (autoRomanize) {
                                        romanizedLinesMap[line.text]
                                            ?: LyricsRomanizer.getCached(line.text)?.takeIf { it != line.text }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        line.timeMs?.let(onSeekTo)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (chromeAlpha > 0.02f) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp)
                        .graphicsLayer { alpha = chromeAlpha },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Bottom-Left: Close Lyrics View + Romanize toggle
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onCloseLyrics != null) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .applePressScale(0.90f)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), CircleShape)
                                    .clickable(onClick = onCloseLyrics)
                                    .testTag("now_playing_lyrics_close"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = "Close lyrics view",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (onToggleAutoRomanize != null) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .applePressScale(0.92f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (autoRomanize) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                                    )
                                    .border(
                                        1.dp,
                                        if (autoRomanize) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        RoundedCornerShape(999.dp),
                                    )
                                    .clickable(onClick = onToggleAutoRomanize)
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("lyrics_romanize_toggle"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Rom",
                                    style = MonoSmStyle,
                                    color = if (autoRomanize) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // Bottom-Right: Add Lyrics File + Refresh Lyrics
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = onLoadLrcFile,
                            modifier = Modifier
                                .size(48.dp)
                                .applePressScale(0.90f)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), CircleShape)
                                .testTag("lyrics_load_lrc_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.UploadFile,
                                contentDescription = "Add lyrics file",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (track != null && !track.isReferenceTone) {
                            if (onSearchLyricsWithMetadata != null) {
                                IconButton(
                                    onClick = {
                                        editTitle = track.title
                                        editArtist = track.artist
                                        editAlbum = track.album
                                        showMetadataRetryDialog = true
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .applePressScale(0.90f)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f))
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), CircleShape)
                                        .testTag("lyrics_edit_tags_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Edit tags and search lyrics",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = onRefreshLyrics,
                                modifier = Modifier
                                    .size(48.dp)
                                    .applePressScale(0.90f)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), CircleShape)
                                    .testTag("lyrics_refresh_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = "Refresh lyrics",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showMetadataRetryDialog && track != null && onSearchLyricsWithMetadata != null) {
            AlertDialog(
                onDismissRequest = { showMetadataRetryDialog = false },
                modifier = Modifier.testTag("lyrics_retry_metadata_dialog"),
                title = {
                    Text(
                        text = "Edit Metadata & Search Lyrics",
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "No verified lyrics matched this track's metadata. Adjust title, artist, or album to search enabled providers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            label = { Text("Track Title") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_retry_title_input"),
                        )
                        OutlinedTextField(
                            value = editArtist,
                            onValueChange = { editArtist = it },
                            label = { Text("Artist") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_retry_artist_input"),
                        )
                        OutlinedTextField(
                            value = editAlbum,
                            onValueChange = { editAlbum = it },
                            label = { Text("Album (Optional)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_retry_album_input"),
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showMetadataRetryDialog = false
                            onSearchLyricsWithMetadata(editTitle, editArtist, editAlbum)
                        },
                        enabled = editTitle.isNotBlank(),
                        modifier = Modifier.testTag("lyrics_retry_metadata_submit"),
                    ) {
                        Text("Search Lyrics")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showMetadataRetryDialog = false },
                        modifier = Modifier.testTag("lyrics_retry_metadata_cancel"),
                    ) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

@Composable
private fun AnimatedLyricRow(
    line: LyricLine,
    isActive: Boolean,
    isPast: Boolean,
    positionMs: Long,
    nextLineTimeMs: Long?,
    animationStyle: LyricsAnimationStyle,
    fontScale: Float,
    textAlign: TextAlign,
    romanizedText: String?,
    onClick: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val canSeek = line.timeMs != null
    val progress = remember(line, positionMs, isActive) {
        if (!isActive) {
            if (isPast) 1f else 0f
        } else {
            LyricsResolver.lineProgressFraction(line, nextLineTimeMs, positionMs)
        }
    }

    val activeScale by animateFloatAsState(
        targetValue = when {
            !isActive -> if (isPast) 0.96f else 0.98f
            animationStyle == LyricsAnimationStyle.TYPEWRITER_PULSE -> 1.09f
            animationStyle == LyricsAnimationStyle.APPLE_WORD_GLOW -> 1.06f
            animationStyle == LyricsAnimationStyle.CINETYPE_FLOAT -> 1.05f
            animationStyle == LyricsAnimationStyle.KARAOKE_WIPE -> 1.04f
            else -> 1.02f
        },
        animationSpec = motion.springSpec(0.78f, 380f),
        label = "lyricRowScale",
    )

    val driftOffsetY by animateFloatAsState(
        targetValue = when {
            animationStyle != LyricsAnimationStyle.CINETYPE_FLOAT -> 0f
            isActive -> -4f
            isPast -> -10f
            else -> 6f
        },
        animationSpec = motion.springSpec(0.84f, 320f),
        label = "lyricDriftY",
    )

    val baseColor by animateColorAsState(
        targetValue = when {
            isActive -> MaterialTheme.colorScheme.primary
            isPast -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.52f)
            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
        },
        animationSpec = motion.tweenSpec(240),
        label = "lyricColor",
    )

    val rowBg by animateColorAsState(
        targetValue = if (isActive && animationStyle != LyricsAnimationStyle.VINYL_SCROLL) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        } else {
            Color.Transparent
        },
        animationSpec = motion.tweenSpec(240),
        label = "lyricBg",
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface

    val baseFontSize = ((if (isActive) 22f else 17f) * fontScale).sp
    val baseLineHeight = ((if (isActive) 30f else 24f) * fontScale).sp

    val styledText = remember(line, isActive, progress, animationStyle, primaryColor, onSurfaceColor, baseColor) {
        if (!isActive || animationStyle == LyricsAnimationStyle.VINYL_SCROLL) {
            null
        } else if (line.words.isNotEmpty() &&
            (animationStyle == LyricsAnimationStyle.APPLE_WORD_GLOW ||
                animationStyle == LyricsAnimationStyle.KARAOKE_WIPE ||
                animationStyle == LyricsAnimationStyle.TYPEWRITER_PULSE)
        ) {
            buildAnnotatedString {
                line.words.forEachIndexed { wIdx, w ->
                    val wEnd = w.endMs ?: line.words.getOrNull(wIdx + 1)?.timeMs ?: (w.timeMs + 420L)
                    val reached = positionMs >= w.timeMs
                    val activeNow = positionMs in w.timeMs..wEnd
                    val wordColor = when {
                        activeNow -> primaryColor
                        reached -> onSurfaceColor
                        else -> onSurfaceColor.copy(alpha = 0.42f)
                    }
                    withStyle(
                        SpanStyle(
                            color = wordColor,
                            fontWeight = if (activeNow || reached) FontWeight.Bold else FontWeight.Medium,
                        ),
                    ) {
                        append(w.text)
                    }
                }
            }
        } else if (animationStyle == LyricsAnimationStyle.KARAOKE_WIPE ||
            animationStyle == LyricsAnimationStyle.TYPEWRITER_PULSE
        ) {
            val splitIdx = (line.text.length * progress).toInt().coerceIn(0, line.text.length)
            buildAnnotatedString {
                withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                    append(line.text.substring(0, splitIdx))
                }
                withStyle(SpanStyle(color = onSurfaceColor.copy(alpha = 0.44f), fontWeight = FontWeight.Medium)) {
                    append(line.text.substring(splitIdx))
                }
            }
        } else {
            null
        }
    }

    val modifier = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 42.dp)
        .clip(RoundedCornerShape(14.dp))
        .background(rowBg)
        .then(if (canSeek) Modifier.clickable(onClick = onClick) else Modifier)
        .graphicsLayer {
            scaleX = activeScale
            scaleY = activeScale
            translationY = driftOffsetY
        }
        .padding(horizontal = 14.dp, vertical = 8.dp)

    val romanized = romanizedText

    Column(
        modifier = modifier,
        horizontalAlignment = if (textAlign == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (styledText != null) {
            Text(
                text = styledText,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = baseFontSize,
                    lineHeight = baseLineHeight,
                    fontWeight = FontWeight.SemiBold,
                ),
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                text = line.text,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = baseFontSize,
                    lineHeight = baseLineHeight,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                ),
                color = baseColor,
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!romanized.isNullOrBlank()) {
            Text(
                text = romanized,
                style = MonoSmStyle.copy(fontSize = (12f * fontScale).sp),
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
