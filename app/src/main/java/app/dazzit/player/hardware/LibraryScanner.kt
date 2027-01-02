package app.dazzit.player.hardware

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.LibraryFolderEntry
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.PersistedLibraryTrack
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

data class DiscoveredAudioCandidate(
    val uri: Uri,
    val displayName: String,
    val mimeType: String?,
    val titleHint: String?,
    val artistHint: String?,
    val albumHint: String?,
    val albumArtistHint: String? = null,
    val genreHint: String? = null,
    val durationMsHint: Long,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sourceTag: String,
)

data class LibraryScanProgress(
    val discoveredCount: Int,
    val processedCount: Int,
    val stageLabel: String,
)

data class LibraryScanOutcome(
    val tracks: List<PersistedLibraryTrack>,
    val addedCount: Int,
    val removedCount: Int,
    val scannedSources: Int,
)

object LibraryScanner {

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val MAPPED_FOLDER = "mediastore:folder:"

    private data class MediaStoreScanResult(
        val candidates: List<DiscoveredAudioCandidate>,
        val queriedSourceTags: Set<String>,
        val failedSourceTags: Set<String>,
        val queriedVolumes: Set<String>,
        val mediaStoreUnavailable: Boolean,
    )

    private data class SafScanResult(
        val sourceTag: String,
        val candidates: List<DiscoveredAudioCandidate>,
        val failed: Boolean,
    )

    private enum class UriAccess {
        READABLE,
        MISSING,
        STORAGE_OFFLINE,
    }

    private val AUDIO_EXTENSIONS = setOf(
        "flac", "wav", "wave", "aif", "aiff", "alac", "m4a", "aac",
        "mp3", "ogg", "oga", "opus", "wv", "dsf", "dff", "wma", "mka",
    )

    fun requiredAudioReadPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun hasAllStorageAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            requiredAudioReadPermission(),
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isAudioFile(mimeType: String?, fileName: String?): Boolean {
        val extension = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (extension in setOf("m3u", "m3u8", "pls", "xspf", "cue") ||
            mimeType?.contains("mpegurl", ignoreCase = true) == true ||
            mimeType.equals("audio/x-scpls", ignoreCase = true)) return false
        if (mimeType != null && mimeType.startsWith("audio/", ignoreCase = true)) {
            return true
        }
        return extension in AUDIO_EXTENSIONS
    }

    internal fun selectedDocument(uri: Uri): String? = runCatching {
        val tree = DocumentsContract.getTreeDocumentId(uri)
        val selected = if (uri.pathSegments.getOrNull(2) == "document") DocumentsContract.getDocumentId(uri) else null
        FolderScanScope.document(tree, selected, uri.authority == EXTERNAL_STORAGE_AUTHORITY)
    }.getOrNull()

    /**
     * Converts a standard SAF tree URI (`primary:Music/FLAC` or `<uuid>:HiRes`) to a real
     * filesystem path when possible. Returns null for USB OTG or virtual document providers.
     */
    internal fun resolveSafTreeToPath(treeUri: Uri): String? {
        if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
        val docId = selectedDocument(treeUri)
            ?.takeIf { it.isNotBlank() } ?: return null
        val colonIdx = docId.indexOf(':')
        if (colonIdx <= 0) return null
        val volumeId = docId.substring(0, colonIdx)
        val relPath = docId.substring(colonIdx + 1).trim('/')
        val baseRoot = if (volumeId.equals("primary", ignoreCase = true)) {
            @Suppress("DEPRECATION")
            Environment.getExternalStorageDirectory()?.absolutePath ?: "/storage/emulated/0"
        } else if (volumeId.matches(Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}"))) {
            "/storage/$volumeId"
        } else {
            return null
        }
        return if (relPath.isEmpty()) baseRoot else "$baseRoot/$relPath"
    }

    /**
     * Removes nested child paths whose ancestor folder is already covered.
     */
    internal fun deduplicateFolderPaths(paths: Collection<String>): List<String> {
        val normalized = paths.map { it.trimEnd('/') }.filter { it.isNotBlank() }.distinct().sortedBy { it.length }
        val kept = mutableListOf<String>()
        for (path in normalized) {
            if (kept.none { parent -> path == parent || path.startsWith("$parent/") }) {
                kept += path
            }
        }
        return kept
    }

