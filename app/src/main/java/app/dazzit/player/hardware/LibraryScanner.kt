package app.dazzit.player.hardware

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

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
        var sourcesScanned = 0

        if (includeAllStorage && hasAllStorageAudioPermission(context)) {
            if (depth == LibraryScanDepth.FULL) {
                onProgress(LibraryScanProgress(0, 0, "Refreshing storage index..."))
                refreshMountedStorageRoots(context)
            }
        }

        // Parallelize MediaStore volume queries and SAF directory trees simultaneously
        onProgress(LibraryScanProgress(0, 0, "Scanning sources..."))
        val volumeFuture = if (includeAllStorage && hasAllStorageAudioPermission(context)) {
            sourcesScanned++
            coroutineScope { async(Dispatchers.IO) { queryAllStorageVolumes(context) } }
        } else {
            null
        }
        val folderResults = coroutineScope {
            folders.map { folder ->
                sourcesScanned++
                async(Dispatchers.IO) {
                    val treeUri = Uri.parse(folder.uriString)
                    traverseSafFolder(context, treeUri, sourceTag = "folder:${folder.uriString}", cueCollector = discoveredCues)
                }
            }.awaitAll()
        }
        volumeFuture?.await()?.forEach { cand ->
            discovered.putIfAbsent(cand.uri.toString(), cand)
        }
        folderResults.forEach { batch ->
            batch.forEach { cand ->
                discovered.putIfAbsent(cand.uri.toString(), cand)
            }
        }

        // Preserve manually picked files (and reference tone) while pruning deleted files on Full Rescan
        val preservedManual = mutableListOf<PersistedLibraryTrack>()
        var removedCount = 0
        val refTones = existingTracks.filter { it.isReferenceTone }

        existingTracks.forEach { old ->
            if (old.isReferenceTone) return@forEach
            val isManual = old.sourceTag == "manual"
            if (isManual) {
                val stillAccessible = !old.uriString.isNullOrBlank() && if (depth == LibraryScanDepth.FULL) {
                    isUriReadable(context, old.uriString)
                } else true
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
        val inspectSemaphore = Semaphore(permits = 6)

        val resultTracks = coroutineScope {
            discovered.entries.map { (id, cand) ->
                async(Dispatchers.IO) {
                    try {
                        val prev = existingById[id]
                        val canReuseCached = depth == LibraryScanDepth.QUICK &&
                            prev != null && prev.durationMs > 0 && !prev.uriString.isNullOrBlank() &&
                            (cand.lastModifiedMs <= 0L || prev.lastModifiedMs == cand.lastModifiedMs)

                        val trackRecord = if (canReuseCached && prev != null) {
                            prev.copy(sourceTag = cand.sourceTag)
                        } else {
                            val fastCodec = LocalCodec.fromMimeOrExtension(cand.mimeType, cand.displayName)
                            if (depth == LibraryScanDepth.FULL || cand.durationMsHint <= 0 || !cand.sourceTag.startsWith("mediastore:") || fastCodec.isDsd()) {
                                val info = inspectSemaphore.withPermit {
                                    localEngine.inspectUri(cand.uri)
                                }
                                // Metadata defaults alone do not establish that this document contains audio.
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
                        if (done == 1 || done % 12 == 0 || done == total) {
                            onProgress(
                                LibraryScanProgress(
                                    discoveredCount = total,
                                    processedCount = done,
                                    stageLabel = if (depth == LibraryScanDepth.FULL) {
                                        "Inspecting $done / $total..."
                                    } else {
                                        "Indexing $done / $total..."
                                    },
                                )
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

        // Merge preserved manual files that weren't already matched in discovered folders/storage
        val seenIds = finalTracks.map { it.id }.toHashSet()
        preservedManual.forEach { manual ->
            if (seenIds.add(manual.id)) {
                finalTracks.add(manual)
            }
        }

        // Keep reference tone at the end (or alone if empty) so hardware check remains accessible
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
                    )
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
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return results
    }

    private fun queryAllStorageVolumes(context: Context): List<DiscoveredAudioCandidate> {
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
        val projection = projectionList.toTypedArray()

        collectionUris.forEach { collectionUri ->
            try {
                context.contentResolver.query(
                    collectionUri,
                    projection,
                    null,
                    null,
                    "${MediaStore.Audio.Media.TITLE} ASC",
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
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return results
    }

    private suspend fun refreshMountedStorageRoots(context: Context) {
        val paths = LinkedHashSet<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { vol ->
                vol.directory?.absolutePath?.let { paths.add(it) }
            }
        }
        @Suppress("DEPRECATION")
        Environment.getExternalStorageDirectory()?.absolutePath?.let { paths.add(it) }
        val validPaths = paths.filter { File(it).exists() }.toTypedArray()
        if (validPaths.isEmpty()) return

        withTimeoutOrNull(2500L) {
            suspendCancellableCoroutine<Unit> { cont ->
                var remaining = validPaths.size
                MediaScannerConnection.scanFile(context, validPaths, null) { _, _ ->
                    remaining--
                    if (remaining <= 0 && cont.isActive) {
                        cont.resume(Unit)
                    }
                }
            }
        }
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
