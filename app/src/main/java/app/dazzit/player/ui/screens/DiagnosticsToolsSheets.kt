package app.dazzit.player.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import app.dazzit.player.ui.components.QuestLoadingIndicator
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.LyricsSaveDestination
import app.dazzit.player.hardware.DuplicateGroup
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.MetadataCoverConflict
import app.dazzit.player.hardware.OnlineMetadataCandidate
import app.dazzit.player.ui.BatchEnrichProgress
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun RemoteArtworkPreview(
    artworkUrl: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    var img by remember(artworkUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(artworkUrl) {
        if (!artworkUrl.isNullOrBlank()) {
            val bytes = MetadataAndArtResolver.downloadArtworkBytes(artworkUrl)
            if (bytes != null) {
                img = withContext(Dispatchers.Default) {
                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                }
            }
        }
    }
    val bmp = img
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Album,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataConflictsSheet(
    conflicts: List<MetadataCoverConflict>,
    tracksById: Map<String, LibraryTrack>,
    isScanning: Boolean,
    onScan: () -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onRepair: (LibraryTrack) -> Unit,
    onMassApprove: () -> Unit,
    onMassReject: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Differing Metadata & Cover",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Existing tags/covers are never overwritten without approval",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onScan,
                    modifier = Modifier.testTag("conflicts_scan_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Scan conflicts",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (isScanning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("conflicts_loading_indicator"),
                        contentDescription = "Scanning metadata and covers",
                    )
                    Text(
                        text = "Scanning metadata & covers…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (conflicts.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onMassApprove,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("conflicts_mass_approve"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DoneAll,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Mass Correct (${conflicts.size})", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onMassReject,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("conflicts_mass_reject"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Reject All", maxLines = 1)
                    }
                }
            }

            if (conflicts.isEmpty() && !isScanning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "No differing songs queued",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Tap Scan to compare tagged tracks and covers against online sources.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onScan,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("conflicts_empty_scan_button"),
                    ) {
                        Text("Scan Library")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(conflicts, key = { it.trackId }) { conflict ->
                        val track = tracksById[conflict.trackId]
                        ConflictComparisonCard(
                            conflict = conflict,
                            track = track,
                            onApprove = { onApprove(conflict.trackId) },
                            onReject = { onReject(conflict.trackId) },
                            onRepair = { if (track != null) onRepair(track) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConflictComparisonCard(
    conflict: MetadataCoverConflict,
    track: LibraryTrack?,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onRepair: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp),
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StitchTrackArtwork(
                uri = track?.uri,
                contentDescription = "Current cover",
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp)),
                maxDimPx = 180,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "CURRENT TAGS",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = conflict.currentTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${conflict.currentArtist} · ${conflict.currentAlbum}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemoteArtworkPreview(
                artworkUrl = conflict.onlineCandidate.artworkUrl,
                contentDescription = "Online matched cover",
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ONLINE MATCH · ${conflict.onlineCandidate.sourceProvider.uppercase()}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = conflict.onlineCandidate.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${conflict.onlineCandidate.artist} · ${conflict.onlineCandidate.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onApprove,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("conflict_approve_${conflict.trackId}"),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Approve", maxLines = 1)
            }
            OutlinedButton(
                onClick = onReject,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("conflict_reject_${conflict.trackId}"),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reject", maxLines = 1)
            }
            OutlinedButton(
                onClick = onRepair,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("conflict_repair_${conflict.trackId}"),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Repair", maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverAndMetadataRepairSheet(
    track: LibraryTrack,
    pickedLocalImageBytes: ByteArray?,
    searchResults: List<OnlineMetadataCandidate>,
    isSearching: Boolean,
    onPickLocalImage: () -> Unit,
    onSearchOnline: (title: String, artist: String, album: String) -> Unit,
    onApply: (title: String, artist: String, album: String, localCoverBytes: ByteArray?, onlineCoverUrl: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var titleText by remember(track.id) { mutableStateOf(track.title) }
    var artistText by remember(track.id) { mutableStateOf(track.artist) }
    var albumText by remember(track.id) { mutableStateOf(track.album) }
    var selectedOnlineUrl by remember(track.id) { mutableStateOf<String?>(null) }
    var preferLocalBytes by remember(track.id, pickedLocalImageBytes) { mutableStateOf(pickedLocalImageBytes != null) }

    LaunchedEffect(pickedLocalImageBytes) {
        if (pickedLocalImageBytes != null) {
            preferLocalBytes = true
            selectedOnlineUrl = null
        }
    }

    val pickedPreviewBitmap = remember(pickedLocalImageBytes) {
        pickedLocalImageBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Repair Cover & Metadata",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val previewModifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))

                if (preferLocalBytes && pickedPreviewBitmap != null) {
                    Image(
                        bitmap = pickedPreviewBitmap,
                        contentDescription = "Selected local cover",
                        contentScale = ContentScale.Crop,
                        modifier = previewModifier,
                    )
                } else if (!selectedOnlineUrl.isNullOrBlank()) {
                    RemoteArtworkPreview(
                        artworkUrl = selectedOnlineUrl,
                        contentDescription = "Selected online cover",
                        modifier = previewModifier,
                    )
                } else {
                    StitchTrackArtwork(
                        uri = track.uri,
                        contentDescription = "Current track cover",
                        modifier = previewModifier,
                        maxDimPx = 280,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPickLocalImage,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("repair_pick_cover_button"),
                    ) {
                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Cover Image", maxLines = 1)
                    }
                    Button(
                        onClick = { onSearchOnline(titleText, artistText, albumText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("repair_search_online_button"),
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Search Online", maxLines = 1)
                    }
                }
            }

            OutlinedTextField(
                value = titleText,
                onValueChange = { titleText = it },
                label = { Text("Song Title") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("repair_title_input"),
            )
            OutlinedTextField(
                value = artistText,
                onValueChange = { artistText = it },
                label = { Text("Artist") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("repair_artist_input"),
            )
            OutlinedTextField(
                value = albumText,
                onValueChange = { albumText = it },
                label = { Text("Album") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("repair_album_input"),
            )

            if (isSearching) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("repair_search_loading_indicator"),
                        contentDescription = "Searching metadata matches",
                    )
                    Text(
                        text = "Searching matches…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (searchResults.isNotEmpty()) {
                Text(
                    text = "MATCHES FOUND (${searchResults.size})",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    searchResults.forEachIndexed { idx, cand ->
                        val isChosen = selectedOnlineUrl == cand.artworkUrl &&
                            titleText == cand.title &&
                            artistText == cand.artist
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isChosen) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isChosen) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    titleText = cand.title
                                    artistText = cand.artist
                                    albumText = cand.album
                                    selectedOnlineUrl = cand.artworkUrl
                                    preferLocalBytes = false
                                }
                                .padding(10.dp)
                                .testTag("repair_search_result_$idx"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RemoteArtworkPreview(
                                artworkUrl = cand.artworkUrl,
                                contentDescription = cand.album,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cand.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${cand.artist} · ${cand.album}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = cand.sourceProvider,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val bytes = if (preferLocalBytes) pickedLocalImageBytes else null
                        onApply(titleText, artistText, albumText, bytes, selectedOnlineUrl)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("repair_apply_button"),
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Apply & Save")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PotentialDuplicatesSheet(
    groups: List<DuplicateGroup>,
    isScanning: Boolean,
    onScan: () -> Unit,
    onKeepCopy: (groupId: String, trackId: String) -> Unit,
    onRejectGroup: (groupId: String) -> Unit,
    onRepairTrack: (LibraryTrack) -> Unit,
    onMassClean: () -> Unit,
    onMassReject: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Potential Duplicates",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Matched across metadata, filenames, and cover artwork",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onScan,
                    modifier = Modifier.testTag("duplicates_scan_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Scan duplicates",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (isScanning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("duplicates_loading_indicator"),
                        contentDescription = "Scanning for duplicates",
                    )
                    Text(
                        text = "Scanning for potential duplicates…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (groups.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onMassClean,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("duplicates_mass_clean"),
                    ) {
                        Icon(Icons.Outlined.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Keep Best (${groups.size})", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onMassReject,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("duplicates_mass_reject"),
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reject All", maxLines = 1)
                    }
                }
            }

            if (groups.isEmpty() && !isScanning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "No potential duplicates detected",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Tap Scan to analyze your library for duplicate copies.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onScan,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("duplicates_empty_scan_button"),
                    ) {
                        Text("Scan Library")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(groups, key = { it.groupId }) { group ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    RoundedCornerShape(16.dp),
                                )
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                group.reasons.forEach { reason ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = reason.label,
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }

                            group.entries.forEach { entry ->
                                val isBest = entry.track.id == group.recommendedKeepTrackId
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isBest) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                        )
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        StitchTrackArtwork(
                                            uri = entry.track.uri,
                                            contentDescription = entry.track.title,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(6.dp)),
                                            maxDimPx = 128,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = entry.track.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                if (isBest) {
                                                    Text(
                                                        text = "BEST",
                                                        style = MonoSmStyle,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${entry.track.artist} · ${entry.codecLabel}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = entry.fileLabel,
                                                style = MonoSmStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        TextButton(
                                            onClick = { onKeepCopy(group.groupId, entry.track.id) },
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("dup_keep_${entry.track.id}"),
                                        ) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Keep This Copy")
                                        }
                                        TextButton(
                                            onClick = { onRepairTrack(entry.track) },
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("dup_repair_${entry.track.id}"),
                                        ) {
                                            Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Repair")
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { onKeepCopy(group.groupId, group.recommendedKeepTrackId) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("dup_approve_${group.groupId}"),
                                ) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Approve Best")
                                }
                                OutlinedButton(
                                    onClick = { onRejectGroup(group.groupId) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("dup_reject_${group.groupId}"),
                                ) {
                                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Not Duplicate")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchEnrichSheet(
    localTrackCount: Int,
    lyricsSaveDestination: LyricsSaveDestination,
    progress: BatchEnrichProgress?,
    onSetLyricsSaveDestination: (LyricsSaveDestination) -> Unit,
    onStart: (includeLyrics: Boolean, includeCover: Boolean, includeMetadata: Boolean, skipExisting: Boolean) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    var includeLyrics by remember { mutableStateOf(true) }
    var includeCover by remember { mutableStateOf(true) }
    var includeMetadata by remember { mutableStateOf(true) }
    var skipExisting by remember { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Enrich Matched Songs",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Select one, two, or all three attributes to match and save across $localTrackCount local tracks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            AttributeCheckboxRow(
                icon = Icons.Outlined.Lyrics,
                title = "Lyrics",
                subtitle = "Download & write matched lyrics",
                checked = includeLyrics,
                tag = "batch_toggle_lyrics",
                onToggle = { includeLyrics = !includeLyrics },
            )
            AttributeCheckboxRow(
                icon = Icons.Outlined.Image,
                title = "Cover Art",
                subtitle = "Download & apply matched album art",
                checked = includeCover,
                tag = "batch_toggle_cover",
                onToggle = { includeCover = !includeCover },
            )
            AttributeCheckboxRow(
                icon = Icons.Outlined.Tag,
                title = "Metadata Tags",
                subtitle = "Title, artist & album details",
                checked = includeMetadata,
                tag = "batch_toggle_metadata",
                onToggle = { includeMetadata = !includeMetadata },
            )

            if (includeLyrics) {
                Text(
                    text = "LYRICS SAVE DESTINATION",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LyricsSaveDestination.entries.forEach { dest ->
                        val selected = lyricsSaveDestination == dest
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                )
                                .border(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    RoundedCornerShape(14.dp),
                                )
                                .clickable { onSetLyricsSaveDestination(dest) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("batch_lyrics_dest_${dest.name.lowercase()}"),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = dest.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = dest.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { skipExisting = !skipExisting }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("batch_skip_existing_switch"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Keep Existing Cover & Tags",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Flag differing tags under Differing Metadata instead of overwriting",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = skipExisting,
                    onCheckedChange = { skipExisting = it },
                )
            }

            if (progress != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val frac = if (progress.total > 0) progress.processed.toFloat() / progress.total.toFloat() else 0f
                    LinearProgressIndicator(
                        progress = { frac.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (progress.isRunning) {
                            QuestLoadingIndicator(
                                modifier = Modifier
                                    .size(20.dp)
                                    .testTag("batch_enrich_loading_indicator"),
                                contentDescription = "Batch enriching tracks",
                            )
                        }
                        Text(
                            text = progress.summaryMessage
                                ?: "Processing ${progress.processed} / ${progress.total} · ${progress.lyricsWritten} lyrics · ${progress.coverWritten} covers · ${progress.metadataWritten} tags",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (progress?.isRunning == true) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("batch_cancel_button"),
                    ) {
                        Text("Cancel Run")
                    }
                } else {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Close")
                    }
                    Button(
                        enabled = (includeLyrics || includeCover || includeMetadata) && localTrackCount > 0,
                        onClick = { onStart(includeLyrics, includeCover, includeMetadata, skipExisting) },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("batch_start_button"),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Start ($localTrackCount)", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun AttributeCheckboxRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                1.dp,
                if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() },
        )
    }
}
