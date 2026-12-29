package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.dazzit.player.hardware.CjkLanguageContext
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.PI
import kotlin.math.sin

/**
 * Japanese Karaoke single-line bouncing-ball viewport.
 * A bright indicator ball hops along a clean sinusoidal arc across the active word or proportional char span.
 */
@Composable
internal fun JapaneseKaraokeBouncingBallViewport(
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
internal fun KaraokeStageViewport(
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


/**
 * Dreamy karaoke pitch-guide viewport inspired by reference clip 2:
 * - Thin horizontal staff lines at top with orange melody bars and a gliding white playhead
 * - Soft ambient translucent glow + stacked multi-line stanza
 * - Secondary (romanized or native) text rendered cleanly above the main line
 * - Left-to-right red highlight wipe progressing smoothly with playback
 */
@Composable
internal fun MelodyKaraokeGuideViewport(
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
