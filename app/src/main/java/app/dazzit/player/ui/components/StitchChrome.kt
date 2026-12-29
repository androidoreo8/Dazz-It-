package app.dazzit.player.ui.components

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.animation.core.animateFloat
import app.dazzit.player.ui.hig.HigSpacing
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.hig.higIconMorph
import app.dazzit.player.ui.hig.higLiquidGlass
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.GlassRim
import app.dazzit.player.ui.hig.liquidSurfaceActive
import androidx.compose.ui.unit.lerp
import app.dazzit.player.R
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.AlbumGrouping
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.rememberPlayerControlLayoutPrefs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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
    SAVED("Saved"),
    LIKED("Liked"),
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
    val playlistCoverKey: String? = null,
    val sourceFilterTag: app.dazzit.player.data.LibrarySourceFilter = app.dazzit.player.data.LibrarySourceFilter.LOCAL,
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
    sortBy: app.dazzit.player.data.LibrarySortBy = app.dazzit.player.data.LibrarySortBy.TITLE,
    customPlaylists: List<CustomPlaylist> = emptyList(),
    query: String = "",
    savedTracks: List<LibraryTrack> = emptyList(),
    localRecentlyAddedLimit: Int = 50,
    streamingRecentlyAddedLimit: Int = 50,
    likedTracks: List<LibraryTrack> = emptyList(),
    spotifyPlaylists: List<app.dazzit.player.stream.spotify.SpotifySyncedPlaylist> = emptyList(),
    youtubeMusicPlaylists: List<app.dazzit.player.stream.YoutubeMusicSyncedPlaylist> = emptyList(),
    playlistCoverOverrides: Map<String, String> = emptyMap(),
    homeFeedMode: app.dazzit.player.data.HomeFeedMode = app.dazzit.player.data.HomeFeedMode.MIXED,
    sourceFilter: app.dazzit.player.data.LibrarySourceFilter = app.dazzit.player.data.LibrarySourceFilter.ALL,
    linkedTracks: List<LibraryTrack> = emptyList(),
): Pair<String, List<LibraryBrowserItem>> {
    val cleanQuery = query.trim().lowercase(Locale.US)
    val trackMatchesQuery: (LibraryTrack) -> Boolean = { t ->
        cleanQuery.isEmpty() ||
            t.title.lowercase(Locale.US).contains(cleanQuery) ||
            t.artist.lowercase(Locale.US).contains(cleanQuery) ||
            t.album.lowercase(Locale.US).contains(cleanQuery) ||
            t.genres.any { it.contains(cleanQuery, ignoreCase = true) } ||
            t.codec.name.lowercase(Locale.US).contains(cleanQuery)
    }

    val includeLocal = sourceFilter == app.dazzit.player.data.LibrarySourceFilter.LOCAL || homeFeedMode != app.dazzit.player.data.HomeFeedMode.ONLINE
    val includeOnline = sourceFilter != app.dazzit.player.data.LibrarySourceFilter.LOCAL

    // Explicit Library source pills (Local / YouTube / Spotify) must override HomeFeedMode so
    // switching to Local never shows 0 tracks when HomeFeedMode is set to Online.
    val effectiveQueue = when (sourceFilter) {
        app.dazzit.player.data.LibrarySourceFilter.LOCAL -> queue.filter { track ->
            val scheme = track.uri?.scheme?.lowercase(Locale.US)
            (track.videoId == null && !track.id.startsWith("sp_") && !app.dazzit.player.stream.isCatalogOnlyTrackId(track.id)) || scheme == "file" || scheme == "content"
        }
        app.dazzit.player.data.LibrarySourceFilter.YOUTUBE -> (
            queue.filter { it.videoId != null } +
                savedTracks.filter { it.videoId != null } +
                likedTracks.filter { it.videoId != null } +
                youtubeMusicPlaylists.flatMap { it.tracks }
            ).distinctBy { it.videoId ?: it.id }
        app.dazzit.player.data.LibrarySourceFilter.SPOTIFY -> (
            queue.filter { it.id.startsWith("sp_") || it.id.startsWith("spotify:") } +
                spotifyPlaylists.flatMap { pl -> pl.tracks.map { it.toLibraryTrack() } }
            ).distinctBy { it.id }
        app.dazzit.player.data.LibrarySourceFilter.ALL -> when (homeFeedMode) {
            app.dazzit.player.data.HomeFeedMode.LOCAL -> queue.filter { track ->
                val scheme = track.uri?.scheme?.lowercase(Locale.US)
                (track.videoId == null && !app.dazzit.player.stream.isCatalogOnlyTrackId(track.id)) || scheme == "file" || scheme == "content"
            }
            app.dazzit.player.data.HomeFeedMode.ONLINE -> {
                val onlineFromQueue = queue.filter { it.videoId != null }
                val onlineFromPlaylists = youtubeMusicPlaylists.flatMap { it.tracks } +
                    spotifyPlaylists.flatMap { pl -> pl.tracks.map { it.toLibraryTrack() } }
                (onlineFromQueue + savedTracks + likedTracks.filter { it.videoId != null } + onlineFromPlaylists)
                    .distinctBy { it.videoId ?: it.id }
            }
            app.dazzit.player.data.HomeFeedMode.MIXED -> queue
        }
    }

    val hasAnyItemsForCategory = when (category) {
        LibraryCategory.PLAYLISTS -> effectiveQueue.isNotEmpty() || customPlaylists.isNotEmpty() || spotifyPlaylists.isNotEmpty() || youtubeMusicPlaylists.isNotEmpty()
        LibraryCategory.SAVED -> savedTracks.isNotEmpty()
        LibraryCategory.LIKED -> likedTracks.isNotEmpty()
        else -> effectiveQueue.isNotEmpty()
    }
    if (!hasAnyItemsForCategory) {
        val emptyHeader = when (category) {
            LibraryCategory.SONGS -> "0 Tracks"
            LibraryCategory.ALBUMS -> "0 Albums"
            LibraryCategory.ARTISTS -> "0 Artists"
            LibraryCategory.PLAYLISTS -> "0 Playlists"
            LibraryCategory.SAVED -> "0 Saved"
            LibraryCategory.LIKED -> "0 Liked"
            LibraryCategory.FOLDERS -> "0 Folders"
        }
        return emptyHeader to emptyList()
    }

    val rawItems: List<LibraryBrowserItem> = when (category) {
        LibraryCategory.SONGS -> {
            effectiveQueue.filter(trackMatchesQuery).map { track ->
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
            val groupedAlbums = AlbumGrouping.groupByAlbum(effectiveQueue)
            groupedAlbums.mapNotNull { group ->
                val album = group.albumTitle
                val tracks = group.tracks
                if (cleanQuery.isNotEmpty() &&
                    !album.lowercase(Locale.US).contains(cleanQuery) &&
                    !group.displayArtist.lowercase(Locale.US).contains(cleanQuery) &&
                    tracks.none(trackMatchesQuery)
                ) {
                    return@mapNotNull null
                }
                val lead = tracks.first()
                LibraryBrowserItem(
                    id = "album_${group.key}",
                    title = album,
                    subtitle = group.displayArtist,
                    codecLabel = if (group.isCompilation) {
                        "VA · ${tracks.size} ${if (tracks.size == 1) "Track" else "Tracks"}"
                    } else {
                        "${tracks.size} ${if (tracks.size == 1) "Track" else "Tracks"}"
                    },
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
            val grouped = linkedMapOf<String, MutableList<LibraryTrack>>()
            for (track in effectiveQueue) {
                val artists = if (track.uri != null && track.videoId == null)
                    app.dazzit.player.core.ArtistSplitter.split(track.artist) else listOf(track.artist)
                for (artist in artists.ifEmpty { listOf("Unknown Artist") }) {
                    grouped.getOrPut(artist.ifBlank { "Unknown Artist" }) { mutableListOf() }.add(track)
                }
            }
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
            val trackById = (linkedTracks + spotifyPlaylists.flatMap { pl -> pl.tracks.map { it.toLibraryTrack() } } +
                youtubeMusicPlaylists.flatMap { it.tracks } + queue).associateBy { it.id }
            val editableIds = customPlaylists.mapTo(hashSetOf()) { it.id }
            // Saved playlists belong to the Library. Filter by sourceTag below, independently
            // of the Home feed, even when the current playback queue omits their tracks.
            val customItems = customPlaylists.mapNotNull { pl ->
                val plTracks = pl.trackIds.mapNotNull { trackById[it] }
                if (cleanQuery.isNotEmpty() &&
                    !pl.name.lowercase(Locale.US).contains(cleanQuery) &&
                    plTracks.none(trackMatchesQuery)
                ) {
                    return@mapNotNull null
                }
                val overrideCover = playlistCoverOverrides[pl.id]
                val lead = (plTracks.firstOrNull() ?: EmptyPlaylistPlaceholderTrack.copy(title = pl.name))
                    .let { if (!overrideCover.isNullOrBlank()) it.copy(coverUrl = overrideCover) else it }
                val sourceTag = when {
                    pl.id.startsWith("ytm_") -> app.dazzit.player.data.LibrarySourceFilter.YOUTUBE
                    pl.id.startsWith("sp_") || pl.id.startsWith("spotify_") -> app.dazzit.player.data.LibrarySourceFilter.SPOTIFY
                    else -> app.dazzit.player.data.LibrarySourceFilter.LOCAL
                }
                LibraryBrowserItem(
                    id = "custom_playlist_${pl.id}",
                    title = pl.name,
                    subtitle = "${plTracks.size} ${if (plTracks.size == 1) "Track" else "Tracks"}",
                    codecLabel = when (sourceTag) {
                        app.dazzit.player.data.LibrarySourceFilter.YOUTUBE -> "YOUTUBE"
                        app.dazzit.player.data.LibrarySourceFilter.SPOTIFY -> "SPOTIFY"
                        else -> if (plTracks.isEmpty()) "LOCAL" else if (plTracks.all { it.codec.isLossless() }) "LOSSLESS" else "LOCAL"
                    },
                    isHiRes = plTracks.isNotEmpty() && plTracks.all { it.codec.isLossless() },
                    durationLabel = formatDurationMs(plTracks.sumOf { it.durationMs }),
                    bitrateLabel = if (plTracks.isEmpty()) "Local" else lead.format.formatted(),
                    letter = pl.name.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: 'P',
                    primaryTrack = lead,
                    tracks = plTracks,
                    customPlaylistId = pl.id,
                    playlistCoverKey = pl.id,
                    sourceFilterTag = sourceTag,
                )
            }
            val smartBuckets = if (!includeLocal || effectiveQueue.isEmpty()) {
                emptyList()
            } else {
                val safeLimit = localRecentlyAddedLimit.coerceIn(10, 500)
                val recentlyAdded = effectiveQueue
                    .filter { !it.isReferenceTone }
                    .sortedByDescending { it.addedAtMs }
                    .take(safeLimit)
                buildList {
                    if (recentlyAdded.isNotEmpty()) add("Recently Added" to recentlyAdded)
                    add("Active Queue" to effectiveQueue)
                    val lossless = effectiveQueue.filter { it.codec.isLossless() }
                    if (lossless.isNotEmpty()) add("Lossless Master" to lossless)
                    val hiRes = effectiveQueue.filter { it.format.sampleRate >= 96_000 || it.format.bitDepth >= 24 }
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
                        sourceFilterTag = app.dazzit.player.data.LibrarySourceFilter.LOCAL,
                    )
                }
            }
            val ytmItems = if (!includeOnline) {
                emptyList()
            } else {
                youtubeMusicPlaylists.mapNotNull { ytPl ->
                    if ("ytm_${ytPl.id}" in editableIds) return@mapNotNull null
                    val plTracks = ytPl.tracks
                    if (cleanQuery.isNotEmpty() &&
                        !ytPl.name.lowercase(Locale.US).contains(cleanQuery) &&
                        plTracks.none(trackMatchesQuery)
                    ) {
                        return@mapNotNull null
                    }
                    val coverKey = "ytm_${ytPl.id}"
                    val overrideCover = playlistCoverOverrides[coverKey]
                    val lead = (plTracks.firstOrNull()
                        ?: EmptyPlaylistPlaceholderTrack.copy(title = ytPl.name, coverUrl = ytPl.coverUrl))
                        .let { if (!overrideCover.isNullOrBlank()) it.copy(coverUrl = overrideCover) else it }
                    LibraryBrowserItem(
                        id = "ytm_playlist_${ytPl.id}",
                        title = ytPl.name,
                        subtitle = "YouTube · ${plTracks.size} ${if (plTracks.size == 1) "Track" else "Tracks"}",
                        codecLabel = "YOUTUBE",
                        isHiRes = false,
                        durationLabel = formatDurationMs(plTracks.sumOf { it.durationMs }),
                        bitrateLabel = "Synced",
                        letter = ytPl.name.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: 'Y',
                        primaryTrack = lead,
                        tracks = plTracks,
                        playlistCoverKey = coverKey,
                        sourceFilterTag = app.dazzit.player.data.LibrarySourceFilter.YOUTUBE,
                    )
                }
            }
            val spotifyItems = if (!includeOnline) {
                emptyList()
            } else {
                spotifyPlaylists.mapNotNull { spPl ->
                    if ("spotify_${spPl.id}" in editableIds) return@mapNotNull null
                    val plTracks = spPl.tracks.map { it.toLibraryTrack() }
                    if (cleanQuery.isNotEmpty() &&
                        !spPl.name.lowercase(Locale.US).contains(cleanQuery) &&
                        plTracks.none(trackMatchesQuery)
                    ) {
                        return@mapNotNull null
                    }
                    val coverKey = "sp_${spPl.id}"
                    val overrideCover = playlistCoverOverrides[coverKey]
                    val lead = (plTracks.firstOrNull()
                        ?: EmptyPlaylistPlaceholderTrack.copy(title = spPl.name, coverUrl = spPl.coverUrl))
                        .let { if (!overrideCover.isNullOrBlank()) it.copy(coverUrl = overrideCover) else it }
                    val count = maxOf(spPl.totalTracks, plTracks.size)
                    LibraryBrowserItem(
                        id = "spotify_playlist_${spPl.id}",
                        title = spPl.name,
                        subtitle = "Spotify · $count ${if (count == 1) "Track" else "Tracks"}",
                        codecLabel = "SPOTIFY",
                        isHiRes = false,
                        durationLabel = formatDurationMs(plTracks.sumOf { it.durationMs }),
                        bitrateLabel = spPl.ownerName.ifBlank { "Synced" },
                        letter = spPl.name.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: 'S',
                        primaryTrack = lead,
                        tracks = plTracks,
                        playlistCoverKey = coverKey,
                        sourceFilterTag = app.dazzit.player.data.LibrarySourceFilter.SPOTIFY,
                    )
                }
            }
            val combinedPlaylists = customItems + ytmItems + spotifyItems + smartBuckets
            if (sourceFilter == app.dazzit.player.data.LibrarySourceFilter.ALL) {
                combinedPlaylists
            } else {
                combinedPlaylists.filter { it.sourceFilterTag == sourceFilter }
            }
        }

        LibraryCategory.SAVED -> {
            val cappedSaved = savedTracks.take(streamingRecentlyAddedLimit.coerceIn(10, 500))
            cappedSaved.filter(trackMatchesQuery).map { track ->
                val rateKhz = if (track.format.sampleRate % 1000 == 0) {
                    "${track.format.sampleRate / 1000}"
                } else {
                    String.format(Locale.US, "%.1f", track.format.sampleRate / 1000f)
                }
                LibraryBrowserItem(
                    id = "saved_${track.id}",
                    title = track.title,
                    subtitle = track.artist,
                    codecLabel = "${track.codec.name} ${track.format.bitDepth}/$rateKhz",
                    isHiRes = track.codec.isLossless(),
                    durationLabel = formatDurationMs(track.durationMs),
                    bitrateLabel = if (track.bitrateKbps > 0) "${track.bitrateKbps}kbps" else "OFFLINE",
                    letter = track.title.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#',
                    primaryTrack = track,
                    tracks = listOf(track),
                )
            }
        }

        LibraryCategory.LIKED -> {
            likedTracks
                .filter { track ->
                    val src = when {
                        track.id.startsWith("sp_") -> app.dazzit.player.data.LibrarySourceFilter.SPOTIFY
                        track.videoId != null -> app.dazzit.player.data.LibrarySourceFilter.YOUTUBE
                        else -> app.dazzit.player.data.LibrarySourceFilter.LOCAL
                    }
                    val modeOk = when (homeFeedMode) {
                        app.dazzit.player.data.HomeFeedMode.MIXED -> true
                        app.dazzit.player.data.HomeFeedMode.LOCAL -> src == app.dazzit.player.data.LibrarySourceFilter.LOCAL
                        app.dazzit.player.data.HomeFeedMode.ONLINE -> src != app.dazzit.player.data.LibrarySourceFilter.LOCAL
                    }
                    modeOk && (sourceFilter == app.dazzit.player.data.LibrarySourceFilter.ALL || src == sourceFilter)
                }
                .filter(trackMatchesQuery)
                .map { track ->
                    val src = when {
                        track.id.startsWith("sp_") -> app.dazzit.player.data.LibrarySourceFilter.SPOTIFY
                        track.videoId != null -> app.dazzit.player.data.LibrarySourceFilter.YOUTUBE
                        else -> app.dazzit.player.data.LibrarySourceFilter.LOCAL
                    }
                    val hiRes = track.codec.isLossless() &&
                        (track.format.sampleRate >= 48_000 || track.format.bitDepth >= 24)
                    val rateKhz = if (track.format.sampleRate % 1000 == 0) {
                        "${track.format.sampleRate / 1000}"
                    } else {
                        String.format(Locale.US, "%.1f", track.format.sampleRate / 1000f)
                    }
                    LibraryBrowserItem(
                        id = "liked_${track.id}",
                        title = track.title,
                        subtitle = track.artist,
                        codecLabel = "${track.codec.name} ${track.format.bitDepth}/$rateKhz",
                        isHiRes = hiRes,
                        durationLabel = formatDurationMs(track.durationMs),
                        bitrateLabel = when {
                            src == app.dazzit.player.data.LibrarySourceFilter.SPOTIFY -> "SPOTIFY"
                            src == app.dazzit.player.data.LibrarySourceFilter.YOUTUBE -> "YT MUSIC"
                            track.bitrateKbps > 0 -> "${track.bitrateKbps}kbps"
                            else -> "LIKED"
                        },
                        letter = track.title.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#',
                        primaryTrack = track,
                        tracks = listOf(track),
                        sourceFilterTag = src,
                    )
                }
        }

        LibraryCategory.FOLDERS -> {
            // Poweramp-style flat equal folder hierarchy: every nested folder with audio files
            // appears as its own equal entry displaying its real folder name, directory path,
            // song count, and total playback time.
            val grouped = queue.groupBy { track ->
                val uri = track.uri
                when {
                    track.isReferenceTone -> "Core Test Signals"
                    uri == null -> "Local Library"
                    else -> {
                        val decoded = runCatching { android.net.Uri.decode(uri.toString()) }.getOrDefault(uri.lastPathSegment.orEmpty())
                        val cleaned = decoded
                            .substringAfterLast("primary:", decoded)
                            .substringAfterLast("://", decoded)
                            .substringAfterLast(':', decoded)
                            .substringBeforeLast('/', "")
                            .replace('\\', '/')
                            .trim('/')
                        cleaned.ifBlank { uri.authority ?: "Device Storage" }
                    }
                }
            }
            grouped.entries.mapNotNull { (fullDir, tracks) ->
                val folderName = fullDir.substringAfterLast('/').ifBlank { fullDir }
                if (cleanQuery.isNotEmpty() &&
                    !folderName.lowercase(Locale.US).contains(cleanQuery) &&
                    !fullDir.lowercase(Locale.US).contains(cleanQuery) &&
                    tracks.none(trackMatchesQuery)
                ) {
                    return@mapNotNull null
                }
                val lead = tracks.first()
                val totalDur = formatDurationMs(tracks.sumOf { it.durationMs })
                LibraryBrowserItem(
                    id = "folder_$fullDir",
                    title = folderName,
                    subtitle = "$fullDir · ${tracks.size} ${if (tracks.size == 1) "song" else "songs"} · $totalDur",
                    codecLabel = lead.codec.name,
                    isHiRes = tracks.any { it.codec.isLossless() },
                    durationLabel = totalDur,
                    bitrateLabel = "${lead.format.bitDepth}-bit",
                    letter = folderName.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: 'F',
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
        LibraryCategory.SAVED -> "${rawItems.size} Saved"
        LibraryCategory.LIKED -> "${rawItems.size} Liked"
        LibraryCategory.FOLDERS -> "${rawItems.size} ${if (rawItems.size == 1) "Folder" else "Folders"}"
    }

    val baseOrdered = when (sortBy) {
        app.dazzit.player.data.LibrarySortBy.TITLE ->
            rawItems.sortedBy { it.title.lowercase(Locale.US) }
        app.dazzit.player.data.LibrarySortBy.ARTIST ->
            rawItems.sortedWith(
                compareBy<LibraryBrowserItem> { it.primaryTrack.artist.lowercase(Locale.US) }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.ALBUM ->
            rawItems.sortedWith(
                compareBy<LibraryBrowserItem> { it.primaryTrack.album.lowercase(Locale.US) }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.DATE_ADDED ->
            rawItems.sortedWith(
                compareByDescending<LibraryBrowserItem> { it.tracks.maxOfOrNull { t -> t.addedAtMs } ?: it.primaryTrack.addedAtMs }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.DURATION ->
            rawItems.sortedWith(
                compareBy<LibraryBrowserItem> { it.tracks.sumOf { t -> t.durationMs } }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.SAMPLE_RATE ->
            rawItems.sortedWith(
                compareByDescending<LibraryBrowserItem> { it.tracks.maxOfOrNull { t -> t.format.sampleRate } ?: it.primaryTrack.format.sampleRate }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.BITRATE ->
            rawItems.sortedWith(
                compareByDescending<LibraryBrowserItem> { it.tracks.maxOfOrNull { t -> t.bitrateKbps } ?: it.primaryTrack.bitrateKbps }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.CODEC ->
            rawItems.sortedWith(
                compareBy<LibraryBrowserItem> { it.primaryTrack.codec.name }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.TRACK_COUNT ->
            rawItems.sortedWith(
                compareByDescending<LibraryBrowserItem> { it.tracks.size }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
        app.dazzit.player.data.LibrarySortBy.PLAY_COUNT ->
            rawItems.sortedWith(
                compareByDescending<LibraryBrowserItem> { it.tracks.size }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
    }
    val ordered = if (sortDescending) baseOrdered.reversed() else baseOrdered
    return header to ordered
}

@Composable
fun MissingTrackArtwork(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "?",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Cache only the hardware limit across rows. Performance mode can change at runtime.
@Volatile private var cachedArtworkLimit: Int? = null

private fun deviceArtworkLimit(context: android.content.Context): Int =
    cachedArtworkLimit ?: app.dazzit.player.core.LowEndChipsetProfile.detect(context).let { profile ->
        val limit = if (profile.isWeakChipset) minOf(256, profile.recommendedArtworkMaxPx.takeIf { it > 0 } ?: 256) else 0
        cachedArtworkLimit = limit
        limit
    }

/** Number only repeated IDs. A re-sort or insertion elsewhere must not change a row's key. */
internal inline fun <T> stableItemKeys(items: List<T>, section: String, idOf: (T) -> String): List<String> {
    val counts = HashMap<String, Int>()
    return items.map { item ->
        val id = idOf(item)
        val occurrence = counts.merge(id, 1, Int::plus)
        if (occurrence == 1) "$section:$id" else "$section#$occurrence:$id"
    }
}

private enum class RemoteArtworkState { Loading, Loaded, Missing }

@Composable
fun StitchTrackArtwork(
    uri: Uri?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    maxDimPx: Int = 0,
    blurRadiusDp: androidx.compose.ui.unit.Dp = 0.dp,
    isUnavailable: Boolean = false,
    coverUrl: String = "",
) {
    if (isUnavailable) {
        MissingTrackArtwork(modifier = modifier)
        return
    }
    val context = LocalContext.current
    val deepPerf = LocalDeepPerformanceMode.current
    val artworkLimit = if (deepPerf) 256 else deviceArtworkLimit(context)
    val effectiveMaxDimPx = if (artworkLimit > 0 && (maxDimPx == 0 || maxDimPx > artworkLimit)) {
        artworkLimit
    } else {
        maxDimPx
    }
    val uriKey = uri?.toString()
    val artRevision by EmbeddedArtCache.revision.collectAsStateWithLifecycle()
    val artState = remember(uriKey, effectiveMaxDimPx, artRevision) {
        mutableStateOf(uri?.let { EmbeddedArtCache.getBestCached(it, effectiveMaxDimPx) })
    }
    var artMissing by remember(uriKey, effectiveMaxDimPx, artRevision) {
        mutableStateOf(uri == null || EmbeddedArtCache.isKnownMiss(uri))
    }
    LaunchedEffect(uriKey, effectiveMaxDimPx, artRevision) {
        if (uri != null) {
            // A preload may have completed after remember() but before this effect started.
            val image = EmbeddedArtCache.getCached(uri, effectiveMaxDimPx)
                ?: if (!EmbeddedArtCache.isKnownMiss(uri)) EmbeddedArtCache.load(context, uri, effectiveMaxDimPx) else null
            if (image != null) artState.value = image
            artMissing = image == null
        }
    }
    val resolvedBitmap = artState.value
    remember(context) { app.dazzit.player.core.AudioUiEnhancementPrefs.ensureLoaded(context) }
    val enhancementState by app.dazzit.player.core.AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    val useFit = enhancementState.fitArtworkNoCrop && blurRadiusDp == 0.dp
    val effectModifier = if (blurRadiusDp > 0.dp && android.os.Build.VERSION.SDK_INT >= 31) {
        modifier.then(Modifier.clipToBounds())
    } else {
        modifier
    }
    if (resolvedBitmap != null) {
        Image(
            bitmap = resolvedBitmap,
            contentDescription = contentDescription,
            contentScale = if (useFit) ContentScale.Fit else ContentScale.Crop,
            modifier = effectModifier,
        )
    } else if (coverUrl.isNotBlank()) {
        val upgradedUrl = remember(coverUrl) { app.dazzit.player.stream.upgradeYouTubeArtworkUrl(coverUrl) }
        var remoteState by remember(upgradedUrl) { mutableStateOf(RemoteArtworkState.Loading) }
        coil.compose.AsyncImage(
            model = upgradedUrl,
            contentDescription = contentDescription,
            contentScale = if (useFit) ContentScale.Fit else ContentScale.Crop,
            onLoading = { remoteState = RemoteArtworkState.Loading },
            onSuccess = { remoteState = RemoteArtworkState.Loaded },
            onError = { remoteState = RemoteArtworkState.Missing },
            modifier = effectModifier.artworkLoadingShimmer(
                loading = remoteState == RemoteArtworkState.Loading,
                artMissing = remoteState == RemoteArtworkState.Missing,
                showMissingNote = blurRadiusDp == 0.dp,
            ),
        )
    } else {
        Box(
            modifier = effectModifier.artworkLoadingShimmer(
                loading = !artMissing,
                artMissing = artMissing,
                showMissingNote = blurRadiusDp == 0.dp,
            ),
        )
    }
}

fun PlayerUiStyle.usesAnalogOverlayLayers(): Boolean = when (this) {
    PlayerUiStyle.CASSETTE,
    PlayerUiStyle.VINYL,
    PlayerUiStyle.CD_PLAYER,
    PlayerUiStyle.CD_TRAY,
    -> true
    PlayerUiStyle.DEFAULT,
    PlayerUiStyle.COVERFLOW,
    PlayerUiStyle.DAZU_OSU,
    PlayerUiStyle.DAZHU_GD,
    PlayerUiStyle.APPLE_MUSIC,
    PlayerUiStyle.SPECTRUM,
    -> false
}

/**
 * Returns true while the software keyboard (IME) is visible in either portrait or landscape.
 */
@Composable
fun rememberIsImeVisible(): Boolean {
    val density = LocalDensity.current
    return WindowInsets.ime.getBottom(density) > 0
}

/**
 * Applies clean OneUI-style bottom inset padding so a docked search bar sits directly flush
 * above the software keyboard when visible, or above the system navigation bar otherwise.
 */
@Composable
fun Modifier.oneUiImeSearchDockPadding(imeVisible: Boolean): Modifier =
    if (imeVisible) {
        this.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
    } else {
        this.navigationBarsPadding()
    }

@OptIn(ExperimentalSharedTransitionApi::class)
data class SharedPlayerTransitionContext(
    val sharedTransitionScope: SharedTransitionScope,
    val isExpanded: Boolean,
    val activeSourceTab: PrimaryNavTab?,
    val playerUiStyle: PlayerUiStyle = PlayerUiStyle.DEFAULT,
    val morphProgressProvider: () -> Float = { if (isExpanded) 1f else 0f },
    val transitionStyle: MiniplayerTransitionStyle = MiniplayerTransitionStyle.PAINT_DROPLET,
    val paintDropletState: PaintDropletTransitionState? = null,
    val onMiniplayerArtworkBoundsChanged: (Rect) -> Unit = {},
    val onPlayerArtworkBoundsChanged: (Rect) -> Unit = {},
)

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedPlayerTransition = compositionLocalOf<SharedPlayerTransitionContext?> { null }

/** True while the open player fully hides the screen behind it, so that screen can rest. */
val LocalPlayerCovers = androidx.compose.runtime.staticCompositionLocalOf<() -> Boolean> { { false } }

/** The live song position. Read it in the smallest piece that shows it: every reader updates on each tick. */
internal val LocalSongPosition = androidx.compose.runtime.staticCompositionLocalOf<State<Long>?> { null }

/**
 * How much of the song has played, in steps of one screen pixel, so a bar updates only when it would move.
 * [positionMs] is used where no live position is provided.
 */
@Composable
internal fun rememberPlayedFraction(positionMs: Long, durationMs: Long): State<Float> {
    val live = LocalSongPosition.current
    val given = rememberUpdatedState(positionMs)
    val duration = rememberUpdatedState(durationMs)
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val steps = with(LocalDensity.current) { screenWidth.toPx() }.coerceAtLeast(240f)
    return remember(live, steps) {
        derivedStateOf {
            val total = duration.value
            if (total <= 0L) {
                0f
            } else {
                val played = ((live?.value ?: given.value).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                (played * steps).toInt() / steps
            }
        }
    }
}

/** The mini player's progress. Kept apart so a tick updates these two bars and nothing else. */
@Composable
private fun BoxScope.MiniplayerSeekFill(played: State<Float>, scrub: State<Float?>, fillModifier: Modifier = Modifier) {
    val progress = scrub.value ?: played.value
    if (progress <= 0.002f) return
    Box(
        modifier = fillModifier
            .fillMaxHeight()
            .fillMaxWidth(progress)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
    )
    Box(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .height(2.dp)
            .fillMaxWidth(progress)
            .background(MaterialTheme.colorScheme.primary),
    )
}

/**
 * Computes the continuously interpolated corner radius (in pixels) for the shared artwork overlay
 * during Apple-style miniplayer <-> player morphing.
 *
 * Vinyl, CD Discman, and CD Tray continuously round from a 6dp miniplayer tile into a perfect circle;
 * Cassette, Cover Flow, and Default morph cleanly into their respective container corner profiles.
 */
fun computeMorphCornerRadiusPx(
    playerUiStyle: PlayerUiStyle,
    progress: Float,
    boundsWidthPx: Float,
    boundsHeightPx: Float,
    startRadiusPx: Float,
    densityPx: Float,
): Float {
    val p = progress.coerceIn(0f, 1f)
    // Smoothstep curve rounds corners early during the launch impulse so artwork never lingers square.
    val t = p * p * (3f - 2f * p)
    val minDim = minOf(boundsWidthPx, boundsHeightPx).coerceAtLeast(0f)
    val targetRadiusPx = when (playerUiStyle) {
        PlayerUiStyle.VINYL,
        PlayerUiStyle.CD_PLAYER,
        PlayerUiStyle.CD_TRAY,
        -> minDim * 0.5f
        PlayerUiStyle.CASSETTE -> 8f * densityPx
        PlayerUiStyle.COVERFLOW -> 14f * densityPx
        PlayerUiStyle.DAZU_OSU, PlayerUiStyle.DAZHU_GD -> 22f * densityPx
        PlayerUiStyle.DEFAULT, PlayerUiStyle.APPLE_MUSIC, PlayerUiStyle.SPECTRUM -> 0f
    }
    return (startRadiusPx + (targetRadiusPx - startRadiusPx) * t).coerceIn(0f, minDim * 0.5f)
}

@OptIn(ExperimentalSharedTransitionApi::class)
class MorphingArtworkOverlayClip(
    private val playerUiStyle: PlayerUiStyle,
    private val startRadiusDp: Float = 6f,
    private val progressProvider: () -> Float,
) : SharedTransitionScope.OverlayClip {
    private val clipPath = Path()

    override fun getClipPath(
        state: SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        val radiusPx = computeMorphCornerRadiusPx(
            playerUiStyle = playerUiStyle,
            progress = progressProvider(),
            boundsWidthPx = bounds.width,
            boundsHeightPx = bounds.height,
            startRadiusPx = with(density) { startRadiusDp.dp.toPx() },
            densityPx = density.density,
        )
        clipPath.reset()
        clipPath.addRoundRect(
            RoundRect(
                rect = bounds,
                cornerRadius = CornerRadius(radiusPx, radiusPx),
            ),
        )
        return clipPath
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun rememberPlayerArtworkSharedModifier(
    sharedCtx: SharedPlayerTransitionContext?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    enabled: Boolean = true,
    startRadiusDp: Float = 6f,
): Modifier {
    if (!enabled || sharedCtx == null || animatedVisibilityScope == null) return Modifier
    // In Paint Droplet Morph mode across all 6 Player UIs (Default, Cover Flow, and analog decks),
    // never hoist track artwork into the shared-transition overlay; the elevated droplet + splash reveal handles it.
    if (sharedCtx.transitionStyle == MiniplayerTransitionStyle.PAINT_DROPLET) {
        return Modifier
    }
    val motion = LocalDazzitMotion.current
    val overlayClip = remember(sharedCtx.playerUiStyle, startRadiusDp, sharedCtx.morphProgressProvider) {
        MorphingArtworkOverlayClip(
            playerUiStyle = sharedCtx.playerUiStyle,
            startRadiusDp = startRadiusDp,
            progressProvider = sharedCtx.morphProgressProvider,
        )
    }
    val boundsSpec = remember(motion.enabled, motion.clampedSpeed) {
        if (!motion.enabled) {
            tween<Rect>(1)
        } else {
            val speed = motion.clampedSpeed
            spring(
                dampingRatio = 0.88f,
                stiffness = (420f * speed * speed).coerceIn(220f, 1800f),
                visibilityThreshold = Rect.VisibilityThreshold,
            )
        }
    }
    return with(sharedCtx.sharedTransitionScope) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState(key = "player_artwork"),
            animatedVisibilityScope = animatedVisibilityScope,
            enter = fadeIn(motion.microSpringSpec()),
            exit = fadeOut(motion.microSpringSpec()),
            boundsTransform = { _, _ -> boundsSpec },
            resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
            ),
            clipInOverlayDuringTransition = overlayClip,
            // Kept at zIndex 1f so hardware overlays hoisted at zIndex 4f stay strictly above artwork.
            zIndexInOverlay = 1f,
        )
    }
}

/**
 * Pure predicate deciding when Refined Z-Index Morph foreground hardware layers should hoist
 * into the root shared-transition overlay.
 *
 * Hoisting is ONLY permitted during active expansion (`isExpanded && isTransitionActive`).
 * On collapse (`!isExpanded`), returning false keeps hardware overlays strictly inside the
 * clipping player container so no transparent outlines drift toward the bottom-right corner.
 */
fun shouldHoistPlayerOverlayZ(
    transitionStyle: MiniplayerTransitionStyle,
    isExpanded: Boolean,
    isTransitionActive: Boolean,
): Boolean = transitionStyle == MiniplayerTransitionStyle.REFINED_Z_INDEX &&
    isExpanded &&
    isTransitionActive

/**
 * In Refined Z-Index Morph mode, elevates foreground hardware overlays (CD clamping ring,
 * smoked lid/glass, Vinyl spindle & tonearm, Cassette window/reels) above the morphing
 * shared `player_artwork` (zIndex 1f) while expanding so artwork glides behind deck layers,
 * and drops back into the clipped container immediately on collapse so zero ghost outlines remain.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun rememberPlayerOverlayZModifier(
    sharedCtx: SharedPlayerTransitionContext?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    zIndex: Float = 4f,
): Modifier {
    if (sharedCtx == null || animatedVisibilityScope == null) return Modifier
    if (sharedCtx.transitionStyle != MiniplayerTransitionStyle.REFINED_Z_INDEX) return Modifier
    if (!sharedCtx.isExpanded) return Modifier
    return with(sharedCtx.sharedTransitionScope) {
        Modifier.renderInSharedTransitionScopeOverlay(
            renderInOverlay = {
                shouldHoistPlayerOverlayZ(
                    transitionStyle = sharedCtx.transitionStyle,
                    isExpanded = sharedCtx.isExpanded,
                    isTransitionActive = isTransitionActive,
                )
            },
            zIndexInOverlay = zIndex,
        )
    }
}

/**
 * Concentric corner radius for artwork nested inside a pill or rounded container:
 * `outerRadius = innerRadius + padding`, clamped to a full circle at half the artwork size.
 */
internal fun concentricArtworkRadius(
    containerHeight: Dp,
    padding: Dp,
    artworkSize: Dp,
): Dp {
    val innerRadius = (containerHeight.value / 2f - padding.value).coerceAtLeast(0f)
    return innerRadius.coerceAtMost(artworkSize.value / 2f).dp
}

/** Translucent tinted fill for mini-player transport buttons across both shells. */
internal fun transportPlayButtonColor(primary: Color, isDark: Boolean): Color =
    primary.copy(alpha = if (isDark) 0.24f else 0.18f)

/** Keep the transport glyph readable against the translucent tinted button. */
internal fun resolveTransportPlayTint(primary: Color, container: Color): Color {
    fun contrast(a: Color, b: Color): Float {
        val high = maxOf(a.luminance(), b.luminance())
        val low = minOf(a.luminance(), b.luminance())
        return (high + 0.05f) / (low + 0.05f)
    }
    return when {
        contrast(primary, container) >= 4.5f -> primary
        contrast(Color.White, container) >= contrast(Color.Black, container) -> Color.White
        else -> Color.Black
    }
}

/** Battery percentage as a 0..1 fraction clipped at the battery reading. */
internal fun batteryFillFraction(percent: Int): Float =
    percent.coerceIn(0, 100) / 100f

/** Shared visibility policy for the optional nav battery light across both shells. */
internal fun shouldShowNavBattery(
    batteryBarEnabled: Boolean,
    hideStatusBar: Boolean,
    isScreenPinned: Boolean,
    statusBarHiddenByInsets: Boolean,
): Boolean = batteryBarEnabled &&
    (hideStatusBar || isScreenPinned || statusBarHiddenByInsets)

@Composable
internal fun rememberNavBatteryState(
    batteryBarEnabled: Boolean,
    hideStatusBar: Boolean,
): Pair<BatteryAndPinState, Boolean> {
    val batteryState = rememberBatteryAndPinState()
    val density = LocalDensity.current
    val statusBarHiddenByInsets = WindowInsets.statusBars.getTop(density) == 0
    val show = shouldShowNavBattery(
        batteryBarEnabled = batteryBarEnabled,
        hideStatusBar = hideStatusBar,
        isScreenPinned = batteryState.isScreenPinned,
        statusBarHiddenByInsets = statusBarHiddenByInsets,
    )
    return batteryState to show
}

/**
 * Subtle tier-colored battery light that fades rightward and stops exactly at [percent].
 * Rendered behind nav controls so glyphs stay legible.
 */
@Composable
internal fun NavBatteryFadeLight(
    percent: Int,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val batteryColor by animateColorAsState(
        targetValue = resolveBatteryTierColor(percent, isDark = isDarkSurface),
        animationSpec = motion.tweenSpec(300),
        label = "navBatteryTierColor",
    )
    val batteryFraction by animateFloatAsState(
        targetValue = batteryFillFraction(percent),
        animationSpec = motion.tweenSpec(320),
        label = "navBatteryFillFraction",
    )
    Canvas(modifier = modifier) {
        val fillWidth = size.width * batteryFraction.coerceIn(0f, batteryFillFraction(percent))
        if (fillWidth <= 0f) return@Canvas
        val washAlpha = if (isDarkSurface) 0.14f else 0.10f
        val edgeAlpha = if (isDarkSurface) 0.24f else 0.28f
        val stripHeight = 1.5.dp.toPx().coerceAtMost(size.height)
        clipRect(right = fillWidth) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to batteryColor.copy(alpha = washAlpha),
                    0.58f to batteryColor.copy(alpha = washAlpha * 0.45f),
                    1f to batteryColor.copy(alpha = 0f),
                    startX = 0f,
                    endX = fillWidth,
                ),
                size = Size(fillWidth, size.height),
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to batteryColor.copy(alpha = edgeAlpha),
                    1f to batteryColor.copy(alpha = 0f),
                    startX = 0f,
                    endX = fillWidth,
                ),
                topLeft = Offset(0f, size.height - stripHeight),
                size = Size(fillWidth, stripHeight),
            )
        }
    }
}

internal data class CornerDockMargins(val end: Dp, val bottom: Dp)

// Mirror the portrait player's outer padding and the 4 dp inside PlayerTransportBar.
internal fun computePortraitPlaySwipeCornerMargins(
    isTinyScreen: Boolean,
    isShortWindow: Boolean,
    swipeEdgeDp: Float = 0f,
    swipeBottomDp: Float = 0f,
): CornerDockMargins = CornerDockMargins(
    end = (if (isTinyScreen) 10.dp else 20.dp) + 4.dp + swipeEdgeDp.dp,
    bottom = (if (isTinyScreen || isShortWindow) 8.dp else 20.dp) + 4.dp + swipeBottomDp.dp,
)

@Composable
internal fun rememberPortraitPlaySwipeCornerMargins(): CornerDockMargins {
    val adaptive = LocalDazzitAdaptive.current
    val prefs = rememberPlayerControlLayoutPrefs()
    return remember(adaptive.isTinyScreen, adaptive.isShortWindow, prefs.swipeEdgeDp, prefs.swipeBottomDp) {
        computePortraitPlaySwipeCornerMargins(
            isTinyScreen = adaptive.isTinyScreen,
            isShortWindow = adaptive.isShortWindow,
            swipeEdgeDp = prefs.swipeEdgeDp.toFloat(),
            swipeBottomDp = prefs.swipeBottomDp.toFloat(),
        )
    }
}

internal fun Modifier.miniplayerFrame(landscape: Boolean): Modifier =
    if (landscape) {
        fillMaxWidth()
            .wrapContentWidth(Alignment.End)
            .widthIn(min = HigSpacing.minTouch * 2 + HigSpacing.x3, max = 260.dp)
    } else this

/**
 * Shared Stitch miniplayer card rendered identically on Home, Library, and Settings.
 * Tap body -> open Now Playing; swipe horizontal -> next / previous; shuffle + play/pause on right.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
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
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    onSeekTo: (Long) -> Unit = {},
    ownerTab: PrimaryNavTab? = null,
    shareTransitionEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val adaptive = LocalDazzitAdaptive.current
    if (LocalAppUiShell.current == AppUiShell.OBBY) {
        ObbyFloatingMiniplayer(
            track = track,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            onOpenNowPlaying = onOpenNowPlaying,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onTogglePlayPause = onTogglePlayPause,
            onDismissMiniplayer = onDismissMiniplayer,
            coverUrl = track?.coverUrl.orEmpty(),
            isUnavailable = track != null && app.dazzit.player.core.UnavailableTracksStore.isUnavailable(track.id, track.videoId),
            modifier = modifier,
        )
        return
    }
    val motion = LocalDazzitMotion.current
    val haptic = LocalHapticFeedback.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val isShort = adaptive.isShortWindow
    val isMini = isShort || adaptive.isLandscape || adaptive.miniplayerMinHeight < 58.dp
    val contentPadding = if (isShort) 4.dp else if (isMini) 6.dp else 8.dp
    val actionWidth = if (isShort) HigSpacing.minTouch else if (isMini) 48.dp else 56.dp
    val artSize = if (isShort) 36.dp else if (isMini) 38.dp else 48.dp
    val playDiameter = if (isShort) 36.dp else if (isMini) 38.dp else 44.dp
    val isPixelShell = LocalAppUiShell.current == AppUiShell.PIXEL && !liquidSurfaceActive()
    val pillHeight = maxOf(adaptive.miniplayerMinHeight, artSize + contentPadding * 2f)
    val artworkCorner = if (isPixelShell) 6.dp else concentricArtworkRadius(pillHeight, contentPadding, artSize)
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f
    val playCircleBg = transportPlayButtonColor(primaryColor, isDarkSurface)
    val playIconTint = remember(primaryColor, playCircleBg, surfaceColor) {
        resolveTransportPlayTint(primaryColor, playCircleBg.compositeOver(surfaceColor))
    }
    val latestOpen by rememberUpdatedState(onOpenNowPlaying)
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestShuffle by rememberUpdatedState(onShufflePlay)
    val latestToggle by rememberUpdatedState(onTogglePlayPause)
    val latestDismiss by rememberUpdatedState(onDismissMiniplayer)
    val latestDurationMs by rememberUpdatedState(durationMs.takeIf { it > 0L } ?: (track?.durationMs ?: 0L))
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val canShareMorph = shareTransitionEnabled && sharedCtx != null && (ownerTab == null || sharedCtx.activeSourceTab == ownerTab)

    val played = rememberPlayedFraction(positionMs, if (durationMs > 0L) durationMs else (track?.durationMs ?: 0L))
    val scrubProgressState = remember { mutableStateOf<Float?>(null) }

    @Composable
    fun MiniplayerCardBody(animatedVisibilityScope: AnimatedVisibilityScope?) {
        val cardShape = if (isPixelShell) RoundedCornerShape(2.dp) else CircleShape
        val containerBoundsSpec = remember(motion.enabled, motion.clampedSpeed) {
            if (!motion.enabled) {
                tween<Rect>(1)
            } else {
                val speed = motion.clampedSpeed
                spring(
                    dampingRatio = 0.88f,
                    stiffness = (420f * speed * speed).coerceIn(220f, 1800f),
                    visibilityThreshold = Rect.VisibilityThreshold,
                )
            }
        }
        val containerSharedMod = if (canShareMorph && animatedVisibilityScope != null && sharedCtx.transitionStyle != MiniplayerTransitionStyle.PAINT_DROPLET) {
            with(sharedCtx.sharedTransitionScope) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "player_container"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    enter = fadeIn(motion.microSpringSpec()),
                    exit = fadeOut(motion.microSpringSpec()),
                    boundsTransform = { _, _ -> containerBoundsSpec },
                    clipInOverlayDuringTransition = OverlayClip(cardShape),
                )
            }
        } else {
            Modifier
        }
        val artworkSharedMod = rememberPlayerArtworkSharedModifier(
            sharedCtx = sharedCtx,
            animatedVisibilityScope = animatedVisibilityScope,
            enabled = canShareMorph,
            startRadiusDp = artworkCorner.value,
        )

        NavigationGlass(
            modifier = modifier.miniplayerFrame(adaptive.isLandscape)
                .then(containerSharedMod)
                .fillMaxWidth()
                .testTag("miniplayer_card"),
            shape = cardShape,
            style = LiquidGlassStyle.MiniPlayer,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = pillHeight).height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Full miniplayer body left of Shuffle acts as a live scrubbable seekbar while keeping exact size.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics {
                            onClick(label = "Open player") {
                                latestOpen()
                                true
                            }
                            customActions = listOf(
                                CustomAccessibilityAction("Open player") { latestOpen(); true },
                                CustomAccessibilityAction("Next track") { latestNext(); true },
                                CustomAccessibilityAction("Previous track") { latestPrev(); true },
                                CustomAccessibilityAction("Dismiss mini player") { latestDismiss(); true },
                            )
                        }
                        .dapButton { latestOpen() }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { latestOpen() })
                        }
                        .pointerInput(Unit) {
                            val tracker = VelocityTracker()
                            var dragX = 0f
                            var dragY = 0f
                            var scrubbing = false
                            val slopPx = 10.dp.toPx()
                            detectDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    dragX = 0f
                                    dragY = 0f
                                    scrubbing = false
                                },
                                onDragCancel = {
                                    dragX = 0f
                                    dragY = 0f
                                    scrubbing = false
                                    scrubProgressState.value = null
                                },
                                onDrag = { change, drag ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    dragX += drag.x
                                    dragY += drag.y
                                    val dur = latestDurationMs
                                    if (dur > 0L && size.width > 0 && (scrubbing || (abs(dragX) > slopPx && abs(dragX) >= abs(dragY)))) {
                                        scrubbing = true
                                        val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        scrubProgressState.value = ratio
                                        latestOnSeekTo((ratio * dur).toLong())
                                    }
                                },
                                onDragEnd = {
                                    val vy = tracker.calculateVelocity().y
                                    if (!scrubbing && abs(dragY) > abs(dragX) && (dragY < -36f || vy < -700f)) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestDismiss()
                                    }
                                    scrubbing = false
                                    scrubProgressState.value = null
                                    dragX = 0f
                                    dragY = 0f
                                },
                            )
                        }
                        .testTag("miniplayer_body"),
                ) {
                    // Subtle full-body seekbar progress fill behind track metadata
                    MiniplayerSeekFill(played, scrubProgressState, Modifier.testTag("miniplayer_seek_fill"))

                    AnimatedContent(
                        targetState = track,
                        transitionSpec = {
                            if (!motion.enabled) {
                                fadeIn(motion.microSpringSpec()) togetherWith fadeOut(motion.microSpringSpec())
                            } else {
                                (fadeIn(motion.microSpringSpec()) + scaleIn(motion.microSpringSpec(), initialScale = 0.98f)) togetherWith
                                    fadeOut(motion.microSpringSpec())
                            }
                        },
                        label = "miniplayerTrack",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                    ) { currentTrack ->
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isMini) 8.dp else 12.dp),
                        ) {
                            StitchTrackArtwork(
                                uri = currentTrack?.uri,
                                contentDescription = currentTrack?.let { "${it.title} artwork" } ?: "Track artwork",
                                maxDimPx = if (isMini) 128 else 192,
                                coverUrl = currentTrack?.coverUrl.orEmpty(),
                                isUnavailable = currentTrack != null && app.dazzit.player.core.UnavailableTracksStore.isUnavailable(currentTrack.id, currentTrack.videoId),
                                modifier = Modifier
                                    .size(artSize)
                                    .onGloballyPositioned { coords ->
                                        if (canShareMorph && coords.size.width > 0 && coords.size.height > 0) {
                                            sharedCtx?.onMiniplayerArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                                        }
                                    }
                                    .then(artworkSharedMod)
                                    .clip(RoundedCornerShape(artworkCorner))
                                    .clickable(onClick = { latestOpen() })
                                    .testTag("miniplayer_artwork"),
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(if (isShort) 0.dp else if (isMini) 2.dp else 4.dp),
                            ) {
                                Text(
                                    text = currentTrack?.title ?: "No Track",
                                    style = MaterialTheme.typography.labelLarge.copy(shadow = GlassTextShadow),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = currentTrack?.artist ?: "Select Track",
                                    style = MonoSmStyle.copy(shadow = GlassTextShadow),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Shuffle button (tap = shuffle, swipe left = prev, swipe right = next)
                if (!adaptive.isLandscape) Box(
                    modifier = Modifier
                        .width(actionWidth)
                        .fillMaxHeight()
                        .applePressScale(0.92f)
                        .dapButton { latestShuffle() }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { latestShuffle() })
                        }
                        .pointerInput(Unit) {
                            val tracker = VelocityTracker()
                            var dragX = 0f
                            detectDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    dragX = 0f
                                },
                                onDragCancel = { dragX = 0f },
                                onDrag = { change, drag ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    dragX += drag.x
                                },
                                onDragEnd = {
                                    val vx = tracker.calculateVelocity().x
                                    when {
                                        dragX < -24f || vx < -500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestPrev()
                                        }
                                        dragX > 24f || vx > 500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestNext()
                                        }
                                    }
                                    dragX = 0f
                                },
                            )
                        }
                        .testTag("miniplayer_shuffle_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shuffle,
                        contentDescription = "Shuffle all tracks (swipe left or right to skip)",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(22.dp)
                            .glassIconShadow(),
                    )
                }

                // Circular translucent play / pause transport (tap = play/pause, swipe left = prev, swipe right = next)
                Box(
                    modifier = Modifier
                        .width(actionWidth)
                        .fillMaxHeight()
                        .applePressScale(0.92f)
                        .dapButton { latestToggle() }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { latestToggle() })
                        }
                        .pointerInput(Unit) {
                            val tracker = VelocityTracker()
                            var dragX = 0f
                            detectDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    dragX = 0f
                                },
                                onDragCancel = { dragX = 0f },
                                onDrag = { change, drag ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    dragX += drag.x
                                },
                                onDragEnd = {
                                    val vx = tracker.calculateVelocity().x
                                    when {
                                        dragX < -24f || vx < -500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestPrev()
                                        }
                                        dragX > 24f || vx > 500f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestNext()
                                        }
                                    }
                                    dragX = 0f
                                },
                            )
                        }
                        .testTag("miniplayer_play_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(playDiameter)
                            .clip(CircleShape)
                            .background(playCircleBg)
                            .border(1.dp, GlassRim, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = isPlaying,
                            transitionSpec = {
                                if (!motion.enabled) {
                                    fadeIn(motion.microSpringSpec()) togetherWith fadeOut(motion.microSpringSpec())
                                } else {
                                    (scaleIn(motion.microSpringSpec(), initialScale = 0.72f) + fadeIn(motion.microSpringSpec())) togetherWith
                                        (scaleOut(motion.microSpringSpec(), targetScale = 0.72f) + fadeOut(motion.microSpringSpec()))
                                }
                            },
                            label = "miniplayerPlayIcon",
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playing) "Pause playback (swipe left or right to skip)" else "Resume playback (swipe left or right to skip)",
                                tint = playIconTint,
                                modifier = Modifier
                                    .size(if (isMini) 20.dp else 22.dp)
                                    .glassIconShadow(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (canShareMorph) {
        AnimatedVisibility(
            visible = !sharedCtx.isExpanded,
            enter = fadeIn(motion.microSpringSpec()),
            exit = fadeOut(motion.microSpringSpec()),
        ) {
            MiniplayerCardBody(animatedVisibilityScope = this)
        }
    } else {
        MiniplayerCardBody(animatedVisibilityScope = null)
    }
}

@Stable
class ScrollChromeCollapseState(
    initialCollapsed: Boolean = false,
) {
    var isCollapsed by mutableStateOf(initialCollapsed)
        private set

    var manualModeEnabled by mutableStateOf(false)
        private set

    private var scrollUpAccumPx = 0f
    private var scrollDownAccumPx = 0f

    fun setManualMode(enabled: Boolean) {
        manualModeEnabled = enabled
        scrollUpAccumPx = 0f
        scrollDownAccumPx = 0f
    }

    fun onScrollDeltaY(deltaY: Float) {
        if (manualModeEnabled) return
        if (deltaY < -0.5f) {
            // Content actually scrolled forward -> collapse miniplayer smoothly into nav bar
            scrollDownAccumPx = 0f
            scrollUpAccumPx += -deltaY
            if (scrollUpAccumPx >= 28f && !isCollapsed) {
                isCollapsed = true
            }
        } else if (deltaY > 0.5f) {
            // Content actually scrolled back -> smoothly restore miniplayer
            scrollUpAccumPx = 0f
            scrollDownAccumPx += deltaY
            if (scrollDownAccumPx >= 20f && isCollapsed) {
                isCollapsed = false
            }
        }
    }

    fun expand() {
        scrollUpAccumPx = 0f
        scrollDownAccumPx = 0f
        isCollapsed = false
    }

    fun collapse() {
        scrollUpAccumPx = 0f
        scrollDownAccumPx = 0f
        isCollapsed = true
    }

    fun toggle() {
        scrollUpAccumPx = 0f
        scrollDownAccumPx = 0f
        isCollapsed = !isCollapsed
    }

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            // React strictly to actual consumed vertical scroll so non-scrollable lists
            // and pinned top/bottom boundaries never trigger phantom raise/lower motion.
            if (!manualModeEnabled && source == NestedScrollSource.UserInput && abs(consumed.y) > 0.5f) {
                onScrollDeltaY(consumed.y)
            }
            return Offset.Zero
        }
    }

    companion object {
        val Saver: Saver<ScrollChromeCollapseState, Boolean> = Saver(
            save = { it.isCollapsed },
            restore = { ScrollChromeCollapseState(it) },
        )
    }
}

internal val LocalDockCollapse = androidx.compose.runtime.staticCompositionLocalOf<ScrollChromeCollapseState?> { null }

@Composable
fun rememberScrollChromeCollapseState(): ScrollChromeCollapseState {
    val state = LocalDockCollapse.current ?:
        rememberSaveable(saver = ScrollChromeCollapseState.Saver) { ScrollChromeCollapseState() }
    if (app.dazzit.player.dap.usingDapKeys()) {
        androidx.compose.runtime.LaunchedEffect(state) { state.expand() }
    }
    return state
}

/**
 * Retained for call-site compatibility. Scroll collapsing now relies exclusively on
 * [ScrollChromeCollapseState.nestedScrollConnection]'s `onPostScroll` consumed delta
 * so dragging when there is nothing left to scroll never moves the miniplayer.
 */
fun Modifier.observeVerticalScrollForChrome(state: ScrollChromeCollapseState): Modifier = this

/** Shared rounded top shape for the bottom dock deck across Home, Library, and Settings. */
@Composable
fun stitchDockDeckShape(): androidx.compose.ui.graphics.Shape =
    if (LocalAppUiShell.current == AppUiShell.PIXEL) {
        RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    }

/** Keep the page inset stable while the dock changes height on every spring frame. */
@Composable
internal fun rememberDockPageHeight(
    measuredHeight: IntState,
    fraction: State<Float>,
): State<Int> = produceState(0, measuredHeight, fraction) {
    snapshotFlow {
        val progress = fraction.value
        if (progress == 0f || progress == 1f) measuredHeight.intValue else null
    }.collect { height -> if (height != null) value = height }
}

/** Called from Modifier.offset so only placement follows the moving miniplayer. */
internal fun Density.stitchActionPillOffset(
    lowerHeight: Int,
    slotHeight: Int,
    pillHeight: Int,
    footerSpacing: Dp,
    compact: Boolean,
    short: Boolean,
    fraction: Float,
): IntOffset {
    val progress = fraction.coerceIn(0f, 1f)
    val collapsed = lowerHeight + (stitchDockTopPadding(compact, progress, short) + 10.dp).toPx()
    val footer = footerSpacing.toPx()
    val expanded = if (slotHeight > 0 && pillHeight > 0) {
        lowerHeight + footer + (slotHeight - footer - pillHeight).coerceAtLeast(0f) / 2f
    } else {
        collapsed
    }
    return IntOffset(0, -androidx.compose.ui.util.lerp(expanded, collapsed, progress).roundToInt())
}

/** Shared top padding for the bottom dock deck across Home, Library, and Settings. */
fun stitchDockTopPadding(
    isCompactVertical: Boolean,
    collapseFraction: Float,
    isShortWindow: Boolean = false,
): androidx.compose.ui.unit.Dp =
    when {
        isShortWindow -> 2.dp
        isCompactVertical -> 4.dp
        else -> androidx.compose.ui.unit.lerp(6.dp, 3.dp, collapseFraction.coerceIn(0f, 1f))
    }

/** Shared minimum height for the thumb-zone band (Home search bar / Library & Settings category tabs). */
fun stitchDockThumbBandHeight(
    isCompactVertical: Boolean,
    isShortWindow: Boolean = false,
): androidx.compose.ui.unit.Dp =
    when {
        isShortWindow -> HigSpacing.minTouch
        isCompactVertical -> 48.dp
        else -> 56.dp
    }

/** Keep the field laid out at full width while the visible glass grows from the search button. */
@Composable
internal fun AnimatedVisibilityScope.searchReveal(): Modifier {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return Modifier
    val progress = transition.animateFloat(
        transitionSpec = { motion.smoothSpringSpec() },
        label = "searchReveal",
    ) { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
    return Modifier.graphicsLayer {
        val fraction = progress.value.coerceIn(0f, 1f)
        clip = true
        shape = object : androidx.compose.ui.graphics.Shape {
            override fun createOutline(
                size: androidx.compose.ui.geometry.Size,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                density: androidx.compose.ui.unit.Density,
            ): androidx.compose.ui.graphics.Outline {
                val radius = size.height / 2
                val width = size.height + (size.width - size.height) * fraction
                val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - width else 0f
                return androidx.compose.ui.graphics.Outline.Rounded(androidx.compose.ui.geometry.RoundRect(
                    left, 0f, left + width, size.height, androidx.compose.ui.geometry.CornerRadius(radius),
                ))
            }
        }
    }
}

/** Only the scrolling sibling is a source. A bar must never sample itself or another bar. */
@Composable
internal fun rememberDockBackdrop(): dev.chrisbanes.haze.HazeState? {
    val policy = app.dazzit.player.ui.hig.rememberHigSurfacePolicy()
    return if (policy.skipBlur) null else remember { dev.chrisbanes.haze.HazeState() }
}

@Composable
internal fun dockUnderlapsPage(): Boolean {
    val finish = app.dazzit.player.ui.hig.LocalSurfaceFinish.current
    return !app.dazzit.player.ui.hig.rememberHigSurfacePolicy().solidSurface &&
        (finish.usesBlur || finish == app.dazzit.player.data.SurfaceFinish.TRANSLUCENT)
}

@Composable
internal fun StitchDockDeck(
    backdrop: dev.chrisbanes.haze.HazeState?,
    modifier: Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(app.dazzit.player.ui.hig.LocalHigHazeState provides backdrop) {
        Box(modifier = modifier, content = content)
    }
}

/** Only Daxx morphs the miniplayer into the primary nav bar; Obby/Pixel keep the expanded miniplayer visible. */
val AppUiShell.supportsCollapsedNavMiniplayer: Boolean
    get() = this == AppUiShell.XROSS_MEDIA_BAR

/**
 * Floating corner toggle button that raises or lowers the miniplayer manually across pages.
 * Reserves a minimum 48.dp touch target for accessibility.
 */
@Composable
fun MiniplayerManualToggleButton(
    isCollapsed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationGlass(
        contentAlignment = Alignment.Center,
        shape = CircleShape,
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .size(48.dp)
            .applePressScale(0.94f)
            .clickable(role = Role.Button, onClick = onToggle)
            .testTag("miniplayer_manual_toggle_btn"),
    ) {
        Icon(
            imageVector = if (isCollapsed) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
            contentDescription = if (isCollapsed) "Raise miniplayer" else "Lower miniplayer",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp).glassIconShadow(),
        )
    }
}

/**
 * Wraps the floating miniplayer card so that as [collapseFraction] springs from 0 -> 1,
 * its layout height smoothly contracts to 0 while gliding down into the navigation bar,
 * pulling any dock above it (search bar / action pill) smoothly along the Y axis into the vacated space.
 */
@Composable
fun StitchCollapsibleMiniplayerSlot(
    collapseFraction: Float,
    bottomGap: androidx.compose.ui.unit.Dp = 0.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    StitchCollapsibleMiniplayerSlot(rememberUpdatedState(collapseFraction), bottomGap, modifier, content)
}

@Composable
internal fun StitchCollapsibleMiniplayerSlot(
    collapseFraction: State<Float>,
    bottomGap: Dp = 0.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val clamped = collapseFraction.value.coerceIn(0f, 1f)
                val placeable = measurable.measure(constraints)
                val collapsedH = (placeable.height * (1f - clamped)).roundToInt().coerceAtLeast(0)
                layout(placeable.width, collapsedH) {
                    if (collapsedH > 0) {
                        placeable.placeRelativeWithLayer(
                            x = 0,
                            y = (placeable.height * 0.42f * clamped).roundToInt(),
                        ) {
                            alpha = (1f - clamped * 1.45f).coerceIn(0f, 1f)
                            scaleY = (1f - 0.14f * clamped).coerceIn(0.8f, 1f)
                        }
                    }
                }
            },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
            if (bottomGap > 0.dp) {
                Spacer(modifier = Modifier.height(bottomGap))
            }
        }
    }
}

/**
 * Shared 3-column icon-only Stitch Primary Navigation Bar: Home | Library | Settings.
 * On arriving at the selected tab, its icon morphs smoothly into the Player shortcut.
 * When scrolled and [collapsedMiniplayerVisible] is true, smoothly morphs the miniplayer into the
 * exact height of the nav bar, eliminates all other nav buttons, and disables the active button's
 * player trigger while preserving the battery indicator bar.
 */
fun resolveCollapsedLeftNavTab(
    activeTab: PrimaryNavTab,
    previousTab: PrimaryNavTab?,
): PrimaryNavTab =
    previousTab?.takeIf { it != activeTab }
        ?: if (activeTab == PrimaryNavTab.HOME) PrimaryNavTab.LIBRARY else PrimaryNavTab.HOME

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun StitchPrimaryNavBar(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit = {},
    previousTab: PrimaryNavTab? = null,
    hideStatusBar: Boolean = false,
    batteryBarEnabled: Boolean = false,
    collapseFraction: Float = 0f,
    collapsedMiniplayerVisible: Boolean = false,
    miniplayerTrack: LibraryTrack? = null,
    isPlaying: Boolean = false,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    onSeekTo: (Long) -> Unit = {},
    onSkipNext: () -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    onShufflePlay: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    modifier: Modifier = Modifier,
    collapseProgress: State<Float>? = null,
) {
    if (LocalAppUiShell.current == AppUiShell.PIXEL) {
        PixelTaskbar(activeTab, onSelectTab, modifier, batteryBarEnabled, hideStatusBar)
        return
    }
    if (LocalAppUiShell.current == AppUiShell.OBBY) {
        ObbyFloatingIconNavBar(
            activeTab = activeTab,
            onSelectTab = onSelectTab,
            modifier = modifier,
            batteryBarEnabled = batteryBarEnabled,
            hideStatusBar = hideStatusBar,
        )
        return
    }
    val motion = LocalDazzitMotion.current
    val haptic = LocalHapticFeedback.current
    val adaptive = LocalDazzitAdaptive.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val (batteryState, showBatteryBar) = rememberNavBatteryState(batteryBarEnabled, hideStatusBar)
    val effectiveCollapse = if (collapsedMiniplayerVisible) {
        (collapseProgress?.value ?: collapseFraction).coerceIn(0f, 1f)
    } else 0f
    val disablePlayerTrigger = collapsedMiniplayerVisible && effectiveCollapse > 0.25f
    val collapsedLeftTab = remember(activeTab, previousTab) {
        resolveCollapsedLeftNavTab(activeTab, previousTab)
    }

    val navShape = if (liquidSurfaceActive()) CircleShape else RoundedCornerShape(14.dp)
    val pillState = rememberNavPill(activeTab.ordinal)
    val pillHeight = (adaptive.navBarMinHeight - 10.dp).coerceIn(32.dp, 42.dp)
    app.dazzit.player.ui.hig.NavigationGlass(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (adaptive.isShortWindow) 0.dp else if (adaptive.isTinyScreen) 2.dp else 4.dp),
        shape = navShape,
    ) {
        if (showBatteryBar && effectiveCollapse <= 0.01f) {
            NavBatteryFadeLight(
                percent = batteryState.percent,
                modifier = Modifier
                    .matchParentSize()
                    .clip(navShape)
                    .testTag("nav_battery_indicator"),
            )
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = adaptive.navBarMinHeight),
        ) {
            val totalWidth = maxWidth
            val tabCount = PrimaryNavTab.entries.size
            val tabFullWidth = totalWidth / tabCount.toFloat()
            val leftCollapsedWidth = adaptive.navBarMinHeight.coerceAtLeast(48.dp)
            val leftAnchorTabWidth = lerp(tabFullWidth, leftCollapsedWidth, effectiveCollapse)
            val collapsingOtherTabWidth = lerp(tabFullWidth, 0.dp, effectiveCollapse)
            val inlineMiniWidth = (totalWidth - leftAnchorTabWidth - (collapsingOtherTabWidth * (tabCount - 1))).coerceAtLeast(0.dp)

            val indicatorAlpha = (1f - effectiveCollapse * 2.5f).coerceIn(0f, 1f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = adaptive.navBarMinHeight)
                    .height(IntrinsicSize.Min)
                    .navPill(pillState, navSelectionColor(indicatorAlpha)) { row ->
                        val stride = row.width / tabCount
                        val pill = (stride - 16.dp.toPx()).coerceAtLeast(24.dp.toPx())
                        NavTrack(stride, pill, pillHeight.toPx(), (stride - pill) / 2f)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryNavTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    val isCollapsedAnchor = tab == collapsedLeftTab
                    val slotWidth = if (!collapsedMiniplayerVisible) {
                        tabFullWidth
                    } else if (isCollapsedAnchor) {
                        leftAnchorTabWidth
                    } else {
                        collapsingOtherTabWidth
                    }
                    if (slotWidth > 1.dp) {
                        val morphProgress = animateFloatAsState(
                            targetValue = if (selected && !disablePlayerTrigger) 1f else 0f,
                            animationSpec = motion.springSpec(0.96f, 420f),
                            label = "navMorph_${tab.name}",
                        )
                        val targetTint = when {
                            disablePlayerTrigger && isCollapsedAnchor -> MaterialTheme.colorScheme.onSurface
                            selected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val tint by animateColorAsState(
                            targetValue = targetTint,
                            animationSpec = motion.springSpec(0.90f, 520f),
                            label = "navTint_${tab.name}",
                        )
                        val tabAlpha = if (!collapsedMiniplayerVisible || isCollapsedAnchor) {
                            1f
                        } else {
                            (1f - effectiveCollapse * 2.1f).coerceIn(0f, 1f)
                        }
                        val clickableEnabled = when {
                            disablePlayerTrigger -> isCollapsedAnchor
                            else -> true
                        }
                        val interactionSource = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .width(slotWidth)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .graphicsLayer {
                                    alpha = tabAlpha
                                    if (collapsedMiniplayerVisible && !isCollapsedAnchor && effectiveCollapse > 0f) {
                                        val s = (1f - effectiveCollapse * 0.25f).coerceIn(0.6f, 1f)
                                        scaleX = s
                                        scaleY = s
                                    }
                                }
                                .then(if (clickableEnabled) Modifier.applePressScale(0.97f) else Modifier)
                                .clickable(
                                    enabled = clickableEnabled,
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = {
                                        if (disablePlayerTrigger && isCollapsedAnchor) {
                                            onSelectTab(collapsedLeftTab)
                                        } else if (selected) {
                                            onOpenNowPlaying()
                                        } else {
                                            onSelectTab(tab)
                                        }
                                    },
                                )
                                .semantics {
                                    contentDescription = when {
                                        disablePlayerTrigger && isCollapsedAnchor -> "Back to ${tab.label}"
                                        selected && !disablePlayerTrigger -> "Open Player"
                                        else -> tab.label
                                    }
                                }
                                .padding(vertical = if (adaptive.isShortWindow) 2.dp else if (adaptive.isTinyScreen) 4.dp else 8.dp)
                                .testTag("nav_tab_${tab.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            StitchPrimaryNavIcon(
                                tab = tab,
                                tint = tint,
                                strokeWidthDp = if (selected || (disablePlayerTrigger && isCollapsedAnchor)) 1.85f else 1.6f,
                                morphToPlayer = morphProgress.value,
                                modifier = Modifier
                                    .higIconMorph(selected && !disablePlayerTrigger, 1.06f, interactionSource)
                                    .glassIconShadow(),
                            )
                        }
                    }
                }

                if (collapsedMiniplayerVisible && inlineMiniWidth > 8.dp) {
                    val canShareCollapsed = effectiveCollapse >= 0.5f &&
                        sharedCtx != null &&
                        sharedCtx.activeSourceTab == activeTab
                    val inlineMod = Modifier
                        .width(inlineMiniWidth)
                        .fillMaxHeight()
                        .padding(start = 4.dp)
                        .graphicsLayer {
                            alpha = ((effectiveCollapse - 0.10f) / 0.90f).coerceIn(0f, 1f)
                        }
                    if (canShareCollapsed) {
                        AnimatedVisibility(
                            visible = !sharedCtx.isExpanded,
                            enter = fadeIn(motion.smoothSpringSpec()),
                            exit = fadeOut(motion.smoothSpringSpec()),
                        ) {
                            StitchCompactNavMiniplayer(
                                track = miniplayerTrack,
                                isPlaying = isPlaying,
                                positionMs = positionMs,
                                durationMs = durationMs,
                                onOpenNowPlaying = onOpenNowPlaying,
                                onSeekTo = onSeekTo,
                                onSkipNext = onSkipNext,
                                onSkipPrevious = onSkipPrevious,
                                onShufflePlay = onShufflePlay,
                                onTogglePlayPause = onTogglePlayPause,
                                animatedVisibilityScope = this,
                                modifier = inlineMod,
                            )
                        }
                    } else {
                        StitchCompactNavMiniplayer(
                            track = miniplayerTrack,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            onOpenNowPlaying = onOpenNowPlaying,
                            onSeekTo = onSeekTo,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onShufflePlay = onShufflePlay,
                            onTogglePlayPause = onTogglePlayPause,
                            animatedVisibilityScope = null,
                            modifier = inlineMod,
                        )
                    }
                }
            }
        }

    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun StitchCompactNavMiniplayer(
    track: LibraryTrack?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onOpenNowPlaying: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onTogglePlayPause: () -> Unit,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val latestOpenNowPlaying by rememberUpdatedState(onOpenNowPlaying)
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestShuffle by rememberUpdatedState(onShufflePlay)
    val latestToggle by rememberUpdatedState(onTogglePlayPause)
    val latestDurationMs by rememberUpdatedState(durationMs.takeIf { it > 0L } ?: (track?.durationMs ?: 0L))
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    val played = rememberPlayedFraction(positionMs, if (durationMs > 0L) durationMs else (track?.durationMs ?: 0L))
    val scrubProgressState = remember { mutableStateOf<Float?>(null) }
    val cardShape = CircleShape
    val compactPillHeight = 42.dp
    val compactPadding = 4.dp
    val compactArtSize = 34.dp
    val artworkCorner = concentricArtworkRadius(compactPillHeight, compactPadding, compactArtSize)
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkSurface = surfaceColor.luminance() < 0.5f
    val playCircleBg = transportPlayButtonColor(primaryColor, isDarkSurface)
    val playIconTint = remember(primaryColor, playCircleBg, surfaceColor) {
        resolveTransportPlayTint(primaryColor, playCircleBg.compositeOver(surfaceColor))
    }
    val navContainerBoundsSpec = remember(motion.enabled, motion.clampedSpeed) {
        if (!motion.enabled) {
            tween<Rect>(1)
        } else {
            val speed = motion.clampedSpeed
            spring(
                dampingRatio = 0.88f,
                stiffness = (420f * speed * speed).coerceIn(220f, 1800f),
                visibilityThreshold = Rect.VisibilityThreshold,
            )
        }
    }
    val containerSharedMod = if (sharedCtx != null && animatedVisibilityScope != null && sharedCtx.transitionStyle != MiniplayerTransitionStyle.PAINT_DROPLET) {
        with(sharedCtx.sharedTransitionScope) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "player_container"),
                animatedVisibilityScope = animatedVisibilityScope,
                enter = fadeIn(motion.microSpringSpec()),
                exit = fadeOut(motion.microSpringSpec()),
                boundsTransform = { _, _ -> navContainerBoundsSpec },
                clipInOverlayDuringTransition = OverlayClip(cardShape),
            )
        }
    } else {
        Modifier
    }
    val artworkSharedMod = rememberPlayerArtworkSharedModifier(
        sharedCtx = sharedCtx,
        animatedVisibilityScope = animatedVisibilityScope,
        enabled = true,
        startRadiusDp = artworkCorner.value,
    )

    Row(
        modifier = modifier
            .then(containerSharedMod)
            .clip(cardShape)
            .testTag("nav_morphed_miniplayer"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    var dragX = 0f
                    var dragY = 0f
                    var scrubbing = false
                    detectDragGestures(
                        onDragStart = {
                            dragX = 0f
                            dragY = 0f
                            scrubbing = false
                        },
                        onDragCancel = {
                            scrubbing = false
                            scrubProgressState.value = null
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            dragX += drag.x
                            dragY += drag.y
                            val dur = latestDurationMs
                            if (dur > 0L && size.width > 0 && (scrubbing || (abs(dragX) > 10f && abs(dragX) >= abs(dragY)))) {
                                scrubbing = true
                                val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                scrubProgressState.value = ratio
                                latestOnSeekTo((ratio * dur).toLong())
                            }
                        },
                        onDragEnd = {
                            scrubbing = false
                            scrubProgressState.value = null
                        },
                    )
                }
                .testTag("nav_morphed_miniplayer_body"),
        ) {
            MiniplayerSeekFill(played, scrubProgressState)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 42.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StitchTrackArtwork(
                    uri = track?.uri,
                    contentDescription = track?.let { "${it.title} artwork" } ?: "Track artwork",
                    maxDimPx = 128,
                    coverUrl = track?.coverUrl.orEmpty(),
                    isUnavailable = track != null && app.dazzit.player.core.UnavailableTracksStore.isUnavailable(track.id, track.videoId),
                    modifier = Modifier
                        .size(compactArtSize)
                        .onGloballyPositioned { coords ->
                            if (coords.size.width > 0 && coords.size.height > 0) {
                                sharedCtx?.onMiniplayerArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                            }
                        }
                        .then(artworkSharedMod)
                        .clip(RoundedCornerShape(artworkCorner))
                        .clickable { latestOpenNowPlaying() }
                        .testTag("nav_morphed_miniplayer_artwork"),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track?.title ?: "No Track",
                        style = MaterialTheme.typography.labelMedium.copy(shadow = GlassTextShadow),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist ?: "Select Track",
                        style = MonoSmStyle.copy(shadow = GlassTextShadow),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .width(44.dp)
                .fillMaxHeight()
                .applePressScale(0.92f)
                .dapButton { latestShuffle() }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestShuffle() })
                }
                .pointerInput(Unit) {
                    var dragX = 0f
                    detectDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragCancel = { dragX = 0f },
                        onDrag = { change, drag ->
                            change.consume()
                            dragX += drag.x
                        },
                        onDragEnd = {
                            if (dragX < -24f) latestPrev()
                            else if (dragX > 24f) latestNext()
                            dragX = 0f
                        },
                    )
                }
                .testTag("nav_morphed_shuffle_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Shuffle,
                contentDescription = "Shuffle tracks (swipe left or right to skip)",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(18.dp)
                    .glassIconShadow(),
            )
        }

        Box(
            modifier = Modifier
                .width(48.dp)
                .fillMaxHeight()
                .applePressScale(0.92f)
                .dapButton { latestToggle() }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestToggle() })
                }
                .pointerInput(Unit) {
                    var dragX = 0f
                    detectDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragCancel = { dragX = 0f },
                        onDrag = { change, drag ->
                            change.consume()
                            dragX += drag.x
                        },
                        onDragEnd = {
                            if (dragX < -24f) latestPrev()
                            else if (dragX > 24f) latestNext()
                            dragX = 0f
                        },
                    )
                }
                .testTag("nav_morphed_play_button"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(compactArtSize)
                    .clip(CircleShape)
                    .background(playCircleBg)
                    .border(1.dp, GlassRim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        if (!motion.enabled) {
                            fadeIn(motion.microSpringSpec()) togetherWith fadeOut(motion.microSpringSpec())
                        } else {
                            (scaleIn(motion.microSpringSpec(), initialScale = 0.72f) + fadeIn(motion.microSpringSpec())) togetherWith
                                (scaleOut(motion.microSpringSpec(), targetScale = 0.72f) + fadeOut(motion.microSpringSpec()))
                        }
                    },
                    label = "navMorphedPlayIcon",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause playback" else "Resume playback",
                        tint = playIconTint,
                        modifier = Modifier
                            .size(20.dp)
                            .glassIconShadow(),
                    )
                }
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
    onOpenNowPlaying: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val landscape = LocalDazzitAdaptive.current.isLandscape
    val pillState = rememberNavPill(activeTab.ordinal)
    // Measured from the first tab, so the pill fits the labels at any text size.
    var tabTop by remember { mutableFloatStateOf(0f) }
    var tabHeight by remember { mutableFloatStateOf(0f) }
    val tabGap = if (landscape) HigSpacing.half else 12.dp
    val railShape = if (landscape) CircleShape else RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .then(if (landscape) Modifier.padding(HigSpacing.x1) else Modifier),
        contentAlignment = if (landscape) Alignment.BottomStart else Alignment.CenterStart,
    ) {
    NavigationGlass(
        modifier = if (landscape) Modifier.width(HigSpacing.x6 + HigSpacing.x1)
            else Modifier.width(76.dp).fillMaxHeight(),
        shape = railShape,
        hazeState = LocalRailBackdrop.current,
        contentAlignment = Alignment.Center,
    ) {
    Column(
        modifier = Modifier.padding(if (landscape) HigSpacing.half else HigSpacing.x1)
            .navPill(pillState, navSelectionColor(), corner = if (landscape) null else 14.dp, vertical = true) { bar ->
                NavTrack(tabHeight + tabGap.toPx(), bar.width, tabHeight, tabTop)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(tabGap, Alignment.CenterVertically),
    ) {
        PrimaryNavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val morphProgress = animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = motion.springSpec(0.96f, 420f),
                label = "navMorph_${tab.name}",
            )
            val tint by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = motion.springSpec(0.90f, 520f),
                label = "railTint_${tab.name}",
            )
            val interactionSource = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = if (landscape) HigSpacing.x6 else 56.dp)
                    .then(if (tab.ordinal != 0) Modifier else Modifier.onPlaced {
                        tabTop = it.positionInParent().y
                        tabHeight = it.size.height.toFloat()
                    })
                    .clip(if (landscape) CircleShape else RoundedCornerShape(14.dp))
                    .applePressScale(0.97f)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                        onClick = { if (selected) onOpenNowPlaying() else onSelectTab(tab) },
                    )
                    .semantics {
                        contentDescription = if (selected) "Open Player" else tab.label
                    }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .testTag("nav_rail_${tab.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half, Alignment.CenterVertically),
            ) {
                StitchPrimaryNavIcon(
                    tab = tab,
                    tint = tint,
                    strokeWidthDp = if (selected) 1.85f else 1.6f,
                    morphToPlayer = morphProgress.value,
                    modifier = Modifier
                        .higIconMorph(selected, 1.08f, interactionSource)
                        .glassIconShadow(),
                )
                if (!landscape) Text(
                    text = if (selected && morphProgress.value > 0.55f) "Player" else tab.label,
                    style = MonoSmStyle.copy(shadow = GlassTextShadow),
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    }
    }
}

