package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.components.NumericReadout
import app.dazzit.player.ui.components.rememberSliderDetent

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Timer
import app.dazzit.player.ui.components.RomanizationSwitchRow
import app.dazzit.player.data.HomeFeedMode
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.BuiltInLyricProviders
import app.dazzit.player.data.MiniLyricLayout
import app.dazzit.player.data.accepts
import app.dazzit.player.data.displayEffect
import app.dazzit.player.data.ownsLayout
import app.dazzit.player.ui.components.CanvasLyricsStage
import app.dazzit.player.ui.components.BottomLyricsCaptionStrip
import app.dazzit.player.ui.components.LocalPerTrackLyricsOffsetMs
import app.dazzit.player.ui.components.lyricSample
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.LyricsSaveDestination
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.data.StreamQuality
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSwitch
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun LyricsFontScaleSliderCard(
    fontScale: Float,
    onScaleChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.FormatSize,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Lyrics Size",
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = String.format(Locale.US, "%.2f×", fontScale.coerceIn(0.80f, 1.45f)),
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("settings_lyrics_font_scale_value"),
            )
        }
        HigSlider(
            value = fontScale.coerceIn(0.80f, 1.45f),
            onValueChange = { raw ->
                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.80f, 1.45f)
                onScaleChange(snapped)
            },
            valueRange = 0.80f..1.45f,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 36.dp)
                .testTag("settings_lyrics_font_scale_slider"),
        )
    }
}

