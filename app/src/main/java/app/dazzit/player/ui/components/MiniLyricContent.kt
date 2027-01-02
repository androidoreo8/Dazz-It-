package app.dazzit.player.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.MiniLyricLayout
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.LyricLine

// Keep the index of the displayed line, including after seeking into a
// blank timing marker. Never wrap a trailing silence to the first phrase.
internal fun miniCueIndex(lines: List<LyricLine>, from: Int): Int {
    if (from !in lines.indices) return -1
    for (index in from..lines.lastIndex) if (lines[index].text.isNotBlank()) return index
    return -1
}

internal fun miniSecond(layout: MiniLyricLayout, support: String?, next: String?): String? =
    when (layout) {
        MiniLyricLayout.NEXT -> next
        MiniLyricLayout.MINIMAL_LEFT, MiniLyricLayout.MINIMAL_CENTERED,
        MiniLyricLayout.ROMANIZED_STACK -> support
        else -> null
    }?.takeIf { it.isNotBlank() }

internal fun minimalRows(hasSupport: Boolean, hasMeaning: Boolean, limit: Int): Int =
    if (hasSupport || hasMeaning) 1 else limit.coerceIn(1, 2)

// Snapshot every field rendered inside AnimatedContent so an exiting line never
// reads the next line's cue index during its fade-out (which caused a 3-frame flash).
internal data class MiniCaptionSlot(
    val text: String,
    val reading: String?,
    val line: LyricLine?,
    val nextLine: LyricLine?,
    val nextLineTimeMs: Long?,
    val isSynced: Boolean,
    val showUnsyncedBadge: Boolean,
    val isHoldingIntro: Boolean,
    val showInterludeDots: Boolean = false,
)

internal fun miniCaptionSlot(
    text: String,
    reading: String?,
    lines: List<LyricLine>,
    cueIndex: Int,
    layout: MiniLyricLayout,
    isLoading: Boolean,
    showPreIntro: Boolean,
    isSynced: Boolean,
    isHoldingIntro: Boolean,
): MiniCaptionSlot {
    val line = if (isLoading || showPreIntro) null else lines.getOrNull(cueIndex)
    val nextLine = when {
        layout != MiniLyricLayout.NEXT -> null
        line != null -> lines.getOrNull(miniCueIndex(lines, cueIndex + 1))
        showPreIntro -> lines.firstOrNull { it.text.isNotBlank() }
        else -> null
    }
    val nextLineTimeMs = if (isLoading || showPreIntro) null else lines.getOrNull(cueIndex + 1)?.timeMs
    val showUnsyncedBadge = !isSynced && lines.isNotEmpty() && !isLoading && !showPreIntro
    val dots = !isLoading && !showPreIntro && showInterludeDots(lines, cueIndex)
    return MiniCaptionSlot(
        text = text,
        reading = reading,
        line = line,
        nextLine = nextLine,
        nextLineTimeMs = nextLineTimeMs,
        isSynced = isSynced,
        showUnsyncedBadge = showUnsyncedBadge,
        isHoldingIntro = isHoldingIntro,
        showInterludeDots = dots,
    )
}

@Composable
internal fun MiniLyricContent(
    layout: MiniLyricLayout,
    line: LyricLine?,
    positionMs: Long,
    nextMs: Long?,
    lead: String,
    support: String?,
    next: String?,
    primaryStyle: TextStyle,
    secondaryStyle: TextStyle,
    ink: Color,
    secondaryInk: Color,
    maxLines: Int,
    showInterlude: Boolean = lead.trim() == "♪" && nextMs != null,
    isPlaying: Boolean = false,
) {
    val secondary = miniSecond(layout, support, next)
    if (showInterlude && nextMs != null) {
        val pos = if (isPlaying) {
            rememberSmoothKaraokePositionMs(positionMs, isPlaying = true, globalOffsetMs = 0)
        } else {
            rememberUpdatedState(positionMs)
        }
        InterludeProgressDots(
            startMs = line?.timeMs,
            endMs = nextMs,
            position = pos,
            ink = ink,
            dotSize = 7.dp,
            spacing = 6.dp,
        )
        return
    }
    if (layout.minimal) {
        val meaning = line != null && !LocalTranslationOnTop.current &&
            LocalLyricTranslation.current.lines[line.text] != null
        val align = if (layout == MiniLyricLayout.MINIMAL_LEFT) TextAlign.Start else TextAlign.Center
        Text(
            lead, modifier = Modifier.fillMaxWidth(), textAlign = align, color = ink,
            style = primaryStyle.copy(shadow = null, fontWeight = FontWeight.SemiBold),
            maxLines = minimalRows(secondary != null, meaning, maxLines), overflow = TextOverflow.Ellipsis,
        )
        if (!meaning && secondary != null) Text(
            secondary, modifier = Modifier.fillMaxWidth(), textAlign = align, color = secondaryInk,
            style = secondaryStyle.copy(shadow = null), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        return
    }
    val rows = if (secondary != null || layout == MiniLyricLayout.FLOATING) 1 else maxLines
    if (layout == MiniLyricLayout.SPOTLIGHT && line?.timeMs != null) {
        LyricWordText(line, lead, nextMs, rememberUpdatedState(positionMs),
            LyricsAnimationStyle.SPOTLIGHT, ink, primaryStyle, maxLines = rows)
    } else {
        Text(lead, style = primaryStyle, color = ink, maxLines = rows, overflow = TextOverflow.Ellipsis)
    }
    if (secondary != null) {
        Text(secondary, style = secondaryStyle, color = secondaryInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