    suspend fun scanSources(
        context: Context,
        localEngine: LocalAudioEngine,
        folders: List<LibraryFolderEntry>,
        includeAllStorage: Boolean,
        existingTracks: List<PersistedLibraryTrack>,
        depth: LibraryScanDepth,
        additive: Boolean = false,
        onProgress: (LibraryScanProgress) -> Unit = {},
    ): LibraryScanOutcome = withContext(Dispatchers.IO) {
        require(!additive || (!includeAllStorage && folders.size == 1))
        val existingById = existingTracks.associateBy { it.id }
        val discovered = LinkedHashMap<String, DiscoveredAudioCandidate>()
        val discoveredCues = mutableListOf<Pair<Uri, String>>() // (cueUri, parentDirKey)
        val hasStoragePerm = hasAllStorageAudioPermission(context)
        val failedSourceTags = mutableSetOf<String>()
        val queriedMediaStoreSourceTags = mutableSetOf<String>()
        val queriedMediaStoreVolumes = mutableSetOf<String>()
        var mediaStoreUnavailable = true
        var sourcesScanned = 0

        onProgress(LibraryScanProgress(0, 0, "Scanning sources..."))

        // Split user-selected SAF folders into MediaStore-mappable paths vs. virtual/USB OTG trees
        val mappedFolderPaths = mutableListOf<String>()
        val fallbackSafFolders = mutableListOf<Pair<LibraryFolderEntry, Uri>>()
        folders.forEach { folder ->
            val treeUri = Uri.parse(folder.uriString)
            val resolvedPath = if (hasStoragePerm) resolveSafTreeToPath(treeUri) else null
            if (resolvedPath != null && File(resolvedPath).exists()) {
                mappedFolderPaths += resolvedPath
            } else {
                fallbackSafFolders += folder to treeUri
            }
        }
        val dedupedPaths = deduplicateFolderPaths(mappedFolderPaths)

        // Run single MediaStore volume query (filtered by folder paths when not scanning all storage)
        // genuinely in parallel with sidecar .cue collection and any USB OTG / virtual SAF trees.
        coroutineScope {
            val mediaStoreDeferred = if (hasStoragePerm && (includeAllStorage || dedupedPaths.isNotEmpty())) {
                sourcesScanned += if (includeAllStorage) 1 else dedupedPaths.size
                async(Dispatchers.IO) {
                    try {
                        queryMediaStoreVolumes(
                            context = context,
                            pathPrefixes = if (includeAllStorage) emptyList() else dedupedPaths,
                        )
                    } catch (_: Exception) {
                        MediaStoreScanResult(
                            candidates = emptyList(),
                            queriedSourceTags = emptySet(),
                            failedSourceTags = emptySet(),
                            queriedVolumes = emptySet(),
                            mediaStoreUnavailable = true,
                        )
                    }
                }
            } else {
                null
            }

            // Collect sidecar .cue sheets from mapped real paths only on FULL / FORCE_REBUILD scans
            // so QUICK / first-time launch indexing stays instant via MediaStore.
            val cueDeferred = if (depth != LibraryScanDepth.QUICK && dedupedPaths.isNotEmpty()) {
                async(Dispatchers.IO) {
                    val localCues = mutableListOf<Pair<Uri, String>>()
                    dedupedPaths.forEach { rootPath ->
                        collectCueFilesFromDirectory(File(rootPath), localCues)
                    }
                    localCues
                }
            } else {
                null
            }

            val safDeferreds = fallbackSafFolders.map { (folder, treeUri) ->
                val sourceTag = "folder:${folder.uriString}"
                sourcesScanned++
                async(Dispatchers.IO) {
                    try {
                        traverseSafFolder(
                            context = context,
                            treeUri = treeUri,
                            sourceTag = sourceTag,
                            cueCollector = discoveredCues,
                        )
                    } catch (_: Exception) {
                        SafScanResult(sourceTag = sourceTag, candidates = emptyList(), failed = true)
                    }
                }
            }

            mediaStoreDeferred?.await()?.let { result ->
                failedSourceTags += result.failedSourceTags
                queriedMediaStoreSourceTags += result.queriedSourceTags
                queriedMediaStoreVolumes += result.queriedVolumes
                mediaStoreUnavailable = result.mediaStoreUnavailable
                // Some providers reject DATA or ESCAPE. Never retry with an unfiltered query.
                if (additive && result.candidates.isEmpty() && dedupedPaths.isNotEmpty()) {
                    val folder = folders.single()
                    val tag = "folder:${folder.uriString}"
                    val fallback = traverseSafFolder(context, Uri.parse(folder.uriString), tag, discoveredCues)
                    if (fallback.failed) failedSourceTags.add(tag)
                    fallback.candidates.forEach { discovered.putIfAbsent(it.uri.toString(), it) }
                }
                result.candidates.forEach { cand ->
                    discovered.putIfAbsent(cand.uri.toString(), cand)
                }
            }
            cueDeferred?.await()?.let { localCues ->
                discoveredCues.addAll(localCues)
            }
            safDeferreds.awaitAll().forEach { result ->
                if (result.failed) failedSourceTags.add(result.sourceTag)
                result.candidates.forEach { cand ->
                    discovered.putIfAbsent(cand.uri.toString(), cand)
                }
            }
        }

        // Preserve manually picked files (and reference tones) while pruning missing files.
        // Sources that fail to query or are unreachable keep their existing tracks instead of being dropped.
        val preservedTracks = mutableListOf<PersistedLibraryTrack>()
        var removedCount = 0
        val refTones = existingTracks.filter { it.isReferenceTone }
        val verifyManual = depth != LibraryScanDepth.QUICK
        val pruneMedia = if (!additive && !includeAllStorage && hasStoragePerm &&
            failedSourceTags.isEmpty() && (dedupedPaths.isEmpty() || !mediaStoreUnavailable)
        ) {
            // The last folder can be removed without any remaining sources to scan.
            val selected = folders.mapNotNull { resolveSafTreeToPath(Uri.parse(it.uriString)) }
            mediaRowsToPrune(context, existingTracks, discovered.keys, selected)
        } else emptySet()

        existingTracks.forEach { old ->
            if (old.isReferenceTone) return@forEach
            if (additive || (!includeAllStorage && old.sourceTag.startsWith("mediastore:"))) {
                if (old.id in pruneMedia) removedCount++
                else if (old.id !in discovered) preservedTracks.add(old)
                return@forEach
            }
            val isManual = old.sourceTag == "manual"
            if (isManual) {
                val stillAccessible = when {
                    old.uriString.isNullOrBlank() -> false
                    !verifyManual -> true
                    checkUriAccess(context, old.uriString) != UriAccess.MISSING -> true
                    else -> false
                }
                if (stillAccessible) {
                    preservedTracks.add(old)
                } else {
                    removedCount++
                }
            } else if (!discovered.containsKey(old.id)) {
                val sourceUnavailable = isSourceUnavailable(
                    track = old,
                    failedSourceTags = failedSourceTags,
                    queriedMediaStoreSourceTags = queriedMediaStoreSourceTags,
                    queriedMediaStoreVolumes = queriedMediaStoreVolumes,
                    mediaStoreUnavailable = mediaStoreUnavailable,
                )
                if (sourceUnavailable) {
                    preservedTracks.add(old)
                } else {
                    removedCount++
                }
            }
        }

        val total = discovered.size
        val addedCounter = AtomicInteger(0)
        val processedCounter = AtomicInteger(0)
        val inspectSemaphore = Semaphore(permits = 8)
        val bypassCache = depth == LibraryScanDepth.FORCE_REBUILD

        val resultTracks = coroutineScope {
            discovered.entries.map { (id, cand) ->
                async(Dispatchers.IO) {
                    try {
                        val prev = existingById[id]
                        // Always reuse unchanged cached entries during QUICK and FULL scans.
                        // Only FORCE_REBUILD bypasses lastModifiedMs delta caching.
                        val canReuseCached = !bypassCache &&
                            prev != null &&
                            prev.durationMs > 0L &&
                            !prev.uriString.isNullOrBlank() &&
                            (cand.lastModifiedMs <= 0L || prev.lastModifiedMs == cand.lastModifiedMs)

                        // Android's own index has no rate or depth, so each file is asked once.
                        suspend fun PersistedLibraryTrack.withRealFormat() = if (formatRead) this else inspectSemaphore.withPermit {
                            val info = runCatching { localEngine.inspectUri(cand.uri, cand.displayName, cand.mimeType) }.getOrNull()
                            withFormat(info?.takeIf { it.audioDetected }?.format)
                        }

                        // A filtered scan cannot claim a whole-storage or manually picked song.
                        val source = if (!includeAllStorage && cand.sourceTag.startsWith(MAPPED_FOLDER) &&
                            prev != null && !prev.sourceTag.startsWith(MAPPED_FOLDER)
                        ) prev.sourceTag else cand.sourceTag
                        val trackRecord = if (canReuseCached && prev != null) {
                            prev.copy(sourceTag = source).withRealFormat()
                        } else {
                            val fastCodec = LocalCodec.fromMimeOrExtension(cand.mimeType, cand.displayName)
                            val fromMediaStore = cand.sourceTag.startsWith("mediastore:")
                            val trustMediaStoreFast = fromMediaStore &&
                                !bypassCache &&
                                cand.durationMsHint > 0L &&
                                !fastCodec.isDsd() &&
                                depth != LibraryScanDepth.FORCE_REBUILD

                            val needsDeepInspect = bypassCache ||
                                !trustMediaStoreFast ||
                                cand.durationMsHint <= 0L ||
                                !fromMediaStore ||
                                fastCodec.isDsd()

                            if (needsDeepInspect && (!fromMediaStore || bypassCache || cand.durationMsHint <= 0L || fastCodec.isDsd())) {
                                val info = inspectSemaphore.withPermit {
                                    localEngine.inspectUri(
                                        uri = cand.uri,
                                        knownDisplayName = cand.displayName,
                                        knownMimeType = cand.mimeType,
                                    )
                                }
                                if (!info.audioDetected) return@async prev
                                val rawTitle = info.title.ifBlank { cand.titleHint ?: cand.displayName.substringBeforeLast('.') }
                                val repaired = TagEncodingRepair.repairTrackTags(
                                    title = rawTitle,
                                    artist = info.artist,
                                    album = info.album,
                                    albumArtist = info.albumArtist,
                                )
                                val track = LibraryTrack(
                                    id = id,
                                    title = repaired.title,
                                    artist = repaired.artist,
                                    album = repaired.album,
                                    albumArtist = repaired.albumArtist,
                                    genres = splitGenres(info.genre ?: cand.genreHint),
                                    releaseDate = info.releaseDate,
                                    codec = info.codec,
                                    format = info.format,
                                    durationMs = if (info.durationMs > 0L) info.durationMs else cand.durationMsHint,
                                    bitrateKbps = info.bitrateKbps,
                                    uri = cand.uri,
                                    addedAtMs = cand.lastModifiedMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                    needsTagFix = repaired.needsTagFix,
                                )
                                PersistedLibraryTrack.fromLibraryTrack(
                                    track = track,
                                    sourceTag = source,
                                    lastModifiedMs = cand.lastModifiedMs,
                                ).copy(formatRead = true)
                            } else {
                                // An album image is kept as its songs, so ask the first of them.
                                val slice = existingById["$id#cue-01"]?.takeIf {
                                    it.formatRead && (cand.lastModifiedMs <= 0L || it.lastModifiedMs == cand.lastModifiedMs)
                                }
                                val fast = buildFastTrackFromCandidate(cand.copy(sourceTag = source))
                                if (slice == null) fast.withRealFormat()
                                else fast.withFormat(AudioFormat(slice.sampleRate, slice.bitDepth, slice.channels))
                            }
                        }

                        if (prev == null) addedCounter.incrementAndGet()
                        trackRecord
                    } finally {
                        val done = processedCounter.incrementAndGet()
                        if (done == 1 || done % 24 == 0 || done == total) {
                            onProgress(
                                LibraryScanProgress(
                                    discoveredCount = total,
                                    processedCount = done,
                                    stageLabel = when (depth) {
                                        LibraryScanDepth.FORCE_REBUILD -> "Rebuilding $done of $total..."
                                        LibraryScanDepth.FULL -> "Inspecting $done of $total..."
                                        LibraryScanDepth.QUICK -> "Indexing $done of $total..."
                                    },
                                ),
                            )
                        }
                    }
                }
            }.awaitAll().filterNotNull().toMutableList()
        }
        val addedCount = addedCounter.get()

        val cueExpandedTracks = expandCueSheets(
            context = context,
            cueFiles = discoveredCues,
            scannedTracks = resultTracks,
            discoveredByUri = discovered,
        )
        val finalTracks = cueExpandedTracks.toMutableList()

        val seenIds = finalTracks.map { it.id }.toHashSet()
        preservedTracks.forEach { preserved ->
            if (seenIds.add(preserved.id)) {
                finalTracks.add(preserved)
            }
        }
        refTones.forEach { ref ->
            if (seenIds.add(ref.id)) {
                finalTracks.add(ref)
            }
        }

        LibraryScanOutcome(
            tracks = finalTracks,
            addedCount = addedCount,
            removedCount = removedCount,
            scannedSources = sourcesScanned,
        )
    }

