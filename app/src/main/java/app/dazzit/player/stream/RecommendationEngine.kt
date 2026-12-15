package app.dazzit.player.stream

import android.net.Uri
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.ui.LibraryTrack
import java.util.Locale

internal data class HomeRecommendationPage(
    val id: String,
    val title: String,
    val sourceTag: String,
    val tracks: List<LibraryTrack>,
    val coverUrl: String = "",
    val localCoverUri: Uri? = null,
    val isYouTubeRewind: Boolean = false,
)

internal data class YouTubeHomeBrowseResult(
    val pages: List<HomeRecommendationPage>,
    val nextContinuation: String? = null,
)

internal data class HomeCardSlide(
    val id: String,
    val title: String,
    val sourceTag: String,
    val isDazzWazzIt: Boolean = false,
    val isYouTubeRewind: Boolean = false,
    val coverUrl: String = "",
    val localCoverUri: Uri? = null,
    val tracks: List<LibraryTrack> = emptyList(),
)

internal object RecommendationEngine {

    fun buildLocalRecommendationPages(
        localQueue: List<LibraryTrack>,
        topArtistHints: List<String>,
        batchIndex: Int,
        batchSize: Int = 4,
        recentlyAddedLimit: Int = 50,
    ): List<HomeRecommendationPage> {
        val realTracks = localQueue.filterNot { it.isReferenceTone }
        if (realTracks.isEmpty()) return emptyList()

        val pages = mutableListOf<HomeRecommendationPage>()
        val recent = realTracks
            .sortedByDescending { it.addedAtMs }
            .take(recentlyAddedLimit.coerceIn(10, 500))
        if (recent.isNotEmpty()) {
            pages += HomeRecommendationPage(
                id = "local_recent",
                title = "Recently Added",
                sourceTag = "Local Library",
                tracks = recent,
                localCoverUri = recent.firstOrNull { it.uri != null }?.uri,
            )
        }

        SmartAudioEngine.generateHomePlaylists(realTracks).forEach { playlist ->
            if (playlist.tracks.isNotEmpty()) {
                pages += HomeRecommendationPage(
                    id = "local_smart_${playlist.id}",
                    title = playlist.title,
                    sourceTag = playlist.subtitle.ifBlank { "Smart Mix" },
                    tracks = playlist.tracks,
                    localCoverUri = playlist.tracks.firstOrNull { it.uri != null }?.uri,
                )
            }
        }

        topArtistHints.forEach { artist ->
            val artistTracks = realTracks.filter { it.artist.equals(artist, ignoreCase = true) }
            if (artistTracks.isNotEmpty()) {
                pages += HomeRecommendationPage(
                    id = "local_artist_${artist.lowercase(Locale.US)}",
                    title = "$artist Mix",
                    sourceTag = "Top Artist",
                    tracks = artistTracks,
                    localCoverUri = artistTracks.firstOrNull { it.uri != null }?.uri,
                )
            }
        }

        // Album spotlights (respecting Various Artists compilation grouping)
        app.dazzit.player.data.AlbumGrouping.groupByAlbum(realTracks).forEach { albumGroup ->
            if (albumGroup.tracks.size >= 2) {
                pages += HomeRecommendationPage(
                    id = "local_album_${albumGroup.key}",
                    title = albumGroup.albumTitle,
                    sourceTag = albumGroup.displayArtist,
                    tracks = albumGroup.tracks,
                    localCoverUri = albumGroup.tracks.firstOrNull { it.uri != null }?.uri,
                )
            }
        }

        // Additional artist spotlights beyond listening-history top hints
        realTracks
            .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", ignoreCase = true) }
            .groupBy { it.artist.trim() }
            .entries
            .sortedByDescending { it.value.size }
            .forEach { (artistName, artistTracks) ->
                pages += HomeRecommendationPage(
                    id = "local_artist_all_${artistName.lowercase(Locale.US)}",
                    title = artistName,
                    sourceTag = "Artist Mix",
                    tracks = artistTracks,
                    localCoverUri = artistTracks.firstOrNull { it.uri != null }?.uri,
                )
            }

        val deduped = pages.distinctBy { it.id }
        val safeBatch = batchSize.coerceAtLeast(1)
        val safeIdx = batchIndex.coerceAtLeast(0)
        val start = safeIdx * safeBatch
        if (start < deduped.size) {
            return deduped.subList(start, minOf(start + safeBatch, deduped.size))
        }

        // Unlimited coherent mixes for subsequent pages when swiping past initial batches
        val extraOffset = start - deduped.size
        val generated = mutableListOf<HomeRecommendationPage>()
        for (i in 0 until safeBatch) {
            val seedIdx = extraOffset + i
            val anchor = realTracks[seedIdx % realTracks.size]
            val djSet = SmartAudioEngine.buildSmartDjSet(
                pool = realTracks,
                currentTrack = anchor,
                memory = SmartSessionMemory(),
                moodPivot = seedIdx,
            )
            val setTracks = djSet.queue.ifEmpty { listOf(anchor) }
            generated += HomeRecommendationPage(
                id = "local_infinite_${safeIdx}_${seedIdx}",
                title = djSet.chapterTitle,
                sourceTag = "Local Discovery",
                tracks = setTracks,
                localCoverUri = setTracks.firstOrNull { it.uri != null }?.uri ?: anchor.uri,
            )
        }
        return generated
    }

