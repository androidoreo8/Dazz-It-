package app.dazzit.player.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.R
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

enum class PrimaryNavTab(val label: String) {
    HOME("Home"),
    LIBRARY("Library"),
    SETTINGS("Settings"),
}

enum class LibraryCategory(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    PLAYLISTS("Playlists"),
    FOLDERS("Folders"),
}

data class LibraryBrowserItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val codecLabel: String,
    val isHiRes: Boolean,
    val durationLabel: String,
    val bitrateLabel: String,
    val letter: Char,
    val primaryTrack: LibraryTrack,
)

fun buildCategoryItems(
    queue: List<LibraryTrack>,
    category: LibraryCategory,
    sortDescending: Boolean,
): Pair<String, List<LibraryBrowserItem>> {
    if (queue.isEmpty()) {
        val emptyHeader = when (category) {
            LibraryCategory.SONGS -> "0 Tracks"
            LibraryCategory.ALBUMS -> "0 Albums"
            LibraryCategory.ARTISTS -> "0 Artists"
            LibraryCategory.PLAYLISTS -> "0 Playlists"
            LibraryCategory.FOLDERS -> "0 Folders"
        }
        return emptyHeader to emptyList()
    }

    val rawItems: Pair<String, List<LibraryBrowserItem>> = when (category) {
        LibraryCategory.SONGS -> {
            val list = queue.map { track ->
                val hiRes = track.codec.isLossless() &&
                    (track.format.sampleRate >= 48_000 || track.format.bitDepth >= 24)
                val rateKhz = if (track.format.sampleRate % 1000 == 0) {
                    "${track.format.sampleRate / 1000}"
                } else {
                    String.format(Locale.US, "%.1f", track.format.sampleRate / 1000f)
                }
                LibraryBrowserItem(
                    id = "song_${track.id}",
                    title = track.title,
                    subtitle = track.artist,
                    codecLabel = "${track.codec.name} ${track.format.bitDepth}/$rateKhz",
                    isHiRes = hiRes,
                    durationLabel = formatDurationMs(track.durationMs),
                    bitrateLabel = "${track.bitrateKbps}kbps",
                    letter = track.title.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#',
                    primaryTrack = track,
                )
            }
            val unit = if (list.size == 1) "Track" else "Tracks"
            "${list.size} $unit" to list
        }

        LibraryCategory.ALBUMS -> {
            val grouped = queue.groupBy { it.album.ifBlank { "Single Releases" } }
            val list = grouped.entries.map { (album, tracks) ->
                val lead = tracks.first()
                LibraryBrowserItem(
                    id = "album_$album",
                    title = album,
                    subtitle = lead.artist,
                    codecLabel = "${tracks.size} ${if (tracks.size == 1) "Track" else "Tracks"}",
                    isHiRes = tracks.any { it.codec.isLossless() && it.format.bitDepth >= 24 },
                    durationLabel = formatDurationMs(tracks.sumOf { it.durationMs }),
                    bitrateLabel = lead.codec.name,
                    letter = album.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#',
                    primaryTrack = lead,
                )
            }
            val unit = if (list.size == 1) "Album" else "Albums"
            "${list.size} $unit" to list
        }

        LibraryCategory.ARTISTS -> {
            val grouped = queue.groupBy { it.artist.ifBlank { "Unknown Artist" } }
            val list = grouped.entries.map { (artist, tracks) ->
                val lead = tracks.first()
                LibraryBrowserItem(
                    id = "artist_$artist",
                    title = artist,
                    subtitle = "${tracks.map { it.album }.distinct().size} Albums · ${tracks.size} Tracks",
                    codecLabel = lead.codec.name,
                    isHiRes = tracks.any { it.codec.isLossless() },
                    durationLabel = formatDurationMs(tracks.sumOf { it.durationMs }),
                    bitrateLabel = "${lead.format.sampleRate / 1000}kHz",
                    letter = artist.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#',
                    primaryTrack = lead,
                )
            }
            val unit = if (list.size == 1) "Artist" else "Artists"
            "${list.size} $unit" to list
        }

        LibraryCategory.PLAYLISTS -> {
            val playlists = buildList {
                add("Active Queue" to queue)
                val lossless = queue.filter { it.codec.isLossless() }
                if (lossless.isNotEmpty()) add("Lossless Master" to lossless)
                val hiRes = queue.filter { it.format.sampleRate >= 96_000 || it.format.bitDepth >= 24 }
                if (hiRes.isNotEmpty()) add("Hi-Res 24-Bit" to hiRes)
            }.map { (name, tracks) ->
                val lead = tracks.first()
                LibraryBrowserItem(
                    id = "playlist_$name",
                    title = name,
                    subtitle = "${tracks.size} ${if (tracks.size == 1) "Track" else "Tracks"}",
                    codecLabel = if (tracks.all { it.codec.isLossless() }) "LOSSLESS" else "MIXED",
                    isHiRes = tracks.all { it.codec.isLossless() },
                    durationLabel = formatDurationMs(tracks.sumOf { it.durationMs }),
                    bitrateLabel = lead.format.formatted(),
                    letter = name.firstOrNull()?.uppercaseChar() ?: 'P',
                    primaryTrack = lead,
                )
            }
            val unit = if (playlists.size == 1) "Playlist" else "Playlists"
            "${playlists.size} $unit" to playlists
        }

        LibraryCategory.FOLDERS -> {
            val grouped = queue.groupBy { track ->
                val uri = track.uri
                when {
                    track.isReferenceTone -> "Core Test Signals"
                    uri == null -> "Local Library"
                    else -> uri.lastPathSegment
                        ?.substringBeforeLast('/', "")
                        ?.substringAfterLast(':', "")
                        ?.ifBlank { uri.authority ?: "Device Storage" }
                        ?: "Device Storage"
                }
            }
            val list = grouped.entries.map { (folder, tracks) ->
                val lead = tracks.first()
                LibraryBrowserItem(
                    id = "folder_$folder",
                    title = folder,
                    subtitle = "${tracks.size} audio ${if (tracks.size == 1) "file" else "files"}",
                    codecLabel = lead.codec.name,
                    isHiRes = tracks.any { it.codec.isLossless() },
                    durationLabel = formatDurationMs(tracks.sumOf { it.durationMs }),
                    bitrateLabel = "${lead.format.bitDepth}-bit",
                    letter = folder.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: 'F',
                    primaryTrack = lead,
                )
            }
            val unit = if (list.size == 1) "Folder" else "Folders"
            "${list.size} $unit" to list
        }
    }

    val ordered = if (sortDescending) {
        rawItems.second.sortedByDescending { it.title.lowercase(Locale.US) }
    } else {
        rawItems.second.sortedBy { it.title.lowercase(Locale.US) }
    }
    return rawItems.first to ordered
}

