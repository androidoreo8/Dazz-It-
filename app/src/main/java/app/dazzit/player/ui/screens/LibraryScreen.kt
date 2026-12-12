package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle

private enum class LibraryFilter(val label: String) {
    ALL("All Tracks"),
    LOSSLESS("Lossless"),
    LOSSY("Lossy"),
    REFERENCE("Reference"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: DazzitUiState,
    onBackToNowPlaying: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenProbe: () -> Unit,
    onAddFiles: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
) {
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    val filteredTracks = remember(uiState.queue, filter) {
        when (filter) {
            LibraryFilter.ALL -> uiState.queue
            LibraryFilter.LOSSLESS -> uiState.queue.filter { it.codec.isLossless() }
            LibraryFilter.LOSSY -> uiState.queue.filter { !it.codec.isLossless() }
            LibraryFilter.REFERENCE -> uiState.queue.filter { it.isReferenceTone }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBackToNowPlaying,
                        modifier = Modifier.testTag("library_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back to Now Playing",
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Library",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = uiState.settings.libraryTheme.title,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenEq,
                        modifier = Modifier.testTag("library_eq_button"),
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = "Parametric EQ")
                    }
                    IconButton(
                        onClick = onOpenProbe,
                        modifier = Modifier.testTag("library_probe_button"),
                    ) {
                        Icon(Icons.Outlined.Usb, contentDescription = "DAC Probe")
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("library_settings_button"),
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddFiles,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_audio_files_fab"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Open Audio Files")
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            XmbSilkWaveBackdrop(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
                alpha = 0.14f,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .align(Alignment.TopCenter),
            ) {
                // Active status & filter bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FidelityStatusPill(status = uiState.outputStatus)
                    LibraryFilter.entries.forEach { item ->
                        val selected = item == filter
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { filter = item },
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                // Render the chosen Library UI theme (default: FLICK_XMB)
                when (uiState.settings.libraryTheme) {
                    LibraryTheme.FLICK_XMB -> FlickXmbLibraryView(
                        tracks = filteredTracks,
                        activeTrackId = uiState.activeTrack?.id,
                        onSelectTrack = onSelectTrack,
                        onAddFiles = onAddFiles,
                    )

                    LibraryTheme.WATCH_GRID -> WatchGridLibraryView(
                        tracks = filteredTracks,
                        activeTrackId = uiState.activeTrack?.id,
                        onSelectTrack = onSelectTrack,
                    )

                    LibraryTheme.JRIVER_DPAD -> JRiverDpadLibraryView(
                        tracks = filteredTracks,
                        activeTrackId = uiState.activeTrack?.id,
                        onSelectTrack = onSelectTrack,
                    )
                }
            }
        }
    }
}

/**
 * Theme 1 (Default): Flick / XMB Library — primary phone UI with spacious silk-surface cards.
 */
@Composable
private fun FlickXmbLibraryView(
    tracks: List<LibraryTrack>,
    activeTrackId: String?,
    onSelectTrack: (LibraryTrack) -> Unit,
    onAddFiles: () -> Unit,
) {
    if (tracks.isEmpty()) {
        EmptyLibraryHint(onAddFiles = onAddFiles)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(tracks, key = { it.id }) { track ->
            val isActive = track.id == activeTrackId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (isActive) MaterialTheme.colorScheme.surfaceContainerHighest
                        else MaterialTheme.colorScheme.surfaceContainerLow
                    )
                    .border(
                        width = if (isActive) 1.5.dp else 1.dp,
                        color = if (isActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(16.dp),
                    )
                    .clickable { onSelectTrack(track) }
                    .padding(16.dp)
                    .testTag("flick_track_${track.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isActive) Icons.Outlined.GraphicEq else Icons.Outlined.Album,
                        contentDescription = null,
                        tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.artist} · ${track.album}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${track.codec.name} · ${track.format.formatted()}",
                            style = MonoSmStyle,
                            color = if (track.codec.isLossless()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.tertiary,
                        )
                        if (track.durationMs > 0L) {
                            Text(
                                text = formatDurationMs(track.durationMs),
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }

                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = "Play ${track.title}",
                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Theme 2: Watch-Style Grid — staggered circular quick-launcher nodes.
 */
@Composable
private fun WatchGridLibraryView(
    tracks: List<LibraryTrack>,
    activeTrackId: String?,
    onSelectTrack: (LibraryTrack) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        val rows = tracks.chunked(3)
        items(rows.size) { rowIdx ->
            val row = rows[rowIdx]
            val staggerOffset = if (rowIdx % 2 == 1) 18.dp else 0.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(x = staggerOffset),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.forEach { track ->
                    val isActive = track.id == activeTrackId
                    Column(
                        modifier = Modifier
                            .width(104.dp)
                            .clickable { onSelectTrack(track) }
                            .testTag("watch_node_${track.id}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isActive) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .border(
                                    width = if (isActive) 2.5.dp else 1.dp,
                                    color = if (isActive) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = if (isActive) Icons.Outlined.GraphicEq else Icons.Outlined.Album,
                                    contentDescription = track.title,
                                    tint = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp),
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = track.codec.name,
                                    style = MonoSmStyle,
                                    color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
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
 * Theme 3: JRiver-Style D-Pad List — high-density focusable tabular browser for DAPs.
 */
@Composable
private fun JRiverDpadLibraryView(
    tracks: List<LibraryTrack>,
    activeTrackId: String?,
    onSelectTrack: (LibraryTrack) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Technical column header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("TITLE / ARTIST", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1.8f))
            Text("CODEC", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(0.6f))
            Text("FORMAT", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1.0f), textAlign = TextAlign.End)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(tracks, key = { it.id }) { track ->
                val isActive = track.id == activeTrackId
                var isFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                        .focusable()
                        .background(
                            when {
                                isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                isActive -> MaterialTheme.colorScheme.surfaceContainerHigh
                                else -> MaterialTheme.colorScheme.surface
                            }
                        )
                        .then(
                            if (isFocused || isActive) {
                                Modifier.border(
                                    width = if (isFocused) 1.5.dp else 0.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else Modifier
                        )
                        .clickable { onSelectTrack(track) }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("jriver_row_${track.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1.8f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = track.codec.name,
                        style = MonoSmStyle,
                        color = if (track.codec.isLossless()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(0.6f),
                    )
                    Text(
                        text = "${track.format.sampleRate / 1000}k/${track.format.bitDepth}b",
                        style = MonoMdStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.0f),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryHint(onAddFiles: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Album,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No matching tracks",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Open FLAC, WAV, ALAC, or MP3 files from device storage.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onAddFiles),
            color = MaterialTheme.colorScheme.primary,
        ) {
            Text(
                text = "Open Audio Files",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}
