package app.dazzit.player.ui.poster

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.hig.HigToggleRow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import app.dazzit.player.R
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.components.lyricPair
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.screens.LocalAudioTools
import app.dazzit.player.ui.theme.extractArtworkPalette
import app.dazzit.player.ui.theme.fallbackPaletteForKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the lyrics view was showing when the poster was started. */
internal data class LyricPosterRequest(
    val track: LibraryTrack,
    val lines: List<String>,
    val romanized: Map<String, String>,
    val showRomanized: Boolean,
    val swapRomanized: Boolean,
    val focusIndex: Int,
    val timings: List<LyricLine>,
)

private class PosterArtwork(
    val bitmap: Bitmap?, val dominant: Int, val accent: Int, val bold: Typeface?, val medium: Typeface?,
)

private fun LibraryTrack.isOwnFile() = uri != null && canPlayOffline() && videoId.isNullOrBlank() && !isReferenceTone

private enum class ExportState { IDLE, SHARING, SAVING, SAVED, FAILED, NEEDS_STORAGE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricPosterSheet(request: LyricPosterRequest, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val colors = rememberHigColors()
    val localOnly = LocalAudioTools.current?.uiState?.value?.localOnly ?: true

    var selected by remember(request) {
        mutableStateOf(LyricPosterLogic.initialSelection(request.lines, request.focusIndex))
    }
    var tab by remember { mutableIntStateOf(0) }
    var style by remember { mutableStateOf(PosterStyle.BLUR) }
    var shape by remember { mutableStateOf(PosterShape.CARD) }
    var video by remember { mutableStateOf(false) }
    var showMark by remember { mutableStateOf(false) }
    var sound by remember(request) { mutableStateOf(true) }
    // An online song borrows the sound of the listener's own copy, when the library has the same recording.
    val library = LocalAudioTools.current?.uiState?.value?.queue.orEmpty()
    var ownCopy by remember(request) { mutableStateOf(request.track.takeIf { it.isOwnFile() }) }
    LaunchedEffect(request, library) {
        if (ownCopy == null) ownCopy = withContext(Dispatchers.Default) {
            val song = request.track
            library.firstOrNull {
                it.isOwnFile() && LyricPosterLogic.sameRecording(
                    song.title, song.artist, song.durationMs, it.title, it.artist, it.durationMs,
                )
            }
        }
    }
    val localSource = ownCopy?.uri
    var chosenAudio by remember(request) { mutableStateOf<android.net.Uri?>(null) }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            chosenAudio = uri
            sound = true
        }
    }
    val audioSource = localSource ?: chosenAudio
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val posterLine: (Int) -> PosterLine = { index ->
        val original = request.lines[index]
        val romanized = if (request.showRomanized) request.romanized[original] else null
        val (main, second) = lyricPair(original, romanized, request.swapRomanized)
        PosterLine(main.replace('\n', ' ').trim(), second)
    }
    val segments = remember(request, selected, ownCopy) {
        LyricPosterLogic.clip(request.timings, selected, { posterLine(it).text }, ownCopy?.cueStartMs ?: 0L,
            request.track.durationMs)
    }
    val timed = segments.isNotEmpty() && segments.all { it.startMs != null && it.startMs >= 0 }
    val canUseAudio = audioSource != null && timed
    var align by remember { mutableStateOf(PosterAlign.LEFT) }
    var exportState by remember { mutableStateOf(ExportState.IDLE) }
    var artwork by remember(request) { mutableStateOf<PosterArtwork?>(null) }
    val progress = remember { mutableFloatStateOf(0f) }
    var exporting by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(request) {
        val bitmap = LyricPosterExport.loadArtwork(context, request.track, localOnly)
        artwork = withContext(Dispatchers.Default) {
            val palette = bitmap?.let { runCatching { extractArtworkPalette(it) }.getOrNull() }?.takeIf { it.isSampled }
                ?: fallbackPaletteForKey(request.track.id)
            PosterArtwork(
                bitmap, palette.dominant.toArgb(), palette.vibrant.toArgb(),
                runCatching { ResourcesCompat.getFont(context, R.font.inter_extrabold) }.getOrNull(),
                runCatching { ResourcesCompat.getFont(context, R.font.inter_medium) }.getOrNull(),
            )
        }
    }

    val spec = artwork?.let { art ->
        remember(request, art, selected, style, shape, align, video, showMark) {
            PosterSpec(
                lines = selected.sorted().map(posterLine),
                title = request.track.title,
                artist = request.track.artist,
                artwork = art.bitmap,
                dominant = art.dominant,
                accent = art.accent,
                style = style,
                shape = if (video) PosterShape.CARD else shape,
                showMark = showMark,
                align = align,
                bold = art.bold,
                medium = art.medium,
            )
        }
    }

    var preview by remember(spec, video, segments) { mutableStateOf<LyricPosterRenderer.Card?>(null) }
    var previewFailed by remember(spec, video, segments) { mutableStateOf(false) }
    LaunchedEffect(spec, video, segments) {
        val current = spec ?: return@LaunchedEffect
        preview = withContext(Dispatchers.Default) {
            runCatching {
                if (video) LyricPosterRenderer.card(current, 0.5f, segments)
                else LyricPosterRenderer.Card(LyricPosterRenderer.render(current, 0.5f)) { _, _ -> }
            }.getOrNull()
        }
        previewFailed = preview == null
        if (exportState == ExportState.SAVED || exportState == ExportState.FAILED) exportState = ExportState.IDLE
    }

    fun export(save: Boolean) {
        val current = spec ?: return
        exportState = if (save) ExportState.SAVING else ExportState.SHARING
        progress.floatValue = 0f
        exporting = scope.launch {
            val ok = if (video) {
                LyricPosterExport.video(context, current, segments,
                    audioSource.takeIf { canUseAudio && sound }, save) { progress.floatValue = it }
            } else {
                val bitmap = withContext(Dispatchers.Default) {
                    runCatching { LyricPosterRenderer.render(current) }.getOrNull()
                }
                bitmap != null && if (save) LyricPosterExport.saveToPictures(context, bitmap)
                else LyricPosterExport.share(context, bitmap)
            }
            if (!isActive) return@launch
            exportState = when {
                !ok -> ExportState.FAILED
                save -> ExportState.SAVED
                else -> ExportState.IDLE
            }
        }
    }

    val cancelExport = {
        exporting?.cancel()
        exportState = ExportState.IDLE
    }
    // A long video would otherwise stop when the screen goes dark.
    val view = LocalView.current
    val rendering = video && (exportState == ExportState.SAVING || exportState == ExportState.SHARING)
    DisposableEffect(view, rendering) {
        val before = view.keepScreenOn
        if (rendering) view.keepScreenOn = true
        onDispose { view.keepScreenOn = before }
    }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) export(save = true) else exportState = ExportState.NEEDS_STORAGE
    }

    fun save() {
        val needsPermission = Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else export(save = true)
    }

    val screenHeight = LocalConfiguration.current.screenHeightDp
    val basePreviewHeight = (screenHeight * if (screenHeight < 520) 0.21f else 0.34f).coerceIn(48f, 420f).dp
    val busy = exportState == ExportState.SHARING || exportState == ExportState.SAVING
    val usableLines = remember(request) { request.lines.indices.filter { LyricPosterLogic.isSelectable(request.lines[it]) } }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = remember(request) {
            usableLines.indexOfFirst { it >= request.focusIndex }.coerceAtLeast(1) - 1
        },
    )

    HigSheet(onDismissRequest = onDismiss) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lyric_poster_sheet"),
        ) {
            val reservedControlsHeight = if (busy) 128.dp else 132.dp
            val previewHeight = if (constraints.hasBoundedHeight) {
                basePreviewHeight.coerceAtMost((maxHeight - reservedControlsHeight).coerceAtLeast(0.dp))
            } else {
                basePreviewHeight
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HigSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                if (previewHeight > 0.dp) {
                    Box(Modifier.fillMaxWidth().height(previewHeight), contentAlignment = Alignment.Center) {
                        val card = preview
                        if (card != null) {
                            val image = card.background
                            val elapsed = remember(card) { mutableIntStateOf(0) }
                            LaunchedEffect(card, animate, busy) {
                                if (video && animate && !busy) {
                                    val length = LyricPosterLogic.totalMs(segments).coerceAtLeast(1L)
                                    val start = withFrameMillis { it }
                                    while (true) withFrameMillis { elapsed.intValue = ((it - start) % length).toInt() }
                                }
                            }
                            androidx.compose.foundation.Canvas(
                                Modifier.fillMaxHeight().aspectRatio(image.width.toFloat() / image.height),
                                contentDescription = "Lyrics preview",
                            ) {
                                val canvas = drawContext.canvas.nativeCanvas
                                canvas.save()
                                canvas.scale(size.width / image.width, size.height / image.height)
                                canvas.drawBitmap(image, 0f, 0f, null)
                                card.drawAt(canvas, if (animate) elapsed.intValue.toLong() else (segments.firstOrNull()?.durationMs ?: 1L) - 1)
                                canvas.restore()
                            }
                        } else {
                            Text(if (previewFailed) "Try fewer lines" else "Loading…", style = HigType.footnote, color = colors.secondaryLabel)
                        }
                    }
                }
                if (busy) {
                    val label = if (exportState == ExportState.SAVING) "Saving" else "Preparing"
                    if (video) {
                        Text("$label ${(progress.floatValue * 100).toInt()}%", style = HigType.callout, color = colors.label)
                        HigProgressBar(progress.floatValue, Modifier.fillMaxWidth())
                        HigButton(text = "Cancel", onClick = cancelExport, style = HigButtonStyle.Gray,
                            modifier = Modifier.testTag("lyric_poster_cancel"))
                    } else Text("$label…", style = HigType.callout, color = colors.label)
                    return@Column
                }
                HigSegmentedControl(
                    options = listOf("Lines ${selected.size} of ${LyricPosterLogic.MAX_LINES}", "Image", "Video"),
                    selectedIndex = tab,
                    onSelect = { tab = it; if (it != 0) video = it == 2 },
                )
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    if (tab == 0) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                            items(usableLines, key = { it }) { index ->
                                val chosen = index in selected
                                Column(Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = HigSpacing.x6)
                                            .semantics { this.selected = chosen }
                                            .higPressable(onClick = {
                                                val next = LyricPosterLogic.toggle(selected, index)
                                                if (next != selected) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    selected = next
                                                }
                                            }, pressedScale = 0.99f)
                                            .padding(horizontal = HigSpacing.half, vertical = HigSpacing.x1),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                                    ) {
                                        Text(
                                            text = request.lines[index],
                                            style = HigType.callout,
                                            color = if (chosen) colors.label else colors.secondaryLabel,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        HigCheckmark(visible = chosen)
                                    }
                                    HorizontalDivider(thickness = higHairline(), color = colors.separator)
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                        ) {
                            HigSegmentedControl(
                                options = PosterStyle.entries.map { it.label },
                                selectedIndex = style.ordinal,
                                onSelect = { style = PosterStyle.entries[it] },
                            )
                            if (!video) HigSegmentedControl(
                                options = PosterShape.entries.map { it.label },
                                selectedIndex = shape.ordinal,
                                onSelect = { shape = PosterShape.entries[it] },
                            )
                            HigSegmentedControl(
                                options = PosterAlign.entries.map { it.label },
                                selectedIndex = align.ordinal,
                                onSelect = { align = PosterAlign.entries[it] },
                            )
                            HigToggleRow("Show Dazz It!", showMark, { showMark = it })
                            if (video) {
                                HigToggleRow("Include audio", sound && canUseAudio, { sound = it },
                                    enabled = canUseAudio,
                                    subtitle = when {
                                        !timed -> "Audio needs timed lyrics."
                                        chosenAudio != null -> "Using your chosen recording."
                                        localSource != null && localSource != request.track.uri -> "Using the copy in your library."
                                        localSource != null -> "Only the chosen lines are included."
                                        else -> "Online songs need a copy of the file."
                                    })
                                if (timed && localSource == null) {
                                    HigButton(
                                        text = if (chosenAudio == null) "Choose audio" else "Change audio",
                                        onClick = { pickAudio.launch(arrayOf("audio/*", "application/octet-stream")) },
                                        style = HigButtonStyle.Tinted,
                                    )
                                }
                                if (exportState == ExportState.FAILED && sound) {
                                    Text("Export failed. Check the file or turn off audio.", style = HigType.footnote,
                                        color = colors.secondaryLabel)
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = HigSpacing.x1),
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    val enabled = preview != null && !busy && selected.isNotEmpty()
                    HigButton(
                        text = when (exportState) {
                            ExportState.SAVING -> "Saving…"
                            ExportState.SAVED -> "Saved"
                            ExportState.FAILED -> "Try again"
                            ExportState.NEEDS_STORAGE -> "Allow storage"
                            else -> "Save"
                        },
                        onClick = { save() },
                        enabled = enabled,
                        style = HigButtonStyle.Tinted,
                        modifier = Modifier.weight(1f).testTag("lyric_poster_save"),
                    )
                    HigButton(
                        text = if (video) "Share video" else "Share image",
                        onClick = { export(save = false) },
                        enabled = enabled,
                        style = HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f).testTag("lyric_poster_share"),
                    )
                }
            }
        }
    }
}