@Composable
internal fun UiSoundVolumeSliderCard(
    enabled: Boolean,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.55f,
        animationSpec = motion.tweenSpec(200),
        label = "uiSoundVolAlpha",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .alpha(contentAlpha),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.VolumeUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Sound Volume",
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            NumericReadout(
                text = "${(volume.coerceIn(0.05f, 1f) * 100f).roundToInt()}%",
                style = MonoSmStyle,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_ui_sound_volume_value"),
            )
        }
        val midpoint = rememberSliderDetent(0.5f, 0.033f)
        HigSlider(
            value = volume.coerceIn(0.05f, 1f),
            onValueChange = { raw ->
                val snapped = ((midpoint.snap(raw) * 20f).roundToInt() / 20f).coerceIn(0.05f, 1f)
                onVolumeChange(snapped)
            },
            onValueChangeFinished = midpoint::release,
            enabled = enabled,
            valueRange = 0.05f..1f,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 36.dp)
                .testTag("settings_ui_sound_volume_slider"),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricsCustomizationSection(
    settings: UserSettings,
    tagPrefix: String,
    onSetAutoRomanizeLyrics: (Boolean) -> Unit,
    onSetSwapRomanizationAsMain: (Boolean) -> Unit,
    onSetMiniLyricsStyle: (MiniLyricsStyle) -> Unit,
    onSetLyricsAnimationStyle: (LyricsAnimationStyle) -> Unit,
    onSetShowBottomLyricsCaption: (Boolean) -> Unit,
    onSetLyricsCanvasBackdrop: (Boolean) -> Unit,
    onSetOnlineLyricsEnabled: (Boolean) -> Unit,
    onMoveLyricProvider: (String, Int) -> Unit,
    onToggleLyricProvider: (String, Boolean) -> Unit,
    onAddCustomLyricProvider: (String, String) -> Boolean,
    onRemoveCustomLyricProvider: (String) -> Unit,
    onSetLyricsWindowStyle: (LyricsWindowStyle) -> Unit,
    onSetLyricsBehavior: (LyricsBehaviorConfig) -> Unit,
    onSetLyricsOffsetMs: (Int) -> Unit,
    onSetLyricsCenterAligned: (Boolean) -> Unit,
    onSetLyricsFontScale: (Float) -> Unit,
    onSetLyricsSaveDestination: (LyricsSaveDestination) -> Unit,
    onClearLyricsCache: () -> Unit,
) {
    val normProviders = remember(settings.lyricsProviders) { settings.lyricsProviders.normalized() }
    var customName by rememberSaveable { mutableStateOf("") }
    var customUrl by rememberSaveable { mutableStateOf("") }
    var customUrlError by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        app.dazzit.player.ui.components.LyricLanguageSettings(
            before = {
                RomanizationSwitchRow(
                    localOnly = settings.homeFeedMode == HomeFeedMode.LOCAL,
                    title = "Romanized lyrics",
                    checked = settings.autoRomanizeLyrics,
                    tag = "${tagPrefix}lyrics_auto_romanize",
                    onToggle = onSetAutoRomanizeLyrics,
                )
                RomanizationSwitchRow(
                    localOnly = settings.homeFeedMode == HomeFeedMode.LOCAL,
                    title = "Romanization first",
                    checked = settings.autoRomanizeLyrics && settings.swapRomanizationAsMain,
                    tag = "${tagPrefix}lyrics_swap_romanization",
                    onToggle = { first ->
                        if (first && !settings.autoRomanizeLyrics) onSetAutoRomanizeLyrics(true)
                        onSetSwapRomanizationAsMain(first)
                    },
                )
            },
            after = {
                SettingsSwitchRow(
                    icon = Icons.Outlined.Subtitles,
                    title = "Bottom Captions",
                    checked = settings.showBottomLyricsCaption,
                    tag = "${tagPrefix}lyrics_bottom_caption",
                    onToggle = onSetShowBottomLyricsCaption,
                )
            },
        )
        val behavior = settings.lyricsBehavior
        SectionHeader("Mini layout", modifier = Modifier.padding(top = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
            MiniLyricLayout.entries.forEach { layout ->
                FadeTargetChip(
                    label = layout.title, checked = behavior.miniLayout == layout,
                    tag = "${tagPrefix}mini_layout_${layout.name.lowercase(Locale.US)}",
                    onToggle = { onSetLyricsBehavior(behavior.copy(miniLayout = layout)) },
                )
            }
        }
        SectionHeader("Mini surface")
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniLyricsStyle.entries.forEach { miniStyle ->
                FadeTargetChip(
                    label = miniStyle.title,
                    checked = settings.miniLyricsStyle == miniStyle,
                    tag = "${tagPrefix}mini_lyrics_style_${miniStyle.name.lowercase(Locale.US)}",
                    onToggle = { onSetMiniLyricsStyle(miniStyle) },
                )
            }
        }
        val effect = settings.lyricsWindowStyle.displayEffect(settings.lyricsAnimationStyle, behavior)
        LyricsStyleControls(settings, tagPrefix, onSetLyricsWindowStyle, onSetLyricsAnimationStyle, onSetLyricsBehavior)
        SettingsGroup("Display") {
            SettingsSwitchRow(
                icon = Icons.Outlined.AutoAwesome,
                title = "Canvas Backdrop",
                checked = settings.lyricsCanvasBackdrop,
                tag = "${tagPrefix}lyrics_canvas_backdrop",
                onToggle = onSetLyricsCanvasBackdrop,
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.CloudDownload,
                title = "Online Lyrics",
                checked = settings.onlineLyricsEnabled,
                tag = "${tagPrefix}lyrics_online",
                onToggle = onSetOnlineLyricsEnabled,
            )

            if (!effect.ownsLayout && !settings.lyricsWindowStyle.classic && settings.lyricsWindowStyle !in listOf(
                    LyricsWindowStyle.CINEMA, LyricsWindowStyle.KARAOKE_STAGE, LyricsWindowStyle.MINIMAL_SINGLE_LINE,
                )) {
                SettingsSwitchRow(
                    icon = Icons.Outlined.VisibilityOff,
                    title = "Line Disappear (Past Lines)",
                    checked = behavior.lineDisappearPast,
                    tag = "${tagPrefix}lyrics_behavior_line_disappear",
                    onToggle = { onSetLyricsBehavior(behavior.copy(lineDisappearPast = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.BlurOn,
                    title = "Progressive Line Fade",
                    checked = behavior.progressiveLineFade,
                    tag = "${tagPrefix}lyrics_behavior_progressive_fade",
                    onToggle = { onSetLyricsBehavior(behavior.copy(progressiveLineFade = it)) },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Subtitles,
                    title = "Only One Line",
                    checked = behavior.singleLineOnly,
                    tag = "${tagPrefix}lyrics_behavior_single_line",
                    onToggle = { onSetLyricsBehavior(behavior.copy(singleLineOnly = it)) },
                )
                if (settings.lyricsWindowStyle == LyricsWindowStyle.APPLE_MUSIC ||
                    settings.lyricsWindowStyle == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE
                ) SettingsSwitchRow(
                    icon = Icons.Outlined.BlurOn,
                    title = "Blur Inactive Lines",
                    checked = behavior.blurInactiveLines,
                    tag = "${tagPrefix}lyrics_behavior_blur_inactive",
                    onToggle = { onSetLyricsBehavior(behavior.copy(blurInactiveLines = it)) },
                )

            }
        }
        SectionHeader("Lyrics Offset", modifier = Modifier.padding(top = 6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "Offset",
                        style = HigType.body,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                val offsetSign = if (settings.lyricsOffsetMs > 0) "+" else ""
                val offsetSummary = when {
                    settings.lyricsOffsetMs > 0 -> "$offsetSign${settings.lyricsOffsetMs} ms (Earlier)"
                    settings.lyricsOffsetMs < 0 -> "${settings.lyricsOffsetMs} ms (Later)"
                    else -> "0 ms"
                }
                Text(
                    text = offsetSummary,
                    style = MonoSmStyle,
                    color = if (settings.lyricsOffsetMs != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}lyrics_offset_value"),
                )
            }
            HigSlider(
                value = settings.lyricsOffsetMs.coerceIn(-5_000, 5_000).toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 50f).roundToInt() * 50).coerceIn(-5_000, 5_000)
                    onSetLyricsOffsetMs(snapped)
                },
                valueRange = -5_000f..5_000f,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 36.dp)
                    .testTag("${tagPrefix}lyrics_offset_slider"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onSetLyricsOffsetMs((settings.lyricsOffsetMs - 100).coerceIn(-5_000, 5_000)) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${tagPrefix}lyrics_offset_minus_100"),
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("-0.1s")
                }
                OutlinedButton(
                    onClick = { onSetLyricsOffsetMs(0) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${tagPrefix}lyrics_offset_reset"),
                ) {
                    Text("Reset 0ms")
                }
                OutlinedButton(
                    onClick = { onSetLyricsOffsetMs((settings.lyricsOffsetMs + 100).coerceIn(-5_000, 5_000)) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${tagPrefix}lyrics_offset_plus_100"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+0.1s")
                }
            }
        }

        // Global Karaoke Sync Offset (shared by both Karaoke and Melody Karaoke)
        val karaokeCtx = androidx.compose.ui.platform.LocalContext.current
        var karaokeOffsetMs by remember {
            mutableStateOf(app.dazzit.player.ui.components.KaraokeSyncPrefs.loadGlobalOffsetMs(karaokeCtx))
        }
        SectionHeader("Karaoke Sync Offset", modifier = Modifier.padding(top = 6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Global Offset",
                    style = HigType.body,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (karaokeOffsetMs >= 0) "+$karaokeOffsetMs ms (Earlier)" else "$karaokeOffsetMs ms (Later)",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("${tagPrefix}karaoke_offset_value"),
                )
            }
            Text(
                text = "Adjusts Karaoke and Melody Karaoke timing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HigSlider(
                value = karaokeOffsetMs.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 10f).roundToInt() * 10).coerceIn(
                        app.dazzit.player.ui.components.KaraokeSyncPrefs.MIN_OFFSET_MS,
                        app.dazzit.player.ui.components.KaraokeSyncPrefs.MAX_OFFSET_MS,
                    )
                    karaokeOffsetMs = snapped
                    app.dazzit.player.ui.components.KaraokeSyncPrefs.saveGlobalOffsetMs(karaokeCtx, snapped)
                },
                valueRange = app.dazzit.player.ui.components.KaraokeSyncPrefs.MIN_OFFSET_MS.toFloat()..app.dazzit.player.ui.components.KaraokeSyncPrefs.MAX_OFFSET_MS.toFloat(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 36.dp)
                    .testTag("${tagPrefix}karaoke_offset_slider"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val next = (karaokeOffsetMs - 25).coerceIn(
                            app.dazzit.player.ui.components.KaraokeSyncPrefs.MIN_OFFSET_MS,
                            app.dazzit.player.ui.components.KaraokeSyncPrefs.MAX_OFFSET_MS,
                        )
                        karaokeOffsetMs = next
                        app.dazzit.player.ui.components.KaraokeSyncPrefs.saveGlobalOffsetMs(karaokeCtx, next)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("-25ms") }
                OutlinedButton(
                    onClick = {
                        val def = app.dazzit.player.ui.components.KaraokeSyncPrefs.DEFAULT_LATENCY_LEAD_MS
                        karaokeOffsetMs = def
                        app.dazzit.player.ui.components.KaraokeSyncPrefs.saveGlobalOffsetMs(karaokeCtx, def)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Reset") }
                OutlinedButton(
                    onClick = {
                        val next = (karaokeOffsetMs + 25).coerceIn(
                            app.dazzit.player.ui.components.KaraokeSyncPrefs.MIN_OFFSET_MS,
                            app.dazzit.player.ui.components.KaraokeSyncPrefs.MAX_OFFSET_MS,
                        )
                        karaokeOffsetMs = next
                        app.dazzit.player.ui.components.KaraokeSyncPrefs.saveGlobalOffsetMs(karaokeCtx, next)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("+25ms") }
            }
        }

        // Optional Global Sync Offsets for dazu! and dazhu (both default 0 ms — existing timing untouched)
        var dazuOffsetMs by remember {
            mutableStateOf(app.dazzit.player.ui.components.RhythmSyncPrefs.loadDazuOffsetMs(karaokeCtx))
        }
        var dazhuOffsetMs by remember {
            mutableStateOf(app.dazzit.player.ui.components.RhythmSyncPrefs.loadDazhuOffsetMs(karaokeCtx))
        }
        SectionHeader("Rhythm Global Offsets", modifier = Modifier.padding(top = 6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("dazu! Offset", style = HigType.body, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = if (dazuOffsetMs >= 0) "+$dazuOffsetMs ms" else "$dazuOffsetMs ms",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            HigSlider(
                value = dazuOffsetMs.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(
                        app.dazzit.player.ui.components.RhythmSyncPrefs.MIN_OFFSET_MS,
                        app.dazzit.player.ui.components.RhythmSyncPrefs.MAX_OFFSET_MS,
                    )
                    dazuOffsetMs = snapped
                    app.dazzit.player.ui.components.RhythmSyncPrefs.saveDazuOffsetMs(karaokeCtx, snapped)
                },
                valueRange = app.dazzit.player.ui.components.RhythmSyncPrefs.MIN_OFFSET_MS.toFloat()..app.dazzit.player.ui.components.RhythmSyncPrefs.MAX_OFFSET_MS.toFloat(),
                modifier = Modifier.fillMaxWidth().padding(end = 36.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("dazhu Offset", style = HigType.body, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = if (dazhuOffsetMs >= 0) "+$dazhuOffsetMs ms" else "$dazhuOffsetMs ms",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            HigSlider(
                value = dazhuOffsetMs.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(
                        app.dazzit.player.ui.components.RhythmSyncPrefs.MIN_OFFSET_MS,
                        app.dazzit.player.ui.components.RhythmSyncPrefs.MAX_OFFSET_MS,
                    )
                    dazhuOffsetMs = snapped
                    app.dazzit.player.ui.components.RhythmSyncPrefs.saveDazhuOffsetMs(karaokeCtx, snapped)
                },
                valueRange = app.dazzit.player.ui.components.RhythmSyncPrefs.MIN_OFFSET_MS.toFloat()..app.dazzit.player.ui.components.RhythmSyncPrefs.MAX_OFFSET_MS.toFloat(),
                modifier = Modifier.fillMaxWidth().padding(end = 36.dp),
            )
        }

        SettingsGroup("Text") {
            if (!settings.lyricsWindowStyle.classic) SettingsSwitchRow(
                icon = Icons.Outlined.FormatAlignCenter,
                title = "Center Align",
                checked = settings.lyricsCenterAligned,
                tag = "${tagPrefix}lyrics_center_align",
                onToggle = onSetLyricsCenterAligned,
            )
            LyricsFontScaleSliderCard(
                fontScale = settings.lyricsFontScale,
                onScaleChange = onSetLyricsFontScale,
            )
        }
        SectionHeader("Provider Order", modifier = Modifier.padding(top = 6.dp))
        val customById = remember(normProviders.customProviders) {
            normProviders.customProviders.associateBy { it.id }
        }
        app.dazzit.player.ui.hig.HigReorderColumn(
            items = normProviders.providerOrder,
            keyOf = { it },
            labelOf = { customById[it]?.name ?: BuiltInLyricProviders.displayTitle(it) },
            onMove = { from, to -> onMoveLyricProvider(normProviders.providerOrder[from], to - from) },
        ) { index, id, handle ->
            val custom = customById[id]
            val title = custom?.name ?: BuiltInLyricProviders.displayTitle(id)
            val subtitle = custom?.baseUrl ?: BuiltInLyricProviders.displaySubtitle(id)
            val enabled = normProviders.isProviderEnabled(id)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("${tagPrefix}lyrics_provider_${id.lowercase(Locale.US)}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "#${index + 1}",
                    style = MonoSmStyle,
                    color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = HigType.body,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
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
                if (custom != null) {
                    IconButton(
                        onClick = { onRemoveCustomLyricProvider(id) },
                        modifier = Modifier.testTag("${tagPrefix}lyrics_provider_delete_${id.lowercase(Locale.US)}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Remove $title",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                HigSwitch(
                    checked = enabled,
                    onCheckedChange = { onToggleLyricProvider(id, it) },
                    modifier = Modifier.testTag("${tagPrefix}lyrics_provider_toggle_${id.lowercase(Locale.US)}"),
                )
                app.dazzit.player.ui.hig.HigDragHandle(
                    handle.testTag("${tagPrefix}lyrics_provider_drag_${id.lowercase(Locale.US)}"),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(14.dp)
                .testTag("${tagPrefix}lyrics_add_provider_card"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Add Custom Lyric Provider URL", style = HigType.body)
            Text(
                text = "Supports LRCLIB-compatible base URLs or templates with {title}, {artist}, {album}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = customName,
                onValueChange = { customName = it },
                label = { Text("Provider Name (optional)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}lyrics_custom_name_input"),
            )
            OutlinedTextField(
                value = customUrl,
                onValueChange = {
                    customUrl = it
                    customUrlError = null
                },
                label = { Text("Provider URL") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}lyrics_custom_url_input"),
            )
            if (customUrlError != null) {
                Text(
                    text = customUrlError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    val added = onAddCustomLyricProvider(customName, customUrl)
                    if (added) {
                        customName = ""
                        customUrl = ""
                        customUrlError = null
                    } else {
                        customUrlError = "Enter a valid http:// or https:// provider URL."
                    }
                },
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag("${tagPrefix}lyrics_custom_add_button"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Provider")
            }
        }

        SettingsGroup("Lyrics Save Location") {
            LyricsSaveDestination.entries.forEach { dest ->
                SelectableOptionCard(
                    icon = Icons.Outlined.Lyrics,
                    title = dest.title,
                    subtitle = dest.subtitle,
                    badge = null,
                    selected = settings.lyricsSaveDestination == dest,
                    tag = "${tagPrefix}lyrics_dest_${dest.name.lowercase(Locale.US)}",
                    onClick = { onSetLyricsSaveDestination(dest) },
                )
            }
            SettingsNavRow(
                icon = Icons.Outlined.DeleteOutline,
                title = "Clear Lyrics Cache",
                value = "Clear",
                onClick = onClearLyricsCache,
                tag = "${tagPrefix}clear_lyrics_cache",
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricEffectPreview(settings: UserSettings, replay: Int) {
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val effect = settings.lyricsAnimationStyle
    var frame by remember(effect, settings.lyricsWindowStyle, replay, animate) { mutableIntStateOf(if (animate) -1 else 35) }
    var run by remember { mutableIntStateOf(0) }
    var elapsed by remember(effect, settings.lyricsWindowStyle, replay) { mutableLongStateOf(0L) }
    LaunchedEffect(effect, settings.lyricsWindowStyle, replay, frame, animate, run) {
        if (!animate || frame >= 0) return@LaunchedEffect
        elapsed = 0L
        while (elapsed < 2400L) {
            kotlinx.coroutines.delay(50)
            elapsed += 50L
        }
    }
    val time = 1000L + when {
        frame >= 0 -> frame * 24L
        animate -> elapsed
        else -> 840L
    }
    val lineTime = app.dazzit.player.ui.components.calmSampleTime(time - 1000L)
    val classic = settings.lyricsWindowStyle.classic && !effect.ownsLayout
    val readings = remember { mapOf("青い格子" to "aoi kōshi") }
    androidx.compose.runtime.CompositionLocalProvider(LocalPerTrackLyricsOffsetMs provides null) {
        // Leave the mini strip and frame controls in view on short players.
        val short = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current.isShortWindow
        Box(Modifier.fillMaxWidth().height(if (short) 184.dp else 264.dp).testTag("lyrics_live_preview")) {
            CanvasLyricsStage(
                track = null, lyrics = lyricSample, positionMs = if (classic) lineTime else time, isLoading = false, isPlaying = false,
                controlsVisible = false, canvasBackdropEnabled = false, animationStyle = effect,
                fontScale = settings.lyricsFontScale * .76f, centerAligned = settings.lyricsCenterAligned,
                onSeekTo = {}, onLoadLrcFile = {}, autoRomanize = settings.autoRomanizeLyrics,
                swapRomanizationAsMain = settings.swapRomanizationAsMain, lyricsWindowStyle = settings.lyricsWindowStyle,
                lyricsBehavior = settings.lyricsBehavior, animateEntrance = false, fillsScreen = true, sampleReadings = readings,
            )
        }
        BottomLyricsCaptionStrip(
            lyrics = lyricSample,
            positionMs = when {
                settings.lyricsBehavior.miniLayout.minimal -> lineTime
                settings.lyricsBehavior.miniLayout == MiniLyricLayout.ROMANIZED_STACK -> 3800L
                else -> time
            },
            isLoading = false, visible = true, onOpenFullLyrics = null, autoRomanize = settings.autoRomanizeLyrics,
            swapRomanizationAsMain = settings.swapRomanizationAsMain, miniLyricsStyle = settings.miniLyricsStyle,
            miniLayout = settings.lyricsBehavior.miniLayout, sampleReadings = readings,
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
        listOf(-1, 0, 35, 70, 100).forEach { pct ->
            if (pct >= 0 || animate) FadeTargetChip(
                label = if (pct < 0) "Play" else "$pct%", checked = frame == pct,
                tag = "lyrics_frame_$pct", onToggle = { frame = pct; if (pct < 0) run++ },
            )
        }
    }
}

/** Moving artwork, and which networks may carry it. */
@Composable
internal fun ArtworkVideoSettings(
    settings: UserSettings,
    onSetArtworkVideo: (Boolean, Boolean) -> Unit,
    onSetArtworkVideoNetworks: (Boolean, Boolean) -> Unit,
) {
    SettingsSwitchRow(
        icon = Icons.Outlined.GraphicEq,
        title = "Track Artwork Video",
        checked = settings.trackArtworkVideoEnabled,
        tag = "settings_track_artwork_video",
        onToggle = { onSetArtworkVideo(it, settings.preferMusicVideo) },
    )
    if (settings.trackArtworkVideoEnabled) {
        HigSegmentedControl(
            options = listOf("Short clip", "Music video"),
            selectedIndex = if (settings.preferMusicVideo) 1 else 0,
            onSelect = { onSetArtworkVideo(true, it == 1) },
            modifier = Modifier.padding(horizontal = HigSpacing.x2).testTag("settings_artwork_video_mode"),
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.SignalCellularAlt,
            title = "Video on mobile data",
            checked = settings.artworkVideoOnMobileData,
            tag = "settings_artwork_video_mobile_data",
            onToggle = { onSetArtworkVideoNetworks(it, settings.artworkVideoOnMeteredWifi) },
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.Wifi,
            title = "Video on metered Wi-Fi",
            checked = settings.artworkVideoOnMeteredWifi,
            tag = "settings_artwork_video_metered_wifi",
            onToggle = { onSetArtworkVideoNetworks(settings.artworkVideoOnMobileData, it) },
        )
    }
}

@Composable
internal fun StreamQualitySettings(
    settings: UserSettings,
    onSetStreamQualityWifi: (StreamQuality) -> Unit,
    onSetStreamQualityCellular: (StreamQuality) -> Unit,
) {
    SettingsGroup(null) {
        StreamQualityRow("Wi-Fi", Icons.Outlined.Wifi, settings.streamQualityWifi, "settings_stream_quality_wifi", onSetStreamQualityWifi)
        StreamQualityRow("Cellular", Icons.Outlined.SignalCellularAlt, settings.streamQualityCellular, "settings_stream_quality_cellular", onSetStreamQualityCellular)
    }
}

@Composable
private fun StreamQualityRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: StreamQuality,
    tag: String,
    onSelect: (StreamQuality) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, style = HigType.body)
        }
        HigSegmentedControl(
            options = StreamQuality.entries.map { it.label },
            selectedIndex = selected.ordinal,
            onSelect = { idx -> onSelect(StreamQuality.entries[idx]) },
            modifier = Modifier.fillMaxWidth().testTag(tag),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricsStyleControls(
    settings: UserSettings,
    tagPrefix: String,
    onSetLyricsWindowStyle: (LyricsWindowStyle) -> Unit,
    onSetLyricsAnimationStyle: (LyricsAnimationStyle) -> Unit,
    onSetLyricsBehavior: (LyricsBehaviorConfig) -> Unit,
) {
    val behavior = settings.lyricsBehavior
    val effect = settings.lyricsWindowStyle.displayEffect(settings.lyricsAnimationStyle, behavior)
    var replay by remember { mutableIntStateOf(0) }
    SectionHeader("Lyrics layout", modifier = Modifier.padding(top = HigSpacing.half))
    app.dazzit.player.ui.components.LyricStyleGallery(
        settings.lyricsWindowStyle, onSetLyricsWindowStyle, tagPrefix, active = !effect.ownsLayout,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        LyricsAnimationStyle.entries.filter { it.ownsLayout }.forEach { stage ->
            FadeTargetChip(
                label = stage.title, checked = effect == stage,
                tag = "${tagPrefix}lyrics_anim_${stage.name.lowercase(Locale.US)}",
                onToggle = { if (effect == stage) replay++ else onSetLyricsAnimationStyle(stage) },
            )
        }
    }
    if (!effect.ownsLayout && !settings.lyricsWindowStyle.classic && settings.lyricsWindowStyle != LyricsWindowStyle.YOUTUBE_MUSIC) {
        SectionHeader("Word effect")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
            LyricsAnimationStyle.entries.filter {
                settings.lyricsWindowStyle.accepts(it) && it != LyricsAnimationStyle.RISE_AND_GLOW
            }.forEach { choice ->
                FadeTargetChip(
                    label = choice.title, checked = effect == choice,
                    tag = "${tagPrefix}lyrics_anim_${choice.name.lowercase(Locale.US)}",
                    onToggle = {
                        if (behavior.wordSweepEnabled || behavior.mode == LyricsBehaviorMode.WORD_SWEEP) {
                            onSetLyricsBehavior(behavior.copy(wordSweepEnabled = false, mode = LyricsBehaviorMode.LINE_SCROLL))
                        }
                        if (choice == settings.lyricsAnimationStyle) replay++ else onSetLyricsAnimationStyle(choice)
                    },
                )
            }
        }
    }
    LyricEffectPreview(settings, replay)
}
