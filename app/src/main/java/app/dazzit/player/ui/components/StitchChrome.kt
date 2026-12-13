package app.dazzit.player.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.graphicsLayer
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
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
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
    SONGS("Music"),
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
    val tracks: List<LibraryTrack> = listOf(primaryTrack),
    val customPlaylistId: String? = null,
)

private val EmptyPlaylistPlaceholderTrack = LibraryTrack(
    id = "empty_playlist_placeholder",
    title = "Empty Playlist",
    artist = "0 Tracks",
    album = "",
    codec = LocalCodec.FLAC,
    format = AudioFormat(44_100, 16, 2),
    durationMs = 0L,
    bitrateKbps = 0,
    isReferenceTone = false,
)

fun buildCategoryItems(
    queue: List<LibraryTrack>,
    category: LibraryCategory,
    sortDescending: Boolean,
    customPlaylists: List<CustomPlaylist> = emptyList(),
    query: String = "",
): Pair<String, List<LibraryBrowserItem>> {
    val cleanQuery = query.trim().lowercase(Locale.US)
    val trackMatchesQuery: (LibraryTrack) -> Boolean = { t ->
        cleanQuery.isEmpty() ||
            t.title.lowercase(Locale.US).contains(cleanQuery) ||
            t.artist.lowercase(Locale.US).contains(cleanQuery) ||
            t.album.lowercase(Locale.US).contains(cleanQuery) ||
            t.codec.name.lowercase(Locale.US).contains(cleanQuery)
    }

    if (queue.isEmpty() && !(category == LibraryCategory.PLAYLISTS && customPlaylists.isNotEmpty())) {
        val emptyHeader = when (category) {
            LibraryCategory.SONGS -> "0 Tracks"
            LibraryCategory.ALBUMS -> "0 Albums"
            LibraryCategory.ARTISTS -> "0 Artists"
            LibraryCategory.PLAYLISTS -> "0 Playlists"
            LibraryCategory.FOLDERS -> "0 Folders"
        }
        return emptyHeader to emptyList()
    }

    val rawItems: List<LibraryBrowserItem> = when (category) {
        LibraryCategory.SONGS -> {
            queue.filter(trackMatchesQuery).map { track ->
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
                    tracks = listOf(track),
                )
            }
        }

        LibraryCategory.ALBUMS -> {
            val grouped = queue.groupBy { it.album.ifBlank { "Single Releases" } }
            grouped.entries.mapNotNull { (album, tracks) ->
                if (cleanQuery.isNotEmpty() &&
                    !album.lowercase(Locale.US).contains(cleanQuery) &&
                    tracks.none(trackMatchesQuery)
                ) {
                    return@mapNotNull null
                }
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
                    tracks = tracks,
                )
            }
        }

        LibraryCategory.ARTISTS -> {
            val grouped = queue.groupBy { it.artist.ifBlank { "Unknown Artist" } }
            grouped.entries.mapNotNull { (artist, tracks) ->
                if (cleanQuery.isNotEmpty() &&
                    !artist.lowercase(Locale.US).contains(cleanQuery) &&
                    tracks.none(trackMatchesQuery)
                ) {
                    return@mapNotNull null
                }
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
                    tracks = tracks,
                )
            }
        }

        LibraryCategory.PLAYLISTS -> {
            val trackById = queue.associateBy { it.id }
            val customItems = customPlaylists.mapNotNull { pl ->
                val plTracks = pl.trackIds.mapNotNull { trackById[it] }
                if (cleanQuery.isNotEmpty() &&
                    !pl.name.lowercase(Locale.US).contains(cleanQuery) &&
                    plTracks.none(trackMatchesQuery)
                ) {
                    return@mapNotNull null
                }
                val lead = plTracks.firstOrNull() ?: EmptyPlaylistPlaceholderTrack.copy(title = pl.name)
                LibraryBrowserItem(
                    id = "custom_playlist_${pl.id}",
                    title = pl.name,
                    subtitle = "${plTracks.size} ${if (plTracks.size == 1) "Track" else "Tracks"}",
                    codecLabel = if (plTracks.isEmpty()) "CUSTOM" else if (plTracks.all { it.codec.isLossless() }) "LOSSLESS" else "MIXED",
                    isHiRes = plTracks.isNotEmpty() && plTracks.all { it.codec.isLossless() },
                    durationLabel = formatDurationMs(plTracks.sumOf { it.durationMs }),
                    bitrateLabel = if (plTracks.isEmpty()) "Local" else lead.format.formatted(),
                    letter = pl.name.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: 'P',
                    primaryTrack = lead,
                    tracks = plTracks,
                    customPlaylistId = pl.id,
                )
            }
            val smartBuckets = if (queue.isEmpty()) {
                emptyList()
            } else {
                buildList {
                    add("Active Queue" to queue)
                    val lossless = queue.filter { it.codec.isLossless() }
                    if (lossless.isNotEmpty()) add("Lossless Master" to lossless)
                    val hiRes = queue.filter { it.format.sampleRate >= 96_000 || it.format.bitDepth >= 24 }
                    if (hiRes.isNotEmpty()) add("Hi-Res 24-Bit" to hiRes)
                }.mapNotNull { (name, tracks) ->
                    if (cleanQuery.isNotEmpty() &&
                        !name.lowercase(Locale.US).contains(cleanQuery) &&
                        tracks.none(trackMatchesQuery)
                    ) {
                        return@mapNotNull null
                    }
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
                        tracks = tracks,
                    )
                }
            }
            customItems + smartBuckets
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
            grouped.entries.mapNotNull { (folder, tracks) ->
                if (cleanQuery.isNotEmpty() &&
                    !folder.lowercase(Locale.US).contains(cleanQuery) &&
                    tracks.none(trackMatchesQuery)
                ) {
                    return@mapNotNull null
                }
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
                    tracks = tracks,
                )
            }
        }
    }

    val header = when (category) {
        LibraryCategory.SONGS -> "${rawItems.size} ${if (rawItems.size == 1) "Track" else "Tracks"}"
        LibraryCategory.ALBUMS -> "${rawItems.size} ${if (rawItems.size == 1) "Album" else "Albums"}"
        LibraryCategory.ARTISTS -> "${rawItems.size} ${if (rawItems.size == 1) "Artist" else "Artists"}"
        LibraryCategory.PLAYLISTS -> "${rawItems.size} ${if (rawItems.size == 1) "Playlist" else "Playlists"}"
        LibraryCategory.FOLDERS -> "${rawItems.size} ${if (rawItems.size == 1) "Folder" else "Folders"}"
    }

    val ordered = if (sortDescending) {
        rawItems.sortedByDescending { it.title.lowercase(Locale.US) }
    } else {
        rawItems.sortedBy { it.title.lowercase(Locale.US) }
    }
    return header to ordered
}