@Composable
fun StitchPrimaryNavIcon(
    tab: PrimaryNavTab,
    tint: Color,
    strokeWidthDp: Float = 1.6f,
    morphToPlayer: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val morph = morphToPlayer.coerceIn(0f, 1f)
    Canvas(modifier = modifier.size(28.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val stroke = Stroke(
            width = strokeWidthDp.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val baseAlpha = (1f - morph * 1.38f).coerceIn(0f, 1f)
        if (baseAlpha > 0.005f) {
            val baseColor = tint.copy(alpha = tint.alpha * baseAlpha)
            val baseScale = 1f - 0.20f * morph
            val baseRotate = -10f * morph
            withTransform({
                scale(baseScale, baseScale, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
                rotate(baseRotate, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
            }) {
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
                        drawPath(roof, baseColor, style = stroke)
                        drawPath(body, baseColor, style = stroke)
                        drawPath(door, baseColor, style = stroke)
                    }

                    PrimaryNavTab.LIBRARY -> {
                        val stem = Path().apply {
                            moveTo(9f * sx, 18f * sy)
                            lineTo(9f * sx, 5f * sy)
                            lineTo(20f * sx, 3f * sy)
                            lineTo(20f * sx, 16f * sy)
                        }
                        drawPath(stem, baseColor, style = stroke)
                        drawCircle(
                            color = baseColor,
                            radius = 2.5f * sx,
                            center = Offset(6.5f * sx, 18f * sy),
                            style = stroke,
                        )
                        drawCircle(
                            color = baseColor,
                            radius = 2.5f * sx,
                            center = Offset(17.5f * sx, 16f * sy),
                            style = stroke,
                        )
                    }

                    PrimaryNavTab.SETTINGS -> {
                        val cx = 12f * sx
                        val cy = 12f * sy
                        drawCircle(
                            color = baseColor,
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
                        drawPath(gear, baseColor, style = stroke)
                    }
                }
            }
        }

        val playerAlpha = ((morph - 0.14f) / 0.86f).coerceIn(0f, 1f)
        if (playerAlpha > 0.005f) {
            val playerColor = tint.copy(alpha = tint.alpha * playerAlpha)
            val playerScale = 0.78f + 0.22f * playerAlpha
            val frameRadius = (5.2f + (1f - playerAlpha) * 2.0f) * sx
            withTransform({
                scale(playerScale, playerScale, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
                rotate((1f - playerAlpha) * 12f, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
            }) {
                drawRoundRect(
                    color = playerColor,
                    topLeft = Offset(3.5f * sx, 3.5f * sy),
                    size = Size(17f * sx, 17f * sy),
                    cornerRadius = CornerRadius(frameRadius, frameRadius),
                    style = stroke,
                )
                val playTriangle = Path().apply {
                    moveTo(9.8f * sx, 8.2f * sy)
                    lineTo(16.2f * sx, 12.0f * sy)
                    lineTo(9.8f * sx, 15.8f * sy)
                    close()
                }
                drawPath(playTriangle, color = playerColor.copy(alpha = playerColor.alpha * 0.22f))
                drawPath(playTriangle, color = playerColor, style = stroke)
            }
        }
    }
}