private object EmbeddedArtCache {
    private val cache = object : LruCache<String, ImageBitmap>(24) {}
    private val misses = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    suspend fun load(context: Context, uri: Uri): ImageBitmap? {
        val key = uri.toString()
        cache.get(key)?.let { return it }
        if (misses.contains(key)) return null

        val decoded = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val bytes = retriever.embeddedPicture ?: return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                val sampleSize = if (maxDim > 720) (maxDim / 360).coerceAtLeast(2) else 1
                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
            } catch (_: Exception) {
                null
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }
        if (decoded != null) {
            cache.put(key, decoded)
        } else {
            misses.add(key)
        }
        return decoded
    }
}

@Composable
fun StitchTrackArtwork(
    uri: Uri?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val embedded by produceState<ImageBitmap?>(initialValue = null, key1 = uri) {
        value = if (uri != null) EmbeddedArtCache.load(context, uri) else null
    }
    if (embedded != null) {
        Image(
            bitmap = embedded!!,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Image(
            painter = painterResource(id = R.drawable.img_dac_artwork_1797111307415),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

/**
 * Shared Stitch miniplayer card rendered identically on Home, Library, and Settings.
 * Tap body -> open Now Playing; swipe horizontal -> next / previous; shuffle + play/pause on right.
 */
@Composable
fun StitchMiniplayerCard(
    track: LibraryTrack?,
    isPlaying: Boolean,
    onOpenNowPlaying: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val latestOpen by rememberUpdatedState(onOpenNowPlaying)
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestDismiss by rememberUpdatedState(onDismissMiniplayer)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(8.dp))
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .testTag("miniplayer_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestOpen() })
                }
                .pointerInput(Unit) {
                    var dragX = 0f
                    var dragY = 0f
                    detectDragGestures(
                        onDragStart = {
                            dragX = 0f
                            dragY = 0f
                        },
                        onDragCancel = {
                            dragX = 0f
                            dragY = 0f
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            dragX += drag.x
                            dragY += drag.y
                        },
                        onDragEnd = {
                            if (abs(dragY) > abs(dragX) && dragY < -36f) {
                                latestDismiss()
                            } else if (abs(dragX) >= abs(dragY)) {
                                if (dragX < -28f) latestNext()
                                else if (dragX > 28f) latestPrev()
                            }
                            dragX = 0f
                            dragY = 0f
                        },
                    )
                }
                .padding(8.dp)
                .testTag("miniplayer_body"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StitchTrackArtwork(
                uri = track?.uri,
                contentDescription = track?.let { "${it.title} artwork" } ?: "Dazz It! artwork",
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = track?.title ?: "No Track Loaded",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track?.artist ?: "Open audio files or play reference",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Left vertical divider + Shuffle button
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        Box(
            modifier = Modifier
                .width(56.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onShufflePlay)
                .testTag("miniplayer_shuffle_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Shuffle,
                contentDescription = "Shuffle all tracks",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }

        // Play / Pause primary block
        Box(
            modifier = Modifier
                .width(56.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onTogglePlayPause)
                .testTag("miniplayer_play_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause playback" else "Resume playback",
                tint = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/**
 * Shared 3-column icon-only Stitch Primary Navigation Bar: Home | Library | Settings.
 */
@Composable
fun StitchPrimaryNavBar(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryNavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        role = Role.Tab,
                        onClick = { onSelectTab(tab) },
                    )
                    .semantics { contentDescription = tab.label }
                    .padding(vertical = 8.dp)
                    .testTag("nav_tab_${tab.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                StitchPrimaryNavIcon(
                    tab = tab,
                    tint = tint,
                    strokeWidthDp = if (selected) 1.85f else 1.6f,
                )
            }
        }
    }
}

@Composable
fun StitchPrimaryNavIcon(
    tab: PrimaryNavTab,
    tint: Color,
    strokeWidthDp: Float = 1.6f,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(28.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val stroke = Stroke(
            width = strokeWidthDp.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        when (tab) {
            PrimaryNavTab.HOME -> {
                val roof = Path().apply {
                    moveTo(3f * sx, 10.5f * sy)
                    lineTo(12f * sx, 3f * sy)
                    lineTo(21f * sx, 10.5f * sy)
                }
                val body = Path().apply {
                    moveTo(5.5f * sx, 8.5f * sy)
                    lineTo(5.5f * sx, 20f * sy)
                    lineTo(18.5f * sx, 20f * sy)
                    lineTo(18.5f * sx, 8.5f * sy)
                }
                val door = Path().apply {
                    moveTo(10f * sx, 20f * sy)
                    lineTo(10f * sx, 14.5f * sy)
                    lineTo(14f * sx, 14.5f * sy)
                    lineTo(14f * sx, 20f * sy)
                }
                drawPath(roof, tint, style = stroke)
                drawPath(body, tint, style = stroke)
                drawPath(door, tint, style = stroke)
            }

            PrimaryNavTab.LIBRARY -> {
                val stem = Path().apply {
                    moveTo(9f * sx, 18f * sy)
                    lineTo(9f * sx, 5f * sy)
                    lineTo(20f * sx, 3f * sy)
                    lineTo(20f * sx, 16f * sy)
                }
                drawPath(stem, tint, style = stroke)
                drawCircle(
                    color = tint,
                    radius = 2.5f * sx,
                    center = Offset(6.5f * sx, 18f * sy),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = 2.5f * sx,
                    center = Offset(17.5f * sx, 16f * sy),
                    style = stroke,
                )
            }

            PrimaryNavTab.SETTINGS -> {
                val cx = 12f * sx
                val cy = 12f * sy
                drawCircle(
                    color = tint,
                    radius = 3.1f * sx,
                    center = Offset(cx, cy),
                    style = stroke,
                )
                val gear = Path()
                val teeth = 8
                val outerR = 8.8f * sx
                val innerR = 6.3f * sx
                val totalSteps = teeth * 4
                for (step in 0..totalSteps) {
                    val angle = (step.toDouble() / totalSteps.toDouble()) * 2.0 * Math.PI - Math.PI / 2.0
                    val mod = step % 4
                    val r = if (mod == 0 || mod == 1) outerR else innerR
                    val px = cx + (r * kotlin.math.cos(angle)).toFloat()
                    val py = cy + (r * kotlin.math.sin(angle)).toFloat()
                    if (step == 0) gear.moveTo(px, py) else gear.lineTo(px, py)
                }
                gear.close()
                drawPath(gear, tint, style = stroke)
            }
        }
    }
}