object EmbeddedArtCache {
    private val cache = object : LruCache<String, ImageBitmap>(180) {}
    private val accentCache = object : LruCache<String, Color>(180) {}
    private val misses = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun cacheKey(uri: Uri, maxDimPx: Int): String = "${uri}_$maxDimPx"

    fun getCached(uri: Uri, maxDimPx: Int = 360): ImageBitmap? {
        val bmp = cache.get(cacheKey(uri, maxDimPx))
        if (bmp != null) PerformanceTelemetry.recordArtCacheAccess(hit = true)
        return bmp
    }

    fun getAccentColor(uri: Uri): Color? = accentCache.get(uri.toString())

    fun isKnownMiss(uri: Uri): Boolean = misses.contains(uri.toString())

    suspend fun load(context: Context, uri: Uri, maxDimPx: Int = 360): ImageBitmap? {
        val rawUriKey = uri.toString()
        val key = cacheKey(uri, maxDimPx)
        cache.get(key)?.let {
            PerformanceTelemetry.recordArtCacheAccess(hit = true)
            return it
        }
        if (misses.contains(rawUriKey)) return null
        PerformanceTelemetry.recordArtCacheAccess(hit = false)
        val startNs = System.nanoTime()

        val result = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val bytes = retriever.embeddedPicture ?: return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val srcMax = maxOf(bounds.outWidth, bounds.outHeight)
                val sampleSize = if (maxDimPx > 0 && srcMax > maxDimPx) {
                    var s = 1
                    while (srcMax / (s * 2) >= maxDimPx) {
                        s *= 2
                    }
                    s.coerceAtLeast(2)
                } else {
                    1
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@withContext null
                val sampledAccent = sampleBitmapAccent(bmp)
                bmp.asImageBitmap() to sampledAccent
            } catch (_: Exception) {
                null
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
        if (result != null) {
            PerformanceTelemetry.recordOperation("Artwork Decode (${maxDimPx}px)", elapsedMs)
            cache.put(key, result.first)
            result.second?.let { accentCache.put(rawUriKey, it) }
            return result.first
        } else {
            misses.add(rawUriKey)
            return null
        }
    }

    private fun sampleBitmapAccent(bitmap: android.graphics.Bitmap): Color? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val stepX = (w / 6).coerceAtLeast(1)
        val stepY = (h / 6).coerceAtLeast(1)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var weightSum = 0L
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val px = bitmap.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val maxC = maxOf(r, maxOf(g, b))
                val minC = minOf(r, minOf(g, b))
                val satWeight = (1 + (maxC - minC) / 16).toLong()
                rSum += r * satWeight
                gSum += g * satWeight
                bSum += b * satWeight
                weightSum += satWeight
                x += stepX
            }
            y += stepY
        }
        if (weightSum <= 0L) return null
        return Color(
            red = (rSum / weightSum).toInt().coerceIn(0, 255),
            green = (gSum / weightSum).toInt().coerceIn(0, 255),
            blue = (bSum / weightSum).toInt().coerceIn(0, 255),
        )
    }
}

