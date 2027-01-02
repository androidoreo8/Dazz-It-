package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.higHairline
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.dazzit.player.ui.hig.HigType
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.displayEffect
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.ownsLayout
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.hardware.LyricsIntroQuips
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs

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


@Composable
internal fun miniUpcomingText(
    text: String?,
    enabled: Boolean,
    swap: Boolean,
    context: app.dazzit.player.hardware.CjkLanguageContext,
    ready: Boolean,
    samples: Map<String, String>? = null,
): String? {
    if (text == null) return null
    val reading by key(text, context, enabled, swap, ready, samples) {
        produceState<String?>(null) {
            if (enabled && swap) {
                value = if (samples != null) samples[text]
                    else if (LyricsRomanizer.needsRomanization(text)) LyricsRomanizer.romanizeLine(text, context)
                    else null
            }
        }
    }
    return lyricLines(text, reading, swap).first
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
    onOpenFullLyrics: (() -> Unit)?,
    autoRomanize: Boolean = true,
    swapRomanizationAsMain: Boolean = false,
    miniLyricsStyle: MiniLyricsStyle = MiniLyricsStyle.SEAMLESS_BORDERLESS,
    miniLayout: app.dazzit.player.data.MiniLyricLayout = app.dazzit.player.data.MiniLyricLayout.ROMANIZED_STACK,
    lyricsOffsetMs: Int = 0,
    trackTitle: String = "",
    trackArtist: String = "",
    trackAlbum: String = "",
    durationMs: Long = 0L,
    sampleReadings: Map<String, String>? = null,
    isPlaying: Boolean = false,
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
    val preIntroQuip = remember(trackTitle, trackArtist) {
        introQuip(trackTitle, trackArtist)
    }
    AnnounceLyricIntro(preIntroQuip.text.takeIf { showPreIntro })
    val cueIndex = remember(lyrics, activeIdx) { miniCueIndex(lyrics?.lines.orEmpty(), activeIdx) }
    val displayText = remember(lyrics, cueIndex, isLoading, showPreIntro, preIntroQuip) {
        when {
            isLoading -> "Searching lyrics..."
            lyrics == null || lyrics.lines.isEmpty() -> null
            showPreIntro -> preIntroQuip.text
            else -> lyrics.lines.getOrNull(cueIndex)?.text
        }
    } ?: return
    val japaneseReady = rememberJapaneseDictionaryReady()
    // A new line must never inherit the previous asynchronous reading.
    val romanized by key(displayText, songContext, autoRomanize) {
        produceState<String?>(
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
            if (sampleReadings != null) {
                value = sampleReadings[displayText]?.takeIf { autoRomanize }
                return@produceState
            }
            if (isLoading || showPreIntro || !autoRomanize || !LyricsRomanizer.needsRomanization(displayText)) {
                value = null
                return@produceState
            }
            val converted = LyricsRomanizer.romanizeLine(displayText, songContext)
            value = converted.takeIf { it.isNotBlank() && it != displayText }
        }
    }

    val captionSlot = miniCaptionSlot(
        text = displayText,
        reading = romanized,
        lines = lyrics?.lines.orEmpty(),
        cueIndex = cueIndex,
        layout = miniLayout,
        isLoading = isLoading,
        showPreIntro = showPreIntro,
        isSynced = lyrics?.isSynced == true,
        isHoldingIntro = isHoldingIntro,
    )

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
                .then(if (onOpenFullLyrics == null) Modifier else Modifier.clickable(
                    onClickLabel = "Open lyrics", onClick = onOpenFullLyrics,
                ))
                .padding(horizontal = hPad, vertical = vPad)
                .testTag("player_bottom_lyric_caption"),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = captionSlot,
                contentKey = { it.text },
                transitionSpec = {
                    miniLyricChange(motion, if (miniLayout.minimal) 0 else with(density) { (scaledPrimarySp * 0.4f).roundToPx() })
                },
                label = "bottomCaptionText",
            ) { slot ->
                val (primaryText, secondaryText) = lyricLines(slot.text, slot.reading, swapRomanizationAsMain)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactW) 6.dp else 8.dp),
                ) {
                    if (!miniLayout.minimal && miniLyricsStyle != MiniLyricsStyle.SEAMLESS_BORDERLESS) {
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
                        MiniLyricContent(
                            miniLayout, slot.line, effectivePosMs, slot.nextLineTimeMs, primaryText, secondaryText,
                            if (miniLayout == app.dazzit.player.data.MiniLyricLayout.NEXT)
                                miniUpcomingText(slot.nextLine?.text, autoRomanize, swapRomanizationAsMain, songContext, japaneseReady, sampleReadings)
                            else null,
                            MaterialTheme.typography.titleSmall.copy(
                                fontSize = scaledPrimarySp, fontWeight = FontWeight.SemiBold,
                                lineHeight = scaledLineHeightSp, letterSpacing = (-0.2).sp, textAlign = TextAlign.Center,
                            ),
                            MaterialTheme.typography.bodyMedium.copy(
                                fontSize = scaledSecondarySp, lineHeight = (scaledSecondarySp.value * 1.28f).sp,
                                textAlign = TextAlign.Center,
                            ),
                            // The prompt is no line of the song, so [slot.line] is null for it.
                            lyricInk(isMythicPrompt(slot.text, slot.line?.timeMs, slot.isSynced), colorScheme.onSurface),
                            colorScheme.onSurfaceVariant.copy(alpha = 0.85f), adaptiveMaxLines,
                            showInterlude = slot.showInterludeDots,
                            isPlaying = isPlaying,
                        )
                        LyricMeaning(slot.text, compact = true, ink = colorScheme.onSurface,
                            align = if (miniLayout == app.dazzit.player.data.MiniLyricLayout.MINIMAL_LEFT)
                                TextAlign.Start else TextAlign.Center)
                        if (slot.showUnsyncedBadge) {
                        Text(
                            text = if (slot.isHoldingIntro) "INTRO" else "AUTO-SCROLL",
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
    sampleReadings: Map<String, String>? = null,
) {
    if (LocalDeckUnderArtwork.current) return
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
    val lineByLine = track != null && LineByLineLyrics.trackId == track.id
    val animationStyle = if (lineByLine) LyricsAnimationStyle.VINYL_SCROLL else animationStyle
    val lyricsBehavior = if (lineByLine) lyricsBehavior.withMode(app.dazzit.player.data.LyricsBehaviorMode.LINE_SCROLL)
        else lyricsBehavior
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
    // Keep the original offered for saving with the visible lines, including during a fling.
    val incoming = remember(lyrics, lineByLine) {
        (if (lineByLine) lyrics?.lineTimed() else lyrics) to lyrics?.displayedSource
    }
    var displayed by remember(track?.id, track?.uri) { mutableStateOf(incoming) }
    LaunchedEffect(incoming, lyricsListState) {
        if (incoming.first != null) snapshotFlow { lyricsListState.isScrollInProgress }.first { !it }
        displayed = incoming
    }
    val lyrics = displayed.first
    val lyricsWindowStyle = remember(lyrics, lyricsWindowStyle, lineByLine) {
        if (lineByLine) lyricsWindowStyle.forLineByLine()
        else if (lyricsWindowStyle == LyricsWindowStyle.DUET && duetPartner(lyrics?.lines.orEmpty()) == null)
            LyricsWindowStyle.APPLE_MUSIC else lyricsWindowStyle
    }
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
    LaunchedEffect(lyrics, autoRomanize, songLanguageContext, japaneseReady, sampleReadings) {
        if (sampleReadings != null) {
            romanizedLinesMap = if (autoRomanize) sampleReadings else emptyMap()
        } else if (!autoRomanize || lyrics == null || lyrics.lines.isEmpty()) {
            romanizedLinesMap = emptyMap()
        } else {
            // Publish the visible reading before converting the rest of a long track.
            val first = lyrics.lines.getOrNull(activeLineIdx.coerceAtLeast(0))?.text
            if (first != null && first !in romanizedLinesMap && LyricsRomanizer.needsRomanization(first)) {
                val reading = LyricsRomanizer.romanizeLine(first, songLanguageContext)
                if (reading.isNotBlank() && reading != first) romanizedLinesMap = romanizedLinesMap + (first to reading)
            }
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
                timings = lyrics.lines,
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

    // The intro prompt is drawn by the chosen style as its first line. Reading with the follow locked leaves it out.
    val preIntroQuip = remember(track?.title, track?.artist) {
        introQuip(track?.title.orEmpty(), track?.artist.orEmpty())
    }
    val stage = remember(lyrics, preIntroQuip, autoScrollLockedOff) {
        lyrics?.let { stageLyrics(it, preIntroQuip.text.takeUnless { autoScrollLockedOff }) }
    }
    val showPreIntro = !isLoading && !autoScrollLockedOff &&
        LyricsIntroQuips.shouldShowPreIntroQuip(lyrics, effectivePosMs)
    AnnounceLyricIntro(preIntroQuip.text.takeIf { showPreIntro })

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

    // A style that owns its layout has no list yet, so stopping would open it at the first line.
    val lineWhenStopped by rememberUpdatedState(activeLineIdx)
    LaunchedEffect(lyricsListState, autoScrollLockedOff) {
        val line = lineWhenStopped
        if (autoScrollLockedOff && line >= 0 && lyricsListState.layoutInfo.visibleItemsInfo.none { it.index == line }) {
            lyricsListState.scrollToItem(line)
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

    val classic = lyricsWindowStyle.classic && !animationStyle.ownsLayout
    val isStartAlignedStyle = classic || lyricsWindowStyle == LyricsWindowStyle.APPLE_MUSIC ||
        lyricsWindowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE ||
        lyricsWindowStyle == LyricsWindowStyle.SPOTIFY ||
        lyricsWindowStyle == LyricsWindowStyle.YOUTUBE_MUSIC
    val immersiveScale by animateFloatAsState(
        targetValue = if (!controlsVisible && isPlaying && !isStartAlignedStyle) 1.03f else 1.0f,
        animationSpec = motion.springSpec(0.84f, 340f),
        label = "immersiveLyricsScale",
    )
    var lyricsPanel by remember(track?.id, track?.uri) { mutableStateOf<LyricsPanel?>(null) }
    // Keep the anchor mounted while a tool is open. A manual read can also
    // reveal Return in the regular window, never in a chromeless lyric overlay.
    val readingManually = onCloseLyrics != null && !autoScrollFollowing && !autoScrollLockedOff &&
        (controlsVisible || !isPlaying)
    val chromeAlpha = animateFloatAsState(
        targetValue = if (controlsVisible || lyricsPanel != null || readingManually) 1f else 0f,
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
    // Only a scrolling list fades at its edges. Styles that hold still would lose their last line.
    val fixedStage = lyrics?.isSynced == true && !autoScrollLockedOff && (animationStyle.ownsLayout ||
        lyricsWindowStyle == LyricsWindowStyle.CINEMA || lyricsWindowStyle == LyricsWindowStyle.KARAOKE_STAGE ||
        (!classic && (lyricsWindowStyle == LyricsWindowStyle.MINIMAL_SINGLE_LINE || lyricsBehavior.singleLineOnly)))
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
    BoxWithConstraints(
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
        val compactPane = onCloseLyrics != null && maxHeight < 240.dp
        val roomForHeader = maxHeight >= 160.dp
        if (classic) {
            val tint = if (track == null) MaterialTheme.colorScheme.primary else
                app.dazzit.player.ui.theme.rememberArtworkPalette(track.uri, track.coverUrl, track.id).vibrant
            Box(Modifier.fillMaxSize().background(tint.copy(alpha = 0.10f)))
        } else if (showBackdrop) {
            LyricsStyleBackdrop(
                style = lyricsWindowStyle,
                track = track,
                canvasBackdropEnabled = canvasBackdropEnabled,
                isPlaying = isPlaying,
                modifier = Modifier.graphicsLayer { alpha = backdropAlpha.value },
            )
        }
        if (showBackdrop && animationStyle == LyricsAnimationStyle.BIG_WORDS && lyrics?.isSynced == true && !autoScrollLockedOff) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = backdropAlpha.value }.background(BigWordsTone))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compactPane) 6.dp else if (classic || controlsVisible) 16.dp else 12.dp,
                    vertical = if (compactPane) 0.dp else 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (classic && hasLines && !compactPane && roomForHeader &&
                (track != null || sampleReadings != null)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StitchTrackArtwork(
                        uri = track?.uri, coverUrl = track?.coverUrl.orEmpty(), contentDescription = null,
                        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(7.dp)), maxDimPx = 96,
                    )
                    Text(
                        track?.let { listOf(it.title, it.artist).filter { part -> part.isNotBlank() }.joinToString(", ") }
                            ?: "Paper Grid",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (showChrome && !compactPane) {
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
                    .then(if (hasLines && !deepMode && !fixedStage) Modifier.softLyricEdges() else Modifier),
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
                        val staged = stage ?: stageLyrics(lyrics, null)
                        val stagedLyrics = staged.lyrics
                        val stagedActiveIdx = staged.stagedIndex(displayActiveLineIdx, showPreIntro)
                        val stagedScrollIdx = when {
                            showPreIntro -> if (autoScrollFollowing) 0 else -1
                            effectiveScrollLineIdx >= 0 -> staged.stagedIndex(effectiveScrollLineIdx, false)
                            else -> -1
                        }
                        val openStagedPoster: (Int) -> Unit = { index ->
                            val real = staged.realIndex(index)
                            if (real >= 0) openPoster(real)
                        }
                        val effectiveSingleLine = !classic && lyrics.isSynced && !autoScrollLockedOff &&
                            (lyricsWindowStyle == LyricsWindowStyle.MINIMAL_SINGLE_LINE || lyricsBehavior.singleLineOnly)

                        val wordStyle = lyricsWindowStyle.displayEffect(animationStyle, lyricsBehavior)
                            .takeIf { it.isWordEffect }
                        val activeIsInterlude = stagedLyrics.lines.getOrNull(stagedActiveIdx)?.text?.trim() == "♪"
                        // Read the interpolated position only during drawing. Keep paused seeks exact.
                        val wordPosition: State<Long> = if (animateEntry && isPlaying && lyrics.isSynced &&
                            (wordStyle != null || activeIsInterlude ||
                                animationStyle == LyricsAnimationStyle.SPOTLIGHT ||
                                animationStyle == LyricsAnimationStyle.BIG_WORDS ||
                                animationStyle == LyricsAnimationStyle.GHOSTLIGHT ||
                                animationStyle == LyricsAnimationStyle.CUE_CARDS ||
                                animationStyle == LyricsAnimationStyle.TELETYPE ||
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
                                        stagedLyrics, stagedActiveIdx, wordPosition, fontScale,
                                        romanizedLinesMap, autoRomanize, swapRomanizationAsMain, animateEntry, onBackdrop,
                                    ) { onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L)) }
                                }
                                !autoScrollLockedOff && lyrics.isSynced && animationStyle == LyricsAnimationStyle.GHOSTLIGHT -> {
                                    GhostlightStage(
                                        stagedLyrics, stagedActiveIdx, wordPosition, fontScale, stageInk(lyricsWindowStyle),
                                        romanizedLinesMap, autoRomanize, swapRomanizationAsMain, animateEntry,
                                    ) { onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L)) }
                                }
                                !autoScrollLockedOff && lyrics.isSynced && animationStyle == LyricsAnimationStyle.SPOTLIGHT -> {
                                    SpotlightStage(
                                        stagedLyrics, stagedActiveIdx, wordPosition, fontScale, stageInk(lyricsWindowStyle),
                                        romanizedLinesMap, autoRomanize, swapRomanizationAsMain, animateEntry,
                                    ) { onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L)) }
                                }
                                !autoScrollLockedOff && lyrics.isSynced && (animationStyle == LyricsAnimationStyle.CUE_CARDS ||
                                    animationStyle == LyricsAnimationStyle.TELETYPE) -> {
                                    PhraseStage(stagedLyrics, stagedActiveIdx, wordPosition, fontScale,
                                        animationStyle, lyricsWindowStyle, autoRomanize, swapRomanizationAsMain,
                                        romanizedLinesMap, animateEntry, false) {
                                        onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L))
                                    }
                                }
                                lyrics.isSynced && !autoScrollLockedOff && animationStyle == LyricsAnimationStyle.MELODY_KARAOKE -> {
                                    MelodyKaraokeGuideViewport(
                                        lyrics = stagedLyrics,
                                        activeLineIdx = stagedActiveIdx,
                                        effectivePosMs = effectivePosMs,
                                        isPlaying = isPlaying,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                    )
                                }

                                lyrics.isSynced && !autoScrollLockedOff && animationStyle == LyricsAnimationStyle.JAPANESE_KARAOKE -> {
                                    JapaneseKaraokeBouncingBallViewport(
                                        lyrics = stagedLyrics,
                                        activeLineIdx = stagedActiveIdx,
                                        effectivePosMs = effectivePosMs,
                                        isPlaying = isPlaying,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                        songLanguageContext = songLanguageContext,
                                    )
                                }

                                lyrics.isSynced && !autoScrollLockedOff && lyricsWindowStyle == LyricsWindowStyle.CINEMA -> {
                                    CinemaLyricsViewport(
                                        wordStyle = wordStyle,
                                        wordPosition = wordPosition,
                                        lyrics = stagedLyrics,
                                        activeLineIdx = stagedActiveIdx,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                        songLanguageContext = songLanguageContext,
                                        behavior = lyricsBehavior,
                                        onSeekTo = { onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L)) },
                                    )
                                }

                                lyrics.isSynced && !autoScrollLockedOff && lyricsWindowStyle == LyricsWindowStyle.KARAOKE_STAGE -> {
                                    KaraokeStageViewport(
                                        wordStyle = wordStyle,
                                        wordPosition = wordPosition,
                                        lyrics = stagedLyrics,
                                        activeLineIdx = stagedActiveIdx,
                                        effectivePosMs = effectivePosMs,
                                        fontScale = fontScale,
                                        autoRomanize = autoRomanize,
                                        swapRomanizationAsMain = swapRomanizationAsMain,
                                        romanizedLinesMap = romanizedLinesMap,
                                        songLanguageContext = songLanguageContext,
                                        onSeekTo = { onSeekTo((it - combinedOffsetMs).coerceAtLeast(0L)) },
                                    )
                                }

                                effectiveSingleLine -> {
                                    MinimalSingleLineViewport(
                                        wordStyle = wordStyle,
                                        wordPosition = wordPosition,
                                        lyrics = stagedLyrics,
                                        activeLineIdx = stagedActiveIdx,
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
                                                        lyrics = stagedLyrics,
                                                        listState = lyricsListState,
                                                        scrollLine = stagedScrollIdx,
                                                        activeLineIdx = stagedActiveIdx,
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
                                                        onLongPressLine = openStagedPoster,
                                                        reading = !autoScrollFollowing,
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
                                                            coverUrl = track?.coverUrl.orEmpty(),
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
                                            lyrics = stagedLyrics,
                                            listState = lyricsListState,
                                            scrollLine = stagedScrollIdx,
                                            activeLineIdx = stagedActiveIdx,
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
                                            onLongPressLine = openStagedPoster,
                                            reading = !autoScrollFollowing,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (showChrome) {
                LyricsBottomActionBar(
                    offerSource = displayed.second,
                    compactPane = compactPane,
                    extraTools = if (compactPane) headerTrailing else null,
                    panel = lyricsPanel,
                    onPanel = { lyricsPanel = it },
                    showReturn = showLyricsReturn(hasLines, autoScrollFollowing, autoScrollLockedOff),
                    onReturn = {
                        if (autoScrollLockedOff) LineByLineLyrics.trackId = track?.id
                        autoScrollLockedOff = false
                        autoScrollFollowing = true
                    },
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
                        if (!nextLocked) LineByLineLyrics.trackId = track?.id
                        autoScrollLockedOff = nextLocked
                        autoScrollFollowing = !nextLocked
                    },
                    onChosenStyle = if (lineByLine) {
                        {
                            LineByLineLyrics.trackId = null
                            autoScrollLockedOff = false
                            autoScrollFollowing = true
                        }
                    } else null,
                    onCloseLyrics = onCloseLyrics,
                    onToggleAutoRomanize = onToggleAutoRomanize,
                    onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                    onLoadLrcFile = onLoadLrcFile,
                    onRefreshLyrics = onRefreshLyrics,
                    onSharePoster = if (track != null && !track.isReferenceTone) {
                        {
                            openPoster(
                                if (displayActiveLineIdx >= 0) displayActiveLineIdx
                                else (stage?.realIndex(lyricsListState.firstVisibleItemIndex) ?: 0).coerceAtLeast(0),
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
    LyricsWindowStyle.DUET,
    LyricsWindowStyle.APPLE_MUSIC,
    LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE,
    LyricsWindowStyle.CLASSIC_LEFT, LyricsWindowStyle.CLASSIC_CENTERED,
    LyricsWindowStyle.MINIMAL_SINGLE_LINE -> null
}


@Composable
internal fun stageInk(window: LyricsWindowStyle): Color = when (window) {
    LyricsWindowStyle.PAPER -> if (LocalLyricsOwnColor.current) Color(0xFF392317) else MaterialTheme.colorScheme.onSurface
    LyricsWindowStyle.DUET, LyricsWindowStyle.APPLE_MUSIC, LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE,
    LyricsWindowStyle.MINIMAL_SINGLE_LINE -> MaterialTheme.colorScheme.onSurface
    else -> if (LocalLyricsOwnColor.current) Color.White else MaterialTheme.colorScheme.onSurface
}
