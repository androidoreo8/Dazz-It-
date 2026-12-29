package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.higHairline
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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StopCircle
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
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.hardware.CjkLanguageContext
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsIntroQuips
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.PreIntroQuip
import app.dazzit.player.hardware.QuipRarity
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Per-track lyric offset override (separate from global `lyricsOffsetMs`).
 * When provided by `NowPlayingDeckHost`, live `-0.1s / Sync / +0.1s` adjustments operate on
 * this per-track value while playback sync and seeking combine global + per-track offsets.
 */
val LocalPerTrackLyricsOffsetMs = compositionLocalOf<Int?> { null }

// A track without timestamps has no repeat point. Hold the last line until a seek or track change.
internal fun unsyncedLyricIndex(positionMs: Long, introMs: Long, durationMs: Long, count: Int): Int {
    if (count <= 0 || positionMs < introMs) return -1
    val elapsed = positionMs - introMs
    val index = if (durationMs > introMs) {
        (elapsed.toDouble() / (durationMs - introMs) * count).toInt()
    } else {
        (elapsed / 3_500L).coerceAtMost(count.toLong()).toInt()
    }
    return index.coerceIn(0, count - 1)
}

/**
 * Default-on compact live caption strip rendered cleanly at the bottom of Player artwork/stage.
 * Applies [lyricsOffsetMs] and whole-song CJK context romanization.
 */
@Composable
fun BottomLyricsCaptionStrip(
    lyrics: TrackLyrics?,
    positionMs: Long,
    isLoading: Boolean,
    visible: Boolean,
    onOpenFullLyrics: () -> Unit,
    autoRomanize: Boolean = true,
    swapRomanizationAsMain: Boolean = false,
    miniLyricsStyle: MiniLyricsStyle = MiniLyricsStyle.SEAMLESS_BORDERLESS,
    lyricsOffsetMs: Int = 0,
    trackTitle: String = "",
    trackArtist: String = "",
    trackAlbum: String = "",
    durationMs: Long = 0L,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    if (app.dazzit.player.core.AbCompareSessionBus.maskSpoilers) {
        val msg = remember(app.dazzit.player.core.AbCompareSessionBus.spoilerSeed) {
            app.dazzit.player.core.BlindSpoilerMessages.pick(app.dazzit.player.core.AbCompareSessionBus.spoilerSeed)
        }
        Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        return
    }
    val motion = LocalDazzitMotion.current
    val perTrackOffsetMs = LocalPerTrackLyricsOffsetMs.current ?: 0
    val effectivePosMs = (positionMs + lyricsOffsetMs + perTrackOffsetMs).coerceAtLeast(0L)
    val isUnsynced = lyrics != null && !lyrics.isSynced && lyrics.lines.isNotEmpty()
    val introGuardMs = remember(durationMs) {
        app.dazzit.player.core.SmartLyricSyncCatalog.vocalIntroGuardMs(durationMs)
    }
    val isHoldingIntro = isUnsynced && effectivePosMs < introGuardMs
    val activeIdx = remember(lyrics, effectivePosMs, durationMs, introGuardMs) {
        when {
            lyrics == null || lyrics.lines.isEmpty() -> -1
            lyrics.isSynced -> LyricsResolver.activeLineIndex(lyrics, effectivePosMs)
            effectivePosMs < introGuardMs -> 0
            else -> unsyncedLyricIndex(effectivePosMs, introGuardMs, durationMs, lyrics.lines.size)
        }
    }
    val songContext = remember(lyrics, trackTitle, trackArtist, trackAlbum) {
        LyricsRomanizer.detectSongLanguageContext(
            lines = lyrics?.lines?.map { it.text }.orEmpty(),
            title = trackTitle,
            artist = trackArtist,
            album = trackAlbum,
        )
    }
    val showPreIntro = !isLoading && LyricsIntroQuips.shouldShowPreIntroQuip(lyrics, effectivePosMs)
    val preIntroQuip = remember(trackTitle, trackArtist, lyrics?.lines?.size) {
        val seed = (trackTitle.hashCode().toLong() shl 32) xor
            (trackArtist.hashCode().toLong() * 31L) xor
            (lyrics?.lines?.size?.toLong() ?: 0L)
        LyricsIntroQuips.pickPreIntroQuip(seed)
    }
    val displayText = remember(lyrics, activeIdx, isLoading, showPreIntro, preIntroQuip) {
        when {
            isLoading -> "Searching lyrics..."
            lyrics == null || lyrics.lines.isEmpty() -> null
            showPreIntro -> preIntroQuip.text
            activeIdx >= 0 && activeIdx < lyrics.lines.size -> {
                lyrics.lines[activeIdx].text.takeIf { it.isNotBlank() }
                    ?: lyrics.lines.drop(activeIdx).firstOrNull { it.text.isNotBlank() }?.text
                    ?: lyrics.lines.firstOrNull { it.text.isNotBlank() }?.text
            }
            lyrics.isSynced -> null
            else -> lyrics.lines.firstOrNull { it.text.isNotBlank() }?.text
        }
    } ?: return
    val japaneseReady = rememberJapaneseDictionaryReady()
    val romanized by produceState<String?>(
        initialValue = if (!isLoading && !showPreIntro && autoRomanize) {
            LyricsRomanizer.getCached(displayText, songContext)?.takeIf { it != displayText }
        } else {
            null
        },
        displayText,
        songContext,
        autoRomanize,
        isLoading,
        showPreIntro,
        japaneseReady,
    ) {
        if (isLoading || showPreIntro || !autoRomanize || !LyricsRomanizer.needsRomanization(displayText)) {
            value = null
            return@produceState
        }
        val converted = LyricsRomanizer.romanizeLine(displayText, songContext)
        value = converted.takeIf { it.isNotBlank() && it != displayText }
    }

    val colorScheme = MaterialTheme.colorScheme
    val containerShape = when (miniLyricsStyle) {
        MiniLyricsStyle.FROSTED_CARD -> RoundedCornerShape(18.dp)
        MiniLyricsStyle.SEAMLESS_BORDERLESS -> RoundedCornerShape(16.dp)
        else -> RoundedCornerShape(999.dp)
    }
    val bgModifier = when (miniLyricsStyle) {
        MiniLyricsStyle.SEAMLESS_BORDERLESS -> Modifier
        MiniLyricsStyle.BORDERED -> Modifier
            .background(colorScheme.surfaceContainerHigh.cardVeil(0.72f))
            .border(higHairline(), colorScheme.primary.copy(alpha = 0.34f), containerShape)
        MiniLyricsStyle.FROSTED_CARD -> Modifier
            .background(colorScheme.surfaceContainerHigh.cardVeil(0.66f))
            .border(higHairline(), colorScheme.outlineVariant.copy(alpha = 0.32f), containerShape)
        MiniLyricsStyle.ARTWORK_GRADIENT_PILL -> Modifier
            .background(
                Brush.horizontalGradient(
                    listOf(
                        colorScheme.primary.copy(alpha = 0.24f),
                        colorScheme.surfaceContainerHigh.copy(alpha = 0.74f),
                        colorScheme.secondary.copy(alpha = 0.22f),
                    ),
                ),
            )
            .border(higHairline(), colorScheme.primary.copy(alpha = 0.24f), containerShape)
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val systemFontScale = density.fontScale.coerceIn(0.85f, 1.85f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        val availW = maxWidth
        val isCompactW = availW < 340.dp
        val isWideW = availW >= 560.dp
        val scaledPrimarySp = remember(availW, systemFontScale) {
            val base = when {
                isCompactW -> 13.5f
                isWideW -> 16.5f
                else -> 15.0f
            }
            // Gently dampen extreme OS font scales so text remains legible without overflowing vertically.
            val dampened = if (systemFontScale > 1.25f) 1.25f + (systemFontScale - 1.25f) * 0.45f else systemFontScale
            (base / systemFontScale * dampened).coerceIn(11.5f, 20f).sp
        }
        val scaledSecondarySp = remember(scaledPrimarySp) {
            (scaledPrimarySp.value * 0.74f).coerceIn(9.5f, 14.5f).sp
        }
        val scaledLineHeightSp = remember(scaledPrimarySp) {
            (scaledPrimarySp.value * 1.32f).sp
        }
        val hPad = when {
            miniLyricsStyle == MiniLyricsStyle.SEAMLESS_BORDERLESS -> if (isCompactW) 6.dp else 10.dp
            isCompactW -> 12.dp
            isWideW -> 22.dp
            else -> 16.dp
        }
        val vPad = if (isCompactW) 4.dp else (6.dp * systemFontScale.coerceIn(0.9f, 1.25f))
        val adaptiveMaxLines = if (systemFontScale >= 1.3f || isCompactW) 3 else 2

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = (44.dp * systemFontScale.coerceIn(0.95f, 1.35f)).coerceAtLeast(48.dp))
                .clip(containerShape)
                .then(bgModifier)
                .clickable(onClick = onOpenFullLyrics)
                .padding(horizontal = hPad, vertical = vPad)
                .testTag("player_bottom_lyric_caption"),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = displayText,
                transitionSpec = {
                    miniLyricChange(motion, with(density) { (scaledPrimarySp * 0.4f).roundToPx() })
                },
                label = "bottomCaptionText",
            ) { text ->
                val (primaryText, secondaryText) = lyricLines(text, romanized, swapRomanizationAsMain)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactW) 6.dp else 8.dp),
                ) {
                    if (miniLyricsStyle != MiniLyricsStyle.SEAMLESS_BORDERLESS) {
                        Icon(
                            imageVector = Icons.Outlined.Lyrics,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(if (isCompactW) 14.dp else 16.dp),
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = primaryText,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = scaledPrimarySp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = scaledLineHeightSp,
                                letterSpacing = (-0.2).sp,
                            ),
                            color = colorScheme.onSurface,
                            maxLines = adaptiveMaxLines,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        if (!secondaryText.isNullOrBlank()) {
                            Text(
                                text = secondaryText,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = scaledSecondarySp,
                                    lineHeight = (scaledSecondarySp.value * 1.28f).sp,
                                ),
                                color = colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                maxLines = if (systemFontScale >= 1.35f) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                        LyricMeaning(text, compact = true, ink = colorScheme.onSurface)
                        if (isUnsynced && !isLoading && !showPreIntro) {
                        Text(
                            text = if (isHoldingIntro) "UNSYNCED · HOLDING INTRO" else "UNSYNCED · AUTO-SCROLL",
                            style = MonoSmStyle.copy(fontSize = 9.sp, letterSpacing = 0.6.sp),
                            color = colorScheme.tertiary,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colorScheme.tertiary.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("mini_lyrics_unsynced_badge"),
                        )
                    }
                }
            }
        }
    }
    }
}

