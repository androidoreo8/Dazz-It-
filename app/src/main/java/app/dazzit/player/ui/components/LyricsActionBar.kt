package app.dazzit.player.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale

@Composable
internal fun LyricsBottomActionBar(
    offerSource: TrackLyrics?,
    panel: LyricsPanel?,
    onPanel: (LyricsPanel?) -> Unit,
    showReturn: Boolean,
    onReturn: () -> Unit,
    track: LibraryTrack?,
    lyrics: TrackLyrics?,
    chromeAlpha: State<Float>,
    autoRomanize: Boolean,
    lyricsOffsetMs: Int,
    isSmartSynced: Boolean,
    autoScrollLockedOff: Boolean,
    unsyncedHoldingIntro: Boolean,
    onToggleAutoScrollLock: () -> Unit,
    onChosenStyle: (() -> Unit)?,
    onCloseLyrics: (() -> Unit)?,
    onToggleAutoRomanize: (() -> Unit)?,
    onAdjustLyricsOffsetMs: ((Int) -> Unit)?,
    onLoadLrcFile: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onOpenEditTags: (() -> Unit)?,
    onSharePoster: (() -> Unit)?,
    compactPane: Boolean = false,
    extraTools: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val hasLines = !lyrics?.lines.isNullOrEmpty()
    val hold = unsyncedHoldingIntro && !autoScrollLockedOff
    val editable = track != null && !track.isReferenceTone
    val scale = LocalDensity.current.fontScale
    val dismiss = { onPanel(null) }
    val actions = app.dazzit.player.ui.screens.LocalPlayerExtraActions.current
    var asking by remember(track?.id, track?.uri, offerSource) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().graphicsLayer { alpha = chromeAlpha.value }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!compactPane && track?.needsTagFix == true) {
            FloatingStatusPill(
                "Fix tags to look up lyrics",
                Modifier.testTag("lyrics_fix_tags_banner")
                    .higPressable(onClick = { onOpenEditTags?.invoke() }, enabled = onOpenEditTags != null, role = Role.Button)
                    .semantics { contentDescription = "Fix missing or garbled tags. Online lyrics lookup skipped." },
            )
        }
        if (track != null && offerSource != null) {
            BetterLyricsOffer(track, offerSource, !compactPane, asking) { asking = it }
        }
        BoxWithConstraints(
            Modifier.widthIn(max = 440.dp).fillMaxWidth()
                .higMaterial(HigMaterial.Thin, ContinuousRoundedShape(HigRadius.menu)),
        ) {
            val narrow = maxWidth < 256.dp || scale > 1.4f
            val labelReturn = maxWidth >= 400.dp && scale <= 1.1f
            val scroll = maxWidth < (if (showReturn) 220.dp else 176.dp)
            val showSource = !narrow && maxWidth >= 300.dp && !showReturn
            Row(
                Modifier.fillMaxWidth().then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                if (onCloseLyrics != null) {
                    DockIcon(Icons.Outlined.KeyboardArrowDown, "Close lyrics view", "now_playing_lyrics_close", onCloseLyrics)
                }
                if (onToggleAutoRomanize != null) {
                    LyricDisplayButton(autoRomanize, onToggleAutoRomanize, panel == LyricsPanel.Language) {
                        onPanel(if (it) LyricsPanel.Language else null)
                    }
                }
                if (showReturn) {
                    Box(Modifier.heightIn(min = HigSpacing.minTouch).widthIn(min = HigSpacing.minTouch)
                        .higPressable(onClick = onReturn, role = Role.Button).testTag("lyrics_return_current")
                        .semantics { contentDescription = "Return to current line" },
                        contentAlignment = Alignment.Center) {
                        if (labelReturn) {
                            Text("Return to current line", style = HigType.footnote, color = colors.primary)
                        } else Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp), tint = colors.primary)
                    }
                } else if (showSource && lyrics != null) {
                    Text(if (hold) "Holding intro" else lyrics.sourceLabel,
                        Modifier.weight(1f).padding(horizontal = 8.dp)
                            .testTag(if (hold) "lyrics_intro_hold_badge" else "lyrics_source"),
                        style = HigType.caption1, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (onAdjustLyricsOffsetMs != null) {
                    Box {
                        val tint = if (lyricsOffsetMs != 0 || panel == LyricsPanel.Sync) colors.primary else colors.onSurface
                        Box(Modifier.size(if (narrow) 44.dp else 64.dp, HigSpacing.minTouch)
                            .higPressable(onClick = { onPanel(LyricsPanel.Sync) }, role = Role.Button)
                            .testTag("lyrics_compact_sync_toggle")
                            .semantics { contentDescription = "Adjust lyric sync, $lyricsOffsetMs milliseconds" },
                            contentAlignment = Alignment.Center) {
                            if (narrow) Icon(Icons.Outlined.Timer, null, Modifier.size(19.dp), tint)
                            else Text("Sync", style = HigType.subheadline, color = tint)
                        }
                        HigPopoverMenu(panel == LyricsPanel.Sync, dismiss, alignEnd = true) {
                            LyricsSyncControls(lyricsOffsetMs, onAdjustLyricsOffsetMs)
                        }
                    }
                }
                Box {
                    DockIcon(Icons.Outlined.MoreHoriz, "Lyrics tools", "lyrics_compact_tools_button") {
                        onPanel(LyricsPanel.Tools)
                    }
                    HigPopoverMenu(panel == LyricsPanel.Tools, dismiss, alignEnd = true) {
                        extraTools?.invoke()
                        if (compactPane && track?.needsTagFix == true) {
                            Text("Fix tags to look up lyrics", Modifier.padding(12.dp),
                                style = HigType.footnote, color = colors.primary)
                        }
                        var details by remember(lyrics) { mutableStateOf(false) }
                        if (lyrics != null) {
                            val timing = when {
                                hold -> "Holding intro"
                                lyrics.isWordSynced -> "Word by word"
                                lyrics.isSynced && lyrics.originalTiming?.isSynced != false -> "Synced"
                                else -> null
                            }
                            Text(listOfNotNull(lyrics.sourceLabel, timing).joinToString(", "),
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = HigType.caption1, color = colors.onSurfaceVariant)
                        }
                        if (hasLines && track != null && !track.isReferenceTone && offerSource != null) {
                            actions.onSaveLyrics?.let { save ->
                                val saved = offerSource.saved
                                LyricsTool(if (saved) "Lyrics saved" else "Save lyrics",
                                    if (saved) Icons.Outlined.Check else Icons.Outlined.Save,
                                    "lyrics_save_button", dismiss, enabled = !saved) {
                                    save(track, offerSource) { asking = true }
                                }
                            }
                            actions.onRejectLyrics?.let { reject ->
                                LyricsTool("Reject lyrics", Icons.Outlined.Block, "lyrics_reject_button", dismiss) {
                                    reject(track, offerSource)
                                }
                            }
                        }
                        if (hasLines) {
                            LyricsTool(lyricsFollowLabel(isSmartSynced, autoScrollLockedOff),
                                if (autoScrollLockedOff) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                "lyrics_stop_auto_scroll_button", dismiss, onToggleAutoScrollLock)
                            if (onChosenStyle != null) {
                                LyricsTool("Back to my lyric style", Icons.Outlined.Refresh, "lyrics_chosen_style_button", dismiss, onChosenStyle)
                            }
                            if (onSharePoster != null) {
                                LyricsTool("Share lyrics", Icons.Outlined.Share, "lyrics_share_poster_button", dismiss, onSharePoster)
                            }
                        }
                        LyricsTool("Add lyrics file", Icons.Outlined.UploadFile, "lyrics_load_lrc_button", dismiss, onLoadLrcFile)
                        if (editable) {
                            if (onOpenEditTags != null) {
                                LyricsTool("Edit tags & search", Icons.Outlined.Edit, "lyrics_edit_tags_button", dismiss, onOpenEditTags)
                            }
                            LyricsTool("Refresh lyrics", Icons.Outlined.Refresh, "lyrics_refresh_button", dismiss, onRefreshLyrics)
                        }
                        if (lyrics != null) {
                            LyricsTool(if (details) "Hide match details" else "Why these lyrics?", Icons.Outlined.Info,
                                "lyrics_why_these_lyrics_row", {}) { details = !details }
                            if (details) {
                                Text(lyrics.matchExplanation?.formatSummary()
                                    ?: "${lyrics.sourceLabel}, ${track?.title.orEmpty()} — ${track?.artist.orEmpty()}",
                                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("lyrics_why_these_lyrics_detail"),
                                    style = HigType.footnote, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Better timed lyrics stand in for the song's own. Saying nothing keeps both as they are. */
@Composable
private fun BetterLyricsOffer(
    track: LibraryTrack,
    lyrics: TrackLyrics,
    showBanner: Boolean,
    asking: Boolean,
    ask: (Boolean) -> Unit,
) {
    val actions = app.dazzit.player.ui.screens.LocalPlayerExtraActions.current
    val replace = actions.onReplaceOwnLyrics ?: return
    val keep = actions.onKeepOwnLyrics ?: return
    if (showBanner && lyrics.insteadOf != null) FloatingStatusPill(
        "Better lyrics found. Replace yours?",
        Modifier.testTag("lyrics_better_found")
            .higPressable(onClick = { ask(true) }, role = Role.Button),
    )
    if (asking) {
        val colors = rememberHigColors()
        HigAlertDialog(
            onDismissRequest = { ask(false) },
            title = { Text("Replace your lyrics?", style = HigType.headline, color = colors.label) },
            text = {
                Text(
                    if (lyrics.insteadOf != null) "The ones found follow the song more closely."
                    else "This replaces the lyrics saved for this song.",
                    style = HigType.subheadline, color = colors.secondaryLabel,
                )
            },
            dismissButton = {
                HigButton("Keep mine", { ask(false); keep(track, lyrics) }, style = HigButtonStyle.Gray)
            },
            confirmButton = {
                HigButton("Replace", { ask(false); replace(track, lyrics) }, style = HigButtonStyle.Filled)
            },
        )
    }
}

@Composable
private fun DockIcon(icon: ImageVector, label: String, tag: String, action: () -> Unit) {
    Box(Modifier.size(HigSpacing.minTouch).higPressable(onClick = action, role = Role.Button).testTag(tag),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurface)
    }
}

// Allow long labels to wrap at accessibility font sizes.
@Composable
private fun LyricsTool(
    label: String, icon: ImageVector, tag: String, dismiss: () -> Unit,
    action: () -> Unit,
) = LyricsTool(label, icon, tag, dismiss, true, action)

@Composable
private fun LyricsTool(
    label: String, icon: ImageVector, tag: String, dismiss: () -> Unit,
    enabled: Boolean, action: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch)
        .graphicsLayer { alpha = if (enabled) 1f else 0.6f }
        .higPressable(onClick = { dismiss(); action() }, enabled = enabled, role = Role.Button)
        .testTag(tag).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f), style = HigType.body, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun LyricsSyncControls(offset: Int, adjust: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("lyrics_live_offset_bar")) {
        val stacked = maxWidth < 208.dp * LocalDensity.current.fontScale
        val controls: @Composable (Modifier) -> Unit = { cell ->
            OffsetCell(cell, "−0.1s", "Delay lyrics by 100 milliseconds", "lyrics_offset_minus") {
                adjust(stepLyricsOffset(offset, false))
            }
            OffsetCell(cell, formatLyricsOffsetBadge(offset).removePrefix("Sync "),
                "$offset milliseconds. Reset lyrics offset to zero", "lyrics_offset_reset", true) { adjust(0) }
            OffsetCell(cell, "+0.1s", "Advance lyrics by 100 milliseconds", "lyrics_offset_plus") {
                adjust(stepLyricsOffset(offset, true))
            }
        }
        if (stacked) Column { controls(Modifier.fillMaxWidth()) }
        else Row(Modifier.fillMaxWidth()) { controls(Modifier.weight(1f)) }
    }
}

@Composable
private fun OffsetCell(modifier: Modifier, label: String, description: String, tag: String,
                       reset: Boolean = false, action: () -> Unit) {
    Box(modifier.heightIn(min = HigSpacing.minTouch).higPressable(onClick = action, role = Role.Button)
        .testTag(tag).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Text(label, style = MonoSmStyle, fontWeight = if (reset) FontWeight.Bold else FontWeight.Normal,
            color = if (reset) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

fun formatLyricsOffsetBadge(offsetMs: Int): String {
    if (offsetMs == 0) return "Sync 0.0s"
    val sign = if (offsetMs > 0) "+" else ""
    return String.format(Locale.US, "%s%.1fs", sign, offsetMs / 1000f)
}
