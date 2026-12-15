package app.dazzit.player.stream

import android.net.Uri
import app.dazzit.player.core.smart.SmartAudioEngine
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

        val deduped = pages.distinctBy { it.id }
        val safeBatch = batchSize.coerceAtLeast(1)
        val start = batchIndex.coerceAtLeast(0) * safeBatch
        if (start >= deduped.size) return emptyList()
        return deduped.subList(start, minOf(start + safeBatch, deduped.size))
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

        val ytSlides = buildList {
            if (youtubeRewind != null && youtubeRewind.tracks.isNotEmpty()) {
                add(youtubeRewind.toSlide())
            }
            youtubePages
                .filter { it.tracks.isNotEmpty() }
                .forEach { add(it.toSlide()) }
        }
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

        return (listOf(heroSlide) + combined).distinctBy { it.id }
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
