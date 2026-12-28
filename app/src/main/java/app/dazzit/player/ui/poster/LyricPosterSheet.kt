package app.dazzit.player.ui.poster

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.lyricPair
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigCheckmark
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
)

private class PosterArtwork(val bitmap: Bitmap?, val dominant: Int, val accent: Int)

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
    var shape by remember { mutableStateOf(PosterShape.SQUARE) }
    var align by remember { mutableStateOf(PosterAlign.LEFT) }
    var exportState by remember { mutableStateOf(ExportState.IDLE) }
    var artwork by remember(request) { mutableStateOf<PosterArtwork?>(null) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(request) {
        val bitmap = LyricPosterExport.loadArtwork(context, request.track, localOnly)
        artwork = withContext(Dispatchers.Default) {
            val palette = bitmap?.let { runCatching { extractArtworkPalette(it) }.getOrNull() }?.takeIf { it.isSampled }
                ?: fallbackPaletteForKey(request.track.id)
            PosterArtwork(bitmap, palette.dominant.toArgb(), palette.vibrant.toArgb())
        }
    }

    val spec = artwork?.let { art ->
        remember(request, art, selected, style, shape, align) {
            PosterSpec(
                lines = selected.sorted().mapNotNull { index ->
                    request.lines.getOrNull(index)?.let { original ->
                        val romanized = if (request.showRomanized) request.romanized[original] else null
                        val (main, second) = lyricPair(original, romanized, request.swapRomanized)
                        PosterLine(main, second)
                    }
                },
                title = request.track.title,
                artist = request.track.artist,
                artwork = art.bitmap,
                dominant = art.dominant,
                accent = art.accent,
                style = style,
                shape = shape,
                align = align,
            )
        }
    }

    LaunchedEffect(spec) {
        val current = spec ?: return@LaunchedEffect
        preview = withContext(Dispatchers.Default) {
            runCatching { LyricPosterRenderer.render(current, 0.5f).asImageBitmap() }.getOrNull()
        }
        if (exportState == ExportState.SAVED || exportState == ExportState.FAILED) exportState = ExportState.IDLE
    }

    fun export(save: Boolean) {
        val current = spec ?: return
        exportState = if (save) ExportState.SAVING else ExportState.SHARING
        scope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                runCatching { LyricPosterRenderer.render(current) }.getOrNull()
            }
            val ok = bitmap != null && if (save) {
                LyricPosterExport.saveToPictures(context, bitmap)
            } else {
                LyricPosterExport.share(context, bitmap)
            }
            exportState = when {
                !ok -> ExportState.FAILED
                save -> ExportState.SAVED
                else -> ExportState.IDLE
            }
        }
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
    val previewHeight = (screenHeight * if (screenHeight < 520) 0.30f else 0.40f).coerceIn(110f, 420f).dp
    val busy = exportState == ExportState.SHARING || exportState == ExportState.SAVING
    val usableLines = remember(request) { request.lines.indices.filter { LyricPosterLogic.isSelectable(request.lines[it]) } }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = remember(request) {
            usableLines.indexOfFirst { it >= request.focusIndex }.coerceAtLeast(1) - 1
        },
    )

    HigSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .padding(horizontal = HigSpacing.x2)
                .testTag("lyric_poster_sheet"),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Box(Modifier.fillMaxWidth().height(previewHeight), contentAlignment = Alignment.Center) {
                val image = preview
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = "Poster preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(image.width.toFloat() / image.height, matchHeightConstraintsFirst = true),
                    )
                } else {
                    Text("Loading…", style = HigType.footnote, color = colors.secondaryLabel)
                }
            }
            HigSegmentedControl(
                options = listOf("Lines ${selected.size}/${LyricPosterLogic.MAX_LINES}", "Look"),
                selectedIndex = tab,
                onSelect = { tab = it },
            )
            Box(Modifier.fillMaxWidth().weight(1f)) {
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
                        HigSegmentedControl(
                            options = PosterShape.entries.map { it.label },
                            selectedIndex = shape.ordinal,
                            onSelect = { shape = PosterShape.entries[it] },
                        )
                        HigSegmentedControl(
                            options = PosterAlign.entries.map { it.label },
                            selectedIndex = align.ordinal,
                            onSelect = { align = PosterAlign.entries[it] },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = HigSpacing.x1),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                val enabled = spec != null && !busy && selected.isNotEmpty()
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
                    text = if (exportState == ExportState.SHARING) "Sharing…" else "Share",
                    onClick = { export(save = false) },
                    enabled = enabled,
                    style = HigButtonStyle.Filled,
                    modifier = Modifier.weight(1f).testTag("lyric_poster_share"),
                )
            }
        }
    }
}