@Composable
fun StitchTrackArtwork(
    uri: Uri?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    maxDimPx: Int = 360,
    blurRadiusDp: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val context = LocalContext.current
    val uriKey = uri?.toString()
    val artState = remember(uriKey, maxDimPx) {
        mutableStateOf(uri?.let { EmbeddedArtCache.getCached(it, maxDimPx) })
    }
    LaunchedEffect(uriKey, maxDimPx) {
        if (uri != null && artState.value == null && !EmbeddedArtCache.isKnownMiss(uri)) {
            artState.value = EmbeddedArtCache.load(context, uri, maxDimPx)
        }
    }
    val resolvedBitmap = artState.value
    val effectModifier = if (blurRadiusDp > 0.dp && android.os.Build.VERSION.SDK_INT >= 31) {
        modifier.then(Modifier.clipToBounds())
    } else {
        modifier
    }
    if (resolvedBitmap != null) {
        Image(
            bitmap = resolvedBitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = effectModifier,
        )
    } else {
        Image(
            painter = painterResource(id = R.drawable.img_dac_artwork_1797111307415),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = effectModifier,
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
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    val isMini = adaptive.miniplayerMinHeight < 58.dp
    val actionWidth = if (isMini) 48.dp else 56.dp
    val artSize = if (isMini) 38.dp else 48.dp
    val latestOpen by rememberUpdatedState(onOpenNowPlaying)
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestDismiss by rememberUpdatedState(onDismissMiniplayer)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = adaptive.miniplayerMinHeight)
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(8.dp))
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .testTag("miniplayer_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = track,
            transitionSpec = {
                if (!motion.enabled) {
                    fadeIn(motion.tweenSpec(0)) togetherWith fadeOut(motion.tweenSpec(0))
                } else {
                    (fadeIn(motion.tweenSpec(240)) + scaleIn(motion.tweenSpec(260), initialScale = 0.98f)) togetherWith
                        fadeOut(motion.tweenSpec(160))
                }
            },
            label = "miniplayerTrack",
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
                .padding(if (isMini) 6.dp else 8.dp)
                .testTag("miniplayer_body"),
        ) { currentTrack ->
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isMini) 8.dp else 12.dp),
            ) {
                StitchTrackArtwork(
                    uri = currentTrack?.uri,
                    contentDescription = currentTrack?.let { "${it.title} artwork" } ?: "Dazz It! artwork",
                    maxDimPx = if (isMini) 128 else 192,
                    modifier = Modifier
                        .size(artSize)
                        .clip(RoundedCornerShape(4.dp)),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(if (isMini) 2.dp else 4.dp),
                ) {
                    Text(
                        text = currentTrack?.title ?: "No Track Loaded",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = currentTrack?.artist ?: "Open audio files or play reference",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
                .width(actionWidth)
                .fillMaxHeight()
                .applePressScale(0.93f)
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
                .width(actionWidth)
                .fillMaxHeight()
                .applePressScale(0.93f)
                .background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onTogglePlayPause)
                .testTag("miniplayer_play_button"),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    if (!motion.enabled) {
                        fadeIn(motion.tweenSpec(0)) togetherWith fadeOut(motion.tweenSpec(0))
                    } else {
                        (scaleIn(motion.springSpec(0.78f, 520f), initialScale = 0.72f) + fadeIn(motion.tweenSpec(160))) togetherWith
                            (scaleOut(motion.tweenSpec(120), targetScale = 0.72f) + fadeOut(motion.tweenSpec(120)))
                    }
                },
                label = "miniplayerPlayIcon",
            ) { playing ->
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "Pause playback" else "Resume playback",
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@Composable
fun StitchMiniplayerReopenPill(
    track: LibraryTrack?,
    isPlaying: Boolean,
    onRestoreMiniplayer: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(999.dp))
            .clickable(onClick = onRestoreMiniplayer)
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
            .testTag("miniplayer_reopen_pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onOpenNowPlaying)
                .testTag("miniplayer_reopen_artwork"),
        ) {
            StitchTrackArtwork(
                uri = track?.uri,
                contentDescription = track?.let { "${it.title} artwork" } ?: "Now Playing",
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            text = track?.title ?: "Show Player",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenNowPlaying),
        )
        Text(
            text = if (isPlaying) "LIVE" else "PLAYER",
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.primary,
        )
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onRestoreMiniplayer)
                .testTag("miniplayer_reopen_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowUp,
                contentDescription = "Show Miniplayer",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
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
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (adaptive.isTinyScreen) 2.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryNavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val tint by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = motion.tweenSpec(220),
                label = "navTint_${tab.name}",
            )
            val iconScale by animateFloatAsState(
                targetValue = if (selected) 1.06f else 1f,
                animationSpec = motion.springSpec(0.78f, 480f),
                label = "navScale_${tab.name}",
            )
            val interactionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = adaptive.navBarMinHeight)
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (!selected) Modifier.applePressScale(0.93f) else Modifier)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = if (selected) null else LocalIndication.current,
                        role = Role.Tab,
                        onClick = {
                            if (!selected) {
                                onSelectTab(tab)
                            }
                        },
                    )
                    .semantics { contentDescription = tab.label }
                    .padding(vertical = if (adaptive.isTinyScreen) 4.dp else 8.dp)
                    .testTag("nav_tab_${tab.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                StitchPrimaryNavIcon(
                    tab = tab,
                    tint = tint,
                    strokeWidthDp = if (selected) 1.85f else 1.6f,
                    modifier = Modifier.graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                )
            }
        }
    }
}