    private fun collectCueFilesFromDirectory(
        root: File,
        cueCollector: MutableList<Pair<Uri, String>>,
    ) {
        runCatching {
            root.walkTopDown().maxDepth(2).forEach { file ->
                if (file.isFile && file.extension.equals("cue", ignoreCase = true)) {
                    cueCollector.add(Uri.fromFile(file) to (file.parent ?: ""))
                }
            }
        }
    }

    private fun expandCueSheets(
        context: Context,
        cueFiles: List<Pair<Uri, String>>,
        scannedTracks: List<PersistedLibraryTrack>,
        discoveredByUri: Map<String, DiscoveredAudioCandidate>,
    ): List<PersistedLibraryTrack> {
        if (cueFiles.isEmpty()) return scannedTracks
        val tracksByDisplayName = scannedTracks.associateBy { tr ->
            discoveredByUri[tr.uriString]?.displayName?.lowercase()
                ?: tr.title.lowercase()
        }
        val replacedContainerIds = HashSet<String>()
        val cueSplitTracks = mutableListOf<PersistedLibraryTrack>()

        cueFiles.forEach { (cueUri, _) ->
            val rawText = runCatching {
                context.contentResolver.openInputStream(cueUri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull() ?: return@forEach

            val parsed = CueSheetParser.parse(rawText) ?: return@forEach
            val targetNameLower = parsed.audioFileName.substringAfterLast('/').substringAfterLast('\\').lowercase()
            val targetStemLower = targetNameLower.substringBeforeLast('.')
            val containerTrack = tracksByDisplayName[targetNameLower]
                ?: scannedTracks.firstOrNull { tr ->
                    val name = discoveredByUri[tr.uriString]?.displayName?.lowercase().orEmpty()
                    name == targetNameLower || name.substringBeforeLast('.') == targetStemLower
                }
                ?: return@forEach

            val parsedWithDur = CueSheetParser.parse(rawText, totalAudioDurationMs = containerTrack.durationMs)
                ?: parsed
            if (parsedWithDur.tracks.size < 2) return@forEach

            replacedContainerIds.add(containerTrack.id)
            parsedWithDur.tracks.forEach { entry ->
                val endMs = entry.endMs ?: containerTrack.durationMs
                val segDur = (endMs - entry.startMs).coerceAtLeast(1_000L)
                cueSplitTracks.add(
                    containerTrack.copy(
                        id = "${containerTrack.id}#cue-${entry.trackNumber.toString().padStart(2, '0')}",
                        title = entry.title,
                        artist = entry.performer,
                        album = entry.album,
                        durationMs = segDur,
                        cueStartMs = entry.startMs,
                        cueEndMs = if (endMs < containerTrack.durationMs) endMs else 0L,
                        replayGainTrackDb = entry.replayGainTrackDb ?: containerTrack.replayGainTrackDb,
                        replayGainAlbumDb = entry.replayGainAlbumDb ?: containerTrack.replayGainAlbumDb,
                    ),
                )
            }
        }

        if (replacedContainerIds.isEmpty()) return scannedTracks
        val kept = scannedTracks.filterNot { it.id in replacedContainerIds }
        return kept + cueSplitTracks
    }

    private fun buildFastTrackFromCandidate(cand: DiscoveredAudioCandidate): PersistedLibraryTrack {
        val codec = LocalCodec.fromMimeOrExtension(cand.mimeType, cand.displayName)
        val fallbackTitle = cand.displayName.substringBeforeLast('.').ifBlank { "Local Track" }
        val rawTitle = cand.titleHint?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: fallbackTitle
        val rawArtist = cand.artistHint?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown Artist"
        val rawAlbum = cand.albumHint?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Local Storage"
        val rawAlbumArtist = cand.albumArtistHint?.takeIf { it.isNotBlank() && it != "<unknown>" }.orEmpty()
        val repaired = TagEncodingRepair.repairTrackTags(
            title = rawTitle,
            artist = rawArtist,
            album = rawAlbum,
            albumArtist = rawAlbumArtist,
        )
        val estBitrate = if (cand.durationMsHint > 0L && cand.sizeBytes > 0L) {
            ((cand.sizeBytes * 8L) / cand.durationMsHint).toInt().coerceIn(32, 19_000)
        } else 0
        val defaultBitDepth = if (codec == LocalCodec.FLAC || codec == LocalCodec.WAV || codec == LocalCodec.ALAC) 24 else 16
        val track = LibraryTrack(
            id = cand.uri.toString(),
            title = repaired.title,
            artist = repaired.artist,
            album = repaired.album,
            albumArtist = repaired.albumArtist,
            genres = splitGenres(cand.genreHint),
            codec = codec,
            format = AudioFormat(sampleRate = 44_100, bitDepth = defaultBitDepth, channels = 2),
            durationMs = cand.durationMsHint,
            bitrateKbps = estBitrate,
            uri = cand.uri,
            addedAtMs = cand.lastModifiedMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
            needsTagFix = repaired.needsTagFix,
        )
        return PersistedLibraryTrack.fromLibraryTrack(
            track = track,
            sourceTag = cand.sourceTag,
            lastModifiedMs = cand.lastModifiedMs,
        )
    }

    /**
     * Fallback strictly for external USB OTG or non-MediaStore document providers.
     */
    private fun traverseSafFolder(
        context: Context,
        treeUri: Uri,
        sourceTag: String,
        cueCollector: MutableList<Pair<Uri, String>>? = null,
    ): SafScanResult {
        val results = mutableListOf<DiscoveredAudioCandidate>()
        val rootDocId = selectedDocument(treeUri)
            ?: return SafScanResult(sourceTag = sourceTag, candidates = emptyList(), failed = true)
        var failed = false
        val stack = ArrayDeque<String>()
        val visited = HashSet<String>()
        stack.addLast(rootDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )

        while (stack.isNotEmpty()) {
            val parentId = stack.removeLast()
            if (!visited.add(parentId)) continue
            try {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
                if (cursor == null) {
                    failed = true
                } else {
                    cursor.use { cursor ->
                        val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                        while (cursor.moveToNext()) {
                            val docId = if (idCol >= 0) cursor.getString(idCol) else null
                            if (docId.isNullOrBlank()) continue
                            if (treeUri.authority == EXTERNAL_STORAGE_AUTHORITY &&
                                FolderScanScope.document(rootDocId, docId, true) == null) continue
                            val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                            val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                            val lastMod = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                            val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L

                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                stack.addLast(docId)
                            } else if (name.endsWith(".cue", ignoreCase = true)) {
                                val cueUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                cueCollector?.add(cueUri to parentId)
                            } else if (isAudioFile(mime, name)) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                results.add(
                                    DiscoveredAudioCandidate(
                                        uri = docUri,
                                        displayName = name,
                                        mimeType = mime,
                                        titleHint = null,
                                        artistHint = null,
                                        albumHint = null,
                                        durationMsHint = 0L,
                                        sizeBytes = size,
                                        lastModifiedMs = lastMod,
                                        sourceTag = sourceTag,
                                    ),
                                )
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                failed = true
            }
        }
        return SafScanResult(sourceTag = sourceTag, candidates = results, failed = failed)
    }

    private fun queryMediaStoreVolumes(
        context: Context,
        pathPrefixes: List<String>,
    ): MediaStoreScanResult {
        val results = mutableListOf<DiscoveredAudioCandidate>()
        val queriedSourceTags = mutableSetOf<String>()
        val failedSourceTags = mutableSetOf<String>()
        val queriedVolumes = mutableSetOf<String>()
        var mediaStoreUnavailable = false
        val collections: List<Pair<String, Uri>> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val volNames = try {
                MediaStore.getExternalVolumeNames(context)
            } catch (_: Exception) {
                return MediaStoreScanResult(
                    candidates = emptyList(),
                    queriedSourceTags = emptySet(),
                    failedSourceTags = emptySet(),
                    queriedVolumes = emptySet(),
                    mediaStoreUnavailable = true,
                )
            }
            if (volNames.isEmpty()) {
                mediaStoreUnavailable = true
                listOf("external" to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            } else {
                volNames.map { it to MediaStore.Audio.Media.getContentUri(it) }
            }
        } else {
            listOf("external" to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        }

        val projectionList = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projectionList += MediaStore.Audio.Media.ALBUM_ARTIST
            projectionList += MediaStore.Audio.Media.GENRE
        }
        @Suppress("DEPRECATION")
        val dataColumnName = MediaStore.Audio.Media.DATA
        if (pathPrefixes.isNotEmpty()) {
            projectionList += dataColumnName
        }
        val projection = projectionList.toTypedArray()

        val selection: String?
        val selectionArgs: Array<String>?
        if (pathPrefixes.isNotEmpty()) {
            selection = pathPrefixes.joinToString(" OR ") { "$dataColumnName LIKE ? ESCAPE '\\'" }
            selectionArgs = pathPrefixes.map(FolderScanScope::like).toTypedArray()
        } else {
            selection = null
            selectionArgs = null
        }

        collections.forEach { (volumeName, collectionUri) ->
            val sourceTag = "mediastore:${collectionUri.lastPathSegment ?: "external"}"
            queriedSourceTags.add(sourceTag)
            queriedVolumes.add(canonicalVolumeName(volumeName))
            try {
                val cursor = context.contentResolver.query(
                    collectionUri,
                    projection,
                    selection,
                    selectionArgs,
                    null,
                )
                if (cursor == null) {
                    failedSourceTags.add(sourceTag)
                } else {
                    cursor.use { cursor ->
                        val dataCol = cursor.getColumnIndex(dataColumnName)
                        if (pathPrefixes.isNotEmpty() && dataCol < 0) {
                            failedSourceTags.add(sourceTag)
                            return@use
                        }
                        val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                        val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                        val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                        val genreCol = if (Build.VERSION.SDK_INT >= 30) cursor.getColumnIndex(MediaStore.Audio.Media.GENRE) else -1
                        val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                        val albumArtistCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
                        } else -1
                        val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                        val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                        val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                        val modCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                        val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)

                        if (idCol < 0) {
                            failedSourceTags.add(sourceTag)
                            return@use
                        }
                        while (cursor.moveToNext()) {
                            val tag = if (pathPrefixes.isNotEmpty()) {
                                val path = cursor.getString(dataCol)
                                val root = pathPrefixes.firstOrNull { FolderScanScope.contains(it, path) } ?: continue
                                MAPPED_FOLDER + root
                            } else sourceTag
                            val id = if (idCol >= 0) cursor.getLong(idCol) else -1L
                            if (id < 0L) continue
                            val displayName = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                            val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                            val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                            if (size == 0L && displayName.isBlank()) continue
                            if (!isAudioFile(mime, displayName)) continue

                            val itemUri = ContentUris.withAppendedId(collectionUri, id)
                            results.add(
                                DiscoveredAudioCandidate(
                                    uri = itemUri,
                                    displayName = displayName,
                                    mimeType = mime,
                                    titleHint = if (titleCol >= 0) cursor.getString(titleCol) else null,
                                    artistHint = if (artistCol >= 0) cursor.getString(artistCol) else null,
                                    genreHint = if (genreCol >= 0) cursor.getString(genreCol) else null,
                                    albumHint = if (albumCol >= 0) cursor.getString(albumCol) else null,
                                    albumArtistHint = if (albumArtistCol >= 0) cursor.getString(albumArtistCol) else null,
                                    durationMsHint = if (durCol >= 0 && !cursor.isNull(durCol)) cursor.getLong(durCol) else 0L,
                                    sizeBytes = size,
                                    lastModifiedMs = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) * 1000L else 0L,
                                    sourceTag = tag,
                                ),
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                failedSourceTags.add(sourceTag)
            }
        }
        return MediaStoreScanResult(
            candidates = results,
            queriedSourceTags = queriedSourceTags,
            failedSourceTags = failedSourceTags,
            queriedVolumes = queriedVolumes,
            mediaStoreUnavailable = mediaStoreUnavailable,
        )
    }

    /** A folder filter alone cannot distinguish deletion from a song outside the filter.
     * Check only the absent IDs, including when the user just removed the last folder.
     * Older indexes used the same tag for folder and whole-storage imports. Keep those
     * rows whenever they still exist; only a known folder import can be unmapped. */
    private fun mediaRowsToPrune(
        context: Context,
        tracks: List<PersistedLibraryTrack>,
        discovered: Set<String>,
        selected: List<String>,
    ): Set<String> {
        val absent = tracks.filter { !it.isReferenceTone && it.sourceTag.startsWith("mediastore:") &&
            it.uriString !in discovered && it.id !in discovered }
        if (absent.isEmpty()) return emptySet()
        val mounted = if (Build.VERSION.SDK_INT >= 29) {
            runCatching { MediaStore.getExternalVolumeNames(context) }.getOrNull() ?: return emptySet()
        } else setOf("external")
        val prune = mutableSetOf<String>()
        for ((volume, records) in absent.groupBy { mediaStoreVolumeFromUri(it.uriString) }) {
            if (volume == null || volume !in mounted) continue
            val collection = MediaStore.Audio.Media.getContentUri(volume)
            val prefix = "$collection/"
            // Before Android 10 the merged external URI alone cannot identify a missing SD card.
            val eligible = records.filter { old ->
                val root = old.sourceTag.removePrefix(MAPPED_FOLDER)
                val mapped = old.sourceTag.startsWith(MAPPED_FOLDER)
                val uri = old.uriString.orEmpty()
                uri.startsWith(prefix) && uri.removePrefix(prefix).toLongOrNull() != null &&
                    (mapped || volume != "external") && (!mapped || !isStoragePathUnavailable(root))
            }
            for (batch in eligible.chunked(400)) {
                val ids = batch.map { it.uriString.orEmpty().removePrefix(prefix) }.toTypedArray()
                val id = MediaStore.Audio.Media._ID
                @Suppress("DEPRECATION")
                val data = MediaStore.Audio.Media.DATA
                val paths = mutableMapOf<String, String>()
                try {
                    val cursor = context.contentResolver.query(collection, arrayOf(id, data),
                        "$id IN (${ids.joinToString { "?" }})", ids, null) ?: return emptySet()
                    cursor.use {
                        val idCol = it.getColumnIndexOrThrow(id)
                        val pathCol = it.getColumnIndexOrThrow(data)
                        while (it.moveToNext()) {
                            val path = it.getString(pathCol)
                            if (path.isNullOrBlank()) return emptySet()
                            paths[prefix + it.getLong(idCol)] = path
                        }
                    }
                } catch (_: Exception) { return emptySet() }
                for (old in batch) {
                    val path = paths[old.uriString]
                    if (path == null || (old.sourceTag.startsWith(MAPPED_FOLDER) &&
                        selected.none { FolderScanScope.contains(it, path) })
                    ) prune.add(old.id)
                }
            }
        }
        return if (hasAllStorageAudioPermission(context)) prune else emptySet()
    }

    private fun isSourceUnavailable(
        track: PersistedLibraryTrack,
        failedSourceTags: Set<String>,
        queriedMediaStoreSourceTags: Set<String>,
        queriedMediaStoreVolumes: Set<String>,
        mediaStoreUnavailable: Boolean,
    ): Boolean {
        if (track.sourceTag in failedSourceTags) return true
        if (!track.sourceTag.startsWith("mediastore:")) return false
        if (mediaStoreUnavailable || failedSourceTags.any { it.startsWith("mediastore:") }) return true
        if (track.sourceTag.startsWith(MAPPED_FOLDER) &&
            isStoragePathUnavailable(track.sourceTag.removePrefix(MAPPED_FOLDER))) return true
        val trackVolume = mediaStoreVolumeFromUri(track.uriString)
        if (trackVolume != null) {
            return canonicalVolumeName(trackVolume) !in queriedMediaStoreVolumes
        }
        return track.sourceTag !in queriedMediaStoreSourceTags
    }

    private fun mediaStoreVolumeFromUri(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        if (!uri.authority.equals("media", ignoreCase = true)) return null
        return uri.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun canonicalVolumeName(volume: String): String {
        return when (volume.lowercase()) {
            "primary", "external", "external_primary", "emulated", "home" -> "primary"
            else -> volume.lowercase()
        }
    }

    private fun checkUriAccess(context: Context, uriString: String): UriAccess {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return UriAccess.MISSING
        try {
            val readable = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            if (readable) return UriAccess.READABLE
        } catch (_: SecurityException) {
            return UriAccess.STORAGE_OFFLINE
        } catch (_: Exception) {
            return if (isUriOnUnavailableStorage(uri)) UriAccess.STORAGE_OFFLINE else UriAccess.MISSING
        }
        return if (isUriOnUnavailableStorage(uri)) UriAccess.STORAGE_OFFLINE else UriAccess.MISSING
    }

    private fun isUriOnUnavailableStorage(uri: Uri): Boolean {
        return when (uri.scheme?.lowercase()) {
            "file" -> isStoragePathUnavailable(uri.path)
            "content" -> isContentUriOnUnavailableStorage(uri)
            else -> false
        }
    }

    private fun isContentUriOnUnavailableStorage(uri: Uri): Boolean {
        val authority = uri.authority.orEmpty()
        return when (authority) {
            EXTERNAL_STORAGE_AUTHORITY -> {
                val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                    ?: runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
                    ?: return false
                val volume = docId.substringBefore(':', "").takeIf { it.isNotBlank() } ?: return false
                isVolumeUnavailable(volume)
            }
            "media" -> {
                val volume = uri.pathSegments.firstOrNull() ?: return false
                isVolumeUnavailable(volume)
            }
            "com.android.providers.media.documents" -> {
                val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return true
                val volume = docId.substringBefore(':', "").takeIf { it.isNotBlank() } ?: return true
                when (volume.lowercase()) {
                    "audio", "video", "image" -> !isPrimaryExternalStorageMounted()
                    else -> isVolumeUnavailable(volume)
                }
            }
            "com.android.providers.downloads.documents" -> {
                val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return true
                if (docId.startsWith("raw:")) isStoragePathUnavailable(docId.removePrefix("raw:")) else true
            }
            else -> true
        }
    }

    private fun isVolumeUnavailable(volume: String): Boolean {
        return when (volume.lowercase()) {
            "primary", "external", "external_primary", "emulated", "home" -> !isPrimaryExternalStorageMounted()
            "internal" -> false
            else -> {
                if (!volume.matches(Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}"))) {
                    return true
                }
                !isRemovableVolumeMounted(File("/storage/$volume"))
            }
        }
    }

    private fun isPrimaryExternalStorageMounted(): Boolean {
        val state = runCatching { Environment.getExternalStorageState() }.getOrNull()
        return state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
    }

    private fun isRemovableVolumeMounted(root: File): Boolean {
        if (!root.exists()) return false
        val state = runCatching { Environment.getExternalStorageState(root) }.getOrNull()
        return when (state) {
            null, Environment.MEDIA_UNKNOWN,
            Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY -> true
            else -> false
        }
    }

    private fun isStoragePathUnavailable(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val normalized = path.replace('\\', '/')
        val primaryRoot = runCatching { Environment.getExternalStorageDirectory()?.absolutePath }
            .getOrNull()?.trimEnd('/').orEmpty()
        if (primaryRoot.isNotEmpty() &&
            (normalized == primaryRoot || normalized.startsWith("$primaryRoot/"))
        ) {
            return !isPrimaryExternalStorageMounted()
        }
        if (normalized == "/sdcard" || normalized.startsWith("/sdcard/") ||
            normalized == "/storage/emulated" || normalized.startsWith("/storage/emulated/")
        ) {
            return !isPrimaryExternalStorageMounted()
        }
        val sdMatch = Regex("^/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})(/|$)").find(normalized)
        if (sdMatch != null) {
            return !isRemovableVolumeMounted(File("/storage/${sdMatch.groupValues[1]}"))
        }
        val mntMatch = Regex("^/mnt/media_rw/([^/]+)(/|$)").find(normalized)
        if (mntMatch != null) {
            return !File("/mnt/media_rw/${mntMatch.groupValues[1]}").exists()
        }
        return false
    }
}
