package app.dazzit.player.hardware

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import app.dazzit.player.core.SongVersions
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

data class TrackFileFacts(
    val trackId: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val hasEmbeddedArtwork: Boolean,
    val embeddedArtworkSha256: String?,
    val hasSiblingFolderArt: Boolean,
    val hasOverrideArtwork: Boolean,
    val existingTitleTag: String?,
    val existingArtistTag: String?,
    val existingAlbumTag: String?,
)

data class OnlineMetadataCandidate(
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    val durationMs: Long?,
    val sourceProvider: String,
)

data class MetadataCoverConflict(
    val trackId: String,
    val signature: String,
    val currentTitle: String,
    val currentArtist: String,
    val currentAlbum: String,
    val hasExistingCover: Boolean,
    val onlineCandidate: OnlineMetadataCandidate,
    val metadataDiffers: Boolean,
    val coverDiffers: Boolean,
)

data class DiffEvaluation(
    val fillTitle: String?,
    val fillArtist: String?,
    val fillAlbum: String?,
    val fillCoverUrl: String?,
    val conflict: MetadataCoverConflict?,
)

enum class DuplicateMatchReason(val label: String) {
    METADATA("Metadata"),
    FILENAME("Filename"),
    COVER_ART("Cover Art"),
}

data class DuplicateTrackEntry(
    val track: LibraryTrack,
    val codecLabel: String,
    val qualityScore: Int,
    val fileLabel: String,
    val sizeBytes: Long,
)

data class DuplicateGroup(
    val groupId: String,
    val signature: String,
    val reasons: Set<DuplicateMatchReason>,
    val entries: List<DuplicateTrackEntry>,
    val recommendedKeepTrackId: String,
)

@Serializable
data class DismissedDiagnosticsState(
    val conflictSignatures: Set<String> = emptySet(),
    val duplicateGroupSignatures: Set<String> = emptySet(),
)

object MetadataAndArtResolver {

