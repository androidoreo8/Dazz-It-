package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import java.util.Locale

@Composable
internal fun LyricsBottomActionBar(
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