    fun assembleHomeRecommendationSlides(
        mode: HomeFeedMode,
        youtubeRewind: HomeRecommendationPage?,
        youtubePages: List<HomeRecommendationPage>,
        localPages: List<HomeRecommendationPage>,
        activeLocalTrack: LibraryTrack?,
    ): List<HomeCardSlide> {
        val heroSlide = HomeCardSlide(
            id = "hero_dazz_wazz_it",
            title = "Dazz wazz it!",
            sourceTag = mode.title,
            isDazzWazzIt = true,
            localCoverUri = activeLocalTrack?.uri
                ?: localPages.firstNotNullOfOrNull { it.localCoverUri },
        )

        val rewindSlide = youtubeRewind
            ?.takeIf { mode != HomeFeedMode.LOCAL && it.tracks.isNotEmpty() }
            ?.toSlide()

        val ytSlides = youtubePages
            .filter {
                it.tracks.isNotEmpty() &&
                    !it.isYouTubeRewind &&
                    (rewindSlide == null || it.id != rewindSlide.id)
            }
            .map { it.toSlide() }
        val localSlides = localPages
            .filter { it.tracks.isNotEmpty() }
            .map { it.toSlide() }

        val combined = when (mode) {
            HomeFeedMode.LOCAL -> localSlides
            HomeFeedMode.ONLINE -> ytSlides
            HomeFeedMode.MIXED -> {
                val interleaved = mutableListOf<HomeCardSlide>()
                val maxCount = maxOf(ytSlides.size, localSlides.size)
                for (i in 0 until maxCount) {
                    if (i < ytSlides.size) interleaved += ytSlides[i]
                    if (i < localSlides.size) interleaved += localSlides[i]
                }
                interleaved
            }
        }

        val leadSlides = if (rewindSlide != null) {
            listOf(rewindSlide, heroSlide)
        } else {
            listOf(heroSlide)
        }
        return (leadSlides + combined).distinctBy { it.id }
    }

    fun buildHomeSongFeed(
        mode: HomeFeedMode,
        streamingTracks: List<LibraryTrack>,
        localQueue: List<LibraryTrack>,
        topArtistHints: List<String>,
        localLimit: Int,
        streamingLimit: Int,
    ): List<LibraryTrack> {
        val safeLocalLimit = localLimit.coerceIn(10, 500)
        val safeStreamLimit = streamingLimit.coerceIn(10, 500)
        val hintSet = topArtistHints.map { it.lowercase(Locale.US) }.toSet()

        val localFeed = localQueue
            .filterNot { it.isReferenceTone }
            .sortedWith(
                compareByDescending<LibraryTrack> { it.artist.lowercase(Locale.US) in hintSet }
                    .thenByDescending { it.addedAtMs }
            )
            .take(safeLocalLimit)

        val streamFeed = streamingTracks.take(safeStreamLimit)

        return when (mode) {
            HomeFeedMode.LOCAL -> localFeed
            HomeFeedMode.ONLINE -> streamFeed
            HomeFeedMode.MIXED -> {
                val out = mutableListOf<LibraryTrack>()
                val maxCount = maxOf(streamFeed.size, localFeed.size)
                for (i in 0 until maxCount) {
                    if (i < streamFeed.size) out += streamFeed[i]
                    if (i < localFeed.size) out += localFeed[i]
                }
                out.distinctBy { it.id }
            }
        }
    }

    private fun HomeRecommendationPage.toSlide(): HomeCardSlide = HomeCardSlide(
        id = id,
        title = title,
        sourceTag = sourceTag,
        isDazzWazzIt = false,
        isYouTubeRewind = isYouTubeRewind,
        coverUrl = coverUrl.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
        localCoverUri = localCoverUri ?: tracks.firstOrNull { it.uri != null }?.uri,
        tracks = tracks,
    )
}