    private const val CONNECT_TIMEOUT_MS = 4_500
    private const val READ_TIMEOUT_MS = 6_000
    private val RelaxedJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val PLACEHOLDER_ARTISTS = setOf(
        "", "unknown", "unknown artist", "<unknown>", "various", "artist", "none",
    )
    private val PLACEHOLDER_ALBUMS = setOf(
        "", "unknown", "unknown album", "<unknown>", "local storage", "downloads", "music",
    )
    private val FOLDER_ART_NAMES = listOf(
        "cover.jpg", "cover.jpeg", "cover.png",
        "folder.jpg", "folder.jpeg", "folder.png",
        "front.jpg", "front.png", "artwork.jpg", "album.jpg",
    )
    private val COPY_SUFFIX_REGEX = Regex("""(\s*\(\d+\)|\s*-\s*copy|\s+copy\s*\d*)$""", RegexOption.IGNORE_CASE)
    private val LEADING_TRACK_NUM_REGEX = Regex("""^\d{1,3}[\s._-]+""")
    private val PAREN_BRACKET_NOISE_REGEX = Regex("""\s*[\(\[](official|audio|lyric|lyrics|hd|hq|remaster(ed)?|flac|mp3|hi-res|24bit)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE)

    fun normalizeForCompare(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val cleaned = PAREN_BRACKET_NOISE_REGEX.replace(raw.trim(), "")
            .lowercase(Locale.US)
            .replace('&', ' ')
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned
    }

    fun normalizeFileStem(fileName: String): String {
        val noExt = fileName.substringBeforeLast('.', fileName).trim()
        val noTrackNum = LEADING_TRACK_NUM_REGEX.replace(noExt, "")
        val noCopy = COPY_SUFFIX_REGEX.replace(noTrackNum, "")
        return normalizeForCompare(noCopy)
    }

    fun isPlaceholderArtist(artist: String?): Boolean {
        val norm = artist?.trim()?.lowercase(Locale.US).orEmpty()
        return norm in PLACEHOLDER_ARTISTS
    }

    fun isPlaceholderAlbum(album: String?): Boolean {
        val norm = album?.trim()?.lowercase(Locale.US).orEmpty()
        return norm in PLACEHOLDER_ALBUMS
    }

    fun isPlaceholderTitle(title: String?, fileName: String? = null): Boolean {
        val clean = title?.trim().orEmpty()
        if (clean.isBlank()) return true
        val lower = clean.lowercase(Locale.US)
        if (lower in setOf("unknown", "unknown title", "<unknown>", "untitled", "track")) return true
        if (Regex("""^track[\s_-]*\d+$""", RegexOption.IGNORE_CASE).matches(clean)) return true
        if (!fileName.isNullOrBlank()) {
            val stem = fileName.substringBeforeLast('.', fileName).trim()
            if (clean.equals(fileName, ignoreCase = true) || clean.equals(stem, ignoreCase = true)) {
                // If title literally equals raw track-numbered filename like "01 - song_name", treat as untagged filename fallback
                if (LEADING_TRACK_NUM_REGEX.containsMatchIn(stem) || stem.contains('_')) return true
            }
        }
        return false
    }

    fun inspectTrackFacts(context: Context, track: LibraryTrack): TrackFileFacts {
        val uri = track.uri
        if (uri == null || track.isReferenceTone || track.videoId != null) {
            return TrackFileFacts(
                trackId = track.id,
                fileName = track.title,
                fileSizeBytes = 0L,
                hasEmbeddedArtwork = false,
                embeddedArtworkSha256 = null,
                hasSiblingFolderArt = false,
                hasOverrideArtwork = false,
                existingTitleTag = track.title,
                existingArtistTag = track.artist,
                existingAlbumTag = track.album,
            )
        }
        val (fileName, fileSize) = queryDisplayNameAndSize(context, uri)
        var embeddedBytes: ByteArray? = null
        var tagTitle: String? = null
        var tagArtist: String? = null
        var tagAlbum: String? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            embeddedBytes = retriever.embeddedPicture
            tagTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
            tagArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotEmpty() }
            tagAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        val sha = embeddedBytes?.takeIf { it.isNotEmpty() }?.let(::sha256Hex)
        val hasSibling = hasSiblingFolderArt(context, uri)
        val hasOverride = artworkOverrideFile(context, uri).let { it.exists() && it.length() > 0L }

        return TrackFileFacts(
            trackId = track.id,
            fileName = fileName,
            fileSizeBytes = fileSize,
            hasEmbeddedArtwork = embeddedBytes != null && embeddedBytes.isNotEmpty(),
            embeddedArtworkSha256 = sha,
            hasSiblingFolderArt = hasSibling,
            hasOverrideArtwork = hasOverride,
            existingTitleTag = tagTitle,
            existingArtistTag = tagArtist,
            existingAlbumTag = tagAlbum,
        )
    }

    /**
     * Enforces the user's strict non-destructive rule:
     * - Never auto-replace existing real metadata tags or existing embedded/override cover art.
     * - Only fill missing/placeholder fields or missing cover art.
     * - If an already-tagged track or already-covered track differs from [candidate], surface a conflict.
     */
    fun evaluateDiff(
        track: LibraryTrack,
        facts: TrackFileFacts,
        candidate: OnlineMetadataCandidate,
    ): DiffEvaluation {
        val curTitle = (facts.existingTitleTag ?: track.title).trim()
        val curArtist = (facts.existingArtistTag ?: track.artist).trim()
        val curAlbum = (facts.existingAlbumTag ?: track.album).trim()

        val titleIsPlaceholder = facts.existingTitleTag == null && isPlaceholderTitle(curTitle, facts.fileName)
        val artistIsPlaceholder = isPlaceholderArtist(curArtist)
        val albumIsPlaceholder = isPlaceholderAlbum(curAlbum)

        val normCurTitle = normalizeForCompare(curTitle)
        val normCurArtist = normalizeForCompare(curArtist)
        val normCurAlbum = normalizeForCompare(curAlbum)

        val normCandTitle = normalizeForCompare(candidate.title)
        val normCandArtist = normalizeForCompare(candidate.artist)
        val normCandAlbum = normalizeForCompare(candidate.album)

        val fillTitle = if (titleIsPlaceholder && candidate.title.isNotBlank()) candidate.title else null
        val fillArtist = if (artistIsPlaceholder && candidate.artist.isNotBlank()) candidate.artist else null
        val fillAlbum = if (albumIsPlaceholder && candidate.album.isNotBlank()) candidate.album else null

        val hasAnyLocalArt = facts.hasEmbeddedArtwork || facts.hasSiblingFolderArt || facts.hasOverrideArtwork
        val fillCoverUrl = if (!hasAnyLocalArt && !candidate.artworkUrl.isNullOrBlank()) {
            candidate.artworkUrl
        } else null

        val existingTitleDiffers = !titleIsPlaceholder && normCandTitle.isNotBlank() && normCurTitle != normCandTitle
        val existingArtistDiffers = !artistIsPlaceholder && normCandArtist.isNotBlank() && normCurArtist != normCandArtist
        val existingAlbumDiffers = !albumIsPlaceholder && normCandAlbum.isNotBlank() && normCurAlbum != normCandAlbum
        val metadataDiffers = existingTitleDiffers || existingArtistDiffers || existingAlbumDiffers

        // If the track already has embedded cover art and an online artwork exists, flag cover review only when
        // there is an embedded cover present AND either metadata differs or the track isn't yet confirmed identical
        val coverDiffers = facts.hasEmbeddedArtwork && !candidate.artworkUrl.isNullOrBlank() && metadataDiffers

        val conflict = if (metadataDiffers || coverDiffers) {
            val sig = conflictSignature(
                trackId = track.id,
                curTitle = curTitle,
                curArtist = curArtist,
                curAlbum = curAlbum,
                candTitle = candidate.title,
                candArtist = candidate.artist,
                candAlbum = candidate.album,
            )
            MetadataCoverConflict(
                trackId = track.id,
                signature = sig,
                currentTitle = curTitle,
                currentArtist = curArtist,
                currentAlbum = curAlbum,
                hasExistingCover = hasAnyLocalArt,
                onlineCandidate = candidate,
                metadataDiffers = metadataDiffers,
                coverDiffers = coverDiffers,
            )
        } else {
            null
        }

        return DiffEvaluation(
            fillTitle = fillTitle,
            fillArtist = fillArtist,
            fillAlbum = fillAlbum,
            fillCoverUrl = fillCoverUrl,
            conflict = conflict,
        )
    }

    fun conflictSignature(
        trackId: String,
        curTitle: String,
        curArtist: String,
        curAlbum: String,
        candTitle: String,
        candArtist: String,
        candAlbum: String,
    ): String {
        return sha256Hex("$trackId|$curTitle|$curArtist|$curAlbum->$candTitle|$candArtist|$candAlbum")
    }

    fun computeQualityScore(
        track: LibraryTrack,
        hasEmbeddedArtwork: Boolean,
        fileSizeBytes: Long,
    ): Int {
        var score = 0
        if (track.codec.isDsd()) score += 5_000
        else if (track.codec.isLossless()) score += 3_500
        else score += 1_000

        score += (track.format.bitDepth.coerceIn(8, 32)) * 25
        score += (track.format.sampleRate / 1_000).coerceIn(8, 384) * 3
        score += (track.bitrateKbps / 32).coerceIn(0, 300)
        if (!isPlaceholderArtist(track.artist)) score += 60
        if (!isPlaceholderAlbum(track.album)) score += 40
        if (hasEmbeddedArtwork) score += 80
        score += (fileSizeBytes / (1024L * 1024L)).toInt().coerceIn(0, 120)
        return score
    }

    fun detectPotentialDuplicates(
        tracks: List<LibraryTrack>,
        factsByTrackId: Map<String, TrackFileFacts>,
        dismissedSignatures: Set<String> = emptySet(),
    ): List<DuplicateGroup> {
        val candidates = tracks.filter { !it.isReferenceTone && it.videoId == null }
        if (candidates.size < 2) return emptyList()

        val n = candidates.size
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) {
                parent[r] = parent[parent[r]]
                r = parent[r]
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val edgeReasons = Array<MutableSet<DuplicateMatchReason>>(n) { mutableSetOf() }

        // Worked out once per song. Comparing every pair is slow enough without repeating this.
        class Names(track: LibraryTrack, facts: TrackFileFacts?) {
            val title = normalizeForCompare(track.title)
            val artist = normalizeForCompare(track.artist)
            val stem = normalizeFileStem(facts?.fileName ?: track.title)
            val knownArtist = !isPlaceholderArtist(track.artist)
            val versions = SongVersions.describe(track.title, track.album, fileName = facts?.fileName.orEmpty()).kinds
        }
        val names = candidates.map { Names(it, factsByTrackId[it.id]) }

        for (i in 0 until n) {
            val ti = candidates[i]
            val fi = factsByTrackId[ti.id]
            val normTitleI = names[i].title
            val normArtistI = names[i].artist
            val stemI = names[i].stem
            val artHashI = fi?.embeddedArtworkSha256

            for (j in i + 1 until n) {
                // A live take and the studio recording are two songs, not two copies.
                if (names[i].versions != names[j].versions) continue
                val tj = candidates[j]
                val fj = factsByTrackId[tj.id]
                val normTitleJ = names[j].title
                val normArtistJ = names[j].artist
                val stemJ = names[j].stem
                val artHashJ = fj?.embeddedArtworkSha256

                val reasons = mutableSetOf<DuplicateMatchReason>()
                val durDiff = if (ti.durationMs > 0L && tj.durationMs > 0L) abs(ti.durationMs - tj.durationMs) else 0L

                // 1. Metadata match: normalized title + non-placeholder artist + close duration
                val validArtists = names[i].knownArtist && names[j].knownArtist
                if (normTitleI.length >= 2 && normTitleI == normTitleJ && validArtists && normArtistI == normArtistJ && durDiff <= 8_000L) {
                    reasons.add(DuplicateMatchReason.METADATA)
                }

                // 2. Filename match: normalized stem (without "(1)", track numbers, extensions)
                if (stemI.length >= 3 && stemI == stemJ && (durDiff <= 12_000L || ti.durationMs == 0L || tj.durationMs == 0L)) {
                    reasons.add(DuplicateMatchReason.FILENAME)
                }

                // 3. Cover art hash match: identical embedded cover + very close duration + similar/matching title or stem
                // (avoids flagging different tracks from the same album sharing one album cover)
                val titleRelated = normTitleI == normTitleJ ||
                    (normTitleI.length >= 4 && normTitleJ.length >= 4 && (normTitleI.contains(normTitleJ) || normTitleJ.contains(normTitleI))) ||
                    (stemI.length >= 4 && stemI == stemJ)
                if (artHashI != null && artHashI == artHashJ && durDiff <= 3_500L && titleRelated) {
                    reasons.add(DuplicateMatchReason.COVER_ART)
                }

                if (reasons.isNotEmpty()) {
                    union(i, j)
                    edgeReasons[i].addAll(reasons)
                    edgeReasons[j].addAll(reasons)
                }
            }
        }

        val clusters = LinkedHashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            clusters.getOrPut(find(i)) { mutableListOf() }.add(i)
        }

        val groups = mutableListOf<DuplicateGroup>()
        for ((_, indices) in clusters) {
            if (indices.size < 2) continue
            val groupReasons = mutableSetOf<DuplicateMatchReason>()
            val entries = indices.map { idx ->
                groupReasons.addAll(edgeReasons[idx])
                val tr = candidates[idx]
                val facts = factsByTrackId[tr.id]
                val score = computeQualityScore(
                    track = tr,
                    hasEmbeddedArtwork = facts?.hasEmbeddedArtwork == true,
                    fileSizeBytes = facts?.fileSizeBytes ?: 0L,
                )
                DuplicateTrackEntry(
                    track = tr,
                    codecLabel = "${tr.codec.name} · ${tr.format.formatted()} · ${tr.bitrateKbps} kbps",
                    qualityScore = score,
                    fileLabel = facts?.fileName ?: tr.title,
                    sizeBytes = facts?.fileSizeBytes ?: 0L,
                )
            }.sortedByDescending { it.qualityScore }

            val signature = sha256Hex(entries.map { it.track.id }.sorted().joinToString("|"))
            if (signature in dismissedSignatures) continue

            val recommended = entries.first().track.id
            groups.add(
                DuplicateGroup(
                    groupId = "dup_${signature.take(12)}",
                    signature = signature,
                    reasons = groupReasons.ifEmpty { setOf(DuplicateMatchReason.METADATA) },
                    entries = entries,
                    recommendedKeepTrackId = recommended,
                )
            )
        }
        return groups
    }

    // Never let a weak search result silently rename a local file. Manual searches
    // can still show alternatives and let the user choose.
    internal fun automaticMatches(
        title: String, artist: String, durationMs: Long, candidates: List<OnlineMetadataCandidate>,
    ): List<OnlineMetadataCandidate> {
        val name = normalizeForCompare(title)
        val performer = normalizeForCompare(artist)
        if (name.isBlank() || isPlaceholderTitle(title)) return emptyList()
        val matches = candidates.filter { candidate ->
            val length = candidate.durationMs ?: 0L
            val comparable = durationMs > 0 && length > 0
            normalizeForCompare(candidate.title) == name &&
                !isPlaceholderArtist(candidate.artist) &&
                (if (performer.isEmpty()) comparable else normalizeForCompare(candidate.artist) == performer) &&
                (!comparable || abs(durationMs - length) <= 4000L)
        }
        return if (matches.map { normalizeForCompare(it.artist) }.distinct().size == 1) matches else emptyList()
    }

    suspend fun findBestOnlineMatchForTrack(track: LibraryTrack, automatic: Boolean = false): OnlineMetadataCandidate? = withContext(Dispatchers.IO) {
        val rawTitle = track.title.trim()
        val rawArtist = if (isPlaceholderArtist(track.artist)) "" else track.artist.trim()
        val rawAlbum = if (isPlaceholderAlbum(track.album)) "" else track.album.trim()

        // Strip trailing track numbers or extension hints when searching
        val cleanedTitle = rawTitle
            .substringBeforeLast('.', rawTitle)
            .let { LEADING_TRACK_NUM_REGEX.replace(it, "") }
            .trim()
            .ifBlank { rawTitle }

        val candidates = searchOnlineMetadata(
            title = cleanedTitle,
            artist = rawArtist,
            album = rawAlbum,
            limit = 6,
        )
        if (candidates.isEmpty()) return@withContext null

        val normTargetTitle = normalizeForCompare(cleanedTitle)
        val normTargetArtist = normalizeForCompare(rawArtist)
        val targetDur = track.durationMs

        val eligible = if (automatic) automaticMatches(cleanedTitle, rawArtist, targetDur, candidates) else candidates
        return@withContext eligible.maxByOrNull { cand ->
            var score = 0
            val ct = normalizeForCompare(cand.title)
            val ca = normalizeForCompare(cand.artist)
            if (ct == normTargetTitle) score += 100
            else if (normTargetTitle.isNotEmpty() && (ct.contains(normTargetTitle) || normTargetTitle.contains(ct))) score += 50

            if (normTargetArtist.isNotEmpty()) {
                if (ca == normTargetArtist) score += 80
                else if (ca.contains(normTargetArtist) || normTargetArtist.contains(ca)) score += 40
            }
            if (targetDur > 0L && cand.durationMs != null && cand.durationMs > 0L) {
                val d = abs(targetDur - cand.durationMs)
                if (d <= 4_000L) score += 60
                else if (d <= 12_000L) score += 25
                else score -= 30
            }
            if (!cand.artworkUrl.isNullOrBlank()) score += 20
            score
        }
    }

    suspend fun searchOnlineMetadata(
        title: String,
        artist: String = "",
        album: String = "",
        limit: Int = 10,
    ): List<OnlineMetadataCandidate> = withContext(Dispatchers.IO) {
        val termParts = listOf(artist.trim(), title.trim(), album.trim()).filter { it.isNotBlank() }
        if (termParts.isEmpty()) return@withContext emptyList()

        val results = mutableListOf<OnlineMetadataCandidate>()
        results += queryItunesSearch(termParts.joinToString(" "), limit)
        if (results.size < limit) {
            results += queryMusicBrainzSearch(
                title = title.trim(),
                artist = artist.trim(),
                album = album.trim(),
                limit = (limit - results.size).coerceAtLeast(3),
            )
        }
        results.distinctBy { "${normalizeForCompare(it.title)}|${normalizeForCompare(it.artist)}|${normalizeForCompare(it.album)}" }
            .take(limit)
    }

    private fun queryItunesSearch(term: String, limit: Int): List<OnlineMetadataCandidate> {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val body = httpGet("https://itunes.apple.com/search?term=$encoded&entity=song&limit=$limit") ?: return emptyList()
        return try {
            val root = RelaxedJson.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val arr = root["results"] as? JsonArray ?: return emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val trackName = obj["trackName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val artistName = obj["artistName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val albumName = obj["collectionName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (trackName.isBlank()) return@mapNotNull null
                val rawArt = obj["artworkUrl100"]?.jsonPrimitive?.contentOrNull
                    ?: obj["artworkUrl60"]?.jsonPrimitive?.contentOrNull
                val hiResArt = rawArt?.replace(Regex("""\d+x\d+bb\.jpg$"""), "600x600bb.jpg")
                val durMs = obj["trackTimeMillis"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                OnlineMetadataCandidate(
                    title = trackName,
                    artist = artistName.ifBlank { "Unknown Artist" },
                    album = albumName.ifBlank { trackName },
                    artworkUrl = hiResArt,
                    durationMs = durMs,
                    sourceProvider = "iTunes",
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun queryMusicBrainzSearch(
        title: String,
        artist: String,
        album: String,
        limit: Int,
    ): List<OnlineMetadataCandidate> {
        val qParts = buildList {
            if (title.isNotBlank()) add("recording:\"${title.replace("\"", "")}\"")
            if (artist.isNotBlank()) add("artist:\"${artist.replace("\"", "")}\"")
            if (album.isNotBlank()) add("release:\"${album.replace("\"", "")}\"")
        }
        if (qParts.isEmpty()) return emptyList()
        val encodedQ = URLEncoder.encode(qParts.joinToString(" AND "), "UTF-8")
        val body = httpGet("https://musicbrainz.org/ws/2/recording/?query=$encodedQ&fmt=json&limit=$limit") ?: return emptyList()
        return try {
            val root = RelaxedJson.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val recs = root["recordings"] as? JsonArray ?: return emptyList()
            recs.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val recTitle = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (recTitle.isBlank()) return@mapNotNull null
                val credits = obj["artist-credit"] as? JsonArray
                val artistName = credits?.firstOrNull()?.let { c ->
                    (c as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
                }?.trim().orEmpty()
                val releases = obj["releases"] as? JsonArray
                val firstRelease = releases?.firstOrNull() as? JsonObject
                val releaseId = firstRelease?.get("id")?.jsonPrimitive?.contentOrNull
                val releaseTitle = firstRelease?.get("title")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val artUrl = releaseId?.let { "https://coverartarchive.org/release/$it/front-500" }
                val durMs = obj["length"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                OnlineMetadataCandidate(
                    title = recTitle,
                    artist = artistName.ifBlank { "Unknown Artist" },
                    album = releaseTitle.ifBlank { recTitle },
                    artworkUrl = artUrl,
                    durationMs = durMs,
                    sourceProvider = "MusicBrainz",
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun downloadArtworkBytes(urlString: String): ByteArray? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL(urlString)
            conn = app.dazzit.player.net.openHttp(url).apply {
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "DazzItPlayer/1.0 (https://github.com/androidoreo8/Dazz-It-)")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > 8 * 1024 * 1024) return@withContext null
                    out.write(buf, 0, n)
                }
                val bytes = out.toByteArray()
                bytes.takeIf { it.size > 64 }
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun artworkOverrideFile(context: Context, uri: Uri): File {
        val dir = File(context.filesDir, "artwork_overrides")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${sha256Hex(uri.toString()).take(32)}.img")
    }

    fun artworkAutoCacheFile(context: Context, uri: Uri): File {
        val dir = File(context.cacheDir, "artwork_auto_online")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${sha256Hex(uri.toString()).take(32)}.img")
    }

    fun writeArtworkOverride(context: Context, uri: Uri, bytes: ByteArray): Boolean {
        return try {
            val target = artworkOverrideFile(context, uri)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun writeArtworkAutoCache(context: Context, uri: Uri, bytes: ByteArray): Boolean {
        return try {
            val target = artworkAutoCacheFile(context, uri)
            target.writeBytes(bytes)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun readBestLocalArtworkOverrideOrCache(context: Context, uri: Uri): ByteArray? {
        val over = artworkOverrideFile(context, uri)
        if (over.exists() && over.length() > 0L) {
            return runCatching { over.readBytes() }.getOrNull()
        }
        val auto = artworkAutoCacheFile(context, uri)
        if (auto.exists() && auto.length() > 0L) {
            return runCatching { auto.readBytes() }.getOrNull()
        }
        return null
    }

    fun loadDismissedState(context: Context): DismissedDiagnosticsState {
        val file = File(context.filesDir, "diagnostics_dismissed.json")
        if (!file.exists()) return DismissedDiagnosticsState()
        return try {
            RelaxedJson.decodeFromString<DismissedDiagnosticsState>(file.readText())
        } catch (_: Exception) {
            DismissedDiagnosticsState()
        }
    }

    fun saveDismissedState(context: Context, state: DismissedDiagnosticsState) {
        try {
            val file = File(context.filesDir, "diagnostics_dismissed.json")
            val tmp = File(context.filesDir, "diagnostics_dismissed.json.tmp")
            tmp.writeText(RelaxedJson.encodeToString(state))
            if (!tmp.renameTo(file)) {
                file.writeText(RelaxedJson.encodeToString(state))
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val f = uri.path?.let { File(it) }
            if (f != null) return f.name to f.length().coerceAtLeast(0L)
        }
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameIdx >= 0) c.getString(nameIdx) else null
                    val size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
                    return (name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "track") to size.coerceAtLeast(0L)
                }
            }
        } catch (_: Exception) {
        }
        return (uri.lastPathSegment ?: "track") to 0L
    }

    private fun hasSiblingFolderArt(context: Context, audioUri: Uri): Boolean {
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            val parent = audioUri.path?.let { File(it).parentFile } ?: return false
            return FOLDER_ART_NAMES.any { File(parent, it).let { f -> f.exists() && f.isFile && f.length() > 0L } }
        }
        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            val docId = runCatching { DocumentsContract.getDocumentId(audioUri) }.getOrNull() ?: return false
            val slashIdx = docId.lastIndexOf('/')
            if (slashIdx <= 0) return false
            val folderPrefix = docId.substring(0, slashIdx + 1)
            for (name in FOLDER_ART_NAMES) {
                val sibUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(audioUri, folderPrefix + name)
                }.getOrNull() ?: continue
                val exists = runCatching {
                    context.contentResolver.openInputStream(sibUri)?.use { it.read() >= 0 } ?: false
                }.getOrDefault(false)
                if (exists) return true
            }
        }
        return false
    }

    private fun httpGet(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            conn = app.dazzit.player.net.openHttp(url).apply {
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "DazzItPlayer/1.0 (https://github.com/androidoreo8/Dazz-It-)")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