/**
 * Side Navigation Rail used on Expanded tablets (Redmi Pad Pro / Legion Y70) and wide landscape viewports.
 */
@Composable
fun StitchPrimaryNavRail(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = modifier
            .width(76.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 20.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        PrimaryNavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val tint by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = motion.tweenSpec(220),
                label = "railTint_${tab.name}",
            )
            val bgColor by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
                animationSpec = motion.tweenSpec(220),
                label = "railBg_${tab.name}",
            )
            val iconScale by animateFloatAsState(
                targetValue = if (selected) 1.08f else 1f,
                animationSpec = motion.springSpec(0.78f, 480f),
                label = "railScale_${tab.name}",
            )
            val interactionSource = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bgColor)
                    .then(if (!selected) Modifier.applePressScale(0.94f) else Modifier)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = if (selected) null else LocalIndication.current,
                        role = Role.Tab,
                        onClick = { if (!selected) onSelectTab(tab) },
                    )
                    .semantics { contentDescription = tab.label }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .testTag("nav_rail_${tab.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StitchPrimaryNavIcon(
                    tab = tab,
                    tint = tint,
                    strokeWidthDp = if (selected) 1.85f else 1.6f,
                    modifier = Modifier.graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                )
                Text(
                    text = tab.label,
                    style = MonoSmStyle,
                    color = tint,
                    maxLines = 1,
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