/**
 * Multi-style Lyrics Window stage supporting 6 genuinely distinct visual designs:
 * - [LyricsWindowStyle.APPLE_MUSIC] (Default)
 * - [LyricsWindowStyle.SPOTIFY]
 * - [LyricsWindowStyle.YOUTUBE_MUSIC]
 * - [LyricsWindowStyle.KARAOKE_STAGE]
 * - [LyricsWindowStyle.CINEMA]
 * - [LyricsWindowStyle.MINIMAL_SINGLE_LINE]
 *
 * Combines customizable line behaviors ([LyricsBehaviorConfig]), timing offset ([lyricsOffsetMs]),
 * and song-context Japanese/Chinese/Korean offline romanization.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    swapRomanizationAsMain: Boolean = false,
    onToggleAutoRomanize: (() -> Unit)? = null,
    lyricsWindowStyle: LyricsWindowStyle = LyricsWindowStyle.APPLE_MUSIC,
    lyricsBehavior: LyricsBehaviorConfig = LyricsBehaviorConfig(),
    lyricsOffsetMs: Int = 0,
    onAdjustLyricsOffsetMs: ((Int) -> Unit)? = null,
    headerLeading: @Composable (() -> Unit)? = null,
    headerTrailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Off when the caller already animates the stage into place. */
    animateEntrance: Boolean = true,
    artworkAlreadyVisible: Boolean = false,
    /** Set when nothing of the player shows around the lyrics, even while their controls are up. */
    fillsScreen: Boolean = false,
) {
    if (app.dazzit.player.core.AbCompareSessionBus.maskSpoilers) {
        val msg = remember(app.dazzit.player.core.AbCompareSessionBus.spoilerSeed) {
            app.dazzit.player.core.BlindSpoilerMessages.pick(app.dazzit.player.core.AbCompareSessionBus.spoilerSeed)
        }
        Box(
            modifier = modifier.fillMaxSize().padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Blind A/B Active",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }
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

    val lyricsListState = key(track?.id) { rememberLazyListState() }
    // Freeze the displayed document through drag and fling. The existing
    // follow timer and animated list scroll then resume from the live position.
    val incoming = lyrics
    var displayed by remember(track?.id) { mutableStateOf(incoming) }
    LaunchedEffect(incoming, lyricsListState) {
        snapshotFlow { lyricsListState.isScrollInProgress }.first { !it }
        displayed = incoming
    }
    val lyrics = displayed
    val perTrackOffsetMs = LocalPerTrackLyricsOffsetMs.current
    val combinedOffsetMs = lyricsOffsetMs + (perTrackOffsetMs ?: 0)
    val effectivePosMs = (positionMs + combinedOffsetMs).coerceAtLeast(0L)
    val activeLineIdx = remember(lyrics, effectivePosMs) {
        lyrics?.let { LyricsResolver.activeLineIndex(it, effectivePosMs) } ?: -1
    }

    val songLanguageContext = remember(lyrics, track?.title, track?.artist, track?.album) {
        LyricsRomanizer.detectSongLanguageContext(
            lines = lyrics?.lines?.map { it.text }.orEmpty(),
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
        )
    }

    val japaneseReady = rememberJapaneseDictionaryReady()
    var romanizedLinesMap by remember(lyrics, songLanguageContext) {
        mutableStateOf(
            lyrics?.lines?.mapNotNull { line ->
                val cached = LyricsRomanizer.getCached(line.text, songLanguageContext)
                if (!cached.isNullOrBlank() && cached != line.text) line.text to cached else null
            }?.toMap().orEmpty(),
        )
    }
    LaunchedEffect(lyrics, autoRomanize, songLanguageContext, japaneseReady) {
        if (!autoRomanize || lyrics == null || lyrics.lines.isEmpty()) {
            romanizedLinesMap = emptyMap()
        } else {
            romanizedLinesMap = LyricsRomanizer.romanizeLines(
                lines = lyrics.lines.map { it.text },
                title = track?.title.orEmpty(),
                artist = track?.artist.orEmpty(),
                album = track?.album.orEmpty(),
                languageContext = songLanguageContext,
            )
        }
    }

    var posterRequest by remember { mutableStateOf<app.dazzit.player.ui.poster.LyricPosterRequest?>(null) }
    val openPoster: (Int) -> Unit = { focus ->
        if (track != null && lyrics != null && lyrics.lines.isNotEmpty()) {
            posterRequest = app.dazzit.player.ui.poster.LyricPosterRequest(
                track = track,
                lines = lyrics.lines.map { it.text },
                romanized = romanizedLinesMap,
                showRomanized = autoRomanize,
                swapRomanized = swapRomanizationAsMain,
                focusIndex = focus,
            )
        }
    }
    val isSmartSynced = lyrics?.originalTiming?.isSynced == false || lyrics?.sourceLabel?.startsWith("Smart Sync", ignoreCase = true) == true
    var autoScrollLockedOff by remember(track?.id) { mutableStateOf(false) }
    var autoScrollFollowing by remember(track?.id) { mutableStateOf(true) }
    var dragging by remember(track?.id) { mutableStateOf(false) }

    val unsyncedIntroGuardMs = remember(track?.durationMs) {
        app.dazzit.player.core.SmartLyricSyncCatalog.vocalIntroGuardMs(track?.durationMs ?: 0L)
    }
    val unsyncedHoldingIntro = lyrics != null && !lyrics.isSynced && lyrics.lines.isNotEmpty() &&
        effectivePosMs < unsyncedIntroGuardMs
    val displayActiveLineIdx = if (autoScrollLockedOff && isSmartSynced) -1 else activeLineIdx

    // Detect real user drag interactions so auto-scroll yields gracefully, then retakes control.
    LaunchedEffect(lyricsListState, track?.id) {
        lyricsListState.interactionSource.interactions.collect { interaction ->
            if (interaction is androidx.compose.foundation.interaction.DragInteraction.Start) {
                autoScrollFollowing = false
                dragging = true
            } else if (interaction is androidx.compose.foundation.interaction.DragInteraction.Stop ||
                interaction is androidx.compose.foundation.interaction.DragInteraction.Cancel
            ) {
                dragging = false
            }
        }
    }

    // Playback ticks must not restart the manual reading idle timer; respect failsafe lock-off.
    val currentPosition by rememberUpdatedState(effectivePosMs)
    LaunchedEffect(lyricsListState) {
        var previous = currentPosition
        snapshotFlow { currentPosition }.collect { position ->
            if (!autoScrollLockedOff && !dragging && !lyricsListState.isScrollInProgress &&
                abs(position - previous) > 2_500L
            ) {
                autoScrollFollowing = true
            }
            previous = position
        }
    }
    LaunchedEffect(lyricsListState, dragging, autoScrollFollowing, autoScrollLockedOff) {
        if (!autoScrollLockedOff && !autoScrollFollowing && !dragging) {
            snapshotFlow { lyricsListState.isScrollInProgress }.collectLatest { scrolling ->
                if (!scrolling) {
                    kotlinx.coroutines.delay(3_200L)
                    if (!dragging && !autoScrollLockedOff) autoScrollFollowing = true
                }
            }
        }
    }

    val effectiveScrollLineIdx = remember(
        activeLineIdx,
        lyrics,
        effectivePosMs,
        track?.durationMs,
        isPlaying,
        autoScrollLockedOff,
        autoScrollFollowing,
        unsyncedIntroGuardMs,
    ) {
        when {
            autoScrollLockedOff || !autoScrollFollowing -> -1
            lyrics == null || lyrics.lines.isEmpty() -> -1
            activeLineIdx >= 0 -> activeLineIdx
            !lyrics.isSynced && isPlaying && effectivePosMs >= unsyncedIntroGuardMs -> {
                unsyncedLyricIndex(effectivePosMs, unsyncedIntroGuardMs, track?.durationMs ?: 0L, lyrics.lines.size)
            }
            else -> -1
        }
    }

    val deepMode = LocalDeepPerformanceMode.current

    val isStartAlignedStyle = lyricsWindowStyle == LyricsWindowStyle.APPLE_MUSIC ||
        lyricsWindowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE ||
        lyricsWindowStyle == LyricsWindowStyle.SPOTIFY ||
        lyricsWindowStyle == LyricsWindowStyle.YOUTUBE_MUSIC
    val immersiveScale by animateFloatAsState(
        targetValue = if (!controlsVisible && isPlaying && !isStartAlignedStyle) 1.03f else 1.0f,
        animationSpec = motion.springSpec(0.84f, 340f),
        label = "immersiveLyricsScale",
    )
    val chromeAlpha = animateFloatAsState(
        targetValue = if (controlsVisible) 1f else 0f,
        animationSpec = motion.tweenSpec(360),
        label = "lyricsChromeAlpha",
    )

    val showChrome by remember(chromeAlpha) { derivedStateOf { chromeAlpha.value > 0.02f } }
    val animateEntry = motion.enabled && !deepMode
    val animateReveal = animateEntry && animateEntrance
    val reveal = remember { androidx.compose.animation.core.Animatable(if (animateReveal) 0f else 1f) }
    LaunchedEffect(animateReveal) {
        if (animateReveal) reveal.animateTo(1f, motion.smoothSpringSpec()) else reveal.snapTo(1f)
    }
    val hasLines = !isLoading && !lyrics?.lines.isNullOrEmpty()
    // Beside the player the lyrics sit straight on its background, so no edge shows between them.
    val alone = hasLines && !artworkAlreadyVisible && (fillsScreen || (!controlsVisible && isPlaying))
    val backdropAlpha = animateFloatAsState(
        targetValue = if (alone) 1f else 0f,
        animationSpec = if (animateEntry) motion.tweenSpec(360) else androidx.compose.animation.core.snap(),
        label = "lyricsBackdropAlpha",
    )
    val showBackdrop by remember(backdropAlpha) { derivedStateOf { backdropAlpha.value > 0.01f } }
    val onBackdrop by remember(backdropAlpha) { derivedStateOf { backdropAlpha.value > 0.5f } }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalLyricsOwnColor provides (onBackdrop && lyricsStageColor(lyricsWindowStyle) != null),
    ) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                alpha = reveal.value.coerceIn(0f, 1f)
                translationY = (1f - reveal.value) * 24.dp.toPx()
                scaleX = 0.97f + reveal.value * 0.03f
                scaleY = scaleX
            }
            .testTag("canvas_lyrics_stage")
            .semantics {
                contentDescription = "Lyrics window (${lyricsWindowStyle.title} style)"
            },
    ) {
        if (showBackdrop) {
            LyricsStyleBackdrop(
                style = lyricsWindowStyle,
                track = track,
                canvasBackdropEnabled = canvasBackdropEnabled,
                isPlaying = isPlaying,
                modifier = Modifier.graphicsLayer { alpha = backdropAlpha.value },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (controlsVisible) 16.dp else 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (showChrome) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = chromeAlpha.value },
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
                    }
                    .then(if (hasLines && !deepMode) Modifier.softLyricEdges() else Modifier),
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
                                text = "Finding lyrics...",
                                style = HigType.body,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    lyrics == null || lyrics.lines.isEmpty() -> {
                        LyricsEmptyState(
                            track = track,
                            onRefreshLyrics = onRefreshLyrics,
                            onLoadLrcFile = onLoadLrcFile,
                            onOpenEditTags = if (onSearchLyricsWithMetadata != null && track != null) {
                                {
                                    editTitle = track.title
                                    editArtist = track.artist
                                    editAlbum = track.album
                                    showMetadataRetryDialog = true
                                }
                            } else {
                                null
                            },
                        )
                    }

                    else -> {
                        val showPreIntro = LyricsIntroQuips.shouldShowPreIntroQuip(lyrics, effectivePosMs)
                        val preIntroQuip = remember(track?.id, track?.title, lyrics.lines.size) {
                            val seed = ((track?.id ?: track?.title).orEmpty().hashCode().toLong() shl 32) xor
                                (track?.artist.orEmpty().hashCode().toLong() * 31L) xor
                                lyrics.lines.size.toLong()
                            LyricsIntroQuips.pickPreIntroQuip(seed)
                        }
                        val effectiveSingleLine = lyricsWindowStyle == LyricsWindowStyle.MINIMAL_SINGLE_LINE ||
                            lyricsBehavior.singleLineOnly ||
                            animationStyle == LyricsAnimationStyle.JAPANESE_KARAOKE

                        val wordStyle = when {
                            animationStyle.isWordEffect -> animationStyle
                            lyricsBehavior.wordSweepEnabled || lyricsBehavior.mode == LyricsBehaviorMode.WORD_SWEEP ->
                                LyricsAnimationStyle.PLAIN_SWEEP
                            else -> null
                        }
                        // Read the interpolated position only during drawing. Keep paused seeks exact.
                        val wordPosition: State<Long> = if (animateEntry && isPlaying && lyrics.isSynced &&
                            (wordStyle != null || animationStyle == LyricsAnimationStyle.SPOTLIGHT ||
                                animationStyle == LyricsAnimationStyle.BIG_WORDS ||
                                lyricsWindowStyle == LyricsWindowStyle.KARAOKE_STAGE) &&
                            animationStyle != LyricsAnimationStyle.JAPANESE_KARAOKE &&
                            animationStyle != LyricsAnimationStyle.MELODY_KARAOKE
                        ) {
                            rememberSmoothKaraokePositionMs(effectivePosMs, isPlaying, globalOffsetMs = 0)
                        } else rememberUpdatedState(effectivePosMs)
                        Box(modifier = Modifier.fillMaxSize()) {
                            when {
                                !autoScrollLockedOff && lyrics.isSynced && animationStyle == LyricsAnimationStyle.BIG_WORDS -> {
                                    BigWordsStage(
                                        lyrics, displayActiveLineIdx, wordPosition, fontScale, stageInk(lyricsWindowStyle),
                                        romanizedLinesMap, autoRomanize, swapRomanizationAsMain, animateEntry,
                                    ) { onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L)) }
                                }
                                !autoScrollLockedOff && lyrics.isSynced && animationStyle == LyricsAnimationStyle.SPOTLIGHT -> {
                                    SpotlightStage(
                                        lyrics, displayActiveLineIdx, wordPosition, fontScale, stageInk(lyricsWindowStyle),
                                        romanizedLinesMap, autoRomanize, swapRomanizationAsMain, animateEntry,
                                    ) { onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L)) }
                                }
                                !autoScrollLockedOff && lyrics.isSynced && (animationStyle == LyricsAnimationStyle.CUE_CARDS ||
                                    animationStyle == LyricsAnimationStyle.TELETYPE) -> {
                                    PhraseStage(lyrics, displayActiveLineIdx, effectivePosMs, fontScale,
                                        animationStyle, lyricsWindowStyle, autoRomanize, swapRomanizationAsMain,
                                        romanizedLinesMap, animateEntry, lyricsBehavior.singleLineOnly) {
                                        onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L))
                                    }
                                }
                                animationStyle == LyricsAnimationStyle.MELODY_KARAOKE -> {
                                    MelodyKaraokeGuideViewport(
                                        lyrics = lyrics,
                                        activeLineIdx = displayActiveLineIdx,
                                        effectivePosMs = effectivePosMs,
                                        isPlaying = isPlaying,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                    )
                                }

                                animationStyle == LyricsAnimationStyle.JAPANESE_KARAOKE -> {
                                    JapaneseKaraokeBouncingBallViewport(
                                        lyrics = lyrics,
                                        activeLineIdx = displayActiveLineIdx,
                                        effectivePosMs = effectivePosMs,
                                        isPlaying = isPlaying,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                        songLanguageContext = songLanguageContext,
                                    )
                                }

                                lyricsWindowStyle == LyricsWindowStyle.CINEMA -> {
                                    CinemaLyricsViewport(
                                        wordStyle = wordStyle,
                                        wordPosition = wordPosition,
                                        lyrics = lyrics,
                                        activeLineIdx = displayActiveLineIdx,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                        songLanguageContext = songLanguageContext,
                                        behavior = lyricsBehavior,
                                        onSeekTo = onSeekTo,
                                    )
                                }

                                lyricsWindowStyle == LyricsWindowStyle.KARAOKE_STAGE -> {
                                    KaraokeStageViewport(
                                        wordStyle = wordStyle,
                                        wordPosition = wordPosition,
                                        lyrics = lyrics,
                                        activeLineIdx = displayActiveLineIdx,
                                        effectivePosMs = effectivePosMs,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                        songLanguageContext = songLanguageContext,
                                        onSeekTo = onSeekTo,
                                    )
                                }

                                effectiveSingleLine -> {
                                    MinimalSingleLineViewport(
                                        wordStyle = wordStyle,
                                        wordPosition = wordPosition,
                                        lyrics = lyrics,
                                        activeLineIdx = displayActiveLineIdx,
                                        effectivePosMs = effectivePosMs,
                                        fontScale = fontScale,
                                        style = lyricsWindowStyle,
                                        behavior = lyricsBehavior,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                        songLanguageContext = songLanguageContext,
                                    )
                                }

                                else -> {
                                    if (lyricsWindowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE) {
                                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                            val sideBySide = !artworkAlreadyVisible && maxWidth >= 560.dp
                                            val listComposable: @Composable (Modifier) -> Unit = { listMod ->
                                                Box(modifier = listMod) {
                                                    MultiLineLyricsListViewport(
                                                        lyrics = lyrics,
                                                        listState = lyricsListState,
                                                        scrollLine = effectiveScrollLineIdx,
                                                        activeLineIdx = displayActiveLineIdx,
                                                        wordPosition = wordPosition,
                                                        controlsVisible = controlsVisible,
                                                        windowStyle = lyricsWindowStyle,
                                                        behavior = lyricsBehavior,
                                                        wordStyle = wordStyle,
                                                        fontScale = if (wordStyle == null && !controlsVisible) fontScale * 1.08f else fontScale,
                                                        centerAligned = false,
                                                        autoRomanize = autoRomanize,
                                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                                        romanizedLinesMap = romanizedLinesMap,
                                                        songLanguageContext = songLanguageContext,
                                                        onSeekTo = { targetMs ->
                                                            onSeekTo((targetMs - combinedOffsetMs).coerceAtLeast(0L))
                                                        },
                                                        onLongPressLine = openPoster,
                                                    )
                                                }
                                            }
                                            if (sideBySide) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(horizontal = 20.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Column(
                                                        modifier = Modifier
                                                            .weight(0.38f)
                                                            .padding(vertical = 12.dp),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                                    ) {
                                                        StitchTrackArtwork(
                                                            uri = track?.uri,
                                                            contentDescription = track?.title ?: "Track artwork",
                                                            maxDimPx = 640,
                                                            modifier = Modifier
                                                                .fillMaxWidth(0.86f)
                                                                .aspectRatio(1f)
                                                                .clip(RoundedCornerShape(20.dp)),
                                                        )
                                                        Text(
                                                            text = track?.title.orEmpty(),
                                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center,
                                                        )
                                                        Text(
                                                            text = track?.artist.orEmpty(),
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center,
                                                        )
                                                    }
                                                    listComposable(Modifier.weight(0.62f).fillMaxHeight())
                                                }
                                            } else {
                                                listComposable(Modifier.fillMaxSize())
                                            }
                                        }
                                    } else {
                                        MultiLineLyricsListViewport(
                                            lyrics = lyrics,
                                            listState = lyricsListState,
                                            scrollLine = effectiveScrollLineIdx,
                                            activeLineIdx = displayActiveLineIdx,
                                            wordPosition = wordPosition,
                                            controlsVisible = controlsVisible,
                                            windowStyle = lyricsWindowStyle,
                                            behavior = lyricsBehavior,
                                            wordStyle = wordStyle,
                                            fontScale = fontScale,
                                            centerAligned = centerAligned,
                                            autoRomanize = autoRomanize,
                                            swapRomanizationAsMain = swapRomanizationAsMain,
                                            romanizedLinesMap = romanizedLinesMap,
                                            songLanguageContext = songLanguageContext,
                                            onSeekTo = { targetMs ->
                                                onSeekTo((targetMs - combinedOffsetMs).coerceAtLeast(0L))
                                            },
                                            onLongPressLine = openPoster,
                                        )
                                    }
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showPreIntro,
                                enter = fadeIn(motion.tweenSpec(320)),
                                exit = fadeOut(motion.tweenSpec(260)),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 12.dp, start = 20.dp, end = 20.dp),
                            ) {
                                PreIntroQuipPill(quip = preIntroQuip)
                            }
                        }
                    }
                }
            }

            if (showChrome) {
                LyricsBottomActionBar(
                    track = track,
                    lyrics = lyrics,
                    chromeAlpha = chromeAlpha,
                    autoRomanize = autoRomanize,
                    lyricsOffsetMs = perTrackOffsetMs ?: lyricsOffsetMs,
                    isSmartSynced = isSmartSynced,
                    autoScrollLockedOff = autoScrollLockedOff,
                    unsyncedHoldingIntro = unsyncedHoldingIntro,
                    onToggleAutoScrollLock = {
                        val nextLocked = !autoScrollLockedOff
                        autoScrollLockedOff = nextLocked
                        autoScrollFollowing = !nextLocked
                    },
                    onCloseLyrics = onCloseLyrics,
                    onToggleAutoRomanize = onToggleAutoRomanize,
                    onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                    onLoadLrcFile = onLoadLrcFile,
                    onRefreshLyrics = onRefreshLyrics,
                    onSharePoster = if (track != null && !track.isReferenceTone) {
                        {
                            openPoster(
                                if (displayActiveLineIdx >= 0) displayActiveLineIdx
                                else lyricsListState.firstVisibleItemIndex,
                            )
                        }
                    } else {
                        null
                    },
                    onOpenEditTags = if (onSearchLyricsWithMetadata != null && track != null) {
                        {
                            editTitle = track.title
                            editArtist = track.artist
                            editAlbum = track.album
                            showMetadataRetryDialog = true
                        }
                    } else {
                        null
                    },
                )
            }
        }

        posterRequest?.let { request ->
            app.dazzit.player.ui.poster.LyricPosterSheet(request) { posterRequest = null }
        }

        if (showMetadataRetryDialog && track != null && onSearchLyricsWithMetadata != null) {
            app.dazzit.player.ui.hig.HigSheet(
                onDismissRequest = { showMetadataRetryDialog = false },
                modifier = Modifier.testTag("lyrics_retry_metadata_dialog"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Edit Metadata & Search Lyrics",
                        style = MaterialTheme.typography.titleMedium,
                    )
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
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Cancel",
                            onClick = { showMetadataRetryDialog = false },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                            modifier = Modifier.weight(1f).testTag("lyrics_retry_metadata_cancel"),
                        )
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Search Lyrics",
                            enabled = editTitle.isNotBlank(),
                            onClick = {
                                showMetadataRetryDialog = false
                                onSearchLyricsWithMetadata(editTitle, editArtist, editAlbum)
                            },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                            modifier = Modifier.weight(1f).testTag("lyrics_retry_metadata_submit"),
                        )
                    }
                }
            }
        }
    }
    }
}

