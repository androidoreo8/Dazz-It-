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

    /**
     * Converts a standard SAF tree URI (`primary:Music/FLAC` or `<uuid>:HiRes`) to a real
     * filesystem path when possible. Returns null for USB OTG or virtual document providers.
     */
    internal fun resolveSafTreeToPath(treeUri: Uri): String? {
        if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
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
        onProgress: (LibraryScanProgress) -> Unit = {},
    ): LibraryScanOutcome = withContext(Dispatchers.IO) {
        val existingById = existingTracks.associateBy { it.id }
        val discovered = LinkedHashMap<String, DiscoveredAudioCandidate>()
        val discoveredCues = mutableListOf<Pair<Uri, String>>() // (cueUri, parentDirKey)
        val hasStoragePerm = hasAllStorageAudioPermission(context)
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
                    queryMediaStoreVolumes(
                        context = context,
                        pathPrefixes = if (includeAllStorage) emptyList() else dedupedPaths,
                    )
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
                sourcesScanned++
                async(Dispatchers.IO) {
                    traverseSafFolder(
                        context = context,
                        treeUri = treeUri,
                        sourceTag = "folder:${folder.uriString}",
                        cueCollector = discoveredCues,
                    )
                }
            }

            mediaStoreDeferred?.await()?.forEach { cand ->
                discovered.putIfAbsent(cand.uri.toString(), cand)
            }
            cueDeferred?.await()?.let { localCues ->
                discoveredCues.addAll(localCues)
            }
            safDeferreds.awaitAll().forEach { batch ->
                batch.forEach { cand ->
                    discovered.putIfAbsent(cand.uri.toString(), cand)
                }
            }
        }

        // Preserve manually picked files (and reference tones) while pruning missing files
        val preservedManual = mutableListOf<PersistedLibraryTrack>()
        var removedCount = 0
        val refTones = existingTracks.filter { it.isReferenceTone }
        val verifyManual = depth != LibraryScanDepth.QUICK

        existingTracks.forEach { old ->
            if (old.isReferenceTone) return@forEach
            val isManual = old.sourceTag == "manual"
            if (isManual) {
                val stillAccessible = !old.uriString.isNullOrBlank() && if (verifyManual) {
                    isUriReadable(context, old.uriString)
                } else {
                    true
                }
                if (stillAccessible) {
                    preservedManual.add(old)
                } else {
                    removedCount++
                }
            } else if (!discovered.containsKey(old.id)) {
                removedCount++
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

                        val trackRecord = if (canReuseCached && prev != null) {
                            prev.copy(sourceTag = cand.sourceTag)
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
                                if (!info.audioDetected) return@async null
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
                                    sourceTag = cand.sourceTag,
                                    lastModifiedMs = cand.lastModifiedMs,
                                )
                            } else {
                                buildFastTrackFromCandidate(cand)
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
                                        LibraryScanDepth.FORCE_REBUILD -> "Rebuilding $done / $total..."
                                        LibraryScanDepth.FULL -> "Inspecting $done / $total..."
                                        LibraryScanDepth.QUICK -> "Indexing $done / $total..."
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
        preservedManual.forEach { manual ->
            if (seenIds.add(manual.id)) {
                finalTracks.add(manual)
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
    ): List<DiscoveredAudioCandidate> {
        val results = mutableListOf<DiscoveredAudioCandidate>()
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return results
        }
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
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext()) {
                        val docId = if (idCol >= 0) cursor.getString(idCol) else null
                        if (docId.isNullOrBlank()) continue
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
            } catch (_: Exception) {
            }
        }
        return results
    }

    private fun queryMediaStoreVolumes(
        context: Context,
        pathPrefixes: List<String>,
    ): List<DiscoveredAudioCandidate> {
        val results = mutableListOf<DiscoveredAudioCandidate>()
        val collectionUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val volNames = try {
                MediaStore.getExternalVolumeNames(context)
            } catch (_: Exception) {
                emptySet()
            }
            if (volNames.isEmpty()) {
                listOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            } else {
                volNames.map { MediaStore.Audio.Media.getContentUri(it) }
            }
        } else {
            listOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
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
            selection = pathPrefixes.joinToString(" OR ") { "$dataColumnName LIKE ?" }
            selectionArgs = pathPrefixes.map { "${it.trimEnd('/')}/%" }.toTypedArray()
        } else {
            selection = null
            selectionArgs = null
        }

        collectionUris.forEach { collectionUri ->
            try {
                context.contentResolver.query(
                    collectionUri,
                    projection,
                    selection,
                    selectionArgs,
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                    val albumArtistCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
                    } else -1
                    val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                    val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                    val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                    val modCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)

                    while (cursor.moveToNext()) {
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
                                albumHint = if (albumCol >= 0) cursor.getString(albumCol) else null,
                                albumArtistHint = if (albumArtistCol >= 0) cursor.getString(albumArtistCol) else null,
                                durationMsHint = if (durCol >= 0 && !cursor.isNull(durCol)) cursor.getLong(durCol) else 0L,
                                sizeBytes = size,
                                lastModifiedMs = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) * 1000L else 0L,
                                sourceTag = "mediastore:${collectionUri.lastPathSegment ?: "external"}",
                            ),
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return results
    }

    private fun isUriReadable(context: Context, uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