/** True while a lyric style paints its own colour. Off whenever the lyrics share the screen with the player. */
internal val LocalLyricsOwnColor = androidx.compose.runtime.compositionLocalOf { false }

/** The one flat colour of a style that has its own look. Null means the player's background shows. */
internal fun lyricsStageColor(style: LyricsWindowStyle): Color? = when (style) {
    LyricsWindowStyle.PAPER -> Color(0xFFF6EBD7)
    LyricsWindowStyle.NOCTURNE -> Color(0xFF14142C)
    LyricsWindowStyle.SPOTIFY -> Color(0xFF17333A)
    LyricsWindowStyle.YOUTUBE_MUSIC -> Color(0xFF0E0F13)
    LyricsWindowStyle.KARAOKE_STAGE -> Color(0xFF0B0D16)
    LyricsWindowStyle.CINEMA -> Color(0xFF050609)
    LyricsWindowStyle.APPLE_MUSIC,
    LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE,
    LyricsWindowStyle.MINIMAL_SINGLE_LINE -> null
}

/** Lets lines dissolve at the top and bottom instead of being cut by an invisible edge. */
private fun Modifier.softLyricEdges(): Modifier = this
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
private fun PreIntroQuipPill(
    quip: PreIntroQuip,
    modifier: Modifier = Modifier,
) {
    val accent = when (quip.rarity) {
        QuipRarity.MYTHIC -> Color(0xFFFFD166)
        QuipRarity.EPIC -> MaterialTheme.colorScheme.tertiary
        QuipRarity.RARE -> MaterialTheme.colorScheme.primary
        QuipRarity.UNCOMMON -> MaterialTheme.colorScheme.secondary
        QuipRarity.COMMON -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val container = when (quip.rarity) {
        QuipRarity.MYTHIC -> Color(0xFF2B210B).copy(alpha = 0.88f)
        QuipRarity.EPIC, QuipRarity.RARE -> MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.86f)
        else -> MaterialTheme.colorScheme.surfaceContainer.cardVeil(0.78f)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(container)
            .border(
                width = if (quip.rarity == QuipRarity.MYTHIC) 1.2.dp else 1.dp,
                color = accent.copy(alpha = if (quip.rarity == QuipRarity.MYTHIC) 0.75f else 0.30f),
                shape = RoundedCornerShape(999.dp),
            )
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .testTag("lyrics_pre_intro_quip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (quip.rarity == QuipRarity.MYTHIC || quip.rarity == QuipRarity.EPIC || quip.rarity == QuipRarity.RARE) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        }
        Text(
            text = quip.text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (quip.rarity == QuipRarity.MYTHIC) FontWeight.ExtraBold else FontWeight.Medium,
            ),
            color = if (quip.rarity == QuipRarity.MYTHIC) accent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LyricsStyleBackdrop(
    style: LyricsWindowStyle,
    track: LibraryTrack?,
    canvasBackdropEnabled: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val allowBackdropBlur = canvasBackdropEnabled && !LocalDeepPerformanceMode.current
    val animateArtwork = allowBackdropBlur && isPlaying && LocalDazzitMotion.current.enabled &&
        (style == LyricsWindowStyle.APPLE_MUSIC || style == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE ||
            style == LyricsWindowStyle.MINIMAL_SINGLE_LINE || style == LyricsWindowStyle.KARAOKE_STAGE ||
            style == LyricsWindowStyle.CINEMA)
    val artworkMotion = if (animateArtwork) {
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
        val animatedShiftY = if (style == LyricsWindowStyle.CINEMA) null else infinite.animateFloat(
            initialValue = -14f,
            targetValue = 14f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 10500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "canvasShift",
        )
        Modifier.graphicsLayer {
            scaleX = animatedScale
            scaleY = animatedScale
            translationY = animatedShiftY?.value ?: 0f
        }
    } else {
        Modifier.graphicsLayer { scaleX = 1.10f; scaleY = 1.10f }
    }
    val flat = lyricsStageColor(style)
    val showArtwork = allowBackdropBlur && (flat == null || style == LyricsWindowStyle.KARAOKE_STAGE || style == LyricsWindowStyle.CINEMA)
    // Nothing to add: the player's own background already fills the screen.
    if (flat == null && !showArtwork) return
    Box(modifier.fillMaxSize().clipToBounds()) {
        if (showArtwork) {
            StitchTrackArtwork(
                uri = track?.uri,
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
private fun MultiLineLyricsListViewport(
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
) {
    // Apple Music & Spotify default strongly left-aligned unless user overrides explicitly via centered mode
    val stylePrefersStart = windowStyle == LyricsWindowStyle.APPLE_MUSIC ||
        windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE ||
        windowStyle == LyricsWindowStyle.SPOTIFY ||
        windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC
    val effectiveCenter = windowStyle == LyricsWindowStyle.NOCTURNE || (!stylePrefersStart && centerAligned)
    val effectiveAlign = if (effectiveCenter) TextAlign.Center else TextAlign.Start

    val verticalSpacing = when (windowStyle) {
        LyricsWindowStyle.APPLE_MUSIC -> 22.dp
        LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE -> 26.dp
        LyricsWindowStyle.SPOTIFY -> 16.dp
        LyricsWindowStyle.YOUTUBE_MUSIC -> 12.dp
        else -> 14.dp
    }

    val hasActiveLock = lyrics.isSynced && activeLineIdx >= 0
    val motion = LocalDazzitMotion.current
    val animateScroll = motion.enabled && !LocalDeepPerformanceMode.current
    val hidePast = behavior.lineDisappearPast || behavior.mode == LyricsBehaviorMode.LINE_DISAPPEAR
    val translations = LocalLyricTranslation.current
    val focusedTranslation = lyrics.lines.getOrNull(scrollLine)?.let { translations.lines[it.text] }

    // Only a mounted list can follow lyrics. A scroll changes layoutInfo every frame, but only
    // viewport changes require a new anchor. Wait for resizing controls to settle before retargeting.
    LaunchedEffect(listState, lyrics, scrollLine, windowStyle, hidePast, focusedTranslation, fontScale, animateScroll) {
        if (scrollLine !in lyrics.lines.indices) return@LaunchedEffect
        var initial = true
        snapshotFlow { listState.layoutInfo.viewportSize }.collectLatest { viewport ->
            if (viewport.height <= 0 || viewport.width <= 0) return@collectLatest
            if (!initial && animateScroll) {
                repeat(2) { withFrameNanos { } }
            }
            initial = false
            if (listState.layoutInfo.viewportSize != viewport) return@collectLatest
            val anchor = if (hidePast) 0 else (viewport.height * 0.28f).toInt()
            if (animateScroll) listState.animateScrollToItem(scrollLine, -anchor)
            else listState.scrollToItem(scrollLine, -anchor)
        }
    }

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
                windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE && !controlsVisible -> 18.dp
                controlsVisible -> 28.dp
                else -> 52.dp
            },
            bottom = when {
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
                    windowStyle = windowStyle,
                    behavior = behavior,
                    wordStyle = wordStyle,
                    fontScale = fontScale,
                    textAlign = effectiveAlign,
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
                    onClick = {
                        line.timeMs?.let(onSeekTo)
                    },
                    onLongPress = onLongPressLine?.let { open -> { open(idx) } },
                )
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
    windowStyle: LyricsWindowStyle,
    behavior: LyricsBehaviorConfig,
    wordStyle: LyricsAnimationStyle?,
    fontScale: Float,
    textAlign: TextAlign,
    romanizedText: String?,
    swapRomanizationAsMain: Boolean = false,
    isSynced: Boolean = true,
    hasActiveLock: Boolean = true,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    val motion = LocalDazzitMotion.current
    val canSeek = line.timeMs != null
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val progressiveAlpha = if (!hasActiveLock) {
        0.92f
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
        targetValue = if (isActive) 1.0f else progressiveAlpha,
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
        LyricsWindowStyle.YOUTUBE_MUSIC -> 20f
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

    val rowTransformOrigin = if (textAlign == TextAlign.Center) {
        TransformOrigin.Center
    } else {
        // Anchor horizontal scaling at the left edge so active magnified lines never clip on the left.
        TransformOrigin(0f, 0.5f)
    }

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
            top = if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC) 10.dp else 6.dp,
            bottom = if (windowStyle == LyricsWindowStyle.YOUTUBE_MUSIC) 10.dp else 6.dp,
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
            horizontalAlignment = if (textAlign == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val isApple = windowStyle == LyricsWindowStyle.APPLE_MUSIC ||
                windowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE
            if (line.text == "♪" && isActive && isApple) {
                AppleInterludeDots()
            } else {
                LyricWordText(
                    line = line,
                    text = primaryLineText,
                    nextTimeMs = nextLineTimeMs,
                    position = wordPosition,
                    effect = if (isActive) wordStyle else null,
                    ink = if (isActive && wordStyle != null) highlightAccent else baseColor,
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

/**
 * Japanese Karaoke single-line bouncing-ball viewport.
 * A bright indicator ball hops along a clean sinusoidal arc across the active word or proportional char span.
 */
@Composable
private fun JapaneseKaraokeBouncingBallViewport(
    lyrics: TrackLyrics,
    activeLineIdx: Int,
    effectivePosMs: Long,
    isPlaying: Boolean,
    fontScale: Float,
    autoRomanize: Boolean,
    swapRomanizationAsMain: Boolean,
    romanizedLinesMap: Map<String, String>,
    songLanguageContext: CjkLanguageContext,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var karaokeOffsetMs by remember { mutableStateOf(KaraokeSyncPrefs.loadGlobalOffsetMs(context)) }
    val smoothPosState = rememberSmoothKaraokePositionMs(
        effectivePosMs = effectivePosMs,
        isPlaying = isPlaying,
        globalOffsetMs = karaokeOffsetMs,
    )

    val safeIdx = activeLineIdx.coerceIn(0, (lyrics.lines.size - 1).coerceAtLeast(0))
    val line = lyrics.lines.getOrNull(safeIdx) ?: lyrics.lines.firstOrNull() ?: return
    val nextTimeMs = lyrics.lines.getOrNull(safeIdx + 1)?.timeMs
    val lineStartMs = line.timeMs ?: 0L
    val lineDurationMs = ((nextTimeMs ?: (lineStartMs + 3_500L)) - lineStartMs).coerceAtLeast(600L)
    val paceFactor = remember(lineDurationMs) { KaraokeSyncPrefs.paceFactorForDurationMs(lineDurationMs) }
    val bounceAmpDp = remember(paceFactor) { (19f / paceFactor.coerceIn(0.8f, 1.6f)).coerceIn(10f, 22f) }

    val romanized = if (autoRomanize) {
        romanizedLinesMap[line.text]
            ?: LyricsRomanizer.getCached(line.text, songLanguageContext)?.takeIf { it != line.text }
    } else null
    val (primaryText, secondaryText) = lyricLines(line.text, romanized, swapRomanizationAsMain)

    val tokens = remember(primaryText) {
        primaryText.split(" ").filter { it.isNotBlank() }.ifEmpty { listOf(primaryText) }
    }
    val smoothPos = smoothPosState.longValue
    val progress = remember(line, nextTimeMs, smoothPos) {
        LyricsResolver.lineProgressFraction(line, nextTimeMs, smoothPos)
    }
    val activeFloatIdx = (tokens.size * progress).coerceIn(0f, (tokens.size - 0.001f).coerceAtLeast(0f))
    val wordIdx = activeFloatIdx.toInt().coerceIn(0, (tokens.size - 1).coerceAtLeast(0))

    val primaryColor = MaterialTheme.colorScheme.primary
    val unsungColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
    val sungText = remember(tokens, wordIdx, primaryColor, unsungColor) {
        buildAnnotatedString {
            tokens.forEachIndexed { idx, token ->
                withStyle(
                    SpanStyle(
                        color = if (idx <= wordIdx) primaryColor else unsungColor,
                        fontWeight = if (idx == wordIdx) FontWeight.ExtraBold else FontWeight.SemiBold,
                    ),
                ) {
                    append(token)
                    if (idx < tokens.lastIndex) append(" ")
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .testTag("japanese_karaoke_viewport"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
            ) {
                val trackW = maxWidth
                val density = androidx.compose.ui.platform.LocalDensity.current
                val ballSizePx = with(density) { 12.dp.toPx() }
                val trackWidthPx = with(density) { trackW.toPx() }
                val baseYPx = with(density) { 22.dp.toPx() }
                val ampPx = with(density) { bounceAmpDp.dp.toPx() }
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .graphicsLayer {
                            // Read smoothPosState inside the compositor phase only (30–185 Hz, zero relayout).
                            val p = LyricsResolver.lineProgressFraction(line, nextTimeMs, smoothPosState.longValue)
                            val fIdx = (tokens.size * p).coerceIn(0f, (tokens.size - 0.001f).coerceAtLeast(0f))
                            val wIdx = fIdx.toInt().coerceIn(0, (tokens.size - 1).coerceAtLeast(0))
                            val hop = (fIdx - wIdx).coerceIn(0f, 1f)
                            val arc = sin(hop * PI).toFloat() * ampPx
                            val xFrac = if (tokens.size <= 1) p else ((wIdx + hop) / tokens.size.toFloat()).coerceIn(0.05f, 0.95f)
                            translationX = (trackWidthPx * xFrac - ballSizePx * 0.5f).coerceAtLeast(0f)
                            translationY = baseYPx - arc
                        }
                        .clip(CircleShape)
                        .background(primaryColor)
                        .testTag("japanese_karaoke_bouncing_ball"),
                )
            }
            Text(
                text = sungText,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = (26f * fontScale).sp,
                    lineHeight = (34f * fontScale).sp,
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!secondaryText.isNullOrBlank()) {
                Text(
                    text = secondaryText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = (15f * fontScale).sp, lineHeight = (20f * fontScale).sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LyricMeaning(line.text, fontScale, ink = MaterialTheme.colorScheme.onSurface)
            KaraokeQuickOffsetBar(
                offsetMs = karaokeOffsetMs,
                onChange = { next ->
                    val clamped = next.coerceIn(KaraokeSyncPrefs.MIN_OFFSET_MS, KaraokeSyncPrefs.MAX_OFFSET_MS)
                    karaokeOffsetMs = clamped
                    KaraokeSyncPrefs.saveGlobalOffsetMs(context, clamped)
                },
            )
        }
    }
}

@Composable
private fun KaraokeStageViewport(
    wordStyle: LyricsAnimationStyle?,
    wordPosition: State<Long>,
    lyrics: TrackLyrics,
    activeLineIdx: Int,
    effectivePosMs: Long,
    fontScale: Float,
    swapRomanizationAsMain: Boolean,
    autoRomanize: Boolean,
    romanizedLinesMap: Map<String, String>,
    songLanguageContext: CjkLanguageContext,
    onSeekTo: (Long) -> Unit,
) {
    val safeIdx = activeLineIdx.coerceIn(0, (lyrics.lines.size - 1).coerceAtLeast(0))
    val currentLine = lyrics.lines.getOrNull(safeIdx) ?: return
    val nextLine = lyrics.lines.getOrNull(safeIdx + 1)
    val progress = LyricsResolver.lineProgressFraction(currentLine, nextLine?.timeMs, effectivePosMs)
    val ownColor = LocalLyricsOwnColor.current
    val onStage = if (ownColor) Color.White else MaterialTheme.colorScheme.onSurface
    val sungGold = if (ownColor) Color(0xFFFFD54F) else MaterialTheme.colorScheme.primary
    val unsungIce = if (ownColor) Color(0xFFE0E7FF).copy(alpha = 0.42f) else onStage.copy(alpha = 0.42f)

    val romanized = if (autoRomanize) {
        romanizedLinesMap[currentLine.text]
            ?: LyricsRomanizer.getCached(currentLine.text, songLanguageContext)?.takeIf { it != currentLine.text }
    } else {
        null
    }

    val (lead, support) = lyricLines(currentLine.text, romanized, swapRomanizationAsMain)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .verticalScroll(rememberScrollState())
            .testTag("lyrics_karaoke_stage"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.material3.LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.width(96.dp).height(3.dp).clip(CircleShape),
            color = sungGold, trackColor = unsungIce,
        )
        Spacer(Modifier.height(10.dp))
        LyricWordText(
            line = currentLine, text = lead, nextTimeMs = nextLine?.timeMs, position = wordPosition,
            effect = wordStyle ?: LyricsAnimationStyle.PLAIN_SWEEP, ink = sungGold, pending = unsungIce,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = (30f * fontScale).sp,
                lineHeight = (38f * fontScale).sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!support.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = support,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = (15f * fontScale).sp),
                color = if (ownColor) Color(0xFFBFD4FF) else onStage.copy(alpha = 0.80f),
                textAlign = TextAlign.Center,
            )
        }
        LyricMeaning(currentLine.text, fontScale)
        if (nextLine != null && nextLine.text.isNotBlank()) {
            Spacer(Modifier.height(26.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(onStage.copy(alpha = 0.08f))
                    .clickable(enabled = nextLine.timeMs != null) {
                        nextLine.timeMs?.let(onSeekTo)
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "UP NEXT",
                    style = MonoSmStyle,
                    color = onStage.copy(alpha = 0.58f),
                )
                Text(
                    text = nextLine.text,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = (18f * fontScale).sp),
                    color = onStage.copy(alpha = 0.84f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CinemaLyricsViewport(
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
    val ink = if (ownColor) Color(0xFFFAFAFA) else MaterialTheme.colorScheme.onSurface

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .verticalScroll(rememberScrollState())
            .testTag("lyrics_cinema_viewport"),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = currentLine,
            transitionSpec = {
                if (!motion.enabled) {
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
                        if (ownColor) Modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.76f))
                        else Modifier,
                    )
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LyricWordText(
                    line = line, text = lead, nextTimeMs = nextLine?.timeMs, position = wordPosition,
                    effect = if (line == currentLine) wordStyle else null, ink = ink,
                    style = MaterialTheme.typography.titleLarge.copy(
                        textAlign = TextAlign.Center,
                        fontSize = (24f * fontScale).sp,
                        lineHeight = (30f * fontScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.2.sp,
                    ),
                )
                if (!support.isNullOrBlank()) {
                    Text(
                        text = support,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = (15f * fontScale).sp, lineHeight = (20f * fontScale).sp),
                        color = if (ownColor) Color(0xFFFFE082).copy(alpha = 0.90f) else MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                }
                LyricMeaning(line.text, fontScale)
            }
        }
        if (!behavior.singleLineOnly && nextLine != null && nextLine.text.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = nextLine.text,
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
private fun MinimalSingleLineViewport(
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
                LyricWordText(
                    line = line, text = lead, nextTimeMs = nextTime, position = wordPosition,
                    effect = if (line == currentLine) wordStyle else null, ink = textColor,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        textAlign = TextAlign.Center,
                        fontSize = (28f * fontScale).sp,
                        lineHeight = (36f * fontScale).sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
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
private fun AppleInterludeDots() {
    val motion = LocalDazzitMotion.current
    val dotAlpha = if (motion.enabled && !LocalDeepPerformanceMode.current) {
        val inf = rememberInfiniteTransition(label = "interludeDots")
        inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "interludeDotAlpha",
        )
    } else null
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { idx ->
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer { alpha = ((dotAlpha?.value ?: 0.75f) - idx * 0.14f).coerceIn(0.25f, 1f) }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface),
            )
        }
    }
}

@Composable
private fun LyricsEmptyState(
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
            Text(listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" \u00b7 "),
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
private fun LyricsBottomActionBar(
    track: LibraryTrack?,
    lyrics: TrackLyrics? = null,
    chromeAlpha: State<Float>,
    autoRomanize: Boolean,
    lyricsOffsetMs: Int,
    isSmartSynced: Boolean = false,
    autoScrollLockedOff: Boolean = false,
    unsyncedHoldingIntro: Boolean = false,
    onToggleAutoScrollLock: (() -> Unit)? = null,
    onCloseLyrics: (() -> Unit)?,
    onToggleAutoRomanize: (() -> Unit)?,
    onAdjustLyricsOffsetMs: ((Int) -> Unit)?,
    onLoadLrcFile: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onOpenEditTags: (() -> Unit)?,
    onSharePoster: (() -> Unit)? = null,
) {
    var showWhyLyricsDetail by remember(lyrics) { mutableStateOf(false) }
    val adaptive = LocalDazzitAdaptive.current
    val compactBar = adaptive.isShortWindow || adaptive.isTinyScreen
    var showCompactSync by remember { mutableStateOf(false) }
    var showCompactToolsMenu by remember { mutableStateOf(false) }
    val actionLabel = when {
        autoScrollLockedOff && isSmartSynced -> "Resume Smart Sync"
        autoScrollLockedOff -> "Resume Auto-Scroll"
        isSmartSynced -> "Stop Smart Sync"
        else -> "Stop Auto-Scroll"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (compactBar) 2.dp else 4.dp, bottom = 2.dp)
            .graphicsLayer { alpha = chromeAlpha.value },
        verticalArrangement = Arrangement.spacedBy(if (compactBar) 4.dp else 6.dp),
    ) {
        if (track?.needsTagFix == true) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f))
                    .clickable(enabled = onOpenEditTags != null) { onOpenEditTags?.invoke() }
                    .padding(horizontal = 12.dp, vertical = if (compactBar) 6.dp else 8.dp)
                    .testTag("lyrics_fix_tags_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Fix tags · Online lyrics lookup skipped (missing or garbled tags)",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = if (compactBar) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val explanation = lyrics?.matchExplanation
        if (lyrics != null) {
            val whySummary = explanation?.formatSummary()
                ?: "${lyrics.sourceLabel} · ${track?.title.orEmpty()} — ${track?.artist.orEmpty()}"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.52f))
                    .clickable { showWhyLyricsDetail = !showWhyLyricsDetail }
                    .padding(horizontal = 10.dp, vertical = if (compactBar) 4.dp else 6.dp)
                    .testTag("lyrics_why_these_lyrics_row"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (showWhyLyricsDetail) "Why these lyrics? (hide)" else "Why these lyrics? · ${lyrics.sourceLabel}" +
                        (if (lyrics.isWordSynced) " · Word by word" else if (lyrics.isSynced && lyrics.originalTiming?.isSynced != false) " · Synced" else ""),
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = if (compactBar && !showWhyLyricsDetail) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showWhyLyricsDetail) {
                    Text(
                        text = whySummary,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("lyrics_why_these_lyrics_detail"),
                    )
                }
            }
        }
        if (compactBar) {
            if (showCompactSync && onAdjustLyricsOffsetMs != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lyrics_live_offset_bar"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(999.dp)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                                .clickable { onAdjustLyricsOffsetMs((lyricsOffsetMs - 100).coerceIn(-5_000, 5_000)) }
                                .padding(horizontal = 10.dp)
                                .testTag("lyrics_offset_minus")
                                .semantics { contentDescription = "Delay lyrics by 100 milliseconds" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("-0.1s", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 64.dp, minHeight = HigSpacing.minTouch)
                                .clickable { onAdjustLyricsOffsetMs(0) }
                                .padding(horizontal = 8.dp)
                                .testTag("lyrics_offset_reset")
                                .semantics { contentDescription = "Reset lyrics offset to zero" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = formatLyricsOffsetBadge(lyricsOffsetMs),
                                style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                                color = if (lyricsOffsetMs == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                                .clickable { onAdjustLyricsOffsetMs((lyricsOffsetMs + 100).coerceIn(-5_000, 5_000)) }
                                .padding(horizontal = 10.dp)
                                .testTag("lyrics_offset_plus")
                                .semantics { contentDescription = "Advance lyrics by 100 milliseconds" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("+0.1s", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (onCloseLyrics != null) {
                        Box(
                            modifier = Modifier
                                .size(HigSpacing.minTouch)
                                .applePressScale(0.90f)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.74f))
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
                        LyricDisplayButton(autoRomanize, onToggleAutoRomanize, buttonSize = HigSpacing.minTouch)
                    }
                }
                if (onAdjustLyricsOffsetMs != null) {
                    val syncActive = showCompactSync || lyricsOffsetMs != 0
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = HigSpacing.minTouch)
                            .clip(CircleShape)
                            .background(
                                if (syncActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.74f),
                            )
                            .border(
                                1.dp,
                                if (syncActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                CircleShape,
                            )
                            .clickable { showCompactSync = !showCompactSync }
                            .padding(horizontal = 12.dp)
                            .testTag("lyrics_compact_sync_toggle")
                            .semantics { contentDescription = "Toggle lyric sync adjustment" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = formatLyricsOffsetBadge(lyricsOffsetMs),
                            style = MonoSmStyle.copy(fontWeight = if (syncActive) FontWeight.Bold else FontWeight.Normal),
                            color = if (syncActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = { showCompactToolsMenu = true },
                        modifier = Modifier
                            .size(HigSpacing.minTouch)
                            .applePressScale(0.90f)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.74f))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), CircleShape)
                            .testTag("lyrics_compact_tools_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreHoriz,
                            contentDescription = "Lyrics tools",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    HigPopoverMenu(
                        expanded = showCompactToolsMenu,
                        onDismissRequest = { showCompactToolsMenu = false },
                    ) {
                        if (lyrics != null && lyrics.lines.isNotEmpty() && onToggleAutoScrollLock != null) {
                            HigMenuItem(
                                title = actionLabel,
                                icon = if (autoScrollLockedOff) Icons.Outlined.PlayArrow else Icons.Outlined.StopCircle,
                                onClick = {
                                    showCompactToolsMenu = false
                                    onToggleAutoScrollLock()
                                },
                                modifier = Modifier.testTag("lyrics_stop_auto_scroll_button"),
                            )
                        }
                        if (onSharePoster != null) {
                            HigMenuItem(
                                title = "Share lyrics",
                                icon = Icons.Outlined.Share,
                                onClick = {
                                    showCompactToolsMenu = false
                                    onSharePoster()
                                },
                                modifier = Modifier.testTag("lyrics_share_poster_button"),
                            )
                        }
                        HigMenuItem(
                            title = "Add lyrics file",
                            icon = Icons.Outlined.UploadFile,
                            onClick = {
                                showCompactToolsMenu = false
                                onLoadLrcFile()
                            },
                            modifier = Modifier.testTag("lyrics_load_lrc_button"),
                        )
                        if (track != null && !track.isReferenceTone) {
                            if (onOpenEditTags != null) {
                                HigMenuItem(
                                    title = "Edit tags & search",
                                    icon = Icons.Outlined.Edit,
                                    onClick = {
                                        showCompactToolsMenu = false
                                        onOpenEditTags()
                                    },
                                    modifier = Modifier.testTag("lyrics_edit_tags_button"),
                                )
                            }
                            HigMenuItem(
                                title = "Refresh lyrics",
                                icon = Icons.Outlined.Refresh,
                                showDivider = false,
                                onClick = {
                                    showCompactToolsMenu = false
                                    onRefreshLyrics()
                                },
                                modifier = Modifier.testTag("lyrics_refresh_button"),
                            )
                        }
                    }
                }
            }
            return@Column
        }
        if (lyrics != null && lyrics.lines.isNotEmpty() && onToggleAutoScrollLock != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // First in the row, so a long pill label can never squeeze it off a narrow screen.
                if (onSharePoster != null) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .applePressScale(0.90f)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), CircleShape)
                            .clickable(onClick = onSharePoster)
                            .testTag("lyrics_share_poster_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = "Share lyrics",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (unsyncedHoldingIntro && !autoScrollLockedOff) {
                    Text(
                        text = "Holding intro",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("lyrics_intro_hold_badge"),
                    )
                }
                val pillTint = if (autoScrollLockedOff) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color(0xFFFF453A)
                }
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .applePressScale(0.95f)
                        .clip(CircleShape)
                        .background(pillTint.copy(alpha = 0.16f))
                        .border(1.dp, pillTint.copy(alpha = 0.45f), CircleShape)
                        .clickable(onClick = onToggleAutoScrollLock)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("lyrics_stop_auto_scroll_button")
                        .semantics { contentDescription = actionLabel },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (autoScrollLockedOff) Icons.Outlined.PlayArrow else Icons.Outlined.StopCircle,
                        contentDescription = null,
                        tint = pillTint,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = actionLabel,
                        style = HigType.footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = pillTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (onAdjustLyricsOffsetMs != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lyrics_live_offset_bar"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(999.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable { onAdjustLyricsOffsetMs((lyricsOffsetMs - 100).coerceIn(-5_000, 5_000)) }
                            .padding(horizontal = 10.dp)
                            .testTag("lyrics_offset_minus")
                            .semantics { contentDescription = "Delay lyrics by 100 milliseconds" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "-0.1s",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 68.dp, minHeight = 48.dp)
                            .clickable { onAdjustLyricsOffsetMs(0) }
                            .padding(horizontal = 8.dp)
                            .testTag("lyrics_offset_reset")
                            .semantics { contentDescription = "Reset lyrics offset to zero" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = formatLyricsOffsetBadge(lyricsOffsetMs),
                            style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                            color = if (lyricsOffsetMs == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable { onAdjustLyricsOffsetMs((lyricsOffsetMs + 100).coerceIn(-5_000, 5_000)) }
                            .padding(horizontal = 10.dp)
                            .testTag("lyrics_offset_plus")
                            .semantics { contentDescription = "Advance lyrics by 100 milliseconds" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "+0.1s",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.74f))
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
                    LyricDisplayButton(autoRomanize, onToggleAutoRomanize)
                }
            }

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
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.74f))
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
                    if (onOpenEditTags != null) {
                        IconButton(
                            onClick = onOpenEditTags,
                            modifier = Modifier
                                .size(48.dp)
                                .applePressScale(0.90f)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.74f))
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
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.74f))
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

fun formatLyricsOffsetBadge(offsetMs: Int): String {
    if (offsetMs == 0) return "Sync 0.0s"
    val sign = if (offsetMs > 0) "+" else ""
    return String.format(Locale.US, "%s%.1fs", sign, offsetMs / 1000f)
}

/**
 * Dreamy karaoke pitch-guide viewport inspired by reference clip 2:
 * - Thin horizontal staff lines at top with orange melody bars and a gliding white playhead
 * - Soft ambient translucent glow + stacked multi-line stanza
 * - Secondary (romanized or native) text rendered cleanly above the main line
 * - Left-to-right red highlight wipe progressing smoothly with playback
 */
@Composable
private fun MelodyKaraokeGuideViewport(
    lyrics: TrackLyrics,
    activeLineIdx: Int,
    effectivePosMs: Long,
    isPlaying: Boolean,
    fontScale: Float,
    autoRomanize: Boolean,
    swapRomanizationAsMain: Boolean,
    romanizedLinesMap: Map<String, String>,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var karaokeOffsetMs by remember { mutableStateOf(KaraokeSyncPrefs.loadGlobalOffsetMs(context)) }
    val smoothPosState = rememberSmoothKaraokePositionMs(
        effectivePosMs = effectivePosMs,
        isPlaying = isPlaying,
        globalOffsetMs = karaokeOffsetMs,
    )

    val lines = lyrics.lines
    val safeIdx = activeLineIdx.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
    val activeLine = lines.getOrNull(safeIdx)
    val nextLine = lines.getOrNull(safeIdx + 1)
    val lineStart = activeLine?.timeMs ?: 0L
    val lineEnd = (nextLine?.timeMs ?: (lineStart + 4200L)).coerceAtLeast(lineStart + 600L)
    val lineSpan = (lineEnd - lineStart).coerceAtLeast(1L).toFloat()

    // Deterministic decorative note bars per line index for the melody pitch guide
    val noteBars = remember(safeIdx, activeLine?.text) {
        val seed = (activeLine?.text.orEmpty().hashCode() xor (safeIdx * 7919))
        List(7) { i ->
            val raw = ((seed + i * 2654435761L) and 0xFFL).toFloat() / 255f
            val start = (i / 7f) + 0.02f
            val width = (0.08f + raw * 0.06f).coerceAtMost((1f - start).coerceAtLeast(0.04f))
            val row = (raw * 4f).toInt().coerceIn(0, 4)
            Triple(start, width, row)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag("melody_karaoke_viewport"),
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Horizontal melody pitch guide with vsync-locked gliding playhead (30–185 Hz, draw-phase only).
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = ((smoothPosState.longValue - lineStart).toFloat() / lineSpan).coerceIn(0f, 1f)
                val staffColor = Color.White.copy(alpha = 0.20f)
                val barColor = Color(0xFFFF9F0A)
                for (r in 0..4) {
                    val y = size.height * (r / 4f)
                    drawLine(
                        color = staffColor,
                        start = androidx.compose.ui.geometry.Offset(0f, y),
                        end = androidx.compose.ui.geometry.Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                noteBars.forEach { (startFrac, widthFrac, row) ->
                    val y = size.height * (row / 4f)
                    val x0 = size.width * startFrac
                    val x1 = size.width * (startFrac + widthFrac)
                    val alpha = if (p >= startFrac) 1f else 0.65f
                    drawLine(
                        color = barColor.copy(alpha = alpha),
                        start = androidx.compose.ui.geometry.Offset(x0, y),
                        end = androidx.compose.ui.geometry.Offset(x1, y),
                        strokeWidth = 5.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                }
                val playX = size.width * p
                drawLine(
                    color = Color.White.copy(alpha = 0.92f),
                    start = androidx.compose.ui.geometry.Offset(playX, 0f),
                    end = androidx.compose.ui.geometry.Offset(playX, size.height),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }

        // Stacked active + next lyric stanza with ruby/secondary text above
        val visibleIndices = listOfNotNull(
            safeIdx.takeIf { it in lines.indices },
            (safeIdx + 1).takeIf { it in lines.indices },
        )
        visibleIndices.forEach { idx ->
            val line = lines[idx]
            val romaji = if (autoRomanize) romanizedLinesMap[line.text]?.takeIf { it.isNotBlank() } else null
            val (mainText, topRubyText) = lyricLines(line.text, romaji, swapRomanizationAsMain)
            val isCurrent = idx == safeIdx
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!topRubyText.isNullOrBlank()) {
                    Text(
                        text = topRubyText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = (13f * fontScale).sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = if (isCurrent) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.45f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val fillTextColor = Color(0xFFFF3B5C)
                Box {
                    Text(
                        text = mainText,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = (24f * fontScale).sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.62f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                    if (isCurrent) {
                        Text(
                            text = mainText,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = (24f * fontScale).sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = fillTextColor,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            modifier = Modifier.drawWithContent {
                                val wipe = ((smoothPosState.longValue - lineStart).toFloat() / lineSpan).coerceIn(0f, 1f)
                                if (wipe > 0.004f) {
                                    clipRect(right = size.width * wipe) {
                                        this@drawWithContent.drawContent()
                                    }
                                }
                            },
                        )
                    }
                }
                if (isCurrent) LyricMeaning(line.text, fontScale)
            }
        }

        KaraokeQuickOffsetBar(
            offsetMs = karaokeOffsetMs,
            onChange = { next ->
                val clamped = next.coerceIn(KaraokeSyncPrefs.MIN_OFFSET_MS, KaraokeSyncPrefs.MAX_OFFSET_MS)
                karaokeOffsetMs = clamped
                KaraokeSyncPrefs.saveGlobalOffsetMs(context, clamped)
            },
        )
    }
}

@Composable
private fun KaraokeQuickOffsetBar(
    offsetMs: Int,
    onChange: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.30f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("karaoke_global_offset_bar"),
    ) {
        Text(
            text = "−25ms",
            style = MonoSmStyle.copy(fontSize = 11.sp),
            color = Color.White.copy(alpha = 0.82f),
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onChange(offsetMs - 25) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Text(
            text = if (offsetMs >= 0) "Sync +${offsetMs}ms" else "Sync ${offsetMs}ms",
            style = MonoSmStyle.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clickable { onChange(KaraokeSyncPrefs.DEFAULT_LATENCY_LEAD_MS) }
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        Text(
            text = "+25ms",
            style = MonoSmStyle.copy(fontSize = 11.sp),
            color = Color.White.copy(alpha = 0.82f),
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onChange(offsetMs + 25) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun stageInk(window: LyricsWindowStyle): Color = when (window) {
    LyricsWindowStyle.PAPER -> if (LocalLyricsOwnColor.current) Color(0xFF392317) else MaterialTheme.colorScheme.onSurface
    LyricsWindowStyle.APPLE_MUSIC, LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE,
    LyricsWindowStyle.MINIMAL_SINGLE_LINE -> MaterialTheme.colorScheme.onSurface
    else -> if (LocalLyricsOwnColor.current) Color.White else MaterialTheme.colorScheme.onSurface
}

@Composable
private fun PhraseStage(
    lyrics: TrackLyrics, active: Int, position: Long, scale: Float,
    mode: LyricsAnimationStyle, window: LyricsWindowStyle, romanize: Boolean, swap: Boolean,
    readings: Map<String, String>, animate: Boolean, single: Boolean, seek: (Long) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val ink = stageInk(window)
    val typed = mode == LyricsAnimationStyle.TELETYPE
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val size = ((maxWidth.value * 0.086f).coerceIn(24f, 46f) * scale)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                AnimatedContent(targetState = active.coerceIn(0, lyrics.lines.lastIndex),
                    transitionSpec = {
                        if (!animate) (fadeIn(tween(0)) togetherWith fadeOut(tween(0))).using(null)
                        else (fadeIn(motion.microSpringSpec()) + slideInVertically(motion.smoothSpringSpec()) { it / 5 }) togetherWith
                            (fadeOut(motion.microSpringSpec()) + slideOutVertically(motion.smoothSpringSpec()) { -it / 5 })
                    }, label = "lyricPhrase") { index ->
                    val line = lyrics.lines[index]
                    val next = lyrics.lines.getOrNull(index + 1)
                    val (lead, support) = lyricLines(line.text, if (romanize) readings[line.text] else null, swap)
                    val progress = LyricsResolver.lineProgressFraction(line, next?.timeMs, position).coerceIn(0f, 1f)
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val seekLine = Modifier.clickable(enabled = line.timeMs != null) { line.timeMs?.let(seek) }
                        val type = androidx.compose.material3.LocalTextStyle.current.copy(
                            fontSize = size.sp, fontWeight = FontWeight.Bold, lineHeight = (size * 1.45f).sp,
                        )
                        val cutoff = (progress * lead.length).toInt().let {
                            if (lead.getOrNull(it)?.isLowSurrogate() == true) it + 1 else it
                        }
                        val phrase = remember(lead, if (typed && animate) cutoff else lead.length) {
                            buildAnnotatedString {
                                append(lead)
                                if (typed && animate) addStyle(SpanStyle(color = Color.Transparent), cutoff, lead.length)
                            }
                        }
                        Text(phrase, seekLine, color = ink, style = type,
                            fontFamily = if (typed) androidx.compose.ui.text.font.FontFamily.Monospace else null)
                        if (support != null) Text(support, color = ink.copy(alpha = 0.8f), fontSize = (15f * scale).sp)
                        LyricMeaning(line.text, scale, TextAlign.Start, ink)
                        if (mode == LyricsAnimationStyle.CUE_CARDS && !single && next != null) {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(ink.copy(alpha = 0.09f)).clickable(enabled = next.timeMs != null) { next.timeMs?.let(seek) }.padding(16.dp)) {
                                Text("UP NEXT", color = ink.copy(alpha = 0.72f), style = HigType.caption1)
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

internal data class LyricCue(val range: IntRange, val startMs: Long, val endMs: Long) {
    fun progress(positionMs: Long): Float =
        ((positionMs - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)

    // Zero velocity at both ends. A short syllable gets a smaller accent, never a one-frame pop.
    fun emphasis(positionMs: Long, speed: Float = 1f): Float {
        val duration = (endMs - startMs).coerceAtLeast(1L).toFloat()
        val rise = minOf(170f / speed, duration * 0.4f)
        val settle = minOf(260f / speed, duration * 0.6f)
        val t = minOf((positionMs - startMs) / rise, (endMs - positionMs) / settle).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t) * (duration / 180f).coerceAtMost(1f)
    }
}

private val lyricTokens = Regex("""[\p{IsHan}\p{IsHiragana}\p{IsKatakana}]\p{M}*|[^\s\p{IsHan}\p{IsHiragana}\p{IsKatakana}]+""")

internal fun lyricCues(line: LyricLine, text: String, nextTimeMs: Long?): List<LyricCue> {
    val start = line.timeMs ?: return emptyList()
    val end = listOfNotNull(line.endMs, nextTimeMs).filter { it > start }.minOrNull()
    // Match against the displayed string so spacing, repeated words and punctuation survive.
    if (text == line.text && line.words.isNotEmpty()) {
        var cursor = 0
        val timed = mutableListOf<LyricCue>()
        for ((i, word) in line.words.withIndex()) {
            val token = word.text.trim()
            if (token.isEmpty()) continue
            val offset = text.indexOf(token, cursor)
            if (offset < 0 || word.timeMs < (timed.lastOrNull()?.startMs ?: Long.MIN_VALUE)) break
            val until = listOfNotNull(word.endMs, line.words.getOrNull(i + 1)?.timeMs, end)
                .minOrNull() ?: (word.timeMs + 600L)
            val from = if (text.substring(cursor, offset).isBlank()) offset else cursor
            cursor = offset + token.length
            timed += LyricCue(from until cursor, word.timeMs, until.coerceAtLeast(word.timeMs + 1L))
        }
        if (timed.isNotEmpty() && timed.size == line.words.count { it.text.isNotBlank() }) {
            val last = timed.last()
            timed[timed.lastIndex] = last.copy(range = last.range.first until text.length)
            return timed
        }
    }

    // Line-only sync, unmappable provider text and romanization share the same fallback.
    // Longer words get more time so the sweep keeps a roughly even speed.
    val ranges = lyricTokens.findAll(text).map { it.range }.toList()
    val weights = ranges.map { text.codePointCount(it.first, it.last + 1) }
    val total = weights.sum().coerceAtLeast(1)
    val duration = end?.minus(start) ?: 3_200L
    var elapsed = 0
    return ranges.mapIndexed { i, range ->
        val from = start + duration * elapsed / total
        elapsed += weights[i]
        LyricCue(range, from, start + duration * elapsed / total)
    }
}

/** Shape the complete text once. Changing the playhead only redraws the measured glyphs. */
@Composable
internal fun LyricWordText(
    line: LyricLine,
    text: String,
    nextTimeMs: Long?,
    position: State<Long>,
    effect: LyricsAnimationStyle?,
    ink: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    pending: Color = ink.copy(alpha = 0.44f),
) {
    if (effect == null || line.timeMs == null || text.isBlank() ||
        (line.wordConfidence != null && line.words.isEmpty())
    ) {
        Text(text, modifier, color = ink, style = style)
        return
    }

    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val cues = remember(line, text, nextTimeMs) { lyricCues(line, text, nextTimeMs) }
    val current by remember(cues, position) {
        derivedStateOf {
            val now = position.value
            cues.indexOfLast { it.startMs <= now }
        }
    }
    if (!animate) {
        val cutoff = cues.getOrNull(current)?.range?.last?.plus(1) ?: 0
        val highlighted = remember(text, cutoff, ink) {
            buildAnnotatedString {
                append(text)
                if (cutoff > 0) addStyle(SpanStyle(color = ink), 0, cutoff)
            }
        }
        Text(highlighted, modifier, color = pending, style = style)
        return
    }
    val layoutState = remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val glow = effect == LyricsAnimationStyle.RISE_AND_GLOW || effect == LyricsAnimationStyle.APPLE_WORD_GLOW
    val shimmer = effect == LyricsAnimationStyle.SHIMMER_SWEEP
    val pop = effect == LyricsAnimationStyle.APPLE_WORD_GLOW
    val lift = when {
        pop -> 0.11f
        effect == LyricsAnimationStyle.WORD_LIFT -> 0.17f
        glow -> 0.07f
        else -> 0f
    }

    Text(
        text, color = pending, style = style,
        onTextLayout = { layoutState.value = it },
        modifier = modifier.drawWithCache {
            val layout = layoutState.value
            val cue = cues.getOrNull(current)
            if (layout == null || cue == null) return@drawWithCache onDrawWithContent { drawContent() }

            val em = style.fontSize.toPx()
            val start = cue.range.first
            val end = cue.range.last + 1
            val before = if (start > 0) layout.getPathForRange(0, start) else null
            val after = if (end < text.length) layout.getPathForRange(end, text.length) else null
            val halo = if (glow) Shadow(ink.copy(alpha = 0.56f), Offset.Zero, em * 0.36f) else null

            // A long word can wrap. Sweep its visible pieces in reading order, even in RTL.
            val firstLine = layout.getLineForOffset(start)
            val lastLine = layout.getLineForOffset(end - 1)
            val pieces = (firstLine..lastLine).mapNotNull { row ->
                val from = maxOf(start, layout.getLineStart(row))
                val until = minOf(end, layout.getLineEnd(row, visibleEnd = true))
                if (until <= from) return@mapNotNull null
                val path = layout.getPathForRange(from, until)
                val bounds = path.getBounds()
                if (bounds.width <= 0f) return@mapNotNull null
                Triple(path, bounds, layout.getBidiRunDirection(from) == ResolvedTextDirection.Rtl)
            }
            val width = pieces.fold(0f) { sum, piece -> sum + piece.second.width }

            onDrawWithContent {
                if (before != null) clipPath(before) { drawText(layout, color = ink, shadow = halo) }
                if (after != null) clipPath(after) { drawText(layout, color = pending) }
                val now = position.value
                val amount = if (lift > 0f) cue.emphasis(now, motion.clampedSpeed) else 0f
                var remaining = width * cue.progress(now)
                for ((path, bounds, rtl) in pieces) {
                    val filled = remaining.coerceIn(0f, bounds.width)
                    remaining -= bounds.width
                    val edge = if (rtl) bounds.right - filled else bounds.left + filled
                    // Limit growth to a fraction of the inter-word gap, even for very long words.
                    val zoom = if (pop) 1f + amount * minOf(0.14f, em * 0.18f / bounds.width) else 1f
                    translate(top = -em * lift * amount) {
                        scale(zoom, pivot = bounds.center) {
                            clipPath(path) {
                                if (filled < bounds.width) {
                                    clipRect(
                                        left = if (rtl) bounds.left else edge,
                                        right = if (rtl) edge else bounds.right,
                                    ) { drawText(layout, color = pending) }
                                }
                                if (filled > 0f) {
                                    clipRect(
                                        left = if (rtl) edge else bounds.left,
                                        right = if (rtl) bounds.right else edge,
                                    ) { drawText(layout, color = ink, shadow = halo) }
                                }
                                if (shimmer && filled > 0f && filled < bounds.width) {
                                    val radius = em * 0.48f
                                    val intensity = (minOf(filled, bounds.width - filled) / (radius * 0.5f)).coerceIn(0f, 1f)
                                    val peak = lerp(ink, Color.White, 0.45f).copy(alpha = intensity)
                                    clipRect(left = edge - radius, right = edge + radius) {
                                        drawText(
                                            layout,
                                            brush = Brush.horizontalGradient(
                                                listOf(peak.copy(alpha = 0f), peak, peak.copy(alpha = 0f)),
                                                startX = edge - radius, endX = edge + radius,
                                            ),
                                            shadow = Shadow(ink.copy(alpha = 0.9f * intensity), Offset.Zero, em * 0.20f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}
